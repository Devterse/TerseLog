# API 규칙

`CLAUDE.md` "응답"·"RESTful API 설계"·"API 계약(호환성)"·"예외"의 상세다. 엔드포인트·요청 및 응답 DTO·응답 코드·예외 처리를 추가하거나 바꿀 때 읽는다.

## 응답
- 컨트롤러는 `ResponseEntity<ResponseDto<T>>`를 반환한다. 성공 응답은 `ResponseDto.of(XxxCode.YYY, data).toResponseEntity()` 또는 `ResponseDto.of(XxxCode.YYY).toResponseEntity()`로 만든다. HTTP 상태는 응답 코드의 httpStatus 한 곳에서만 나오게 하고, 컨트롤러가 `ResponseEntity.ok()`·`status()`로 직접 정하지 않는다(두 곳에서 정하면 본문 status와 어긋날 수 있다).
- 등록 API(회원가입·게시판·게시글·댓글)는 201에 새 id를 `data`로 준다. 서비스의 수정·삭제는 `void`를 반환한다(컨트롤러가 쓰지 않는 응답 DTO를 만들지 않음).
- 응답 코드는 도메인별 `XxxCode` enum(`CodeData` 구현: code, httpStatus, message)에 추가한다. 코드 접두사는 도메인별로 다르다(예: `p000`). `ch` 접두사(채팅, 2026-12-19 제거)는 재사용하지 않는다.
- 모든 `ResponseDto`에는 `traceId`(요청 추적 ID, 응답 헤더 `X-Trace-Id`와 같은 값)가 붙는다. 생성자가 MDC에서 읽으므로 따로 채우지 않는다(상세 `docs/environment.md` "요청 추적 ID").
- 페이지 응답은 `PageResponse<T>`(`content, page, size, totalElements, totalPages, first, last`, page는 요청 `PagingDto`와 같이 1부터)로 고정한다. 컨트롤러에서 `Page`를 그대로 반환하지 않는다(Spring Data가 PageImpl 직렬화 구조를 보장하지 않음).
- API 응답의 모든 문자열은 "신뢰할 수 없는 원문"이다. 서버는 HTML을 정화·이스케이프하지 않고, XSS는 프론트가 렌더링할 때 막는다(게시글 본문은 마크다운 원문, `docs/post.md` "본문 형식과 XSS").

## RESTful API 설계
**목표 수준**: Richardson 성숙도 2단계(자원별 URL + HTTP 메서드로 행위 구분 + 상태 코드로 결과 전달). 3단계(HATEOAS, 응답에 다음 행동 링크)는 쓰지 않는다. 프론트가 화면 흐름을 이미 알고 있어 얻는 이득보다 응답 크기와 구현 복잡도가 크다.

**URL**
- `/api/v1` + **복수형 명사** 자원: `/boards`, `/posts/{postId}`, `/users/{id}`. 경로는 소문자이고 여러 단어는 하이픈으로 잇는다(`/password-reset`, `/email-verification`, `/logout-all`). JSON 필드는 camelCase다.
- 경로는 **자원 식별**만 한다. 필터·검색·정렬·페이징은 쿼리 파라미터로 받는다(`?page=1&size=10`, page는 1부터).
- 부모에 속한 컬렉션은 **`/부모/{id}/자식`** 으로 표현한다(`/boards/{boardId}/posts`, `/posts/{postId}/comments`). 중첩은 **두 단계까지**(`/posts/{postId}/comments/{commentId}/replies`)로 하고, 더 깊어지면 중간 자원 기준 URL을 새로 만든다.
- 현재 로그인 사용자는 `/users/me`로 가리킨다.
- 경로에 동사를 쓰지 않는다. 예외: 자원으로 표현할 수 없는 **행위**(로그인·로그아웃·토큰 갱신·일회용 토큰 확인)는 `POST /{자원}/{동사}`로 둔다(`/auth/login`, `/auth/refresh`, `/auth/password-reset/confirm`).
- 예: 게시판별 글 목록·작성은 `GET/POST /api/v1/boards/{boardId}/posts`다(컨트롤러는 자원인 post 패키지의 `PostController`). `/api/v1/boards/**`는 ADMIN 전용 matcher가 있으므로 그 아래에 회원용 하위 자원을 추가하면 그 matcher보다 앞에 별도 matcher를 둔다.

