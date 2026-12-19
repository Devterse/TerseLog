package com.devterse.terselog.api.image.controller;

import com.devterse.terselog.api.common.dto.ResponseDto;
import com.devterse.terselog.api.image.dto.response.ImageResponse;
import com.devterse.terselog.api.image.service.ImageService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import static com.devterse.terselog.api.image.constants.ImageCode.IMAGE_DELETED;
import static com.devterse.terselog.api.image.constants.ImageCode.IMAGE_UPLOADED;

@Tag(name = "이미지", description = "게시글 본문에 넣을 이미지 업로드·삭제")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/images")
public class ImageController {

    private final ImageService imageService;

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "이미지 업로드",
            description = "multipart/form-data의 file 파트로 보낸다. JPEG·PNG, 최대 5MB. 메타데이터(EXIF 등)는 지우고 다시 인코딩해 저장한다. "
                    + "해상도 상한(서버 설정)을 넘으면 413(i015). 회원별 하루 업로드 개수·용량 한도가 있다(429 i016). "
                    + "서버가 동시에 처리하는 이미지 수를 넘으면 503(i017)이니 잠시 후 다시 시도한다. 응답 url을 본문에 넣어 쓴다. url은 서버에 공개 주소(app.image.public-base-url)가 설정돼 있으면(운영) 절대 주소(https://api.../images/...), "
                    + "없으면 서버 기준 경로(/images/...)라 API 주소를 앞에 붙여 쓴다.")
    public ResponseEntity<ResponseDto<ImageResponse>> upload(@RequestPart("file") MultipartFile file) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ResponseDto.of(IMAGE_UPLOADED, imageService.upload(file)));
    }

    @DeleteMapping("/{filename}")
    @Operation(summary = "이미지 삭제",
            description = "업로드 응답 url의 마지막 부분(파일 이름)으로 지운다. 올린 본인 또는 ADMIN만 가능하다. "
                    + "게시글 본문에서 쓰는 이미지는 409(i019)이니 글에서 먼저 지운다. 없으면 404(i018). "
                    + "업로드 한도는 되돌리지 않는다. 글에 쓰이지 않는 이미지는 하루가 지나면 서버가 자동으로 지운다.")
    public ResponseEntity<ResponseDto<Void>> delete(@PathVariable String filename) {
        imageService.delete(filename);
        return ResponseEntity.ok(ResponseDto.of(IMAGE_DELETED));
    }
}
