# 게시판·게시글·댓글(board·post·comment) 동작 명세

규칙의 원본은 `CLAUDE.md`와 `docs/rules/`다(카운터 원자 UPDATE, 게시글 행 락 순서, 프로젝션, 인덱스 규칙은 `docs/rules/data.md`에 있다).
이 문서는 게시판·게시글·댓글 기능의 상세 동작을 적는다. 고치기 전에 읽고, 동작을 바꾸면 같은 변경에서 이 문서도 고친다.

## 게시판 글쓰기 권한과 아이콘
- 게시판마다 `writePermission`(`BoardWritePermission`, 글쓰기 최소 역할: `USER` 로그인 회원 누구나 / `ADMIN` 관리자만, 컬럼 `tb_board.write_permission`)을 둔다.
- 등록 때 생략하면 `USER`, 수정 때는 필수(빠뜨려 공지 게시판이 열리지 않게).
- 값 이름은 회원 `Role`과 맞추되 board는 `Role`을 쓰지 않고 자기 enum을 두며(board → user 의존 없음), 관리자 여부는 post가 `SecurityUtil.isAdmin()`으로 넘겨 `Board.canWrite(admin)`로 확인한다.
- 게시판마다 메뉴에 보이는 `icon`(`BoardIcon` 30개, 컬럼 `tb_board.icon`)도 둔다. 등록 때 생략하면 `FOLDER`, 수정 때 생략하면 지금 아이콘을 그대로 둔다(나중에 추가한 필드라 필수로 만들지 않았다). 이름만 저장하고 그림은 프론트가 그린다. 아이콘을 추가하면 enum, 새 `V{n}`의 ENUM `MODIFY`, 프론트의 그림을 함께 넣는다.
- 게시글 등록과 **다른 게시판으로 옮기는 수정**에서 권한이 없으면 403(`p012`). 같은 게시판에 남는 수정은 다시 보지 않는다(권한이 바뀐 뒤에도 자기 글은 고칠 수 있게).
- 게시판은 게시글이 있으면 cascade 삭제 대신 409로 막는다(`BOARD_HAS_POSTS`).

## 게시글 조회·목록
- 게시판별 목록은 `GET /api/v1/boards/{boardId}/posts`(공개), 등록은 `POST /api/v1/boards/{boardId}/posts`(로그인 회원, 글쓰기 권한은 위 절)다. 컨트롤러는 자원(게시글)의 도메인인 post의 `PostController`에 있다.
- 모든 게시판의 글 목록은 `GET /api/v1/posts`(공개)다. 메인페이지의 "방금 올라온 글"과 전체 검색이 쓴다. 게시판 목록과 같은 쿼리(`getList`에 게시판을 주지 않음)라 페이지, 미리보기, 두 단계 읽기, "나만 보기"를 거르는 방식이 같다.
  - 검색(`keyValue`)은 제목과 본문을 함께 찾고, 순서는 늘 최근순이다. 정렬과 검색 대상은 받지 않는다(`PostSearchAll`). 댓글순·조회순은 전체 글에 맞는 인덱스가 없어 요청마다 모든 글을 정렬하게 된다.
  - `idx_post_created`(`V20__post_created_index.sql`)로 최근순을 읽는다. MariaDB 11.4, 글 2만 개에서 첫 5개 읽기는 9.6ms → 0.4ms(`EXPLAIN` 전체 읽기 + filesort → 인덱스 5행)였다. 검색은 게시판 검색처럼 원문 LIKE라, 맞는 글이 없는 검색어는 모든 글의 본문을 읽는다(같은 2만 개, 본문 약 1,800자에서 약 0.25초).
