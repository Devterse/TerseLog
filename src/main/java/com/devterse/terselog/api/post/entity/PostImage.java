package com.devterse.terselog.api.post.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 글 본문에 넣은 이미지. 이미지 파일을 줄 때 볼 수 있는 글에 쓰였는지 확인하는 데 쓴다.
 * 이미지는 저장 이름으로만 안다(post는 image를 모른다). 글이 지워지면 DB가 함께 지운다.
 */
@Getter
@Entity
@Table(name = "tb_post_image")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PostImage {

    public static final int STORED_NAME_MAX_LENGTH = 64;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "post_id", nullable = false)
    private Post post;

    @Column(nullable = false, length = STORED_NAME_MAX_LENGTH)
    private String storedName;

    // 이 이미지를 글에 넣은 회원(보통 작성자, 관리자가 고치며 넣었으면 관리자)
    @Column(nullable = false)
    private Long userId;

    @Builder
    public PostImage(Post post, String storedName, Long userId) {
        this.post = post;
        this.storedName = storedName;
        this.userId = userId;
    }
}
