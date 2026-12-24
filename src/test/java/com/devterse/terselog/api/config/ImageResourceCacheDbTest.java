package com.devterse.terselog.api.config;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 업로드 이미지 정적 제공(WebMvcConfig)의 캐시 헤더. 전체 컨텍스트를 띄우므로 테스트 전용 MariaDB·Redis가 필요하다.
 * 설정을 바꾸지 않고 다른 MockMvc 테스트와 같은 컨텍스트를 쓴다(컨텍스트가 늘면 DB 연결 풀도 늘어 연결 상한을 넘는다).
 * 캐시 기간은 기본값(1일)이고, 설정된 업로드 폴더에 만든 파일은 끝나고 지운다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ImageResourceCacheDbTest {

    @Autowired MockMvc mockMvc;
    @Value("${app.image.upload-dir}") String uploadDir;

    private final List<Path> created = new ArrayList<>();

    @AfterEach
    void deleteFiles() throws IOException {
        for (Path file : created) {
            Files.deleteIfExists(file);
        }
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

    private String storeImage() throws IOException {
        String name = UUID.randomUUID() + ".png";
        Path dir = Files.createDirectories(Path.of(uploadDir));
        Path file = Files.write(dir.resolve(name), new byte[]{(byte) 0x89, 'P', 'N', 'G'});
        created.add(file);
        return name;
    }
}