- 게시글 조회(`findDetailById`)와 목록, 댓글·대댓글 목록은 프로젝션(`QPostResponse`, `QPostSummaryResponse`, `QCommentResponse`)으로 읽는다. 목록 뒤에 붙이는 값(대댓글 수 `withReplyCount`)은 서비스가 사본으로 채운다. 없는 게시판의 목록은 빈 목록이 아니라 404(`b003`)다.
- 게시판 목록 쿼리(`PostRepositoryImpl.getList`)는 OFFSET(`(page-1)×size`)이 기준값 `app.post.list-deferred-join-offset`(기본 1000, 페이지 크기 10이면 101페이지부터) **미만이면 한 쿼리**(프로젝션 + 게시판·작성자 조인 + 조건·정렬·OFFSET/LIMIT, SQL은 게시판 존재 확인 + 목록 + count(첫 페이지이거나 결과가 1건 이상이면서 페이지 크기보다 적으면 생략)), **이상이면 두 단계(지연 조인)** 다. 앞쪽 페이지는 버리는 행이 적어 두 단계로 얻는 것이 없고 SQL 왕복만 늘기 때문이다(항상 두 단계일 때 1페이지 처리량 1,588 → 1,463 req/s(-7.9%), 900페이지 25.7 → 1,120 req/s, VU 50 3회 중앙값. 측정은 1·900페이지만 해서 경계값 1000은 추정). 0이면 모든 페이지를 두 단계로 읽고 음수면 기동에 실패한다. 두 단계: ① 조인 없이 조건·정렬·OFFSET/LIMIT으로 그 페이지의 id만 고르고(정렬마다 `(board_id, 정렬 기준, id, visibility, user_id)` 인덱스만 읽는 커버링, 뒤의 두 컬럼은 "나만 보기" 조건용(V17): 최근순 `idx_post_board_created`, 댓글·조회순 `idx_post_board_comment_cnt`·`idx_post_board_view_cnt`), ② 고른 id만 `IN`(+ 같은 게시판 조건)으로 다시 읽으며 게시판·작성자를 조인해 프로젝션하고 같은 정렬(정렬 기준 + `id DESC`)로 정렬한다. id가 없으면 ②를 생략한다. 깊은 페이지에서 버리는 행의 전체 행 읽기와 조인을 없애기 위함이다(글 1만 건 게시판 900페이지: 한 쿼리 ANALYZE 176ms, id 고르기 1.6ms). QueryDSL JPA는 FROM 서브쿼리를 지원하지 않아 쿼리를 나누므로 두 단계 목록 요청의 SQL은 게시판 존재 확인 + id 고르기 + 본 조회 + count(같은 기준을 ①의 id 결과에 적용, 생략하면 전체 개수는 offset + id 수)다. 전체 개수와 마지막 여부는 ①의 id 결과 기준으로 계산한다. ①과 ② 사이에 글이 지워지거나 다른 게시판으로 옮겨지면 그 페이지 항목만 페이지 크기보다 덜 차고 전체 개수·마지막 여부는 ① 기준이다(단, 마지막 페이지에서는 `PageImpl`이 전체 개수를 offset + 받은 항목 수로 맞추므로 지워진 만큼 줄어 보이고, 마지막 여부는 그대로다), 카운터 정렬은 ②가 그 시점 값으로 다시 정렬한다(같은 페이지 안 순서만 바뀔 수 있음).
- 정렬 3종(`PostSortType`: 최근순 `RECENT`, 댓글순 `COMMENT`, 조회순 `HITS`)은 모두 게시판 조건 + 정렬 기준 + `id` 복합 인덱스를 역방향으로 읽어 filesort 없이, 검색어가 없으면 페이지만큼만 읽는다(검색어가 있으면 맞는 행이 페이지만큼 찰 때까지 인덱스 순서로 읽는다). 카운터 정렬 인덱스(`V10__post_counter_sort_indexes.sql`)가 생기기 전에는 카운터 정렬(당시 좋아요·댓글·조회순)이 게시판의 모든 행을 읽어 filesort했다(글 1만 건 게시판 1페이지 좋아요순 VU 50에서 약 22 req/s, 같은 1페이지 최신순 1,641 req/s. ANALYZE 1만 행 읽기 365ms → 10행). 대가로 `comment_cnt`(댓글 등록·삭제)와 `view_cnt`(첫 조회)의 원자 UPDATE마다 보조 인덱스 항목이 옮겨진다. 측정(VU 50, 3회 중앙값, 좋아요가 있던 때): 1페이지 좋아요순 22.2 → 1,533.7, 댓글순 1,607.5, 조회순 1,576.6 req/s(인덱스 전 좋아요순과 같은 구조), 같은 구조의 카운터 UPDATE 쓰기(좋아요·취소) 793.0 → 808.0 req/s(편차 범위, 데드락 0)로 쓰기 비용은 측정되지 않을 만큼 작았다.
- 좋아요 기능은 2026-12-20에 제거했다(블로그에 필요 없다는 결정). `V12__drop_likes.sql`이 `tb_post_like`, `idx_post_board_like_cnt`, `tb_post.like_cnt`를 지운다(MariaDB는 컬럼 DROP 때 그 컬럼을 포함한 복합 인덱스를 지우지 않고 줄여 남기므로 인덱스를 먼저 지운다). 응답 코드 `p010`·`p011`은 재사용하지 않는다.
- 게시글 목록(게시판 목록)의 미리보기(`preview`, 최대 `PostPreview.MAX_LENGTH` 100자)는 **글 등록·수정 때 한 번 계산해** `tb_post.preview`(VARCHAR(100), NOT NULL)에 저장하고, 목록 쿼리는 본문 대신 이 컬럼만 읽는다(목록 요청마다 정규식을 돌리지 않게). `Post` 생성자와 `edit()`가 content와 함께 계산하므로 미리보기는 항상 현재 본문에서 나온 값이다.
- 생성 규칙(`post.preview.PostPreview.from`): 본문 앞 `PostPreview.SOURCE_LENGTH`(1,000자, 코드 포인트 기준)만 입력으로 써서 마크다운 기호(제목·인용·목록·강조·코드 블록·이미지·링크 주소·표)를 걷어내고, 줄바꿈·연속 공백을 한 칸으로 줄인 뒤 앞 100자(코드 포인트 기준, 이모지를 반으로 자르지 않음)를 자른다. 렌더링이 아닌 근사치이고 원시 HTML은 글자 그대로 둔다. 앞부분이 이미지·코드 블록뿐이면 빈 문자열일 수 있다.
- 기존 글은 `V7__post_preview.sql`(컬럼 추가, 기본값 `''`) 다음 Java 마이그레이션 `db.migration.V8__backfill_post_preview`가 id 순 1,000행씩 `SUBSTRING(content, 1, 1000)`을 읽어 채운다(로컬 10만 건 약 15초). **생성 규칙을 바꾸면** 저장된 미리보기는 자동으로 바뀌지 않으므로 기존 글을 다시 계산하는 새 `V{n}` 마이그레이션을 함께 추가한다(V8은 이미 적용된 DB에서 다시 실행되지 않는다).
- 본문 검색(`CONTENT`)은 원문 LIKE라 마크다운 기호·이미지 주소도 검색된다. 검색어는 `PostSearch.KEYWORD_MAX_LENGTH`(100자)로 제한한다.
- 검색어(`keyValue`)는 `PostSearch` 생성자에서 앞뒤 공백을 지운다(`TextUtil.strip`). 공백만인 검색어는 빈 문자열이 되어 검색 조건 없이 조회하고(`PostRepositoryImpl.searchCondition`), 길이 제한(`@Size`)은 공백을 지운 뒤의 값에 적용된다(검증이 객체 생성 뒤에 돈다). 가운데 공백은 그대로 검색어에 포함된다.

