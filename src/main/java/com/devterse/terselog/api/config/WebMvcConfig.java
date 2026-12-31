package com.devterse.terselog.api.config;

import com.devterse.terselog.api.common.trace.TraceIdFilter;
import com.devterse.terselog.api.common.web.RequestBodySizeLimitFilter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.util.unit.DataSize;

/** 요청 추적 ID 필터와 요청 본문 크기 제한 필터(app.request.max-body-size)를 등록한다. */
@Configuration
public class WebMvcConfig {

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
}
