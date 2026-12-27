-- 구글·GitHub 로그인 연결. 로그인할 때 제공자가 준 회원 번호(provider_user_id)로 회원을 찾는다(이메일은 바뀔 수 있어 쓰지 않는다).
-- 한 회원이 같은 제공자의 계정 여러 개를 연결할 수 있다(이메일을 바꾼 뒤 그 이메일의 다른 구글 계정으로 로그인하는 경우).
-- provider_user_id는 대소문자까지 그대로 비교한다. 탈퇴하면 행을 지운다(auth OAuthService.onUserWithdrawn).
CREATE TABLE tb_social_account (
    id               BIGINT                    NOT NULL AUTO_INCREMENT,
    create_at        DATETIME(6)               NULL,
    update_at        DATETIME(6)               NULL,
    user_id          BIGINT                    NOT NULL,
    provider         ENUM ('GITHUB','GOOGLE')  NOT NULL,
    provider_user_id VARCHAR(255) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_social_account_provider_user UNIQUE (provider, provider_user_id),
    KEY idx_social_account_user (user_id),
    CONSTRAINT fk_social_account_user FOREIGN KEY (user_id) REFERENCES tb_user (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;
