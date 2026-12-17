package com.devterse.terselog.api.image.entity;

import com.devterse.terselog.api.common.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 업로드한 이미지 기록. 파일은 ImageStorage에 있고, 이 행은 누가 올렸는지와 저장 이름만 갖는다.
 * 업로더는 user 도메인을 모르는 image 계층 규칙 때문에 연관관계 없이 id로만 둔다(무결성은 DB FK).
 */
@Getter
@Entity
@Table(name = "tb_image")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Image extends BaseEntity {

    public static final int STORED_NAME_MAX_LENGTH = 64;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = STORED_NAME_MAX_LENGTH)
    private String storedName;

    @Column(nullable = false)
    private Long userId;

    @Builder
    public Image(String storedName, Long userId) {
        this.storedName = storedName;
        this.userId = userId;
    }
}
