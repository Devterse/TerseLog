# 게시판·게시글·댓글(board·post·comment) 동작 명세

규칙의 원본은 `CLAUDE.md`와 `docs/rules/`다(카운터 원자 UPDATE, 게시글 행 락 순서, 프로젝션, 인덱스 규칙은 `docs/rules/data.md`에 있다).
이 문서는 게시판·게시글·댓글 기능의 상세 동작을 적는다. 고치기 전에 읽고, 동작을 바꾸면 같은 변경에서 이 문서도 고친다.

## 게시판 글쓰기 권한
- 게시판마다 `writePermission`(`BoardWritePermission`, 글쓰기 최소 역할: `USER` 로그인 회원 누구나 / `ADMIN` 관리자만, 컬럼 `tb_board.write_permission`)을 둔다.
- 등록 때 생략하면 `USER`, 수정 때는 필수(빠뜨려 공지 게시판이 열리지 않게).
- 값 이름은 회원 `Role`과 맞추되 board는 `Role`을 쓰지 않고 자기 enum을 두며(board → user 의존 없음), 관리자 여부는 post가 `SecurityUtil.isAdmin()`으로 넘겨 `Board.canWrite(admin)`로 확인한다.
- 게시글 등록과 **다른 게시판으로 옮기는 수정**에서 권한이 없으면 403(`p012`). 같은 게시판에 남는 수정은 다시 보지 않는다(권한이 바뀐 뒤에도 자기 글은 고칠 수 있게).
- 게시판은 게시글이 있으면 cascade 삭제 대신 409로 막는다(`BOARD_HAS_POSTS`).

