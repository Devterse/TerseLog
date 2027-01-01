# 일정·알림

일정(`tb_schedule`)과 일정 알림의 동작. 코드는 `schedule` 패키지, 마이그레이션은 `V21__schedule.sql`.

## 일정
- API는 `/api/v1/schedules`(`ScheduleController`, 모두 로그인): 기간 조회 `GET ?from=&to=`, 등록 `POST`(201 + id), 수정·삭제 `PUT·DELETE /{scheduleId}`.
- **본인 것만** 다룬다. 남의 것은 ADMIN이라도 없는 것과 같이 404(`s004`)다.
- 날짜와 시각은 **한국 시간**으로 받고 그대로 저장한다(UTC로 바꾸지 않는다. 사용자가 적은 "1월 14일 10:00"이 기준이라서다). 시각(`time`)이 null이면 종일이다. UTC와의 변환은 `KoreaTime`에서만 한다.
- 기간 조회는 양 끝을 포함해 100일까지다(넘거나 거꾸로면 400 `s009`). 날짜 순, 같은 날은 종일 먼저 시각 순이다.
- 회원마다 1,000개(`s005`), 그중 반복 일정은 100개(`s006`)까지다. 반복 일정은 조회할 때 날짜마다 펼치므로 따로 적게 둔다. 개수 확인과 저장 사이를 잠그지 않아 동시에 등록하면 조금 넘을 수 있다.
- 날짜는 2000~2100년만 받는다(400 `s007`).

### 반복
- `NONE`·`DAILY`·`WEEKLY`·`MONTHLY`·`YEARLY`. 끝나는 날은 없고 지우면 끝난다.
- 반복 일정도 행은 하나이고, 열리는 날은 `Recurrence`가 시작일에서 계산한다. 응답에는 열리는 날마다 하나씩 들어가며 `date`는 그날, `startDate`는 처음 열리는 날이다.
- 그 달에 없는 날(31일, 2월 29일)은 그 달의 마지막 날로 당긴다.
- 수정·삭제는 **모든 날에 함께** 적용된다. 하루만 바꾸거나 빼는 기능은 없다.

## 알림
- 시점(`ReminderLead`): 시각이 있는 일정은 10분 전·1시간 전·하루 전, 종일 일정은 당일·하루 전(둘 다 오전 9시). 여러 개를 고를 수 있고 맞지 않는 시점은 400(`s008`)이다.
- `tb_schedule.next_remind_at`(UTC)에 다음에 보낼 시각 하나만 저장한다. 등록·수정할 때 **지금보다 뒤**의 첫 알림으로 잡으므로, 이미 지난 알림은 보내지 않는다.
- `ReminderSender`가 1분마다(`app.schedule.reminder-cron`) 차례가 된 일정을 찾아, 일정마다 행을 잠그고 "알림 기록 + 다음 알림 시각"을 한 트랜잭션에 저장한다. 그래서 중간에 꺼지거나 두 서버가 함께 돌아도 같은 알림을 두 번 만들지 않는다. 수정도 같은 행을 잠근다.
- 서버가 꺼져 여러 개가 밀렸으면 일정마다 마지막 하나만 보낸다. 일정이 이미 시작했으면(종일이면 그날이 지났으면) 보내지 않는다.

### 사이트 알림
- API는 `/api/v1/notifications`(`NotificationController`, 모두 로그인): 최근 30개 `GET`, 읽지 않은 수 `GET /unread-count`, 읽음 `PATCH /{notificationId}/read`, 모두 읽음 `PATCH /read`.
- 제목·날짜는 보낼 때의 값을 복사한다. 일정을 고치거나 지워도 이미 보낸 알림은 그대로다.
- `NotificationCleaner`가 90일(`app.schedule.notification-retention`)이 지난 알림을 매일 지운다.

### 이메일 알림
- 가입한 이메일로 보낸다. 커밋 뒤 `@Async`로 보내고, 실패하면 로그(회원 id만)를 남기고 다시 보내지 않는다.
- 메일 제목에는 일정 제목을 넣지 않는다(사용자가 쓴 글이라 본문에만 둔다).
- 최근 24시간에 전체 50통, 회원 한 명 10통까지다(`app.schedule.mail-daily-limit`·`mail-user-daily-limit`). 메일 서비스의 하루 한도(Resend 무료 100통)를 인증 메일과 나눠 쓰므로, 알림이 다 써서 가입·재설정이 막히지 않게 한다. `tb_notification.emailed`로 세어 Redis와 관계없다.
- 보낼 수 없거나(한도 초과, SMTP 없음, 이메일 미인증) 메일 서버가 받지 않으면 사이트 알림으로 남긴다. 사이트 알림을 꺼 두었어도 남긴다(알림을 아예 놓치지 않게).

### 설정
- `GET·PUT /api/v1/notifications/settings`의 `site`·`email`. 바꾼 적이 없으면 행이 없고 둘 다 켜진 것으로 본다. 둘 다 끄면 알림을 만들지 않는다.

## 탈퇴
- `ScheduleService.onUserWithdrawn`이 일정을, `NotificationService.onUserWithdrawn`이 알림과 설정을 같은 트랜잭션에서 지운다.