## 나만 보기(공개 범위)
- 글마다 `visibility`(`PostVisibility`: `PUBLIC` 누구나 / `PRIVATE` 작성자만, 컬럼 `tb_post.visibility`, `V17__post_visibility.sql`)를 둔다. 이미 있던 글은 `PUBLIC`이다. 조회·목록 응답에 `visibility`가 있다.
- 등록(`PostCreate`)과 수정(`PostEdit`)의 `visibility`는 선택이다. 생략하면 등록은 `PUBLIC`, 수정은 **지금 값을 유지**한다. PUT이지만 필수로 두지 않은 것은 나중에 추가한 필드라 이전 화면의 수정이 400이 되거나 나만 보기 글을 공개로 바꾸지 않게 하기 위함이다.
- 남의 나만 보기 글은 **ADMIN에게도 없는 글**이다(임시저장과 같은 기준). 403이 아니라 404(`p003`)로 답해 글이 있다는 것도 알리지 않는다.
  - 조회(`countView=false` 포함), 이전 글·다음 글, 게시판 목록과 모든 게시판 목록의 글·검색·전체 개수, 댓글·대댓글 목록, 댓글 등록·수정·삭제, 글 수정·삭제가 모두 같다. 조회 쿼리는 `PostRepositoryImpl.visibleTo`, 엔티티는 `Post.isVisibleTo`가 판단하고 빠진 곳이 없는지는 `PrivatePostDbTest`가 확인한다. **게시글을 읽는 쿼리를 새로 만들면 이 조건을 넣고 그 테스트에도 추가한다.**
  - 공개였을 때 남이 단 댓글은 남아 있지만, 나만 보기인 동안에는 댓글을 쓴 사람도 볼 수 없고 지울 수도 없다.
