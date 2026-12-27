package com.devterse.terselog.api.auth.service;

import com.devterse.terselog.api.auth.constants.AuthConstants;
import com.devterse.terselog.api.auth.repository.OneTimeTokens;
import com.devterse.terselog.api.common.ratelimit.RateLimiter;
import com.devterse.terselog.api.common.web.ClientIp;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 메일을 보내는 요청(비밀번호 재설정·인증 메일 재발송·이메일 변경)의 횟수 제한.
 * <ul>
 *   <li>기능별 제한: 재설정·재발송은 같은 IP·같은 이메일의 요청 수를 각각 고정 창으로 센다(메일 폭탄·대량 조회 방지).</li>
 *   <li>IP별 하루 제한: 세 기능이 한 한도({@code app.mail.ip-daily-limit})를 나눠 쓴다.
 *       메일 발송 서비스의 하루 한도를 한 사람이 다 써서 다른 회원이 인증 메일을 못 받는 것을 막는다(기능별 1시간 제한만으로는 하루 합계가 크다).</li>
 * </ul>
 * 가입 여부·실제 발송 여부와 관계없이 세어야 한도 초과 응답으로 계정 존재가 드러나지 않는다.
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

    /**
     * 이메일을 받아 메일을 보내는 요청 하나를 기능별 IP·이메일 제한과 하루 제한으로 센다. 하나라도 넘으면 false.
     *
     * @param keyPrefix 기능별 키 접두사(예: {@code pwreset:}). 뒤에 {@code ip:{ip}}, {@code email:{이메일 해시}}가 붙는다
     */
    public boolean tryAcquire(String keyPrefix, String email, String clientIp, int emailLimit, int ipLimit, Duration window) {
        return rateLimiter.tryAcquire(keyPrefix + "ip:" + ClientIp.normalize(clientIp), ipLimit, window)
                && rateLimiter.tryAcquire(keyPrefix + "email:" + OneTimeTokens.emailHash(email), emailLimit, window)
                && tryAcquireDaily(clientIp);
    }

    /** 하루 제한만 센다(이메일 변경: 로그인한 회원의 요청이라 기능별 제한이 없다) */
    public boolean tryAcquireDaily(String clientIp) {
        return rateLimiter.tryAcquire(AuthConstants.RATE_MAIL_DAILY_IP_PREFIX + ClientIp.normalize(clientIp), ipDailyLimit, WINDOW);
    }
}
