package com.devterse.terselog.api.config;

import com.devterse.terselog.api.image.access.ImageAccessInterceptor;
import com.devterse.terselog.api.image.service.ImageService;
import com.devterse.terselog.api.image.storage.LocalImageStorage;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.nio.file.Paths;
import java.time.Duration;

/**
 * 업로드한 이미지(app.image.upload-dir)를 app.image.url-path 아래로 내려준다. 볼 수 있는 사람인지는 ImageAccessInterceptor가 먼저 확인한다.
 * 캐시 기간은 app.image.cache-max-age다. 파일 이름이 UUID라 내용은 바뀌지 않지만, 지우거나 숨긴 이미지가
 * 브라우저 캐시에 오래 남지 않도록 짧게 둔다. 기간이 지나면 Last-Modified로 다시 확인해 바뀌지 않았으면 304만 받는다.
 */
@Configuration
public class ImageResourceConfig implements WebMvcConfigurer {

    private final ImageService imageService;
    private final String uploadDir;
    private final String pathPattern;
    private final Duration cacheMaxAge;

    public ImageResourceConfig(ImageService imageService,
                               @Value("${" + LocalImageStorage.UPLOAD_DIR_KEY + "}") String uploadDir,
                               @Value("${" + LocalImageStorage.URL_PATH_KEY + "}") String urlPath,
                               @Value("${app.image.cache-max-age}") Duration cacheMaxAge) {
        this.imageService = imageService;
        this.uploadDir = uploadDir;
        this.pathPattern = urlPath + "/**";
        this.cacheMaxAge = cacheMaxAge;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(new ImageAccessInterceptor(imageService, cacheMaxAge)).addPathPatterns(pathPattern);
    }

    // 캐시 헤더는 여기서 정하지 않는다. 정하면 공개되지 않은 이미지에도 붙는다
    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        String location = Paths.get(uploadDir).toAbsolutePath().normalize().toUri().toString();
        registry.addResourceHandler(pathPattern).addResourceLocations(location.endsWith("/") ? location : location + "/");
    }
}
