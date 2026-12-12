package com.devterse.terselog.api.image.storage;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

/**
 * 로컬 디스크 저장소. 파일은 app.image.upload-dir에 저장하고, WebMvcConfig가 app.image.url-path 아래로 내려준다.
 * 서버를 여러 대 띄우거나 컨테이너를 다시 만들면 파일이 사라질 수 있으므로 운영에서는 볼륨을 붙이거나 외부 저장소를 쓴다.
 */
@Component
public class LocalImageStorage implements ImageStorage {

    public static final String UPLOAD_DIR_KEY = "app.image.upload-dir";
    public static final String URL_PATH_KEY = "app.image.url-path";

    private final Path uploadDir;
    private final String urlPath;

    public LocalImageStorage(@Value("${" + UPLOAD_DIR_KEY + "}") String uploadDir,
                             @Value("${" + URL_PATH_KEY + "}") String urlPath) {
        this.uploadDir = Paths.get(uploadDir).toAbsolutePath().normalize();
        this.urlPath = urlPath;
    }

    @Override
    public String store(InputStream content, String filename) throws IOException {
        Path target = uploadDir.resolve(filename).normalize();
        if (!target.getParent().equals(uploadDir)) {   // 파일 이름은 서버가 만들지만, 저장 폴더 밖으로 나가지 않는지 한 번 더 막는다
            throw new IllegalArgumentException("잘못된 파일 이름입니다: " + filename);
        }
        Files.createDirectories(uploadDir);
        try {
            Files.copy(content, target);   // 같은 이름이 있으면 덮어쓰지 않고 실패한다(UUID라 사실상 없음)
        } catch (FileAlreadyExistsException e) {
            throw e;   // 기존 파일은 이번 요청이 만든 것이 아니므로 지우지 않는다
        } catch (IOException e) {
            try {
                Files.deleteIfExists(target);   // 복사 도중 실패하면 부분 파일을 남기지 않는다
            } catch (IOException cleanupFailure) {
                e.addSuppressed(cleanupFailure);   // 원래 오류를 가리지 않는다
            }
            throw e;
        }
        return urlPath + "/" + filename;
    }
}
