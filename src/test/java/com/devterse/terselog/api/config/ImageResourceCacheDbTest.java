package com.devterse.terselog.api.config;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.util.FileSystemUtils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 업로드 이미지 정적 제공(WebMvcConfig)의 캐시 헤더. 전체 컨텍스트를 띄우므로 로컬 MariaDB·Redis가 필요하다.
 * 업로드 폴더는 임시 폴더로 바꾼다.
 */
@SpringBootTest(properties = "app.image.cache-max-age=1d")
@AutoConfigureMockMvc
class ImageResourceCacheDbTest {

    private static final Path UPLOAD_DIR = createTempDir();

    @Autowired MockMvc mockMvc;

    @DynamicPropertySource
    static void uploadDir(DynamicPropertyRegistry registry) {
        registry.add("app.image.upload-dir", UPLOAD_DIR::toString);
    }

    @AfterAll
    static void deleteUploadDir() throws IOException {
        FileSystemUtils.deleteRecursively(UPLOAD_DIR);
    }

    @Test
    @DisplayName("이미지는 설정한 기간(1일)만 캐시하도록 Cache-Control을 붙인다")
    void image_hasShortCacheControl() throws Exception {
        String name = storeImage();

        mockMvc.perform(get("/images/" + name))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "max-age=86400, public"));
    }

    @Test
    @DisplayName("캐시 기간이 지나 다시 확인할 때 바뀌지 않았으면 304로 본문 없이 응답한다")
    void unchangedImage_revalidatesWith304() throws Exception {
        String name = storeImage();
        MvcResult first = mockMvc.perform(get("/images/" + name)).andExpect(status().isOk()).andReturn();
        String lastModified = first.getResponse().getHeader(HttpHeaders.LAST_MODIFIED);

        mockMvc.perform(get("/images/" + name).header(HttpHeaders.IF_MODIFIED_SINCE, lastModified))
                .andExpect(status().isNotModified());
    }

    private static String storeImage() throws IOException {
        String name = UUID.randomUUID() + ".png";
        Files.write(UPLOAD_DIR.resolve(name), new byte[]{(byte) 0x89, 'P', 'N', 'G'});
        return name;
    }

    private static Path createTempDir() {
        try {
            return Files.createTempDirectory("terselog-image-cache-test");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
