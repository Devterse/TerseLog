package com.devterse.terselog.api.image.storage;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.regex.Pattern;

/**
 * 로컬 디스크 저장소. 파일은 app.image.upload-dir에 저장하고, ImageResourceConfig가 app.image.url-path 아래로 내려준다.
 * 서버를 여러 대 띄우거나 컨테이너를 다시 만들면 파일이 사라질 수 있으므로 운영에서는 볼륨을 붙이거나 외부 저장소를 쓴다.
 * <p>
 * 응답 URL은 app.image.public-base-url이 있으면 그 주소를 앞에 붙인 절대 주소(예: {@code https://api.example.com/images/x.jpg}),
 * 비어 있으면 서버 기준 경로({@code /images/x.jpg})다. 프론트와 API의 도메인이 다르면(terselog.com, api.terselog.com) 절대 주소가 있어야 본문의 이미지가 보인다.
 */
@Component
public class LocalImageStorage implements ImageStorage {

    public static final String UPLOAD_DIR_KEY = "app.image.upload-dir";
    public static final String URL_PATH_KEY = "app.image.url-path";
    public static final String PUBLIC_BASE_URL_KEY = "app.image.public-base-url";

    // scheme://host[:port] 만 허용한다(경로·쿼리·조각 없음, 끝의 / 하나는 지운다). 잘못된 값으로 깨진 URL이 글에 저장되지 않게 기동 시 막는다
    private static final Pattern PUBLIC_BASE_URL_PATTERN = Pattern.compile("^https?://[A-Za-z0-9.-]+(:\\d{1,5})?$");

    private final Path uploadDir;
    private final String urlPrefix;

    public LocalImageStorage(@Value("${" + UPLOAD_DIR_KEY + "}") String uploadDir,
                             @Value("${" + URL_PATH_KEY + "}") String urlPath,
                             @Value("${" + PUBLIC_BASE_URL_KEY + "}") String publicBaseUrl) {
        this.uploadDir = Paths.get(uploadDir).toAbsolutePath().normalize();
        this.urlPrefix = normalizeBaseUrl(publicBaseUrl) + urlPath;
    }

    private static String normalizeBaseUrl(String publicBaseUrl) {
        if (!StringUtils.hasText(publicBaseUrl)) {
            return "";
        }
        String base = publicBaseUrl.strip();
        if (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        if (!PUBLIC_BASE_URL_PATTERN.matcher(base).matches()) {
            throw new IllegalStateException(PUBLIC_BASE_URL_KEY + "는 http(s)://호스트[:포트] 형식이어야 합니다(경로 없이).");
        }
        return base;
    }

    @Override
    public String store(InputStream content, String filename) throws IOException {
        Path target = resolveInUploadDir(filename);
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
        return urlPrefix + "/" + filename;
    }

    @Override
    public boolean exists(String filename) {
        return Files.isRegularFile(resolveInUploadDir(filename));
    }

    @Override
    public void delete(String filename) throws IOException {
        Files.deleteIfExists(resolveInUploadDir(filename));
    }

    // 파일 이름은 서버가 만들지만, 저장 폴더 밖으로 나가지 않는지 한 번 더 막는다
    private Path resolveInUploadDir(String filename) {
        Path target = uploadDir.resolve(filename).normalize();
        if (!uploadDir.equals(target.getParent())) {
            throw new IllegalArgumentException("잘못된 파일 이름입니다: " + filename);
        }
        return target;
    }
}
