package com.devterse.terselog.api.post.repository;

import com.devterse.terselog.api.post.entity.Post;
import org.springframework.data.jpa.repository.JpaRepository;

// 문자열 쿼리(@Query)는 쓰지 않는다: 단순 조회는 메서드 이름 쿼리, 락·카운터·일괄 변경은 PostRepositoryImpl(QueryDSL)
public interface PostRepository extends JpaRepository<Post, Long>, PostRepositoryCustom {

    boolean existsByBoardId(Long boardId);

    // 이미지 사용 여부 확인(ImageReferenceConfig). 본문 LIKE '%text%'라 tb_post 전체를 읽는다: 이미지 삭제·야간 정리에서만 쓴다
    boolean existsByContentContaining(String text);

}
