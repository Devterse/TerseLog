# 게시판·게시글·댓글(board·post·comment) 동작 명세

규칙의 원본은 `CLAUDE.md`다(카운터 원자 UPDATE, 게시글 행 락 순서, 프로젝션, 인덱스 규칙은 거기 있다).
이 문서는 게시판·게시글·댓글 기능의 상세 동작을 적는다. 고치기 전에 읽고, 동작을 바꾸면 같은 변경에서 이 문서도 고친다.

## 게시판 글쓰기 권한
- 게시판마다 `writePermission`(`BoardWritePermission`, 글쓰기 최소 역할: `USER` 로그인 회원 누구나 / `ADMIN` 관리자만, 컬럼 `tb_board.write_permission`)을 둔다.
- 등록 때 생략하면 `USER`, 수정 때는 필수(빠뜨려 공지 게시판이 열리지 않게).
- 값 이름은 회원 `Role`과 맞추되 board는 `Role`을 쓰지 않고 자기 enum을 두며(board → user 의존 없음), 관리자 여부는 post가 `SecurityUtil.isAdmin()`으로 넘겨 `Board.canWrite(admin)`로 확인한다.
- 게시글 등록과 **다른 게시판으로 옮기는 수정**에서 권한이 없으면 403(`p012`). 같은 게시판에 남는 수정은 다시 보지 않는다(권한이 바뀐 뒤에도 자기 글은 고칠 수 있게).
- 게시판은 게시글이 있으면 cascade 삭제 대신 409로 막는다(`BOARD_HAS_POSTS`).

## 게시글 조회·목록
- 게시판별 목록은 `GET /api/v1/boards/{boardId}/posts`(공개), 등록은 `POST /api/v1/boards/{boardId}/posts`(로그인 회원, 글쓰기 권한은 위 절)다. 컨트롤러는 자원(게시글)의 도메인인 post의 `PostController`에 있다.
- 게시글 조회(`findDetailById`)와 목록, 댓글·대댓글 목록은 프로젝션(`QPostResponse`, `QPostSummaryResponse`, `QCommentResponse`)으로 읽는다. 목록 뒤에 붙이는 값(좋아요 여부 `withLiked`, 대댓글 수 `withReplyCount`)은 서비스가 사본으로 채운다. 없는 게시판의 목록은 빈 목록이 아니라 404(`b003`)다.
- 게시글 목록(게시판 목록)은 본문을 DB에서 `PostSummaryResponse.CONTENT_HEAD_LENGTH`(1,000자)만 잘라 미리보기(100자)를 만든다. 미리보기는 `MarkdownPlainText`가 마크다운 기호(제목·인용·목록·강조·코드 블록·이미지·링크 주소·표)를 걷어낸 일반 텍스트다(렌더링이 아닌 근사치, 원시 HTML은 글자 그대로). 앞부분이 이미지·코드 블록뿐이면 빈 문자열일 수 있다.
- 본문 검색(`CONTENT`)은 원문 LIKE라 마크다운 기호·이미지 주소도 검색된다. 검색어는 `PostSearch.KEYWORD_MAX_LENGTH`(100자)로 제한한다.

## 조회수
- 같은 조회자(로그인 `user:{id}`, 비로그인 `ip:{remoteAddr}`)의 첫 조회만 올린다. Redis `post:view:{postId}:{viewerKey}`를 SET NX로 남긴다(TTL `app.post.view-dedup-ttl`, `PostViewRepository`).
- Redis 오류 시 조회는 성공하고 조회수만 올리지 않는다.
- 처리 순서(`PostServiceImpl.get`): 프로젝션 조회(`findDetailById`, 없으면 404라 Redis 키를 남기지 않음) → 좋아요 여부 → 조회 기록 SET NX → 첫 조회면 조회수 원자 UPDATE. UPDATE를 마지막에 두어 게시글 행 락을 트랜잭션 끝에만 짧게 잡는다. 읽은 뒤 UPDATE 사이에 글이 지워져 갱신 행이 0이면 404다.
- 조회수를 올린 요청의 응답 `viewCnt`는 다시 읽지 않고 **읽은 값 + 1**이다. 그사이 다른 조회자가 올린 증가분은 이 응답에 빠질 수 있고 다음 조회에 보인다.