## 게시글 조회·목록
- 게시판별 목록은 `GET /api/v1/boards/{boardId}/posts`(공개), 등록은 `POST /api/v1/boards/{boardId}/posts`(로그인 회원, 글쓰기 권한은 위 절)다. 컨트롤러는 자원(게시글)의 도메인인 post의 `PostController`에 있다.
- 게시글 조회(`findDetailById`)와 목록, 댓글·대댓글 목록은 프로젝션(`QPostResponse`, `QPostSummaryResponse`, `QCommentResponse`)으로 읽는다. 목록 뒤에 붙이는 값(대댓글 수 `withReplyCount`)은 서비스가 사본으로 채운다. 없는 게시판의 목록은 빈 목록이 아니라 404(`b003`)다.
- 게시판 목록 쿼리(`PostRepositoryImpl.getList`)는 OFFSET(`(page-1)×size`)이 기준값 `app.post.list-deferred-join-offset`(기본 1000, 페이지 크기 10이면 101페이지부터) **미만이면 한 쿼리**(프로젝션 + 게시판·작성자 조인 + 조건·정렬·OFFSET/LIMIT, SQL은 게시판 존재 확인 + 목록 + count(첫 페이지이거나 결과가 1건 이상이면서 페이지 크기보다 적으면 생략)), **이상이면 두 단계(지연 조인)** 다. 앞쪽 페이지는 버리는 행이 적어 두 단계로 얻는 것이 없고 SQL 왕복만 늘기 때문이다(항상 두 단계일 때 1페이지 처리량 1,588 → 1,463 req/s(-7.9%), 900페이지 25.7 → 1,120 req/s, VU 50 3회 중앙값. 측정은 1·900페이지만 해서 경계값 1000은 추정). 0이면 모든 페이지를 두 단계로 읽고 음수면 기동에 실패한다. 두 단계: ① 조인 없이 조건·정렬·OFFSET/LIMIT으로 그 페이지의 id만 고르고(정렬마다 `(board_id, 정렬 기준, id)` 인덱스만 읽는 커버링: 최근순 `idx_post_board_created`, 댓글·조회순 `idx_post_board_comment_cnt`·`idx_post_board_view_cnt`), ② 고른 id만 `IN`(+ 같은 게시판 조건)으로 다시 읽으며 게시판·작성자를 조인해 프로젝션하고 같은 정렬(정렬 기준 + `id DESC`)로 정렬한다. id가 없으면 ②를 생략한다. 깊은 페이지에서 버리는 행의 전체 행 읽기와 조인을 없애기 위함이다(글 1만 건 게시판 900페이지: 한 쿼리 ANALYZE 176ms, id 고르기 1.6ms). QueryDSL JPA는 FROM 서브쿼리를 지원하지 않아 쿼리를 나누므로 두 단계 목록 요청의 SQL은 게시판 존재 확인 + id 고르기 + 본 조회 + count(같은 기준을 ①의 id 결과에 적용, 생략하면 전체 개수는 offset + id 수)다. 전체 개수와 마지막 여부는 ①의 id 결과 기준으로 계산한다. ①과 ② 사이에 글이 지워지거나 다른 게시판으로 옮겨지면 그 페이지 항목만 페이지 크기보다 덜 차고 전체 개수·마지막 여부는 ① 기준이다(단, 마지막 페이지에서는 `PageImpl`이 전체 개수를 offset + 받은 항목 수로 맞추므로 지워진 만큼 줄어 보이고, 마지막 여부는 그대로다), 카운터 정렬은 ②가 그 시점 값으로 다시 정렬한다(같은 페이지 안 순서만 바뀔 수 있음).
- 정렬 3종(`PostSortType`: 최근순 `RECENT`, 댓글순 `COMMENT`, 조회순 `HITS`)은 모두 게시판 조건 + 정렬 기준 + `id` 복합 인덱스를 역방향으로 읽어 filesort 없이, 검색어가 없으면 페이지만큼만 읽는다(검색어가 있으면 맞는 행이 페이지만큼 찰 때까지 인덱스 순서로 읽는다). 카운터 정렬 인덱스(`V10__post_counter_sort_indexes.sql`)가 생기기 전에는 카운터 정렬(당시 좋아요·댓글·조회순)이 게시판의 모든 행을 읽어 filesort했다(글 1만 건 게시판 1페이지 좋아요순 VU 50에서 약 22 req/s, 같은 1페이지 최신순 1,641 req/s. ANALYZE 1만 행 읽기 365ms → 10행). 대가로 `comment_cnt`의 원자 UPDATE(댓글 등록·삭제)마다 보조 인덱스 항목이 옮겨지고, `view_cnt`는 반영 주기(`PostViewCountFlusher`)마다 옮겨진다. 측정(VU 50, 3회 중앙값, 좋아요가 있던 때): 1페이지 좋아요순 22.2 → 1,533.7, 댓글순 1,607.5, 조회순 1,576.6 req/s(인덱스 전 좋아요순과 같은 구조), 같은 구조의 카운터 UPDATE 쓰기(좋아요·취소) 793.0 → 808.0 req/s(편차 범위, 데드락 0)로 쓰기 비용은 측정되지 않을 만큼 작았다.
- 좋아요 기능은 2026-12-20에 제거했다(블로그에 필요 없다는 결정). `V12__drop_likes.sql`이 `tb_post_like`, `idx_post_board_like_cnt`, `tb_post.like_cnt`를 지운다(MariaDB는 컬럼 DROP 때 그 컬럼을 포함한 복합 인덱스를 지우지 않고 줄여 남기므로 인덱스를 먼저 지운다). 응답 코드 `p010`·`p011`은 재사용하지 않는다.
- 게시글 목록(게시판 목록)의 미리보기(`preview`, 최대 `PostPreview.MAX_LENGTH` 100자)는 **글 등록·수정 때 한 번 계산해** `tb_post.preview`(VARCHAR(100), NOT NULL)에 저장하고, 목록 쿼리는 본문 대신 이 컬럼만 읽는다(목록 요청마다 정규식을 돌리지 않게). `Post` 생성자와 `edit()`가 content와 함께 계산하므로 미리보기는 항상 현재 본문에서 나온 값이다.
- 생성 규칙(`post.preview.PostPreview.from`): 본문 앞 `PostPreview.SOURCE_LENGTH`(1,000자, 코드 포인트 기준)만 입력으로 써서 마크다운 기호(제목·인용·목록·강조·코드 블록·이미지·링크 주소·표)를 걷어내고, 줄바꿈·연속 공백을 한 칸으로 줄인 뒤 앞 100자(코드 포인트 기준, 이모지를 반으로 자르지 않음)를 자른다. 렌더링이 아닌 근사치이고 원시 HTML은 글자 그대로 둔다. 앞부분이 이미지·코드 블록뿐이면 빈 문자열일 수 있다.
- 기존 글은 `V7__post_preview.sql`(컬럼 추가, 기본값 `''`) 다음 Java 마이그레이션 `db.migration.V8__backfill_post_preview`가 id 순 1,000행씩 `SUBSTRING(content, 1, 1000)`을 읽어 채운다(로컬 10만 건 약 15초). **생성 규칙을 바꾸면** 저장된 미리보기는 자동으로 바뀌지 않으므로 기존 글을 다시 계산하는 새 `V{n}` 마이그레이션을 함께 추가한다(V8은 이미 적용된 DB에서 다시 실행되지 않는다).
- 본문 검색(`CONTENT`)은 원문 LIKE라 마크다운 기호·이미지 주소도 검색된다. 검색어는 `PostSearch.KEYWORD_MAX_LENGTH`(100자)로 제한한다.
- 검색어(`keyValue`)는 `PostSearch` 생성자에서 앞뒤 공백을 지운다(`TextUtil.strip`). 공백만인 검색어는 빈 문자열이 되어 검색 조건 없이 조회하고(`PostRepositoryImpl.searchCondition`), 길이 제한(`@Size`)은 공백을 지운 뒤의 값에 적용된다(검증이 객체 생성 뒤에 돈다). 가운데 공백은 그대로 검색어에 포함된다.

