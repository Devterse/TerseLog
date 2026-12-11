package com.devterse.terselog.api.image.service;

import com.devterse.terselog.api.image.constants.ImageCode;
import com.devterse.terselog.api.image.dto.response.ImageResponse;
import com.devterse.terselog.api.image.exception.ImageException;
import com.devterse.terselog.api.image.storage.LocalImageStorage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 실제 로컬 저장소(임시 폴더)로 업로드 검증과 저장을 확인한다. */
class ImageServiceImplTest {

    static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0x0D, 'I', 'H', 'D', 'R'};

    @TempDir Path dir;
    ImageServiceImpl imageService;

    @BeforeEach
    void setUp() {
        imageService = new ImageServiceImpl(new LocalImageStorage(dir.resolve("images").toString(), "/images"));
    }

    @Test
    @DisplayName("PNG를 올리면 UUID.png로 저장하고 /images 주소를 돌려준다(원래 파일 이름은 쓰지 않는다)")
    void upload_png() throws Exception {
        // given
        MockMultipartFile file = new MockMultipartFile("file", "../../evil.jsp", "image/png", PNG);

        // when
        ImageResponse response = imageService.upload(file);

        // then
        assertThat(response.getUrl()).matches("/images/[0-9a-f-]{36}\\.png");
        Path saved = dir.resolve("images").resolve(response.getUrl().substring("/images/".length()));
        assertThat(Files.readAllBytes(saved)).isEqualTo(PNG);
    }

    @Test
    @DisplayName("Content-Type을 image/png로 속여도 내용이 이미지가 아니면 IMAGE_UNSUPPORTED_TYPE이고 저장하지 않는다")
    void upload_disguisedHtml() {
        // given
        MockMultipartFile file = new MockMultipartFile("file", "a.png", "image/png", "<html><script>alert(1)</script>".getBytes());

        // when, then
        assertThatThrownBy(() -> imageService.upload(file))
                .isInstanceOfSatisfying(ImageException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(ImageCode.IMAGE_UNSUPPORTED_TYPE));
        assertThat(Files.exists(dir.resolve("images"))).isFalse();
    }

    @Test
    @DisplayName("빈 파일은 IMAGE_EMPTY")
    void upload_empty() {
        MockMultipartFile file = new MockMultipartFile("file", "a.png", "image/png", new byte[0]);

        assertThatThrownBy(() -> imageService.upload(file))
                .isInstanceOfSatisfying(ImageException.class,
                        e -> assertThat(e.getCodeData()).isEqualTo(ImageCode.IMAGE_EMPTY));
    }

    @Test
    @DisplayName("저장소는 경로 구분자가 든 파일 이름으로 저장 폴더 밖에 쓰지 않는다")
    void storage_rejectsTraversal() {
        LocalImageStorage storage = new LocalImageStorage(dir.resolve("images").toString(), "/images");

        assertThatThrownBy(() -> storage.store(new java.io.ByteArrayInputStream(PNG), "../x.png"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(Files.exists(dir.resolve("x.png"))).isFalse();
    }
}