- 공개 범위는 작성자만 바꾼다. ADMIN이 남의 공개 글을 고치면서 다른 값을 보내면 403(`p008`)이다(나만 보기로 바꾸면 ADMIN은 되돌릴 수 없다).
- 탈퇴하면 `PostService.onUserWithdrawn`이 나만 보기 글과 그 댓글을 같은 트랜잭션에서 지운다. 남겨도 볼 수 있는 사람이 없다. 공개 글은 지금처럼 남는다.
- 게시판에 나만 보기 글만 있어도 게시판 삭제는 409(`BOARD_HAS_POSTS`)다. 관리자 화면에는 글이 없어 보일 수 있다.
- 글에 넣은 이미지도 글을 볼 수 있는 사람에게만 보인다(`docs/image.md` "볼 수 있는 사람").
- **한계**: DB 백업과 서버 관리자가 DB를 직접 읽는 것은 막지 않는다(본문을 암호화하지 않는다).
- 목록 조건이 `visibility = 'PUBLIC' OR user_id = ?`가 되어 정렬 인덱스 3개의 끝에 두 컬럼을 붙였다(V17). 붙이지 않으면 깊은 페이지의 id 고르기가 인덱스만으로 끝나지 않아 테이블을 모두 읽고 정렬한다(MariaDB 11.4, 글 1만 건 게시판 801페이지 `ANALYZE`: 16.3ms → 2.8ms).

## 이전 글·다음 글
- `GET /api/v1/posts/{postId}/adjacent`(공개)가 같은 게시판의 `previous`(바로 전에 쓴 글)와 `next`(바로 뒤에 쓴 글)의 `id`·`title`을 준다. 없으면 null이다.
- 순서는 최근순 목록과 같은 `(create_at, id)`다. 사용자가 보던 정렬·검색은 반영하지 않는다. 볼 수 없는 글은 건너뛴다.
- SQL은 3개(이 글의 자리, 이전, 다음)이고, 이전·다음은 `idx_post_board_created`를 이 글의 자리부터 읽어 볼 수 있는 글 하나에서 멈춘다(`PostRepositoryImpl.findAdjacent`).

## 조회수
- 같은 조회자(로그인 `user:{id}`, 비로그인 `ip:{IP}`, IP는 `ClientIp.normalize`로 앞뒤 공백을 지우고 비어 있으면 `unknown`)의 첫 조회만 올린다. Redis `post:view:{postId}:{viewerKey}`를 SET NX로 남긴다(TTL `app.post.view-dedup-ttl`, `PostViewRepository`).
- `GET /api/v1/posts/{postId}?countView=false`는 조회수를 올리지 않고 Redis도 쓰지 않는다(`PostService.getWithoutView`, 응답 `viewCnt`는 DB 값). 프론트의 Cloudflare Worker가 공유 미리보기(제목·설명·이미지)를 만들려고 글을 읽을 때 쓴다. 생략하면 지금까지처럼 조회수를 올린다. 누구나 붙일 수 있지만 조회수를 덜 세는 쪽이라 남용할 이득이 없다.
- 첫 조회면 **DB에 바로 1을 더한다**(`PostRepository.incrementViewCount`, 원자 UPDATE). 목록의 조회수도 바로 맞는다.
- 처리 순서(`PostService.get`, **메서드에 트랜잭션 없음**): 프로젝션 조회(`findDetailById`, 없으면 404라 Redis 키를 남기지 않음) → `recordFirstView`(Redis) → 첫 조회일 때만 짧은 트랜잭션으로 UPDATE → 읽은 값 + 1로 응답.
  - 트랜잭션으로 전체를 감싸지 않는 이유(조회 readOnly 규칙의 예외): 트랜잭션은 시작할 때 DB 연결을 잡고 끝날 때까지 놓지 않는다. 그 안에서 Redis를 부르면 Redis가 응답하지 않을 때 타임아웃(`spring.data.redis.timeout`, `docs/environment.md` "Redis 접속 옵션") 동안 연결을 쥐어, 동시 조회가 연결 풀을 채우고 Redis를 쓰지 않는 API까지 기다린다(재현: Redis 일시정지 + 조회 30건 동시 → `GET /boards` 0.12s → 8.5s, 타임아웃 3s 설정 때 측정).
- 장애·한계(글은 항상 보여 준다):
  - Redis 오류면 조회수를 올리지 않는다(`DataAccessException`만 잡고 warn).
  - UPDATE가 실패하면(행 락 대기 5초 초과, DB 오류) warn만 남기고 읽은 값으로 응답한다. 조회 기록은 이미 남았으므로 그 조회 1건은 세지 않는다.
  - 읽은 뒤 글이 지워지면 0행이고 응답은 200이다.
