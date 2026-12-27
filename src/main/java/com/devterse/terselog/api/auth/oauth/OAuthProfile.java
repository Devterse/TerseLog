package com.devterse.terselog.api.auth.oauth;

import com.devterse.terselog.api.auth.constants.OAuthProvider;

/**
 * 제공자가 알려 준 회원.
 *
 * @param providerUserId 제공자의 회원 번호(바뀌지 않음)
 * @param verifiedEmail  제공자가 소유를 확인한 이메일. 없으면 null
 */
public record OAuthProfile(OAuthProvider provider, String providerUserId, String verifiedEmail) {
}