## 조회수
- 같은 조회자(로그인 `user:{id}`, 비로그인 `ip:{IP}`, IP는 `ClientIp.normalize`로 앞뒤 공백을 지우고 비어 있으면 `unknown`)의 첫 조회만 올린다. Redis `post:view:{postId}:{viewerKey}`를 SET NX로 남긴다(TTL `app.post.view-dedup-ttl`, `PostViewRepository`).
- `GET /api/v1/posts/{postId}?countView=false`는 조회수를 올리지 않고 Redis도 쓰지 않는다(`PostService.getWithoutView`, 응답 `viewCnt`는 DB 값). 프론트의 Cloudflare Worker가 공유 미리보기(제목·설명·이미지)를 만들려고 글을 읽을 때 쓴다. 생략하면 지금까지처럼 조회수를 올린다. 누구나 붙일 수 있지만 조회수를 덜 세는 쪽이라 남용할 이득이 없다.
- 조회수는 DB에 바로 쓰지 않고 **Redis에 증가분을 쌓았다가 주기적으로 반영**한다(같은 인기 글에 조회마다 UPDATE가 나가면 행 락 경합으로 처리량이 떨어지고 댓글 변경과도 줄을 선다).
  - 키(`PostViewRepository`): 증가분 `post:view:pending:{postId}`(정수, TTL 없음), 반영 대상 목록 `post:view:dirty`(Set). 증가분 키가 있으면 그 글은 dirty에 있다(쌓기·꺼내기·되돌리기가 모두 Lua 하나라 이 조건이 깨지지 않는다). 여러 키를 한 스크립트에서 쓰므로 단일 Redis(비클러스터) 전제다.
  - 조회(`recordView`, Lua 하나): 조회 기록 SET NX가 성공하면 INCR + SADD 하고 증가분을 반환, 첫 조회가 아니면 증가분을 읽기만 한다(GET). Redis 왕복은 조회당 1번이다.
  - 반영(`PostViewCountFlusher`): `app.post.view-flush-interval`(기본 10s, 이전 반영이 끝난 뒤부터) 마다 dirty에서 `app.post.view-flush-batch-size`(100)개 글을 SPOP하고 각 증가분을 GET + DEL하는 Lua로 원자적으로 꺼낸 뒤, 한 트랜잭션에서 id 오름차순으로 `view_cnt = view_cnt + delta` 원자 UPDATE를 한다(`PostRepository.addViewCount`). 꺼낸 배치가 가득 차면 다음 배치를 이어서 꺼낸다. 앱 종료 때(`SmartLifecycle` stop, phase 1: 웹 서버가 멈춘 뒤, Redis 연결이 멈추기 전) 한 번 더 반영한다(best effort). 끄는 설정은 없다.
