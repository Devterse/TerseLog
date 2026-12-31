package com.devterse.terselog.api.image.access;

import com.devterse.terselog.api.image.service.ImageService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.web.servlet.HandlerInterceptor;

import java.time.Duration;

/**
 * 이미지 파일을 내려주기 전에 볼 수 있는 사람인지 확인한다. 볼 수 없으면 없는 이미지와 같은 404(i018)다.
 * 모두에게 공개된 이미지에만 캐시를 허용한다. 그 밖에는 Cache-Control을 붙이지 않아 Spring Security가 no-store를 붙인다
 * (함께 쓰는 컴퓨터에서 로그아웃한 뒤 캐시로 보이지 않게).
 */
@RequiredArgsConstructor
public class ImageAccessInterceptor implements HandlerInterceptor {

    private final ImageService imageService;
    private final Duration cacheMaxAge;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String uri = request.getRequestURI();
        boolean isPublic = imageService.checkViewable(uri.substring(uri.lastIndexOf('/') + 1));
        if (isPublic) {
            // private: CDN 같은 공용 캐시에는 남기지 않는다. 글을 나만 보기로 바꾸면 처음 여는 사람에게는 바로 막힌다
            response.setHeader(HttpHeaders.CACHE_CONTROL, CacheControl.maxAge(cacheMaxAge).cachePrivate().getHeaderValue());
        }
        return true;
    }
}
