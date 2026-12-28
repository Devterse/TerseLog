# 데이터 규칙 (JPA·Flyway·Redis·성능)

`CLAUDE.md` "엔티티 / JPA"·"Redis 장애 정책"·"성능 작업"의 상세다. 엔티티·쿼리·트랜잭션·락·마이그레이션·인덱스·Redis를 다루거나 성능을 측정할 때 읽는다.

## 엔티티 / JPA
- **시각은 UTC 기준**: DB(DATETIME)에는 JVM 시간대와 관계없이 UTC 시각을 저장하고(`JpaAuditingConfig`의 UTC `DateTimeProvider`, 직접 기록은 `UtcTime.now()`, `LocalDateTime.now()` 금지), 응답 DTO는 `UtcTime.toInstant()`로 `Instant`를 내려 JSON에 `Z`가 붙게 한다(예: `2026-12-14T10:00:00Z`). 한국 시간 표시는 클라이언트가 한다.
- `BaseEntity`(createAt, updateAt)를 상속한다. `@NoArgsConstructor(access = PROTECTED)`와 `@Builder` 생성자를 쓰고, 테이블명은 `tb_` 접두사를 붙인다.
- `@ManyToOne(fetch = LAZY)`만 쓴다. 상태 변경은 엔티티 메서드로 한다(`edit()`, `softDelete()`, `withdraw()`). setter는 쓰지 않는다. **엔티티는 DTO를 모른다**: 상태 변경 메서드는 요청 DTO 대신 값을 받고(`Post.edit(title, content, board)`, `Comment.edit(content)`), 서비스가 DTO에서 값을 꺼내 넘긴다. DTO는 API 형식이 바뀔 때, 엔티티는 도메인 규칙이 바뀔 때만 바뀌게 하기 위함이다. 반대 방향(`toEntity()`, 응답 DTO 생성자가 엔티티를 받음)은 허용한다. 단, 동시 갱신 카운터는 아래 원자 UPDATE 규칙을 따른다.
- 역방향 `@OneToMany`(Board.posts, User.posts/comments, Post.comments, Comment.replies)는 두지 않는다. 삭제 정책: 하위 데이터가 있는 부모는 cascade 삭제 대신 409로 막고(게시판 `BOARD_HAS_POSTS`), 회원은 지우지 않고 탈퇴(익명화)한다(`docs/user.md`). 부모 삭제가 허용된 경우(게시글 삭제처럼 딸린 행이 부모의 일부인 경우)에는 딸린 행을 벌크 DELETE로 지우고 다른 도메인 행은 이벤트로 지운다(`docs/post.md` "게시글 삭제"). 벌크 DELETE 전에는 지울 엔티티를 영속성 컨텍스트에 올리지 않는다(삭제된 행을 참조하는 managed 엔티티가 남아 Hibernate 7 flush에서 예외가 난다).
- 작성자 등 연관을 함께 보여 주는 조회·목록(게시글 조회·목록, 댓글·대댓글 목록)은 엔티티 대신 **프로젝션**(`QPostResponse`, `QPostSummaryResponse`, `QCommentResponse`)으로 필요한 컬럼만 읽는다(작성자 비밀번호 해시·roles 추가 조회 없음). 목록 뒤에 붙이는 값은 서비스가 사본으로 채운다(`withReplyCount`). 수정·삭제처럼 엔티티가 필요한 곳만 엔티티로 읽는다.
- **문자열 쿼리(`@Query`) 금지**: 오타가 컴파일 때 잡히지 않으므로 JPQL·네이티브 문자열을 쓰지 않는다. 단순 조회는 메서드 이름 쿼리, 락·카운터·일괄 변경·복잡한 조회는 QueryDSL(`XxxRepositoryCustom` + `XxxRepositoryImpl`)로 쓴다. 메서드 이름 delete는 엔티티를 읽어 하나씩 지우므로(벌크 아님) 일괄 삭제는 QueryDSL `delete`로 쓴다(`ArchitectureTest.noStringQueries`, `@NativeQuery` 포함). 테스트 코드의 검증용 `em.createQuery`는 대상이 아니다. 락 쿼리는 모두 QueryDSL `setLockMode(PESSIMISTIC_WRITE)`로 쓴다(`@Lock` 메서드 이름 쿼리도 쓰지 않는다, `ArchitectureTest.noLockAnnotation`).
- 동시 갱신되는 카운터(viewCnt, commentCnt)는 엔티티 변경이 아니라 QueryDSL 원자 UPDATE로 바꾼다(`PostRepositoryImpl`). 대기 중인 자식 INSERT/DELETE가 있으면 실행 전 `em.flush()`, 실행 후 영속성 컨텍스트가 낡지 않게 `em.clear()`를 명시한다. 단, viewCnt는 조회마다 UPDATE하지 않고 Redis에 증가분을 모아 `PostViewCountFlusher`가 주기적으로 원자 UPDATE(`addViewCount`)로 반영한다(인기 글 행 락 경합 제거, `docs/post.md` "조회수").
- **게시글 행 락 순서**: 게시글에 딸린 행(댓글)을 넣거나 지우면서 게시글 카운터를 바꾸는 변경(댓글 등록·삭제, 게시글 삭제)과 같은 행을 다시 쓰는 수정(게시글·댓글 수정)은 트랜잭션 처음에 게시글 행을 배타 락으로 잡는다. 엔티티가 필요한 변경(게시글 수정·삭제)은 `PostRepository.findByIdForUpdate`, 락만 필요하면 본문을 읽지 않는 QueryDSL 스칼라 락 쿼리(`lockById`, `setLockMode(PESSIMISTIC_WRITE)` → `FOR UPDATE`)를 쓴다. 안 잡으면 자식 INSERT의 FK 검사(게시글 행 공유 락)와 카운터 UPDATE(배타 락)가 동시 요청끼리 데드락을 낸다(`PostConcurrencyDbTest`로 확인). 새 기능도 같은 순서를 따른다.
- **관리자 감소 작업의 락**: 관리자 수를 줄일 수 있는 작업은 `READ_COMMITTED` + `UserService.lockAdminsAnd`(활성 관리자 전체 + 관련 회원을 id 오름차순 한 문장으로 잠금) 경로만 쓴다. 락 순서가 달라지면 데드락이 난다(상세 `docs/user.md`).
- **등록 횟수 제한**: 등록 API에 도배 방지가 필요하면 `common.ratelimit.RateLimiter`를 감싼 도메인 래퍼(`PostCreateRateLimiter` 등)를 두고, 서비스가 **트랜잭션 밖에서 먼저** `check()`를 부른다(트랜잭션 밖 규칙은 "Redis 장애 정책", 상세 `docs/post.md`).
- 목록에 하위 개수가 필요하면 항목마다 COUNT하지 말고 페이지의 ID로 GROUP BY 한 번에 센다(`CommentRepository.countRepliesByParentIds`).
- 검색·정렬 조건은 enum 상수가 QueryDSL 경로를 갖는다(`PostSortType.toOrder()`, `PostSearchType.contains()`). 새 기준은 상수만 추가한다.
- 등록에서 로그인 회원 엔티티가 필요하면 `userRepository.getReferenceById(SecurityUtil.getLoginUserId())`로 참조만 쓴다(JWT 필터가 존재·탈퇴·tokenVersion을 이미 확인).
- 서비스: 조회는 `@Transactional(readOnly = true)`, 변경은 `@Transactional`을 쓴다. **readOnly 안에서 엔티티를 변경하면 반영되지 않는다.** readOnly 때문에 MariaDB 드라이버가 연결 읽기 전용 전환 SET을 보내는 비용은 드라이버 속성 `readOnlyPropagatesToServer=false`로 없앴으므로(대가: 서버 쪽 READ ONLY 강제 없음, `docs/environment.md` "DB 접속 옵션") 성능을 이유로 readOnly를 빼지 않는다. 대신 readOnly 트랜잭션 안에서 쓰기 쿼리(QueryDSL UPDATE/DELETE 등)를 부르지 않는다(DB가 거부하지 않는다).
- **외부 I/O(Redis·메일)와 bcrypt는 트랜잭션 밖에서** 한다(트랜잭션은 DB 연결을 쥐고 있으므로, Redis의 상세는 "Redis 장애 정책"). 이런 호출이 섞인 메서드는 `@Transactional`을 떼고 DB 작업만 `TransactionOperations`(Boot `transactionTemplate` 빈) 콜백으로 감싼다. 확인을 밖에서 하고 변경을 안에서 하면 안에서 다시 읽어 `@Version`을 비교한다(`CredentialService`, 다르면 409 `1003`). 조회 readOnly 규칙의 예외: DB 작업이 리포지토리 호출 한 번뿐이고(엔티티면 기본 컬럼만 읽는다. 트랜잭션 밖이라 LAZY 연관을 건드리면 예외) Redis를 함께 쓰는 메서드(`PostService.get`, `PasswordResetService.request`, `EmailVerificationService.resend`)는 트랜잭션을 걸지 않는다(리포지토리 호출이 연결을 잡았다 바로 돌려준다, `docs/post.md` "조회수", `docs/auth.md` 재설정·가입 이메일 인증).
- 같은 클래스 안에서 호출하면 `@Transactional`/`@Async` 프록시가 적용되지 않는다.
- `spring.jpa.open-in-view=false`: 엔티티 → DTO 변환은 반드시 서비스 트랜잭션 안에서 끝낸다.
- 응답 DTO가 LAZY 연관관계에 접근하면 조회 쿼리에서 fetch join 등으로 N+1을 막는다. 컬렉션 fetch join과 페이징은 함께 쓰지 않는다. `User.roles`(EAGER `@ElementCollection`)는 `hibernate.default_batch_fetch_size=100`으로 IN 쿼리 한 번에 읽는다.
- **스키마는 Flyway로만 바꾼다**(모든 프로필 `ddl-auto=validate`). 엔티티를 바꾸면 `src/main/resources/db/migration/V{n}__설명.sql`을 새로 추가한다. 적용된 파일(V1 포함)은 고치지 않는다(체크섬 실패). 빈 DB는 `V1__baseline.sql`부터 실행하고, Flyway 도입 전 테이블이 있던 DB는 `baseline-on-migrate`로 V1 기준점만 기록한다. `clean`은 막혀 있다(`clean-disabled=true`). 기존 행이 있는 테이블에 NOT NULL 컬럼을 추가할 때는 DEFAULT를 주거나 채운 뒤 바꾼다. Java로만 계산할 수 있는 값을 기존 행에 채울 때는 Flyway Java 마이그레이션(`src/main/java/db/migration/V{n}__설명.java`, `BaseJavaMigration`, id 순 배치)을 쓴다. 이 패키지는 `ArchitectureTest` 범위 밖이라 코드 규칙(표준 출력 금지 등)을 사람이 확인한다. 계산 규칙을 바꾸면 기존 행을 다시 계산하는 새 `V{n}`을 추가한다(`docs/post.md` "게시글 조회·목록").
- **목록 인덱스**: 목록·페이징 쿼리는 `WHERE` 등치 컬럼 → `ORDER BY` 컬럼(+ 순서 고정용 `id`) 순서의 복합 인덱스를 둔다(`V2__list_indexes.sql`). 새 목록 쿼리·정렬 기준을 추가하면 `EXPLAIN`에 `Using filesort`·`type=ALL`이 없는지 확인하고, 필요하면 새 `V{n}`으로 추가한다(`CREATE INDEX IF NOT EXISTS`, 이름 `idx_{테이블}_{컬럼…}`). V1의 FK 단일 인덱스는 같은 컬럼으로 시작하는 복합 인덱스가 덮으면 새 `V{n}`에서 `DROP INDEX IF EXISTS`로 지운다(`V11__drop_redundant_fk_indexes.sql`, baseline DB는 이름이 달라 남아도 무해). 덮는 복합 인덱스를 지울 때는 FK가 쓸 단일 인덱스를 먼저 만든다(`V4__drop_my_list_indexes.sql`). 목록 쿼리를 없애면 그 전용 인덱스는 새 `V{n}`에서 `DROP INDEX IF EXISTS`로 지운다(V2 이후 고정 이름으로 만든 인덱스만, 예: `V4__drop_my_list_indexes.sql`). 게시판 목록의 카운터 정렬(`comment_cnt`·`view_cnt`)에도 `(board_id, 카운터, id)` 인덱스를 둔다(`V10__post_counter_sort_indexes.sql`, 좋아요순 인덱스는 V12에서 기능과 함께 삭제). `view_cnt`는 주기적 반영이라 인덱스 갱신이 드물고, `comment_cnt`는 댓글마다 인덱스 항목이 옮겨지는 쓰기 비용을 목록 filesort 제거와 맞바꿔 감수한다(측정값은 `docs/post.md` "게시글 조회·목록"). 다른 테이블에 원자 UPDATE 카운터 정렬을 추가할 때는 쓰기 빈도와 목록 비용을 측정해 같은 방식으로 판단한다. 컬럼을 지울 때는 그 컬럼이 든 복합 인덱스를 먼저 `DROP INDEX`한다(MariaDB는 컬럼만 빼고 인덱스를 남긴다, V12).
- Flyway ENUM·제약 주의: `@Enumerated(STRING)` 필드는 MariaDB ENUM 컬럼으로 매핑되므로, 상수를 추가하면(`user_roles.roles`, `tb_board.write_permission` 포함) `ALTER TABLE ... MODIFY`를 함께 넣는다(Hibernate validate는 ENUM 값 목록을 비교하지 않아 누락해도 기동·CI가 통과하고, 새 값 저장 때 실패한다). 상수를 지우거나 이름을 바꿀 때는 기존 행을 먼저 정리한다. 기준점(baseline)으로 받은 Flyway 도입 전 DB는 제약 이름이 V1과 다르므로, 이름으로 DROP하는 마이그레이션은 쓰지 않거나 로컬 DB를 새로 만든다(예외: `DROP INDEX IF EXISTS`로 지우고 이름이 달라 남아도 무해한 경우, 위 "목록 인덱스"의 V11). 운영은 `baseline-on-migrate=false`.