**HTTP 메서드**
| 메서드 | 의미 | 성공 상태 | 이 프로젝트의 기준 |
|---|---|---|---|
| GET | 조회 | 200 | 상태를 바꾸지 않는다. 예외: 게시글 조회의 조회수 증가(중복 방지된 부수 효과로 허용) |
| POST | 생성(또는 위의 행위) | 201 + 새 자원 식별자(대부분 id, 이미지 업로드는 url), 200(행위) | 같은 요청을 반복하면 결과가 달라질 수 있다 |
| PUT | **수정 가능한 필드를 모두 보내는** 수정 | 200 | 빠진 필수 필드는 400이다(생략을 "그대로 둠"으로 해석하지 않는다). 멱등 |
| PATCH | 자원의 **일부 속성**이나 따로 관리하는 속성 변경 | 200 | 비밀번호(`/users/{id}/password`), 계정(`/account`), 역할(`/role`)처럼 권한·확인 절차가 다른 속성은 PUT에서 빼고 PATCH 하위 경로로 둔다 |
| DELETE | 삭제 | 200 | 서버 상태 기준으로 멱등(이미 지운 자원을 다시 지우면 404여도 된다). 응답 봉투를 유지하려고 204 대신 200 + `ResponseDto`를 쓴다 |

- 켜고 끄는 관계(예: 구독·북마크 같은 기능을 추가할 때)는 같은 URL의 `POST`(켜기)/`DELETE`(끄기) 쌍으로 두고, 둘 다 멱등하게 만든다(이미 눌렀으면 그대로 200).

**상태 코드** (본문 `ResponseDto`의 status와 HTTP 상태를 항상 같게 한다)
| 상태 | 쓰는 경우 |
|---|---|
| 200 / 201 | 성공 / 생성 |
| 400 | 요청 형식·검증 실패(`@Valid`, 타입 변환, 잘못된 토큰 확인 요청) |
| 401 | 인증 없음·실패(토큰 없음·만료·무효, 로그인 실패) |
| 403 | 인증은 됐지만 권한 없음(본인·ADMIN 아님, 글쓰기 권한 없음) |
| 404 | 자원 없음(탈퇴 회원·삭제 표시된 댓글 포함) |
| 405 / 415 | 지원하지 않는 메서드 / 미디어 타입 |
| 409 | 현재 상태와 충돌(하위 데이터가 있는 삭제, 중복, 동시 수정, 마지막 관리자) |
| 413 | 본문·파일·픽셀 크기 초과 |
| 429 | 횟수 제한 초과(로그인 잠금, 등록·가입·재설정 제한) |
| 503 | 서버가 지금 처리할 수 없음(메일 설정 없음, 이미지 디코드 대기 초과) |

## API 계약(호환성)
프론트(Vue)는 API를 계약으로 보고 만든다. 백엔드 변경 하나가 화면을 깨지 않게 다음을 지킨다.
- 계약의 범위: URL·HTTP 메서드, 요청 필드(이름·타입·필수 여부), 응답 필드(이름·타입·null 가능 여부), HTTP 상태, 응답 코드(`XxxCode`의 code)와 그 의미, 쿠키·헤더(`Authorization`, Refresh 쿠키).
- **추가는 호환된다**: 새 엔드포인트, 새 응답 필드, 선택(생략 가능) 요청 필드, 새 응답 코드.
- **깨는 변경은 하지 않는다**: 응답 필드 삭제·이름 변경·타입 변경, null이 아니던 응답 필드를 null 가능하게 바꾸기, 필수 요청 필드 추가, URL·메서드 변경, 기존 응답 코드의 HTTP 상태·의미 변경, 성공 응답의 HTTP 상태 변경.
- 꼭 바꿔야 하면 **병행 후 제거**한다: 새 필드·엔드포인트를 추가하고 프론트가 옮긴 뒤 다음 변경에서 옛 것을 지운다. 프론트 첫 배포 전이라도 깨는 변경은 PR 설명에 "API 변경" 절로 적고 프론트를 같은 시점에 고친다.
- 응답 코드 문자열은 재사용하지 않는다(지운 코드의 번호를 다른 의미로 다시 쓰지 않는다). 클라이언트는 코드로 분기한다(예: 보호 API가 401 `a009`면 `/auth/refresh`를 한 번 호출하고, 그것도 401이면 로그인으로, `docs/auth.md`).
- `ResponseDto.message`의 문구는 계약이 아니다. 클라이언트는 문구가 아니라 `code`로 판단한다.
- 계약 문서는 springdoc(`/v3/api-docs`)이다. 엔드포인트·필드를 바꾸면 `@Operation`·DTO 설명도 함께 맞춘다.

