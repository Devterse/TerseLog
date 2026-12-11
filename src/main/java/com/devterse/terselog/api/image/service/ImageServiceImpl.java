package com.devterse.terselog.api.image.service;

import com.devterse.terselog.api.image.constants.ImageType;
import com.devterse.terselog.api.image.dto.response.ImageResponse;
import com.devterse.terselog.api.image.exception.ImageException;
import com.devterse.terselog.api.image.storage.ImageStorage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class ImageServiceImpl implements ImageService {

    private final ImageStorage imageStorage;

    /**
     * 이미지 업로드. 파일 크기는 multipart 설정(spring.servlet.multipart.max-file-size)이 먼저 막는다.
     * 원래 파일 이름은 쓰지 않고(경로 조작·덮어쓰기 방지) UUID와 판별한 형식의 확장자로 저장한다.
     */
    @Override
    public ImageResponse upload(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw ImageException.empty();
        }

        ImageType type = ImageType.detect(readHeader(file)).orElseThrow(ImageException::unsupportedType);
        String filename = UUID.randomUUID() + "." + type.getExtension();

        try (InputStream content = file.getInputStream()) {
            return ImageResponse.of(imageStorage.store(content, filename));
        } catch (IOException e) {
            log.error("이미지 저장 실패: {}", filename, e);
            throw ImageException.uploadFailed();
        }
    }

    private byte[] readHeader(MultipartFile file) {
        try (InputStream in = file.getInputStream()) {
            return in.readNBytes(ImageType.SIGNATURE_LENGTH);
        } catch (IOException e) {
            log.error("업로드 파일 읽기 실패", e);
            throw ImageException.uploadFailed();
        }
    }
}
