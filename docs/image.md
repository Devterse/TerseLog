# 이미지(image) 동작 명세

규칙의 원본은 `CLAUDE.md`와 `docs/rules/`다. 이 문서는 이미지 업로드·삭제·정리의 상세 동작을 적는다.
image를 고치기 전에 읽고, 동작을 바꾸면 같은 변경에서 이 문서도 고친다.

## 업로드
- `POST /api/v1/images`(로그인, multipart `file`) → `ImageService` → `ImageStorage.store()`.
- 응답 url은 `app.image.public-base-url`(prod `APP_IMAGE_PUBLIC_BASE_URL`, `scheme://host[:port]`만 허용·잘못되면 기동 실패)이 있으면 그 주소를 붙인 절대 주소, 비어 있으면 `app.image.url-path`(기본 `/images`) 기준 경로다(프론트 `terselog.com`과 API `api.terselog.com`이 달라 운영은 절대 주소를 쓴다).
- `ImageResourceConfig`가 `app.image.upload-dir`의 파일을 그 경로로 내려준다("볼 수 있는 사람"을 먼저 확인한다. `SecurityConfig`도 같은 설정값을 쓴다).
- 캐시: 모두에게 공개된 이미지만 `Cache-Control: max-age={app.image.cache-max-age}, private`(기본 1일)이고, 그 밖에는 `no-store`다. `private`라 CDN 같은 공용 캐시에는 남지 않는다(나만 보기로 바꾼 이미지를 CDN이 계속 내주지 않게). 파일 이름이 UUID라 내용은 바뀌지 않지만, 지우거나 숨긴 이미지가 이미 본 브라우저에 오래 남지 않도록 짧게 둔다. 기간이 지나면 `Last-Modified`로 다시 확인해 바뀌지 않았으면 304만 받는다(본문을 다시 받지 않음).
- 크기 제한은 `spring.servlet.multipart.max-file-size`(5MB). 저장소를 S3 등으로 바꿀 때는 `ImageStorage` 구현체만 바꾼다.

## 볼 수 있는 사람
`GET /images/{저장 이름}`은 matcher로는 공개이고, `ImageAccessInterceptor`가 `ImageService.checkViewable`로 확인한다. 볼 수 없으면 없는 이미지와 같은 404(`i018`)다.

| 이미지 | 볼 수 있는 사람 |
|---|---|
| 모두에게 공개된 글에 쓰임 | 누구나 |
| 나만 보기 글에만 쓰임 | 올린 사람과 글 작성자(관리자도 볼 수 없다) |
| 임시저장에만 쓰임, 아직 글에 넣지 않음 | 올린 사람 |

- 글을 저장할 때마다 본문에 든 이미지를 `tb_post_image`(`PostImage`, V18)에 남긴다(`PostImageLinker`). 그래서 공개 범위를 바꾸거나 본문에서 빼면 바로 반영되고, 이미지 요청은 본문을 검색하지 않고 인덱스로 확인한다.
- **남의 이미지 주소를 자기 공개 글에 넣어도 열리지 않는다**: `tb_post_image.user_id`(그 글에 넣은 사람)가 올린 사람과 같을 때만 글의 공개 범위를 따른다. 이미 있던 이미지는 다른 사람(관리자)이 글을 고쳐도 처음 넣은 사람을 유지한다. 대가로, 남의 공개 글에 있는 이미지 주소를 가져다 쓴 글은 원래 글이 숨거나 지워지면 이미지가 보이지 않는다.
- `<img>`는 로그인 정보를 보낼 수 없으므로, 프론트는 공개가 아닌 이미지를 API처럼 토큰을 붙여 받아 보여 준다.
- V5 전에 올려 기록(`tb_image`)이 없는 파일은 누가 올렸는지 몰라 404다.

## 형식 판별과 정화
- 형식은 Content-Type·파일 이름이 아니라 매직 바이트로 판별한다(`ImageType`: JPEG·PNG). GIF(애니메이션)·WEBP는 JDK ImageIO로 안전하게 다시 쓸 수 없어 허용하지 않고(415 `i011`), SVG는 XSS 위험으로 허용하지 않는다.
- 저장 이름은 UUID + 판별한 확장자이고, 원래 파일 이름은 쓰지 않는다.
- `ImageSanitizer`가 디코드 후 같은 형식으로 다시 인코딩해 EXIF(GPS 등)·텍스트 청크·덧붙은 데이터를 지운다. JPEG는 품질 0.9로 다시 쓰고 EXIF Orientation을 픽셀에 반영하며, PNG는 투명도를 유지한다.
- 디코드 전에 헤더 크기로 `app.image.max-pixels`(기본 16,777,216 = 4096²)를 넘으면 413(`i015`), 디코드 실패는 400(`i014`, CMYK JPEG 포함).
- 원본 읽기·디코드·인코딩은 `Semaphore`로 동시 `app.image.max-concurrent-decodes`(기본 2)개까지만 실행하고, `app.image.decode-wait-timeout`(3s) 안에 차례가 오지 않으면 503(`i017`, 서버 전체 처리 용량 부족이라 회원별 한도의 429와 구분). 파일 전체는 차례를 얻은 뒤에 읽으므로 기다리는 요청의 원본은 힙에 올라가지 않는다(형식 판별은 차례 전에 앞 8바이트만 읽는다). 이 효과는 `spring.servlet.multipart.file-size-threshold`가 기본 0B라 업로드 원본이 디스크 임시 파일에 있다는 전제다. 이 값을 올리면 기다리는 요청의 원본이 Tomcat 메모리에 남아 효과가 줄어든다.
- 검사 순서: 빈 파일(400 `i010`) → 한도 소진(429 `i016`) → 형식(415 `i011`, 앞부분만) → 차례 대기(503 `i017`) → 픽셀 수(413 `i015`)·디코드(400 `i014`) → 한도 예약(429 `i016`). 파일 읽기 실패는 500(`i013`)이고, 앞부분 읽기는 형식 판별 때, 전체 읽기는 차례를 얻은 뒤에 한다.
- 이미지 설정의 기본값은 `@Value`가 아니라 `application.properties`에만 둔다.

