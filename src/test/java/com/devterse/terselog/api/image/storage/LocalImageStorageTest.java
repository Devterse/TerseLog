package com.devterse.terselog.api.image.storage;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LocalImageStorageTest {

    @TempDir
    Path dir;

    private String store(String publicBaseUrl) throws Exception {
        LocalImageStorage storage = new LocalImageStorage(dir.toString(), "/images", publicBaseUrl);
        return storage.store(new ByteArrayInputStream(new byte[]{1, 2, 3}), "a.png");
    }

    @Test
    @DisplayName("공개 주소가 비어 있으면 서버 기준 경로를 준다")
    void store_relativeUrl() throws Exception {
        assertThat(store("")).isEqualTo("/images/a.png");
        assertThat(Files.readAllBytes(dir.resolve("a.png"))).containsExactly(1, 2, 3);
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://api.example.com", "https://api.example.com/", " https://api.example.com "})
    @DisplayName("공개 주소가 있으면 절대 주소를 주고, 끝의 / 하나와 앞뒤 공백은 지운다")
    void store_absoluteUrl(String base) throws Exception {
        assertThat(store(base)).isEqualTo("https://api.example.com/images/a.png");
    }

    @Test
    @DisplayName("포트가 있는 로컬 주소도 허용한다")
    void store_absoluteUrlWithPort() throws Exception {
        assertThat(store("http://localhost:8080")).isEqualTo("http://localhost:8080/images/a.png");
    }

    @ParameterizedTest
    @ValueSource(strings = {"api.example.com", "ftp://api.example.com", "https://api.example.com/base", "https://api.example.com?x=1",
            "javascript:alert(1)", "https://"})
    @DisplayName("scheme://host[:port] 형식이 아니면 기동 시 거부한다")
    void invalidBaseUrl_rejected(String base) {
        assertThatThrownBy(() -> new LocalImageStorage(dir.toString(), "/images", base))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(LocalImageStorage.PUBLIC_BASE_URL_KEY);
    }

    @Test
    @DisplayName("delete는 파일을 지우고, 없는 파일이면 아무 일도 하지 않는다(멱등)")
    void delete_idempotent() throws Exception {
        LocalImageStorage storage = new LocalImageStorage(dir.toString(), "/images", "");
        storage.store(new java.io.ByteArrayInputStream(new byte[]{1}), "d.png");

        storage.delete("d.png");
        storage.delete("d.png");

        assertThat(Files.exists(dir.resolve("d.png"))).isFalse();
    }

    @Test
    @DisplayName("delete는 저장 폴더 밖의 파일 이름을 거부한다")
    void delete_rejectsTraversal() throws Exception {
        Path outside = Files.writeString(dir.resolveSibling(dir.getFileName() + "-outside.png"), "x");
        LocalImageStorage storage = new LocalImageStorage(dir.toString(), "/images", "");

        assertThatThrownBy(() -> storage.delete("../" + outside.getFileName()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(Files.exists(outside)).isTrue();
        Files.delete(outside);
    }
}