- 예전에는 Redis에 증가분을 모아 10초마다 반영했다. 2026-12-29에 측정하고 단순한 지금 방식으로 바꿨다(운영 compose, CPU 4, k6, 20초씩 3회 중앙값, 모두 **같은 글**, 실패 0건, 조회수 = 첫 조회 수). "느린 디스크"는 디스크가 빠른 측정 환경에서 DB의 fsync마다 5ms를 더한 것이다.

  | 상황 | 모아서 반영 | 바로 반영 | 바로 반영(느린 디스크) |
  |---|---|---|---|
  | 초당 100명이 첫 조회(p95) | 1.8ms | 2.7ms | 8.4ms |
  | 50명이 쉬지 않고 첫 조회(처리량, p95) | 3,613 req/s, 33ms | 2,040 req/s, 48ms | 886 req/s, 95ms |
  | 50명이 쉬지 않고 재조회(처리량) | 3,661 req/s | 3,886 req/s | 3,622 req/s |

  한 글에 **새 방문자가 초당 수백 명**씩 계속 오면 다시 모아서 반영하는 방식을 검토한다.

## 본문 형식과 XSS
- 게시글 본문은 **마크다운 원문**으로 저장하고 서버는 HTML을 거르지 않는다(저장 시 변환·정화 없음).
- XSS는 프론트(Vue)가 렌더링할 때 막는다: `markdown-it`(`html: false`, 원시 HTML은 글자로 표시) → `DOMPurify` → `v-html`. 본문 외 값(제목·댓글·닉네임·게시판 이름·미리보기)은 일반 텍스트라 `{{ }}`로만 출력하고 `v-html`을 쓰지 않는다.
- 그래서 API 응답의 모든 문자열은 "신뢰할 수 없는 원문"이다(서버가 이스케이프한 HTML을 내려주지 않는다). 댓글은 마크다운을 렌더링하지 않는다.
- CSP 헤더는 프론트 배포(Cloudflare Workers `_headers`) 때 붙인다.

## 등록 횟수 제한(도배 방지)
- 게시글·댓글(대댓글 포함) 등록은 회원별 고정 창으로 센다. 공통 도구 `common.ratelimit.RateLimiter`(Redis `rate:{key}`, Lua INCR + 첫 요청에만 PEXPIRE)를 각 도메인의 `PostCreateRateLimiter`·`CommentCreateRateLimiter`(설정 `app.post|comment.create-rate-limit`·`-rate-window`, 기본 1분 10개)가 감싼다.
- 서비스가 **트랜잭션 밖에서 먼저** `check(userId)`를 부르고, DB 작업(게시판 확인·게시글 락·저장)만 `TransactionOperations`로 감싼다(Redis 장애 때 DB 연결을 쥔 채 기다리지 않게, `CLAUDE.md` "Redis 장애 정책"). 댓글 등록은 콜백의 첫 줄이 게시글 행 락(`lockVisibleById`)이다. 초과 시 429(`p013`·`c010`). 실패한 등록(없는 게시판 등)도 센다.
- Redis 오류 시에는 허용한다(fail-open). 새 등록 API에 제한이 필요하면 같은 방식으로 도메인 래퍼를 둔다.

