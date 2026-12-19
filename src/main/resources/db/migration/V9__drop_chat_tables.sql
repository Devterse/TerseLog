-- 채팅 기능 제거(코드 보관본: TerseChat 저장소, DDL은 chat-tables.sql).
-- FK 때문에 자식 → 부모 순서로 지운다. DROP TABLE은 제약 이름과 무관해 baseline으로 받은 DB에서도 같다.
-- MariaDB DDL은 트랜잭션으로 묶이지 않으므로 중간 실패 뒤 다시 실행해도 되게 IF EXISTS를 쓴다.
DROP TABLE IF EXISTS tb_chat_message;
DROP TABLE IF EXISTS tb_chat_member;
DROP TABLE IF EXISTS tb_chat_room;
