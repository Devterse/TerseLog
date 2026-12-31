# 편법 없는 e2e 확인

**사용자가 할 수 있는 것만으로** 처음부터 끝까지 해 본다. `features.js`는 빠른 대신 데이터를 API로 만들고, 횟수 제한을 풀고, 인증서 검사를 끈다. 배포 전이나 가입·로그인·글쓰기 흐름을 바꿨을 때는 이 방법으로 한 번 더 확인한다. "지킬 것"과 정리는 `SKILL.md`를 따른다.

## 규칙
| 편법 | 대신 |
|---|---|
| API·DB·Redis로 데이터 만들기, 토큰 넣기 | 화면에서 가입하고 글을 쓴다. 첫 관리자만 운영처럼 환경변수로 만든다 |
| 주소로 화면 이동 | 첫 화면만 주소로 열고 나머지는 링크·버튼을 누른다 |
| `force`, `evaluate`로 클릭, 요청 가로채기(`route`) | 보이는 이름으로 찾아 `click()`. 가려지거나 비활성이면 실패가 맞다 |
| `fill()`, 0ms 타자 | `pressSequentially(글, { delay: 80 })`. 기계 속도는 없는 버그를 만든다 |
| 메일 API로 링크 빼내기 | 메일 화면(http://localhost:18025)에서 메일을 열고 링크를 누른다 |
| 파일 입력칸에 바로 넣기 | 버튼을 눌러 뜬 파일 창(`filechooser`)에서 고른다 |
| `ignoreHTTPSErrors`, 횟수 제한 풀기 | 아래 준비대로 인증서를 등록하고 운영 기본값을 쓴다 |
| API 응답만 보고 통과 | **다른 회원의 화면**을 새로고침해 결과가 보이는지 본다 |

실패를 통과시키려고 기다림을 늘리거나 기대를 약하게 하지 않는다. 화면을 캡처해 직접 보고 원인을 찾는다.

## 준비 (Linux)
```bash
S=.claude/skills/verify-app/scripts; export VERIFY_WORK=${VERIFY_WORK:-/tmp/terselog-verify}
$S/stack.sh build && $S/stack.sh up
$S/stack.sh dc up -d --wait          # 풀린 횟수 제한을 운영 기본값으로 되돌린다
H=$VERIFY_WORK/e2e-home; rm -rf "$H"; mkdir -p "$H/.pki/nssdb"      # 이 브라우저만 쓰는 인증서 저장소
certutil -d "sql:$H/.pki/nssdb" -N --empty-password                 # 없으면 libnss3-tools 설치
for s in caddy blog; do
  $S/stack.sh dc exec -T $s cat /data/caddy/pki/authorities/local/root.crt > "$H/$s.crt"
  certutil -d "sql:$H/.pki/nssdb" -A -t C,, -n $s -i "$H/$s.crt"
done
```
- 브라우저: `chromium.launch({ env: { ...process.env, HOME: H } })`. 사람마다 `newContext()`를 따로 만든다.
- **먼저 빈 `HOME`으로 열어** `ERR_CERT_AUTHORITY_INVALID`가 나는지 본다. 안 나면 인증서 검사가 꺼진 것이다.
- 가입은 IP당 1시간에 5번이다. 다 쓰면 제한을 풀지 말고 `up`부터 다시 한다(인증서도 다시 등록).
- macOS는 인증서를 키체인에 넣어야 해서 이 방법을 확인하지 못했다. 키체인을 바꾸기 전에 사용자에게 묻는다.

## 흐름
1. 관리자: 로그인 → 관리자(왼쪽 메뉴 아래의 방패 아이콘) → 새 게시판(아이콘까지 고르기)
2. 회원 A: 로그인 → 회원가입 → 메일 링크 → 로그인 → 게시판의 글쓰기(서식, 이미지)
3. 회원 B: 가입 → 검색으로 글 찾기 → 댓글
4. A: 새로고침해 댓글 확인 → 답글. B: 새로고침해 "답글 1개"를 눌러 확인
5. B: 계정 설정 → 회원 탈퇴. A: 새로고침해 "탈퇴한 회원" 확인 → 로그아웃
6. 이번에 바뀐 기능을 같은 규칙으로 이어서 해 본다.

내내 화면 오류(`pageerror`)와 5xx를 모으고, 끝에 0건인지 본다.

## 여기서도 진짜가 아닌 것 (보고에 적는다)
공인 인증서와 도메인, 실제 메일 발송(Resend), Cloudflare Workers, iPhone Safari, jar로 만든 이미지(Dockerfile). 배포한 뒤 실제 주소에서 확인용 계정으로 2~5를 손으로 한 번 하고, 만든 글과 계정을 지운다. 운영 서버에 `break.js`는 돌리지 않는다.
