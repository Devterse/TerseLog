package com.devterse.terselog.api.image.service;

import com.devterse.terselog.api.image.dto.response.ImageResponse;
import org.springframework.web.multipart.MultipartFile;

public interface ImageService {

    ImageResponse upload(MultipartFile file);

    void delete(String filename);
}