## Redis 장애 정책
**원칙**: Redis 장애 때 요청을 허용하면 **보안이 뚫리거나 자원이 고갈되는 제어는 실패(fail-closed)**, 허용해도 피해가 짧고 제한적인 **남용 방지·부가 기능은 허용(fail-open)** 한다. Redis가 데이터의 원본인 기능은 선택 없이 실패한다.

| 기능 | 장애 시 | 이유 |
|---|---|---|
| Refresh Token·비밀번호 재설정·이메일 인증 토큰 | 실패 | Redis가 원본 저장소다 |
| 로그인 잠금·현재 비밀번호 확인 시도(`AttemptLimitRepository`) | 실패 | 허용하면 장애 동안 비밀번호를 무제한 대입할 수 있다 |
| 소셜 로그인 state(`OAuthStateRepository`) | 실패 | Redis가 원본 저장소다. 확인 없이 허용하면 남의 계정으로 로그인시킬 수 있다 |
| 이미지 업로드 한도(`ImageUploadQuotaRepository`) | 실패 | 디스크·CPU(디코드) 자원 보호 |
| 게시글·댓글 등록·회원가입·소셜 로그인 시작 횟수 제한, 이메일 변경의 하루 메일 한도(`RateLimiter`) | 허용 | 장애 동안 정상 사용자의 글쓰기·가입을 막는 피해가 짧은 도배 위험보다 크다 |
| 인증 메일 재발송(`RateLimiter` + 토큰 저장) | 허용(항상 같은 200) | 토큰 저장 실패를 잡아 같은 응답을 주므로 계정 존재가 드러나지 않고, 메일도 나가지 않아 남용할 수 없다 |
| 비밀번호 재설정 요청(`RateLimiter` + 토큰 저장) | 허용(항상 같은 200) | 토큰 저장 실패를 잡아 메일 없이 같은 200을 준다(응답 시간 한계는 `docs/auth.md`) |
| 조회수 중복 방지·증가분 버퍼(`PostViewRepository`) | 허용 | 조회는 성공하고 조회수만 올리지 않는다. 반영(flush) 실패는 다음 주기에 재시도하고, Redis 재시작·유실 시 반영 전 증가분(최대 반영 주기분)은 사라진다(조회수는 표시용 값이라 정확성보다 가용성) |

