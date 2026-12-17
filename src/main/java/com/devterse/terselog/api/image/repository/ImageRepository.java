package com.devterse.terselog.api.image.repository;

import com.devterse.terselog.api.image.entity.Image;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface ImageRepository extends JpaRepository<Image, Long> {

    Optional<Image> findByStoredName(String storedName);

    // 정리 작업용. id 순서로 기준 시각 전에 올린 이미지를 limit개씩 읽는다(PK 범위 조회, 마지막 id부터 이어 읽음)
    List<Image> findByIdGreaterThanAndCreateAtBeforeOrderByIdAsc(Long id, LocalDateTime createdBefore, Limit limit);
}
