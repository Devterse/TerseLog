package com.devterse.terselog.api.comment.dto.response;

import com.devterse.terselog.api.common.time.UtcTime;
import com.devterse.terselog.api.comment.entity.Comment;
import com.devterse.terselog.api.user.dto.response.AuthorResponse;
import com.querydsl.core.annotations.QueryProjection;
import lombok.Getter;

import java.time.Instant;
import java.time.LocalDateTime;


@Getter
public class CommentResponse {

    private final Long id;
    private final Long postId;
    private final Long parentId;
    private final String content;
    private final AuthorResponse user;  // 삭제된 댓글이면 null
    private final boolean deleted;
    private final long replyCount;      // 대댓글 수. 대댓글 목록에서는 항상 0
    private final Instant createAt;
    private final Instant updateAt;

    // 엔티티 한 건 변환용(목록 조회는 QueryDSL 프로젝션을 쓴다). 지금은 테스트에서 쓴다
    public CommentResponse(Comment comment, long replyCount) {
        this(comment.getId(), comment.getPost().getId(),
                comment.getParent() != null ? comment.getParent().getId() : null,
                comment.getContent(), comment.isDeleted(),
                comment.getUser().getId(), comment.getUser().getNickname(), comment.getUser().isDeleted(),
                comment.getCreateAt(), comment.getUpdateAt(), replyCount);
    }

    /**
     * 댓글 목록 쿼리(CommentRepositoryImpl) 프로젝션용. replyCount는 쿼리에서 정하지 않으므로 0으로 만들고
     * 서비스가 {@link #withReplyCount(long)}로 채운다. 작성자는 엔티티 대신 응답에 쓰는 컬럼만 받는다
     * (작성자 비밀번호 해시·email·roles를 읽지 않게)
     */
    @QueryProjection
    public CommentResponse(Long id, Long postId, Long parentId, String content, boolean deleted,
                           Long userId, String userNickname, boolean userDeleted,
                           LocalDateTime createAt, LocalDateTime updateAt) {
        this(id, postId, parentId, content, deleted, userId, userNickname, userDeleted, createAt, updateAt, 0);
    }

    private CommentResponse(Long id, Long postId, Long parentId, String content, boolean deleted,
                            Long userId, String userNickname, boolean userDeleted,
                            LocalDateTime createAt, LocalDateTime updateAt, long replyCount) {
        this(id, postId, parentId, deleted ? Comment.DELETED_CONTENT : content, deleted,
                deleted ? null : AuthorResponse.of(userId, userNickname, userDeleted),
                replyCount, UtcTime.toInstant(createAt), UtcTime.toInstant(updateAt));
    }

    private CommentResponse(Long id, Long postId, Long parentId, String content, boolean deleted,
                            AuthorResponse user, long replyCount, Instant createAt, Instant updateAt) {
        this.id = id;
        this.postId = postId;
        this.parentId = parentId;
        this.content = content;
        this.deleted = deleted;
        this.user = user;
        this.replyCount = replyCount;
        this.createAt = createAt;
        this.updateAt = updateAt;
    }

    public static CommentResponse of(Comment comment) {
        return new CommentResponse(comment, 0);
    }

    public static CommentResponse of(Comment comment, long replyCount) {
        return new CommentResponse(comment, replyCount);
    }

    /** replyCount만 바꾼 사본 */
    public CommentResponse withReplyCount(long replyCount) {
        return new CommentResponse(id, postId, parentId, content, deleted, user, replyCount, createAt, updateAt);
    }
}
