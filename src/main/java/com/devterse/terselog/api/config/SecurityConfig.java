package com.devterse.terselog.api.config;

import com.devterse.terselog.api.auth.constants.AuthConstants;
import com.devterse.terselog.api.auth.jwt.JwtAuthenticationFilter;
import com.devterse.terselog.api.auth.jwt.JwtUtil;
import com.devterse.terselog.api.auth.service.CustomUserDetailsService;
import com.devterse.terselog.api.auth.security.CustomAuthenticationProvider;
import com.devterse.terselog.api.auth.security.SecurityErrorHandler;
import com.devterse.terselog.api.common.trace.TraceIdFilter;
import com.devterse.terselog.api.image.storage.LocalImageStorage;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.entity.User;
import jakarta.servlet.DispatcherType;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.nio.charset.StandardCharsets;
import java.util.List;

@Configuration
@EnableWebSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    // 허용 Origin 패턴 설정 키. HTTP CORS, prod 검사(ProdEnvironmentValidator)가 함께 쓴다
    public static final String CORS_ALLOWED_ORIGIN_PATTERNS_KEY = "app.cors.allowed-origin-patterns";
    // 인증 없이 여는 Actuator 엔드포인트 id. 관리 포트에서만 열린다(management.endpoints.web.exposure.include와 맞춘다)
    private static final String[] ACTUATOR_ENDPOINT_IDS = {"health", "info", "metrics"};

    private final CustomUserDetailsService customUserDetailsService;
    private final JwtUtil jwtUtil;
    private final SecurityErrorHandler securityErrorHandler;

    /**
     * BCrypt는 72바이트까지만 쓴다. BCryptPasswordEncoder의 encode는 초과 입력을 예외로 거부하지만,
     * matches는 앞 72바이트만 비교해 true가 될 수 있다. 그래서 초과 입력은 matches에서 불일치로 처리해 401(LOGIN_FAILURE)로 응답한다.
     */
    @Bean
    public PasswordEncoder passwordEncoder() {
        PasswordEncoder bcrypt = new BCryptPasswordEncoder();
        return new PasswordEncoder() {
            @Override
            public String encode(CharSequence rawPassword) {
                if (exceedsBcryptLimit(rawPassword)) {
                    throw new IllegalArgumentException("비밀번호가 " + User.PASSWORD_MAX_BYTES + "바이트를 초과합니다.");
                }
                return bcrypt.encode(rawPassword);
            }

            @Override
            public boolean matches(CharSequence rawPassword, String encodedPassword) {
                return !exceedsBcryptLimit(rawPassword) && bcrypt.matches(rawPassword, encodedPassword);
            }

            @Override
            public boolean upgradeEncoding(String encodedPassword) {
                return bcrypt.upgradeEncoding(encodedPassword);
            }
        };
    }

    private static boolean exceedsBcryptLimit(CharSequence rawPassword) {
        return rawPassword != null && rawPassword.toString().getBytes(StandardCharsets.UTF_8).length > User.PASSWORD_MAX_BYTES;
    }

    @Bean
    public AuthenticationProvider authenticationProvider() {
        return new CustomAuthenticationProvider(customUserDetailsService, passwordEncoder());
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration authenticationConfiguration) throws Exception {
        return authenticationConfiguration.getAuthenticationManager();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http, @Value("${" + LocalImageStorage.URL_PATH_KEY + "}") String imageUrlPath) throws Exception {
        http
            .cors(Customizer.withDefaults()) // corsConfigurationSource 빈을 사용한다
            .csrf(AbstractHttpConfigurer::disable)
            .formLogin(AbstractHttpConfigurer::disable)
            .httpBasic(AbstractHttpConfigurer::disable)
            .anonymous(AbstractHttpConfigurer::disable)
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll() // 필터에서 전파된 예외의 /error 디스패치가 401로 바뀌지 않게 한다
                // Actuator(health·info·metrics, 조회만). 관리 포트를 따로 두면(management.server.port) EndpointRequest는 관리 포트로 들어온
                // 요청만 맞고 앱 포트에서는 맞지 않는다. 포트가 같으면 앱 포트에서 공개되므로 prod는 ProdEnvironmentValidator가 포트 분리를 강제한다
                .requestMatchers(EndpointRequest.to(ACTUATOR_ENDPOINT_IDS).withHttpMethod(HttpMethod.GET)).permitAll()
                .requestMatchers(HttpMethod.POST, AuthConstants.AUTH_BASE_PATH + "/logout-all").authenticated() // 모든 기기 로그아웃(아래 auth 공개 규칙보다 먼저)
                .requestMatchers(AuthConstants.OAUTH_BASE_PATH + "/accounts", AuthConstants.OAUTH_BASE_PATH + "/*/withdraw/**").authenticated() // 연결된 소셜 계정·소셜 확인 탈퇴
                .requestMatchers("/api/v1/auth/**").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/v1/users").permitAll()              // 회원가입
                .requestMatchers(HttpMethod.GET, "/api/v1/users").hasRole(Role.ADMIN.name()) // 전체 회원 목록
                .requestMatchers(HttpMethod.GET, "/api/v1/boards/**", "/api/v1/posts/**").permitAll() // 게시판/게시글/댓글 조회
                .requestMatchers(HttpMethod.GET, imageUrlPath + "/**").permitAll()          // 업로드한 이미지 파일(업로드는 로그인 필요)
                .requestMatchers(HttpMethod.POST, "/api/v1/boards/*/posts").authenticated() // 게시글 등록(로그인 회원, 게시판 글쓰기 권한은 서비스가 확인). 아래 게시판 ADMIN 규칙보다 먼저
                .requestMatchers("/api/v1/boards/**").hasRole(Role.ADMIN.name())             // 게시판 등록/수정/삭제
                .requestMatchers(HttpMethod.GET, OpenApiConfig.DOC_PATHS).permitAll()        // API 문서(Swagger UI). prod는 기본으로 꺼져 404
                .requestMatchers(HttpMethod.PATCH, "/api/v1/users/*/role").hasRole(Role.ADMIN.name()) // 회원 권한 변경
                .anyRequest().authenticated()
            )
            .exceptionHandling(exceptions -> exceptions
                .authenticationEntryPoint(securityErrorHandler)
                .accessDeniedHandler(securityErrorHandler)
            )
            // JWT 필터는 빈으로 만들지 않는다(@Bean·@Component면 Boot가 서블릿 필터로도 자동 등록해 체인 밖에서 한 번 더 실행된다)
            .addFilterBefore(new JwtAuthenticationFilter(jwtUtil, customUserDetailsService), UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    // 허용 Origin은 프로필별 설정값(app.cors.allowed-origin-patterns)으로 받는다. 비어 있으면 교차 Origin 요청을 허용하지 않는다
    @Bean
    public CorsConfigurationSource corsConfigurationSource(
            @Value("${" + CORS_ALLOWED_ORIGIN_PATTERNS_KEY + ":}") String[] allowedOriginPatterns) {
        CorsConfiguration config = new CorsConfiguration();

        config.setAllowedOriginPatterns(List.of(allowedOriginPatterns));

        // 모든 메서드 허용
        config.setAllowedMethods(List.of("*"));

        // 모든 헤더 허용
        config.setAllowedHeaders(List.of("*"));

        // 브라우저 JS가 요청 추적 ID 헤더를 읽을 수 있게 노출한다(오류 화면에 표시)
        config.setExposedHeaders(List.of(TraceIdFilter.HEADER));
        
        // credentials 허용
        config.setAllowCredentials(true);
        
        // CORS 설정 캐시 시간
        config.setMaxAge(3600L);

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }
}
