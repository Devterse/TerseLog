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
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import static com.devterse.terselog.api.image.constants.ImageCode.IMAGE_UPLOADED;

@Tag(name = "이미지", description = "게시글 본문에 넣을 이미지 업로드")
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/images")
public class ImageController {

    private final ImageService imageService;

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "이미지 업로드",
            description = "multipart/form-data의 file 파트로 보낸다. JPEG·PNG, 최대 5MB. 메타데이터(EXIF 등)는 지우고 다시 인코딩해 저장한다. "
                    + "해상도 상한(서버 설정)을 넘으면 413(i015). 회원별 하루 업로드 개수·용량 한도가 있다(429 i016). "
                    + "서버가 동시에 처리하는 이미지 수를 넘으면 503(i017)이니 잠시 후 다시 시도한다. 응답 url(/images/...)을 본문에 넣어 쓴다.")
    public ResponseEntity<ResponseDto<ImageResponse>> upload(@RequestPart("file") MultipartFile file) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ResponseDto.of(IMAGE_UPLOADED, imageService.upload(file)));
    }
}
