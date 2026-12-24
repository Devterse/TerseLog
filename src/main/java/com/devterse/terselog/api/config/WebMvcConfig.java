package com.devterse.terselog.api.config;

import com.devterse.terselog.api.common.trace.TraceIdFilter;
import com.devterse.terselog.api.common.web.RequestBodySizeLimitFilter;
import com.devterse.terselog.api.image.storage.LocalImageStorage;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.http.CacheControl;
import org.springframework.util.unit.DataSize;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.nio.file.Paths;
import java.time.Duration;

/**
 * 업로드한 이미지(app.image.upload-dir)를 app.image.url-path 아래로 내려준다.
 * 캐시 기간은 app.image.cache-max-age다. 파일 이름이 UUID라 내용은 바뀌지 않지만, 지운 이미지(본인 삭제·고아 정리)가
 * 브라우저·CDN 캐시에 오래 남지 않도록 짧게 둔다. 기간이 지나면 Last-Modified로 다시 확인해 바뀌지 않았으면 304만 받는다.
 * 요청 추적 ID 필터와 요청 본문 크기 제한 필터(app.request.max-body-size)도 등록한다.
 */
@Configuration
public class WebMvcConfig implements WebMvcConfigurer {

    private final String uploadDir;
    private final String urlPath;
    private final Duration imageCacheMaxAge;

    public WebMvcConfig(@Value("${" + LocalImageStorage.UPLOAD_DIR_KEY + "}") String uploadDir,
                        @Value("${" + LocalImageStorage.URL_PATH_KEY + "}") String urlPath,
                        @Value("${app.image.cache-max-age}") Duration imageCacheMaxAge) {
        this.uploadDir = uploadDir;
        this.urlPath = urlPath;
        this.imageCacheMaxAge = imageCacheMaxAge;
    }

    // 요청 추적 ID는 Observation 필터(HIGHEST_PRECEDENCE + 1)·Security 체인보다 바깥에서 붙인다(401/403·필터 단계 예외에도 ID).
    // 일반 빈을 주입받지 않는다(필터 등록 빈은 일반 빈보다 먼저 만들어진다)
    @Bean
    public FilterRegistrationBean<TraceIdFilter> traceIdFilter() {
        FilterRegistrationBean<TraceIdFilter> registration = new FilterRegistrationBean<>(new TraceIdFilter());
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }

    // 본문 크기 제한은 본문을 읽을 때 적용되므로 필터 순서와 관계없이 컨트롤러 단계에서 413이 된다
    @Bean
    public FilterRegistrationBean<RequestBodySizeLimitFilter> requestBodySizeLimitFilter(
            @Value("${app.request.max-body-size}") DataSize maxBodySize) {
        FilterRegistrationBean<RequestBodySizeLimitFilter> registration =
                new FilterRegistrationBean<>(new RequestBodySizeLimitFilter(maxBodySize.toBytes()));
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        String location = Paths.get(uploadDir).toAbsolutePath().normalize().toUri().toString();
        registry.addResourceHandler(urlPath + "/**")
                .addResourceLocations(location.endsWith("/") ? location : location + "/")
                .setCacheControl(CacheControl.maxAge(imageCacheMaxAge).cachePublic());
    }
}