## 본문 형식과 XSS
- 게시글 본문은 **마크다운 원문**으로 저장하고 서버는 HTML을 거르지 않는다(저장 시 변환·정화 없음).
- XSS는 프론트(Vue)가 렌더링할 때 막는다: `markdown-it`(`html: false`, 원시 HTML은 글자로 표시) → `DOMPurify` → `v-html`. 본문 외 값(제목·댓글·닉네임·게시판 이름·미리보기)은 일반 텍스트라 `{{ }}`로만 출력하고 `v-html`을 쓰지 않는다.
- 그래서 API 응답의 모든 문자열은 "신뢰할 수 없는 원문"이다(서버가 이스케이프한 HTML을 내려주지 않는다). 댓글은 마크다운을 렌더링하지 않는다.
- CSP 헤더는 프론트 배포(Cloudflare Pages `_headers`) 때 붙인다.

## 등록 횟수 제한(도배 방지)
- 게시글·댓글(대댓글 포함) 등록은 회원별 고정 창으로 센다. 공통 도구 `common.ratelimit.RateLimiter`(Redis `rate:{key}`, Lua INCR + 첫 요청에만 PEXPIRE)를 각 도메인의 `PostCreateRateLimiter`·`CommentCreateRateLimiter`(설정 `app.post|comment.create-rate-limit`·`-rate-window`, 기본 1분 10개)가 감싼다.
- 서비스가 DB 작업·게시글 락 **전에** `check(userId)`를 부른다. 초과 시 429(`p013`·`c010`). 실패한 등록(없는 게시판 등)도 센다.
- Redis 오류 시에는 허용한다(fail-open). 새 등록 API에 제한이 필요하면 같은 방식으로 도메인 래퍼를 둔다.

## 좋아요
- `PostLike`, `tb_post_like`, 유니크 `uk_post_like_post_user`. 좋아요·취소는 멱등이다.
- 게시글 행 락은 엔티티 대신 네이티브 `SELECT like_cnt ... FOR UPDATE`(`PostRepository.findLikeCountByIdForUpdate`)로 잡고(본문 TEXT를 읽지 않음), 응답 `likeCnt`는 잠근 값으로 계산한다: 좋아요는 INSERT했으면 +1, 취소는 지웠으면 -1(0 아래로 내리지 않음), 바뀐 게 없으면 잠근 값 그대로. 락을 잡고 있어 그사이 다른 변경이 없으므로 다시 읽지 않는다.
- 게시글 삭제 시 좋아요도 벌크 DELETE한다(댓글 다음, 게시글 앞).

## 게시글 삭제
- 댓글은 벌크 DELETE(대댓글 → 부모 순)로 지운다. post는 `PostDeletingEvent`만 발행하고 comment의 `CommentPostDeletionListener`(동기, `MANDATORY`)가 지운다(post는 comment를 모른다).
- 순서: 댓글 → 좋아요 → 게시글(FK 제약). 벌크 DELETE 전에는 댓글·좋아요 엔티티를 영속성 컨텍스트에 올리지 않는다(Hibernate 7 flush 예외).

## 댓글 변경의 게시글 행 락
- 댓글 등록·수정·삭제는 게시글 엔티티가 필요 없으므로 네이티브 `SELECT id ... FOR UPDATE`(`PostRepository.lockById`)로 게시글 행 락만 잡는다(없는 글이면 404 `p003`). 등록의 `Comment.post`는 `getReferenceById` 참조다. 게시글 수정·삭제는 엔티티가 필요해 `findByIdForUpdate`를 쓴다. 락 순서(게시글 행 먼저)는 모두 같다.

## 댓글 삭제
- 대댓글이 있는 부모(`existsByParentId`로 확인)는 `softDelete()`(deleted=true, 본문 비움)로 남기고, 응답은 `Comment.DELETED_CONTENT`·user null로 가린다.
- 대댓글·대댓글 없는 댓글은 `commentRepository.delete`로 직접 지우고, 삭제 표시된 부모의 마지막 대댓글이었으면(`existsByParentId`=false) 부모도 지운다.
- 삭제 표시된 댓글은 수정·삭제·답글 대상에서 404다. commentCnt는 삭제되지 않은 댓글 수다.
