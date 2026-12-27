package com.devterse.terselog.api.auth.service;

import com.devterse.terselog.api.auth.constants.AuthConstants;
import com.devterse.terselog.api.common.ratelimit.RateLimiter;
import com.devterse.terselog.api.common.web.ClientIp;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * IP별 하루 메일 요청 수 제한. 비밀번호 재설정·인증 메일 재발송·이메일 변경이 한 한도({@code app.mail.ip-daily-limit})를 나눠 쓴다.
 * 메일 발송 서비스의 하루 한도를 한 사람이 다 써서 다른 회원이 인증 메일을 못 받는 것을 막는다(기능별 1시간 제한만으로는 하루 합계가 크다).
 * 가입은 user의 {@code UserJoinRateLimiter}가 따로 하루 한도를 센다(user는 auth를 모른다).
 * Redis 오류면 허용한다(RateLimiter fail-open): 토큰도 저장하지 못해 메일이 나가지 않는다.
 * 한계: 여러 IP로 나눈 요청은 막지 못한다.
 */
@Component
public class MailRequestRateLimiter {

    private static final Duration WINDOW = Duration.ofDays(1);

    private final RateLimiter rateLimiter;
    private final int ipDailyLimit;

    public MailRequestRateLimiter(RateLimiter rateLimiter, @Value("${app.mail.ip-daily-limit}") int ipDailyLimit) {
        this.rateLimiter = rateLimiter;
        this.ipDailyLimit = ipDailyLimit;
    }

    /** 요청 하나를 센다. 가입 여부·실제 발송 여부와 관계없이 세어야 한도 초과 응답으로 계정 존재가 드러나지 않는다 */
    public boolean tryAcquire(String clientIp) {
        return rateLimiter.tryAcquire(AuthConstants.RATE_MAIL_DAILY_IP_PREFIX + ClientIp.normalize(clientIp), ipDailyLimit, WINDOW);
    }
}