## 임시저장
- 쓰는 중인 **새 글**을 서버에 저장해 두고 이어 쓴다(`PostDraft`, `tb_post_draft`, `V16__post_draft.sql`). 공개된 글의 수정 내용은 임시저장하지 않는다.
- API는 `/api/v1/drafts`(`PostDraftController`, 모두 로그인): 목록 `GET`, 등록 `POST`(201 + id), 조회·수정·삭제 `GET·PUT·DELETE /{draftId}`.
- 본인 것만 다룬다. 남의 것은 ADMIN이라도 없는 것과 같이 404(`p018`)다.
- 게시할 때 쓸 공개 범위(`visibility`)도 함께 저장한다("나만 보기"를 고른 것을 잊고 이어 쓰다 공개하지 않게). 생략하면 등록은 `PUBLIC`, 수정은 지금 값을 유지한다.
- 제목·본문은 빈 문자열이어도 되지만 필드는 필수다(빠지면 400). 길이 한도는 게시글과 같다. `boardId`는 고르지 않았으면 null이고(PUT에서 생략해도 null로 저장), 없는 게시판이면 404(`b003`)다. 글쓰기 권한은 저장할 때가 아니라 게시할 때 확인한다.
- 회원마다 `PostDraft.MAX_PER_USER`(50)개까지이고 넘으면 409(`p019`)다(있던 것의 수정은 된다). 개수 확인과 저장 사이를 잠그지 않아 동시에 등록하면 조금 넘을 수 있다.
- 목록은 최근에 저장한 순서로 모두 준다(한도가 있어 페이지를 나누지 않는다. 인덱스 `idx_post_draft_user_updated`). 본문 대신 게시글과 같은 규칙의 미리보기를 준다.
- **게시**: 글 등록(`POST /boards/{boardId}/posts`)에 `draftId`를 함께 보내면 같은 트랜잭션에서 그 임시저장을 지운다. 등록이 실패하면 남는다. 본인 것이 아니거나 이미 없는 `draftId`는 무시하고 글만 등록한다.
- 같은 임시저장을 두 곳에서 고치면 나중에 저장한 것이 남는다(버전을 비교하지 않는다).
- 게시판을 지우면 그 게시판의 임시저장은 게시판 없이 남는다(FK `ON DELETE SET NULL`. 남의 임시저장이 게시판 삭제를 막지 않게).
- 탈퇴하면 `PostDraftService.onUserWithdrawn`이 모두 지운다. 임시저장 본문에 있는 이미지는 고아 정리에서 지우지 않는다(`docs/image.md`).

## 게시글 삭제
- 댓글은 벌크 DELETE(대댓글 → 부모 순)로 지운다. post는 `PostDeletingEvent`만 발행하고 comment의 `CommentService.onPostDeleting`(동기, `MANDATORY`)가 지운다(post는 comment를 모른다).
- 순서: 댓글 → 게시글(FK 제약). 벌크 DELETE 전에는 댓글 엔티티를 영속성 컨텍스트에 올리지 않는다(Hibernate 7 flush 예외).

## 댓글 변경의 게시글 행 락
- 댓글 등록·수정·삭제는 게시글 엔티티가 필요 없으므로 QueryDSL 스칼라 조회 + 비관적 락(`SELECT id ... FOR UPDATE`)(`PostRepository.lockVisibleById`)로 게시글 행 락만 잡는다(없는 글과 남의 나만 보기 글이면 404 `p003`). 등록의 `Comment.post`는 `getReferenceById` 참조다. 게시글 수정·삭제는 엔티티가 필요해 `findByIdForUpdate`를 쓴다. 락 순서(게시글 행 먼저)는 모두 같다.

## 댓글 목록
- 부모 댓글 목록(`GET /posts/{postId}/comments`)은 최신순(`create_at DESC, id DESC`), 대댓글 목록(`GET /posts/{postId}/comments/{commentId}/replies`)은 대화 흐름대로 오래된 순(`create_at ASC, id ASC`)이다.
- 없는 게시글(남의 나만 보기 글 포함)의 댓글 목록은 404(`p003`), 그 게시글에 속하지 않은 댓글(남의 나만 보기 글의 댓글 포함)의 대댓글 목록은 404(`c003`)다.
- 부모 댓글의 `replyCount`는 페이지에 담긴 부모 id로 GROUP BY 한 번에 센다(`CommentRepository.countRepliesByParentIds`).
- 깊이는 1단계다: 대댓글에 답글을 달면(`parentId`=대댓글 id) 그 대댓글의 최상위 댓글에 연결된다(최상위가 삭제 표시됐으면 404 `c003`).
- 삭제 표시된 부모의 대댓글 목록은 계속 조회할 수 있다(부모 자체는 부모 댓글 목록에 `deleted=true`, user null로 남는다).
- 대댓글 id로 대댓글 목록을 부르면 404가 아니라 200 빈 목록이다(대댓글에는 대댓글이 없으므로 틀린 답이 아니고, 404로 바꾸면 기존 응답의 의미가 바뀌어 현행 유지).

## 댓글 삭제
- 대댓글이 있는 부모(`existsByParentId`로 확인)는 `softDelete()`(deleted=true, 본문 비움)로 남기고, 응답은 `Comment.DELETED_CONTENT`·user null로 가린다.
- 대댓글·대댓글 없는 댓글은 `commentRepository.delete`로 직접 지우고, 삭제 표시된 부모의 마지막 대댓글이었으면(`existsByParentId`=false) 부모도 지운다.
- 삭제 표시된 댓글은 수정·삭제·답글 대상에서 404다. commentCnt는 삭제되지 않은 댓글 수다.
