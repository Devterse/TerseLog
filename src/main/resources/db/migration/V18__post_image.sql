-- 글 본문에 넣은 이미지. 이미지 파일을 줄 때 "볼 수 있는 글에 쓰였는지"를 본문 검색(전체 스캔) 없이 확인한다.
-- user_id는 그 이미지를 글에 넣은 사람이다. 올린 사람(tb_image.user_id)과 같을 때만 글의 공개 범위를 따른다
--   (남의 이미지 주소를 자기 공개 글에 넣어 여는 것을 막는다).
-- 글을 지우면 함께 지운다(ON DELETE CASCADE). 이미지 기록은 지우지 않는다(정리 작업이 맡는다).
CREATE TABLE tb_post_image (
    id          BIGINT      NOT NULL AUTO_INCREMENT,
    post_id     BIGINT      NOT NULL,
    stored_name VARCHAR(64) NOT NULL,
    user_id     BIGINT      NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_post_image UNIQUE (post_id, stored_name),
    KEY idx_post_image_name (stored_name, user_id, post_id),
    KEY idx_post_image_user (user_id),
    CONSTRAINT fk_post_image_post FOREIGN KEY (post_id) REFERENCES tb_post (id) ON DELETE CASCADE,
    CONSTRAINT fk_post_image_user FOREIGN KEY (user_id) REFERENCES tb_user (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

-- 이미 있는 글은 지금 보이는 이미지가 그대로 보이게, 올린 사람이 넣은 것으로 채운다
INSERT INTO tb_post_image (post_id, stored_name, user_id)
SELECT p.id, i.stored_name, i.user_id
FROM tb_image i
JOIN tb_post p ON p.content LIKE CONCAT('%', i.stored_name, '%');