- 처리 순서(`PostService.get`, **트랜잭션 없음**, DB 쓰기 없음): 프로젝션 조회(`findDetailById`, 없으면 404라 Redis 키를 남기지 않음) → `recordView` → `withViewCnt`.
  - 트랜잭션을 걸지 않는 이유(조회 readOnly 규칙의 예외): 트랜잭션은 시작할 때 DB 연결을 잡고 끝날 때까지 놓지 않는다. 그 안에서 `recordView`를 부르면 Redis가 응답하지 않을 때 타임아웃(`spring.data.redis.timeout`, `docs/environment.md` "Redis 접속 옵션") 동안 연결을 쥐어, 동시 조회가 연결 풀을 채우고 Redis를 쓰지 않는 API까지 기다린다(재현: Redis 일시정지 + 조회 30건 동시 → `GET /boards` 0.12s → 8.5s, 타임아웃 3s 설정 때 측정). 프로젝션 조회 한 번뿐이라 리포지토리 호출이 연결을 잡았다 바로 돌려준다.
- 응답 `viewCnt` = **DB에서 읽은 값 + 그 글의 아직 반영되지 않은 증가분**(첫 조회면 이번 조회 포함, 중복 조회여도 같은 스크립트가 읽어 더한다). 반영이 DB 읽기와 Redis 호출 사이에 끝나면 그 반영분이 이 응답에서 빠질 수 있다(일시적으로 적게 보일 뿐 많게 보이지는 않는다: 반영은 Redis에서 꺼낸 뒤 DB에 더하므로 같은 증가분이 양쪽에 동시에 잡히지 않는다).
- 목록(`viewCnt`)은 DB 값만 쓰므로 최대 반영 주기만큼 늦다.
- 정확성:
  - 조회와 꺼내기가 겹쳐도 증가분이 사라지지 않는다: 두 스크립트는 Redis에서 하나씩 실행되므로, 꺼낸 뒤의 조회는 증가분 키를 1부터 새로 만들고 dirty에 다시 넣어 다음 반영에 들어간다.
  - 여러 서버가 동시에 반영해도 같은 증가분을 두 번 더하지 않는다: SPOP·GET + DEL로 꺼낸 글과 증가분은 꺼낸 서버만 가진다.
  - 꺼낸 뒤 DB 반영이 실패하면 꺼낸 증가분을 Redis에 되돌리고(INCRBY + SADD, Lua 하나) 이번 주기를 멈춘다. 되돌리기도 실패하면 그 증가분은 유실된다(warn). 드물게 DB 커밋은 성공했는데 커밋 응답만 끊겨 예외가 나면, 되돌린 증가분이 다음 주기에 한 번 더 더해진다(이중 반영, 표시용 값이라 감수).
  - 읽은 뒤 글이 지워져도 조회 응답은 200이다(예전처럼 404로 바꾸지 않는다). 지워진 글의 증가분은 반영 때 UPDATE 0행으로 버린다.
- Redis 장애·한계:
  - 조회 때 Redis 오류면 조회는 성공하고 조회수만 올리지 않는다(응답은 DB 값, `DataAccessException`만 잡고 warn).
  - 반영 중 Redis 오류면 꺼내기 전이면 키가 남아 다음 주기에 다시 시도한다.
  - Redis 재시작·데이터 유실 때 아직 반영하지 않은 증가분(최대 반영 주기 동안의 조회)은 사라진다(조회수 정확도보다 처리량을 택한 결정).

## 본문 형식과 XSS
- 게시글 본문은 **마크다운 원문**으로 저장하고 서버는 HTML을 거르지 않는다(저장 시 변환·정화 없음).
- XSS는 프론트(Vue)가 렌더링할 때 막는다: `markdown-it`(`html: false`, 원시 HTML은 글자로 표시) → `DOMPurify` → `v-html`. 본문 외 값(제목·댓글·닉네임·게시판 이름·미리보기)은 일반 텍스트라 `{{ }}`로만 출력하고 `v-html`을 쓰지 않는다.
- 그래서 API 응답의 모든 문자열은 "신뢰할 수 없는 원문"이다(서버가 이스케이프한 HTML을 내려주지 않는다). 댓글은 마크다운을 렌더링하지 않는다.
- CSP 헤더는 프론트 배포(Cloudflare Workers `_headers`) 때 붙인다.

