package com.devterse.terselog.api.post.repository;

import com.devterse.terselog.api.post.entity.PostDraft;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface PostDraftRepository extends JpaRepository<PostDraft, Long>, PostDraftRepositoryCustom {

    // 남의 임시저장은 없는 것과 같다(ADMIN도 볼 수 없다)
    Optional<PostDraft> findByIdAndUserId(Long id, Long userId);

    long countByUserId(Long userId);

    // 이미지 사용 여부 확인(ImageReferenceConfig). 본문 LIKE라 테이블 전체를 읽는다: 야간 정리에서만 쓴다
    boolean existsByContentContaining(String text);
}
