package com.devterse.terselog.api.user.event;

/**
 * 이메일 회원가입 이벤트. 회원 행을 저장한 트랜잭션 안에서 발행한다(이메일이 이미 확인된 소셜 가입은 발행하지 않는다).
 * auth가 받아 이메일 인증 메일을 커밋 후에 보내거나, 인증을 요구하지 않는 설정이면 같은 트랜잭션에서 바로 인증 처리한다.
 *
 * @param email 가입한 이메일(인증 메일 수신 주소). 로그에 남기지 않는다
 */
public record UserJoinedEvent(Long userId, String email) {
}