## 등록 횟수 제한(도배 방지)
- 게시글·댓글(대댓글 포함) 등록은 회원별 고정 창으로 센다. 공통 도구 `common.ratelimit.RateLimiter`(Redis `rate:{key}`, Lua INCR + 첫 요청에만 PEXPIRE)를 각 도메인의 `PostCreateRateLimiter`·`CommentCreateRateLimiter`(설정 `app.post|comment.create-rate-limit`·`-rate-window`, 기본 1분 10개)가 감싼다.
- 서비스가 **트랜잭션 밖에서 먼저** `check(userId)`를 부르고, DB 작업(게시판 확인·게시글 락·저장)만 `TransactionOperations`로 감싼다(Redis 장애 때 DB 연결을 쥔 채 기다리지 않게, `CLAUDE.md` "Redis 장애 정책"). 댓글 등록은 콜백의 첫 줄이 게시글 행 락(`lockById`)이다. 초과 시 429(`p013`·`c010`). 실패한 등록(없는 게시판 등)도 센다.
- Redis 오류 시에는 허용한다(fail-open). 새 등록 API에 제한이 필요하면 같은 방식으로 도메인 래퍼를 둔다.

## 임시저장
- 쓰는 중인 **새 글**을 서버에 저장해 두고 이어 쓴다(`PostDraft`, `tb_post_draft`, `V16__post_draft.sql`). 공개된 글의 수정 내용은 임시저장하지 않는다.
- API는 `/api/v1/drafts`(`PostDraftController`, 모두 로그인): 목록 `GET`, 등록 `POST`(201 + id), 조회·수정·삭제 `GET·PUT·DELETE /{draftId}`.
- 본인 것만 다룬다. 남의 것은 ADMIN이라도 없는 것과 같이 404(`p018`)다.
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
- 댓글 등록·수정·삭제는 게시글 엔티티가 필요 없으므로 QueryDSL 스칼라 조회 + 비관적 락(`SELECT id ... FOR UPDATE`)(`PostRepository.lockById`)로 게시글 행 락만 잡는다(없는 글이면 404 `p003`). 등록의 `Comment.post`는 `getReferenceById` 참조다. 게시글 수정·삭제는 엔티티가 필요해 `findByIdForUpdate`를 쓴다. 락 순서(게시글 행 먼저)는 모두 같다.

## 댓글 목록
- 부모 댓글 목록(`GET /posts/{postId}/comments`)은 최신순(`create_at DESC, id DESC`), 대댓글 목록(`GET /posts/{postId}/comments/{commentId}/replies`)은 대화 흐름대로 오래된 순(`create_at ASC, id ASC`)이다.
- 없는 게시글의 댓글 목록은 404(`p003`), 그 게시글에 속하지 않은 댓글의 대댓글 목록은 404(`c003`)다.
- 부모 댓글의 `replyCount`는 페이지에 담긴 부모 id로 GROUP BY 한 번에 센다(`CommentRepository.countRepliesByParentIds`).
- 깊이는 1단계다: 대댓글에 답글을 달면(`parentId`=대댓글 id) 그 대댓글의 최상위 댓글에 연결된다(최상위가 삭제 표시됐으면 404 `c003`).
- 삭제 표시된 부모의 대댓글 목록은 계속 조회할 수 있다(부모 자체는 부모 댓글 목록에 `deleted=true`, user null로 남는다).
- 대댓글 id로 대댓글 목록을 부르면 404가 아니라 200 빈 목록이다(대댓글에는 대댓글이 없으므로 틀린 답이 아니고, 404로 바꾸면 기존 응답의 의미가 바뀌어 현행 유지).

## 댓글 삭제
- 대댓글이 있는 부모(`existsByParentId`로 확인)는 `softDelete()`(deleted=true, 본문 비움)로 남기고, 응답은 `Comment.DELETED_CONTENT`·user null로 가린다.
- 대댓글·대댓글 없는 댓글은 `commentRepository.delete`로 직접 지우고, 삭제 표시된 부모의 마지막 대댓글이었으면(`existsByParentId`=false) 부모도 지운다.
- 삭제 표시된 댓글은 수정·삭제·답글 대상에서 404다. commentCnt는 삭제되지 않은 댓글 수다.
