package com.devterse.terselog.api.post.repository;

import com.querydsl.jpa.impl.JPAQueryFactory;
import lombok.RequiredArgsConstructor;

import static com.devterse.terselog.api.post.entity.QPost.post;
import static com.devterse.terselog.api.post.entity.QPostImage.postImage;

@RequiredArgsConstructor
public class PostImageRepositoryImpl implements PostImageRepositoryCustom {

    private final JPAQueryFactory jpaQueryFactory;

    @Override
    public boolean existsInVisiblePost(String storedName, Long uploaderId, Long viewerId) {
        return jpaQueryFactory
                .selectOne()
                .from(postImage)
                .join(postImage.post, post)
                .where(postImage.storedName.eq(storedName), postImage.userId.eq(uploaderId),
                        PostRepositoryImpl.visibleTo(viewerId))
                .fetchFirst() != null;
    }
}
