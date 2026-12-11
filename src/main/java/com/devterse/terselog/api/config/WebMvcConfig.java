package com.devterse.terselog.api.config;

import com.devterse.terselog.api.image.storage.LocalImageStorage;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.nio.file.Paths;
import java.time.Duration;

/**
 * 업로드한 이미지(app.image.upload-dir)를 app.image.url-path 아래로 내려준다.
 * 파일 이름이 UUID라 내용이 바뀌지 않으므로 오래 캐시한다.
 */
@Configuration
public class WebMvcConfig implements WebMvcConfigurer {

    private static final Duration IMAGE_CACHE_MAX_AGE = Duration.ofDays(365);

    private final String uploadDir;
    private final String urlPath;

    public WebMvcConfig(@Value("${" + LocalImageStorage.UPLOAD_DIR_KEY + "}") String uploadDir,
                        @Value("${" + LocalImageStorage.URL_PATH_KEY + "}") String urlPath) {
        this.uploadDir = uploadDir;
        this.urlPath = urlPath;
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        String location = Paths.get(uploadDir).toAbsolutePath().normalize().toUri().toString();
        registry.addResourceHandler(urlPath + "/**")
                .addResourceLocations(location.endsWith("/") ? location : location + "/")
                .setCacheControl(CacheControl.maxAge(IMAGE_CACHE_MAX_AGE).cachePublic());
    }
}
