package com.devterse.terselog.api.config;

import com.devterse.terselog.api.image.service.ImageReferenceChecker;
import com.devterse.terselog.api.post.repository.PostDraftRepository;
import com.devterse.terselog.api.post.repository.PostImageRepository;
import com.devterse.terselog.api.post.repository.PostRepository;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 이미지 사용 여부 확인을 게시글·임시저장으로 조립한다. image와 post는 서로 모르고(계층표), 둘을 아는 config가 잇는다.
 * 지워도 되는지는 본문 검색으로 본다(누가 넣었든 저장 이름이 들어 있으면 쓰는 것이다).
 * 보여도 되는지는 글에 넣은 기록(PostImage)으로 본다.
 */
@Configuration
public class ImageReferenceConfig {

    @Bean
    public ImageReferenceChecker imageReferenceChecker(PostRepository postRepository, PostDraftRepository postDraftRepository,
                                                       PostImageRepository postImageRepository) {
        return new ImageReferenceChecker() {
            @Override
            public boolean isUsedInPost(String storedName) {
                return postRepository.existsByContentContaining(storedName);
            }

            @Override
            public boolean isUsedInDraft(String storedName) {
                return postDraftRepository.existsByContentContaining(storedName);
            }

            @Override
            public boolean isShownInPost(String storedName, Long uploaderId, Long viewerId) {
                return postImageRepository.existsInVisiblePost(storedName, uploaderId, viewerId);
            }
        };
    }
}