## 예외
- 비즈니스 오류는 `CustomException`을 상속한 `XxxException`의 정적 팩토리로 던진다(`PostException.notFound()`, `AuthException.accessDenied()`).
- 도메인 예외가 없으면 `CustomException.of(ResponseCode.NOT_FOUND)`를 쓴다. 인자 없는 `orElseThrow()`는 쓰지 않는다.
- `GlobalExceptionHandler` 처리 방식:
  - `CustomException`은 warn 로그를 남기고 `CodeData`의 상태 코드로 응답한다.
  - `@Valid` 검증 실패는 400 + `ValidationError` 목록으로 응답한다. 타입 변환 실패(`?page=abc`)는 내부 클래스명 대신 고정 메시지를 쓴다.
  - DB 제약 위반·낙관적 락 충돌(MariaDB 1020 포함)·데드락/락 획득 실패(`PessimisticLockingFailureException`)는 409(`1003`)로 응답한다. 1020 판별(`JpaSystemException`)은 `DataConflictLogs.isRecordChanged`를 `GlobalExceptionHandler`가 쓴다.
  - 업로드 크기 초과(`MaxUploadSizeExceededException`)는 413(`i012`, image의 `ImageExceptionHandler`), 로그인 실패(`BadCredentialsException`)는 401(`a001`, auth의 `AuthExceptionHandler`)이다. 두 핸들러는 `@Order(HIGHEST_PRECEDENCE)`로 전역 핸들러보다 먼저 선택된다(common이 도메인 코드를 모르게 하기 위함). multipart가 아닌 업로드 요청(`MultipartException`)은 400(`1000`)이다.
  - 퍼센트 인코딩이 깨진 쿼리 문자열(`?keyValue=%zz`)은 400(`1000`)이다. Tomcat이 던지는 `InvalidParameterException`이라 MockMvc로는 재현되지 않고 실제 내장 서버로 확인한다(`MalformedQueryDbTest`).
  - multipart가 아닌 요청 본문(JSON 등)은 `app.request.max-body-size`(기본 1MB)로 제한한다. common의 `RequestBodySizeLimitFilter`(config의 `WebMvcConfig`가 등록)가 요청을 감싸 **본문을 읽을 때** 넘으면 `RequestBodyTooLargeException`을 던지고, `GlobalExceptionHandler`가 `HttpMessageNotReadableException`의 원인에서 찾아 413(`1006`)으로 응답한다(필터에서 바로 거부하지 않아 공통 응답 형식·CORS 헤더 유지). Content-Length가 넘으면 첫 읽기에서, chunked는 읽은 양이 넘는 순간 거부한다. multipart는 `spring.servlet.multipart.*`가 제한한다.
  - Spring MVC 4xx는 본문 status와 HTTP 상태를 맞춘다(404→`1002`, 405→`1004`, 415→`1005`, 그 외 4xx→400 `1000`). `Allow` 등 예외가 붙인 헤더는 유지한다.
  - 그 외 예외는 500으로 응답한다. 로그는 예외 메시지 대신 고정 문구 `[2000] 처리되지 않은 예외: {예외 클래스명}` + 예외 객체(스택)로 남긴다. 단, 필터 단계(JWT 필터 등)에서 전파된 예외는 `GlobalExceptionHandler`를 거치지 않는다. `TraceIdFilter`가 잡아 같은 고정 문구로 로그(traceId 포함)를 남기고 500을 보내며, 본문은 Boot 기본 오류 본문(상세 미노출, 헤더 `X-Trace-Id` 있음)이다(`SecurityConfig`가 ERROR 디스패치를 허용).
- 요청 DTO에는 Bean Validation을 걸고 컨트롤러 파라미터에 `@Valid`를 붙인다. 필드가 하나인 요청 DTO는 `@NoArgsConstructor(access = PROTECTED)` + 비final 필드로 둔다(인자 하나짜리 생성자만 있으면 Jackson이 본문 전체를 그 인자로 넘기는 위임 생성자로 볼 수 있다. 예: `UserEdit`, `UserRoleUpdate`, `PasswordResetRequest`).
- 요청 DTO의 `@Size`는 엔티티 컬럼 길이 상수(`Post.TITLE_MAX_LENGTH` 등)를 함께 쓴다. 이름·제목처럼 앞뒤 공백이 의미 없는 값은 DTO 생성자에서 `TextUtil.strip`(common.text, null 안전)으로 지운다(게시판 이름·설명, 게시글 제목). 도메인마다 private 헬퍼를 따로 만들지 않는다. 게시글 본문·댓글 내용은 들여쓰기가 의미 있을 수 있어 그대로 둔다.