- 새 기능은 이 원칙으로 분류해 위 표에 넣는다. `RateLimiter`는 fail-open이므로, 실패해야 하는 보안 제한(무차별 대입 방지 등)에는 그대로 쓰지 않는다.
- **Redis 호출은 DB 트랜잭션 밖에서** 한다. 트랜잭션은 시작할 때 DB 연결을 잡고 afterCommit까지 놓지 않으므로(Hibernate 연결 해제 모드 HOLD), 안에서 Redis를 부르면 Redis가 응답하지 않을 때 타임아웃(`spring.data.redis.timeout`) 동안 연결을 쥐어 Redis를 쓰지 않는 API까지 연결 풀에서 기다린다. Redis 호출은 콜백 앞뒤에 두고 DB 작업만 `TransactionOperations`로 감싼다(`ArchitectureTest.noRedisCallsInTransactionalMethods`). afterCommit의 Redis 호출도 연결을 쥔 채 실행되므로, 공개 경로는 실행기로 넘긴다(인증 메일 발급). 남은 afterCommit 호출(Refresh 일괄 삭제, 시도 기록 초기화)의 한계는 `docs/auth.md`.
- 허용(fail-open)할 때는 예외를 삼키고 로그를 남긴다. 새 코드는 Redis 접근 실패(`DataAccessException`)만 잡고 warn으로 남긴다(`RateLimiter`, `PostViewRepository`). 넓게 잡으면 버그도 숨긴다(기존 `EmailVerificationService`는 커밋 후 처리라 `RuntimeException`을 잡고 error로 남긴다).
- 허용·실패와 관계없이 **응답으로 계정 존재를 드러내지 않는다**(장애 중에도 가입 여부와 무관하게 같은 응답).

