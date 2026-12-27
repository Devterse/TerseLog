package com.devterse.terselog.api.auth.oauth;

import com.devterse.terselog.api.auth.constants.OAuthProvider;
import com.devterse.terselog.api.auth.entity.SocialAccount;
import com.devterse.terselog.api.auth.exception.AuthException;
import com.devterse.terselog.api.auth.oauth.OAuthProperties.Client;
import com.devterse.terselog.api.user.entity.User;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Base64;
import java.util.Set;

/**
 * 구글·GitHub와의 통신(OAuth 2.0 인증 코드 방식 + PKCE).
 * 회원 정보는 방금 받은 access token으로 제공자에게 직접 물어보므로(TLS) ID 토큰 서명은 따로 검증하지 않는다.
 * 받은 access token은 저장하지 않고 버린다. 코드·토큰·이메일은 로그에 남기지 않는다.
 */
@Slf4j
@Component
public class OAuthClient {

    // 사용자가 다시 시도하면 되는 오류(코드 만료·재사용). 그 밖의 오류(키가 틀림 등)는 운영자가 고쳐야 한다
    private static final Set<String> CODE_ERRORS = Set.of("invalid_grant", "bad_verification_code");

    private final OAuthProperties properties;
    private final RestClient restClient;

    public OAuthClient(OAuthProperties properties) {
        this.properties = properties;
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(properties.getConnectTimeout()).build());
        requestFactory.setReadTimeout(properties.getReadTimeout());
        this.restClient = RestClient.builder().requestFactory(requestFactory).build();
    }

    /** 사용자를 보낼 제공자의 로그인 화면 주소. 계정이 여러 개일 수 있어 항상 고르게 한다 */
    public String authorizationUrl(OAuthProvider provider, String state, String codeVerifier) {
        Client client = properties.client(provider);
        return UriComponentsBuilder.fromUriString(client.getAuthorizeUri())
                .queryParam("response_type", "code")
                .queryParam("client_id", "{clientId}")
                .queryParam("redirect_uri", "{redirectUri}")
                .queryParam("scope", "{scope}")
                .queryParam("state", "{state}")
                .queryParam("code_challenge", "{challenge}")
                .queryParam("code_challenge_method", "S256")
                .queryParam("prompt", "select_account")
                .encode()
                .buildAndExpand(client.getClientId(), properties.redirectUri(provider), client.getScope(), state, challenge(codeVerifier))
                .toUriString();
    }

    /** 돌아온 코드를 제공자의 회원 정보로 바꾼다. 코드가 틀렸으면 400(a032), 제공자와 통신하지 못하면 503(a036) */
    public OAuthProfile fetchProfile(OAuthProvider provider, String code, String codeVerifier) {
        try {
            String accessToken = exchange(provider, code, codeVerifier);
            OAuthProfile profile = switch (provider) {
                case GOOGLE -> google(accessToken);
                case GITHUB -> github(accessToken);
            };
            if (!StringUtils.hasText(profile.providerUserId())
                    || profile.providerUserId().length() > SocialAccount.PROVIDER_USER_ID_MAX_LENGTH) {
                log.error("소셜 로그인 응답에 회원 번호가 없음: provider={}", provider);
                throw AuthException.oauthUnavailable();
            }
            return profile;
        } catch (RestClientException e) {   // 연결 실패·시간 초과·오류 응답·형식이 다른 응답. 메시지에 응답 본문이 들어갈 수 있어 이름만 남긴다
            log.error("소셜 로그인 제공자와 통신 실패: provider={}, 원인={}", provider, e.getClass().getSimpleName());
            throw AuthException.oauthUnavailable();
        }
    }

    private String exchange(OAuthProvider provider, String code, String codeVerifier) {
        Client client = properties.client(provider);
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "authorization_code");
        form.add("client_id", client.getClientId());
        form.add("client_secret", client.getClientSecret());
        form.add("redirect_uri", properties.redirectUri(provider));
        form.add("code", code);
        form.add("code_verifier", codeVerifier);
        TokenResponse response = restClient.post().uri(URI.create(client.getTokenUri()))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .accept(MediaType.APPLICATION_JSON)   // GitHub는 이 헤더가 없으면 JSON이 아닌 형식으로 답한다
                .body(form)
                .retrieve()
                // 오류 이름은 본문에 있다(구글은 4xx, GitHub는 200으로 준다)
                .onStatus(HttpStatusCode::is4xxClientError, (request, clientResponse) -> { })
                .body(TokenResponse.class);
        if (response != null && StringUtils.hasText(response.accessToken())) {
            return response.accessToken();
        }
        String error = response == null ? null : response.error();
        if (error != null && CODE_ERRORS.contains(error)) {
            throw AuthException.oauthRequestInvalid();
        }
        log.error("소셜 로그인 토큰 요청 거부(키·콜백 주소 설정 확인): provider={}, error={}", provider, printable(error));
        throw AuthException.oauthUnavailable();
    }

    private OAuthProfile google(String accessToken) {
        GoogleUser user = get(properties.client(OAuthProvider.GOOGLE).getUserUri(), accessToken, GoogleUser.class);
        String email = Boolean.TRUE.equals(user.emailVerified()) ? usableEmail(user.email()) : null;
        return new OAuthProfile(OAuthProvider.GOOGLE, user.sub(), email);
    }

    private OAuthProfile github(String accessToken) {
        Client client = properties.client(OAuthProvider.GITHUB);
        GithubUser user = get(client.getUserUri(), accessToken, GithubUser.class);
        // /user의 email은 공개 이메일이라 비어 있거나 확인 여부를 모른다. 확인된 대표 이메일을 따로 읽는다
        String email = Arrays.stream(get(client.getEmailsUri(), accessToken, GithubEmail[].class))
                .filter(candidate -> candidate.primary() && candidate.verified())
                .map(candidate -> usableEmail(candidate.email()))
                .findFirst().orElse(null);
        return new OAuthProfile(OAuthProvider.GITHUB, user.id() == null ? null : user.id().toString(), email);
    }

    private <T> T get(String uri, String accessToken, Class<T> type) {
        T body = restClient.get().uri(URI.create(uri))
                .headers(headers -> headers.setBearerAuth(accessToken))
                .accept(MediaType.APPLICATION_JSON)
                .retrieve()
                .body(type);
        if (body == null) {
            throw new RestClientException("빈 응답");
        }
        return body;
    }

    private static String usableEmail(String email) {
        return StringUtils.hasText(email) && email.strip().length() <= User.EMAIL_MAX_LENGTH ? email.strip() : null;
    }

    // 외부에서 온 값이라 오류 이름 모양일 때만 로그에 남긴다
    private static String printable(String error) {
        return error != null && error.matches("[a-z_]{1,50}") ? error : "알 수 없음";
    }

    private static String challenge(String codeVerifier) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(codeVerifier.getBytes(StandardCharsets.US_ASCII));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256을 쓸 수 없습니다", e);   // 모든 JDK가 지원하므로 도달하지 않는다
        }
    }

    private record TokenResponse(@JsonProperty("access_token") String accessToken, String error) {
    }

    private record GoogleUser(String sub, String email, @JsonProperty("email_verified") Boolean emailVerified) {
    }

    private record GithubUser(Long id) {
    }

    private record GithubEmail(String email, boolean primary, boolean verified) {
    }
}
