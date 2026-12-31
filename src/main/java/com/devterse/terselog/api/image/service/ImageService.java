package com.devterse.terselog.api.image.service;

import com.devterse.terselog.api.common.exception.CustomException;
import com.devterse.terselog.api.common.security.SecurityCode;
import com.devterse.terselog.api.common.security.SecurityUtil;
import com.devterse.terselog.api.image.constants.ImageType;
import com.devterse.terselog.api.image.dto.response.ImageResponse;
import com.devterse.terselog.api.image.entity.Image;
import com.devterse.terselog.api.image.exception.ImageException;
import com.devterse.terselog.api.image.repository.ImageRepository;
import com.devterse.terselog.api.image.repository.ImageUploadQuotaRepository;
import com.devterse.terselog.api.image.storage.ImageStorage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class ImageService {

    // 서버가 만드는 저장 이름(UUID + ImageType의 확장자). 이 형식이 아니면 조회 없이 404다
    private static final Pattern STORED_NAME_PATTERN = Pattern.compile("^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}\\.("
            + Arrays.stream(ImageType.values()).map(ImageType::getExtension).collect(Collectors.joining("|")) + ")$");

    private final ImageStorage imageStorage;
    private final ImageSanitizer imageSanitizer;
    private final ImageUploadQuotaRepository quotaRepository;
    private final ImageRepository imageRepository;
    private final ImageReferenceChecker referenceChecker;

    /**
     * 이미지 업로드. 파일 크기는 multipart 설정(spring.servlet.multipart.max-file-size)이 먼저 막는다.
     * 형식을 앞부분 매직 바이트로 판별한 뒤 디코드·재인코딩해 메타데이터와 덧붙은 데이터를 지운 결과만 저장한다.
     * 파일 전체는 동시 디코드 차례(permit)를 얻은 뒤에 읽는다(대기 중인 요청의 원본이 힙에 쌓이지 않게, {@link ImageSanitizer}).
     * 회원별 업로드 한도는 저장할(재인코딩한) 크기로 센다. 원래 파일 이름은 쓰지 않고 UUID와 판별한 형식의 확장자로 저장한다.
     */
    public ImageResponse upload(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw ImageException.empty();
        }
        Long userId = SecurityUtil.getLoginUserId();
        if (quotaRepository.isExhausted(userId)) {
            throw ImageException.dailyLimitExceeded();
        }

        ImageType type = ImageType.detect(readHeader(file)).orElseThrow(ImageException::unsupportedType);
        byte[] sanitized = imageSanitizer.sanitize(file, type);

        if (!quotaRepository.tryReserve(userId, sanitized.length)) {
            throw ImageException.dailyLimitExceeded();
        }
        String filename = UUID.randomUUID() + "." + type.getExtension();
        // 기록을 파일보다 먼저 남긴다: 파일 저장 뒤 기록에 실패하면 지울 수 없는 파일이 남지만,
        // 기록 뒤 파일 저장·기록 삭제가 모두 실패해도 파일 없는 기록은 정리 작업이 지운다(파일 삭제는 멱등)
        Image image;
        try {
            image = imageRepository.save(Image.builder().storedName(filename).userId(userId).build());
        } catch (RuntimeException e) {
            releaseQuietly(userId, sanitized.length);   // 저장하지 못한 파일은 한도에서 빼 준다
            throw e;
        }
        try {
            return ImageResponse.of(store(sanitized, filename));
        } catch (RuntimeException e) {
            discardQuietly(image);
            releaseQuietly(userId, sanitized.length);
            throw e;
        }
    }

    /**
     * 이미지 삭제(올린 본인 또는 ADMIN). 게시글 본문에서 쓰는 이미지는 409로 막는다(글의 이미지가 깨지지 않게).
     * 임시저장은 막지 않는다: 자동 저장 때문에 방금 올린 이미지를 글쓰기 화면에서 지울 수 없게 된다.
     * 파일을 먼저 지우고 기록을 지운다: 기록 삭제가 실패해도 다시 요청하면 끝난다(파일 삭제는 멱등).
     * 업로드 한도는 되돌리지 않는다(올렸다 지우기를 반복해 한도를 우회하지 못하게).
     */
    public void delete(String filename) {
        Image image = findByStoredName(filename);
        if (!SecurityUtil.isOwnerOrAdmin(image.getUserId())) {
            throw CustomException.of(SecurityCode.ACCESS_DENIED);
        }
        if (referenceChecker.isUsedInPost(image.getStoredName())) {
            throw ImageException.inUse();
        }
        try {
            imageStorage.delete(image.getStoredName());
        } catch (IOException e) {
            log.error("이미지 파일 삭제 실패 imageId={}", image.getId(), e);
            throw ImageException.deleteFailed();
        }
        imageRepository.delete(image);
    }

    /**
     * 이미지를 볼 수 있는지 확인하고, 모두에게 공개된 이미지면 true를 준다. 볼 수 없으면 없는 이미지와 같은 404다.
     * 모두에게 공개된 글에 쓰인 이미지는 누구나, 그 밖(나만 보기 글, 임시저장, 아직 글에 넣지 않은 이미지)은
     * 올린 사람과 그 글의 작성자만 본다. 관리자도 나만 보기 글처럼 볼 수 없다.
     */
    @Transactional(readOnly = true)
    public boolean checkViewable(String filename) {
        Image image = findByStoredName(filename);
        if (!imageStorage.exists(filename)) {
            throw ImageException.notFound();   // 여기서 막아야 파일 없는 404에 공개 이미지의 캐시 기간이 붙지 않는다
        }
        if (referenceChecker.isShownInPost(filename, image.getUserId(), null)) {
            return true;
        }
        Long viewerId = SecurityUtil.findLoginUserId().orElseThrow(ImageException::notFound);
        if (!viewerId.equals(image.getUserId()) && !referenceChecker.isShownInPost(filename, image.getUserId(), viewerId)) {
            throw ImageException.notFound();
        }
        return false;
    }

    private Image findByStoredName(String filename) {
        if (filename == null || !STORED_NAME_PATTERN.matcher(filename).matches()) {
            throw ImageException.notFound();
        }
        return imageRepository.findByStoredName(filename).orElseThrow(ImageException::notFound);
    }

    private String store(byte[] content, String filename) {
        try {
            return imageStorage.store(new ByteArrayInputStream(content), filename);
        } catch (IOException e) {
            log.error("이미지 저장 실패: {}", filename, e);
            throw ImageException.uploadFailed();
        }
    }

    private void discardQuietly(Image image) {
        try {
            imageRepository.delete(image);
        } catch (RuntimeException e) {
            log.warn("이미지 기록 되돌리기 실패 imageId={}", image.getId(), e);   // 파일 없는 기록은 정리 작업이 지운다
        }
    }

    private void releaseQuietly(Long userId, long size) {
        try {
            quotaRepository.release(userId, size);
        } catch (DataAccessException e) {
            log.warn("이미지 업로드 한도 되돌리기 실패 userId={}", userId, e);
        }
    }

    /** 형식 판별에 필요한 앞부분만 읽는다(파일 전체는 permit 안에서 읽는다) */
    private byte[] readHeader(MultipartFile file) {
        try (InputStream in = file.getInputStream()) {
            return in.readNBytes(ImageType.SIGNATURE_LENGTH);
        } catch (IOException e) {
            log.error("업로드 파일 읽기 실패", e);
            throw ImageException.uploadFailed();
        }
    }
}
