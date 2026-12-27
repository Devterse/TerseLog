package com.devterse.terselog.api.auth.oauth;

import com.devterse.terselog.api.auth.constants.OAuthProvider;
import lombok.Getter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.util.Map;
import java.util.Objects;

/**
 * 구글·GitHub 로그인 설정({@code app.oauth.*}). 키(client-id·client-secret)가 없는 제공자는 꺼진 것으로 보고 기동은 막지 않는다.
 * client-secret이 toString으로 새지 않게 record·{@code @ToString}을 쓰지 않는다.
 */
@Getter
@ConfigurationProperties(prefix = "app.oauth")
public class OAuthProperties {

    /** 제공자에서 돌아오는 프론트 주소의 앞부분. 뒤에 {@code /google}, {@code /github}가 붙는다 */
    private final String redirectBase;
    private final Duration stateTtl;
    private final Duration signupTokenTtl;
    private final int ipRequestLimit;
    private final Duration requestWindow;
    private final Duration connectTimeout;
    private final Duration readTimeout;
    private final Map<OAuthProvider, Client> providers;

    public OAuthProperties(String redirectBase, Duration stateTtl, Duration signupTokenTtl, int ipRequestLimit, Duration requestWindow,
                           Duration connectTimeout, Duration readTimeout, Map<OAuthProvider, Client> providers) {
        this.redirectBase = StringUtils.hasText(redirectBase) ? redirectBase.strip() : "";
        this.stateTtl = Objects.requireNonNull(stateTtl, "app.oauth.state-ttl");
        this.signupTokenTtl = Objects.requireNonNull(signupTokenTtl, "app.oauth.signup-token-ttl");
        this.ipRequestLimit = ipRequestLimit;
        this.requestWindow = Objects.requireNonNull(requestWindow, "app.oauth.request-window");
        this.connectTimeout = Objects.requireNonNull(connectTimeout, "app.oauth.connect-timeout");
        this.readTimeout = Objects.requireNonNull(readTimeout, "app.oauth.read-timeout");
        this.providers = Objects.requireNonNull(providers, "app.oauth.providers");
    }

    public boolean isEnabled(OAuthProvider provider) {
        Client client = providers.get(provider);
        return !redirectBase.isEmpty() && client != null
                && StringUtils.hasText(client.clientId) && StringUtils.hasText(client.clientSecret);
    }

    public Client client(OAuthProvider provider) {
        return providers.get(provider);
    }

    public String redirectUri(OAuthProvider provider) {
        return redirectBase + "/" + provider.path();
    }

    /** 제공자 하나의 키와 주소 */
    @Getter
    public static class Client {
        private final String clientId;
        private final String clientSecret;
        private final String scope;
        private final String authorizeUri;
        private final String tokenUri;
        private final String userUri;
        /** 이메일을 따로 읽는 주소(GitHub만 쓴다) */
        private final String emailsUri;

        public Client(String clientId, String clientSecret, String scope, String authorizeUri, String tokenUri,
                      String userUri, String emailsUri) {
            this.clientId = clientId;
            this.clientSecret = clientSecret;
            this.scope = scope;
            this.authorizeUri = authorizeUri;
            this.tokenUri = tokenUri;
            this.userUri = userUri;
            this.emailsUri = emailsUri;
        }
    }
}