## 성능 작업
- 성능 개선은 **측정 → 원인 확인 → 개선 → 같은 조건으로 재측정** 순서로 한다. 개선 효과는 추정이 아니라 재측정값으로 말하고, 추정은 "추정"이라고 표시한다.
- 측정 도구(k6 시나리오·실행 스크립트·결과)는 로컬 전용 `perf/`에 있고 저장소에 올리지 않는다(`.git/info/exclude`). 결과는 원본 파일과 대조한 값만 기준선 문서(`perf/BASELINE.md`)에 남긴다.
- 측정 조건: 같은 데이터(`perf/seed.sql`)·같은 시나리오, 워밍업 후 본측정, **3회 반복 중앙값**. 측정 중에는 빌드·테스트 등 무거운 작업을 하지 않고 `caffeinate`로 잠자기를 막는다(잠자기로 오염된 결과는 버린다). Mac 한 대에서 재므로 절대값이 아니라 시나리오 사이 비율로 해석한다.
- 측정이 의도대로 됐는지 확인한다(예: 반영(flush) 뒤 view_cnt 증가 = 첫 조회 수, 실패율 0%). 확인되지 않은 결과로 판정하지 않는다.
- 쿼리를 바꾸는 변경은 요청 1건의 SQL 수(p6spy)를 전후로 비교하고, 목록 쿼리는 `EXPLAIN`(필요하면 `ANALYZE`의 실제 읽은 행)을 확인한다.
- 코드 변경 없이 측정 조건만 바꿀 때는 실행 인자(`--app.…`, `--spring.…`)로 덮어쓰고 `src/`는 바꾸지 않는다.

