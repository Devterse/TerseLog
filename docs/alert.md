# 알림

회원에게 알리는 일(`tb_alert`)의 동작. 코드는 `alert` 패키지, 마이그레이션은 `V22__alert.sql`(일정 전용이던 V21의 `tb_notification`을 바꿨다).
알림은 **무엇을 알리는지 모른다**. 알릴 일이 생긴 도메인(지금은 `schedule`)이 문구를 만들어 `AlertSender.send`를 부른다. 반대로 alert가 그 도메인을 가져다 쓰지 않는다.

## 보내기
- `AlertSender.send(NewAlert)`는 부르는 쪽 트랜잭션 안에서만 부른다(`MANDATORY`). 알림 기록이 그 작업과 함께 커밋되거나 함께 취소된다. 메일은 커밋한 뒤에 나간다.
- `NewAlert`에는 받을 회원, 종류(`AlertType`), 제목(100자), 내용(200자), 누르면 열 경로(`/`로 시작, 200자), 메일 제목과 본문을 담는다. 정해진 날짜의 일이면 날짜와 시각(한국 시간)도 담는다. 날짜와 관계없으면 비운다.
- 보낼 때의 내용을 복사해 두므로 원본을 고치거나 지워도 이미 보낸 알림은 그대로다.

### 새 종류의 알림을 더할 때
1. `AlertType`에 상수를 추가하고 새 `V{n}`에서 `tb_alert.type`의 ENUM을 `MODIFY`한다. 프론트 `types/api.ts`에도 넣는다.
2. 보내는 도메인에서 `AlertSender.send`를 부르고, 계층표(`CLAUDE.md`, `ArchitectureTest`)의 그 도메인에 `alert`를 더한다.
3. 받기 설정과 메일 한도는 모든 종류가 함께 쓴다. 종류마다 따로 켜고 끄려면 설정을 나눠야 한다. 설정 화면은 지금 "일정 알림"이라고 적혀 있으므로 이름도 바꾼다.

## 사이트 알림
- API는 `/api/v1/alerts`(`AlertController`, 모두 로그인): 최근 30개 `GET`, 읽지 않은 수 `GET /unread-count`, 읽음 `PATCH /{alertId}/read`, 모두 읽음 `PATCH /read`. 본인 것만 다룬다.
- `AlertCleaner`가 90일(`app.alert.retention`)이 지난 알림을 매일 지운다.

## 이메일 알림
- 가입한 이메일로 보낸다. 커밋 뒤 `@Async`로 보내고, 실패하면 로그(회원 id만)를 남기고 다시 보내지 않는다.
- 최근 24시간에 전체 50통, 회원 한 명 10통까지다(`app.alert.mail-daily-limit`·`mail-user-daily-limit`). 메일 서비스의 하루 한도(Resend 무료 100통)를 인증 메일과 나눠 쓰므로, 알림이 다 써서 가입·재설정이 막히지 않게 한다. `tb_alert.emailed`로 세어 Redis와 관계없다.
- 보낼 수 없거나(한도 초과, SMTP 없음, 이메일 미인증) 메일 서버가 받지 않으면 사이트 알림으로 남긴다. 사이트 알림을 꺼 두었어도 남긴다(알림을 아예 놓치지 않게).

## 설정
- `GET·PUT /api/v1/alerts/settings`의 `site`·`email`. 바꾼 적이 없으면 행이 없고 둘 다 켜진 것으로 본다. 둘 다 끄면 알림을 만들지 않는다.

## 탈퇴
- `AlertService.onUserWithdrawn`이 알림과 설정을 같은 트랜잭션에서 지운다.
