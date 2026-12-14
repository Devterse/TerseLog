package com.devterse.terselog.api.image.service;

import com.devterse.terselog.api.common.security.SecurityUtil;
import com.devterse.terselog.api.image.constants.ImageType;
import com.devterse.terselog.api.image.dto.response.ImageResponse;
import com.devterse.terselog.api.image.exception.ImageException;
import com.devterse.terselog.api.image.repository.ImageUploadQuotaRepository;
import com.devterse.terselog.api.image.storage.ImageStorage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class ImageServiceImpl implements ImageService {

    private final ImageStorage imageStorage;
    private final ImageSanitizer imageSanitizer;
    private final ImageUploadQuotaRepository quotaRepository;

    /**
     * 이미지 업로드. 파일 크기는 multipart 설정(spring.servlet.multipart.max-file-size)이 먼저 막는다.
     * 형식을 매직 바이트로 판별한 뒤 디코드·재인코딩해 메타데이터와 덧붙은 데이터를 지운 결과만 저장한다.
     * 회원별 업로드 한도는 저장할(재인코딩한) 크기로 센다. 원래 파일 이름은 쓰지 않고 UUID와 판별한 형식의 확장자로 저장한다.
     */
    @Override
    public ImageResponse upload(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw ImageException.empty();
        }
        Long userId = SecurityUtil.getLoginUserId();
        if (quotaRepository.isExhausted(userId)) {
            throw ImageException.dailyLimitExceeded();
        }

        byte[] original = readBytes(file);
        ImageType type = ImageType.detect(original).orElseThrow(ImageException::unsupportedType);
        byte[] sanitized = imageSanitizer.sanitize(original, type);

        if (!quotaRepository.tryReserve(userId, sanitized.length)) {
            throw ImageException.dailyLimitExceeded();
        }
        String filename = UUID.randomUUID() + "." + type.getExtension();
        try {
            return ImageResponse.of(imageStorage.store(new ByteArrayInputStream(sanitized), filename));
        } catch (IOException e) {
            releaseQuietly(userId, sanitized.length);   // 저장하지 못한 파일은 한도에서 빼 준다
            log.error("이미지 저장 실패: {}", filename, e);
            throw ImageException.uploadFailed();
        } catch (RuntimeException e) {
            releaseQuietly(userId, sanitized.length);
            throw e;
        }
    }

    private void releaseQuietly(Long userId, long size) {
        try {
            quotaRepository.release(userId, size);
        } catch (DataAccessException e) {
            log.warn("이미지 업로드 한도 되돌리기 실패 userId={}", userId, e);
        }
    }

    private byte[] readBytes(MultipartFile file) {
        try {
            return file.getBytes();
        } catch (IOException e) {
            log.error("업로드 파일 읽기 실패", e);
            throw ImageException.uploadFailed();
        }
    }
}
