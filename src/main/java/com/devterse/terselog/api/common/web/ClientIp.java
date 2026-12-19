package com.devterse.terselog.api.common.web;

import org.springframework.util.StringUtils;

/**
 * 횟수 제한·잠금 키에 넣는 클라이언트 IP 정규화. IP는 컨트롤러가 {@code getRemoteAddr()}로 넘긴다
 * (prod는 프록시 헤더로 실제 IP, {@code docs/environment.md} "프록시와 실제 IP").
 */
public final class ClientIp {

    /** IP가 비어 있는 비정상 요청도 한 키로 센다 */
    public static final String UNKNOWN = "unknown";

    private ClientIp() {
    }

    /** 앞뒤 공백을 지운 IP. 비어 있으면 {@link #UNKNOWN} */
    public static String normalize(String clientIp) {
        return StringUtils.hasText(clientIp) ? clientIp.strip() : UNKNOWN;
    }
}