## 회원별 업로드 한도
- `ImageUploadQuotaRepository`: Redis Hash `image:upload:{userId}`(`count`, `bytes`)를 Lua 하나로 확인·증가하고, TTL `app.image.quota-window`는 첫 업로드부터 건다.
- 용량은 다시 인코딩한 저장 크기로 센다. 초과 시 429(`i016`). 저장 실패 시 되돌린다.
- Redis 장애 시 업로드는 실패한다(fail-closed, `CLAUDE.md` "Redis 장애 정책").

## 업로드 기록
- `Image`, `tb_image`, `V5__image.sql`: 저장 이름(유니크 `uk_image_stored_name`)과 업로더 `userId`를 남긴다. image는 user를 모르므로 연관관계 없이 id만 두고 무결성은 FK(`fk_image_user`)로 지킨다.
- 업로드는 **기록 → 파일** 순서로 저장하고(파일 저장 실패 시 기록 삭제 + 한도 되돌림), 삭제는 **파일 → 기록** 순서다(파일 삭제는 멱등이라 중간 실패는 재시도·정리 작업이 마무리한다).
- V5 전에 올린 파일은 기록이 없어 삭제·정리 대상이 아니다.

## 삭제
- `DELETE /api/v1/images/{저장 이름}`(로그인): 올린 본인 또는 ADMIN만(아니면 403 `a013`), 저장 이름 형식(UUID.jpg|png)이 아니거나 기록이 없으면 404(`i018`), 게시글 본문에서 쓰면 409(`i019`), 파일 삭제 실패는 500(`i020`). 성공 200(`i002`).
- 업로드 한도는 되돌리지 않는다(올렸다 지우기로 한도 우회 방지).
- 한계: 사용 여부 확인과 파일 삭제 사이에 그 이미지를 넣은 글이 저장되면 그 글의 이미지가 깨진다(고아 정리와 같은 한계, 확인과 저장을 묶는 락이 없다).
- 임시저장에서만 쓰는 이미지는 막지 않는다. 막으면 자동 저장 때문에 방금 올린 이미지를 글쓰기 화면에서 지울 수 없다.
- 사용 여부 확인: image의 `ImageReferenceChecker` 인터페이스를 config의 `ImageReferenceConfig`가 `PostRepository`·`PostDraftRepository`의 `existsByContentContaining`(본문 LIKE, 전체 스캔)으로 조립한다(image ↔ post 의존 없음). 이미지를 쓰는 곳이 늘면 이 조립만 바꾼다.

## 고아 이미지 정리
- `ImageOrphanCleaner`, `@Scheduled`, `SchedulingConfig`: `app.image.cleanup-cron`(UTC, 기본 매일 19:00 = 한국 04:00, `-`면 끔)마다 올린 지 `app.image.orphan-grace`(24h)가 지났고 어떤 게시글·임시저장 본문에도 없는 이미지를 지운다. **임시저장을 먼저, 게시글을 나중에** 확인한다(게시는 둘을 한 번에 바꾸므로, 반대 순서면 확인하는 사이에 게시한 글의 이미지를 지운다).
- id 순서로 `app.image.cleanup-batch-size`(100)개씩 읽고, 한 건 실패는 건너뛴다. 여러 서버가 동시에 돌아도 멱등이다.
- 한계: 이미지 수 × 게시글·임시저장 전체 LIKE 비용(야간 1회 전제), 확인과 삭제 사이에 그 이미지를 새로 넣은 글이 저장되면 깨진다(유예 시간이 지난 이미지를 다시 쓰는 드문 경우).

## 한계
- 지운 이미지는 캐시 기간(기본 1일) 동안 이미 받아 간 브라우저의 캐시에서 계속 보일 수 있다. 공개였을 때 본 이미지를 나만 보기로 바꾼 경우도 같다(처음 여는 사람에게는 바로 막힌다).
- 로컬 디스크라 서버 여러 대·컨테이너 재생성 시 볼륨이 필요하다(prod `APP_IMAGE_UPLOAD_DIR`).
