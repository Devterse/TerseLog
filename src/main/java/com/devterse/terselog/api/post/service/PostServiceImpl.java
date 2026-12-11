package com.devterse.terselog.api.post.service;

import com.devterse.terselog.api.auth.security.SecurityUtil;
import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.board.exception.BoardException;
import com.devterse.terselog.api.board.repository.BoardRepository;
import com.devterse.terselog.api.comment.repository.CommentRepository;
import com.devterse.terselog.api.post.dto.request.PostCreate;
import com.devterse.terselog.api.post.dto.request.PostEdit;
import com.devterse.terselog.api.post.dto.request.PostSearch;
import com.devterse.terselog.api.post.dto.response.PostResponse;
import com.devterse.terselog.api.post.dto.response.PostSummaryResponse;
import com.devterse.terselog.api.post.entity.Post;
import com.devterse.terselog.api.post.exception.PostException;
import com.devterse.terselog.api.post.repository.PostRepository;
import com.devterse.terselog.api.post.repository.PostViewRepository;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.exception.UserException;
import com.devterse.terselog.api.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PostServiceImpl implements PostService {

    private static final String VIEWER_USER_PREFIX = "user:";
    private static final String VIEWER_IP_PREFIX = "ip:";

    private final PostRepository postRepository;
    private final BoardRepository boardRepository;
    private final CommentRepository commentRepository;
    private final UserRepository userRepository;
    private final PostViewRepository postViewRepository;

    @Override
    @Transactional(readOnly = true)
    public Page<PostSummaryResponse> getList(Long boardId, PostSearch searchDto, Pageable pageable) {
        return postRepository.getList(boardId, searchDto, pageable).map(PostSummaryResponse::of);
    }

    /**
     * 게시글 조회. 같은 조회자(로그인 사용자는 회원 ID, 비로그인은 IP)의 첫 조회일 때만 조회수를 올린다.
     */
    @Override
    @Transactional  // 조회수 벌크 UPDATE(쓰기 쿼리)를 실행하므로 readOnly 사용 불가
    public PostResponse get(Long postId, String clientIp) {
        if (postViewRepository.markViewed(postId, viewerKey(clientIp))
                && postRepository.incrementViewCount(postId) == 0) {
            throw PostException.notFound();
        }
        return PostResponse.of(findPost(postId));   // 증가된 조회수를 포함해 다시 조회
    }

    private String viewerKey(String clientIp) {
        return SecurityUtil.findLoginUserId()
                .map(userId -> VIEWER_USER_PREFIX + userId)
                .orElse(VIEWER_IP_PREFIX + clientIp);
    }

    @Override
    @Transactional
    public PostResponse save(Long boardId, PostCreate postCreate) {
        User user = userRepository.findById(SecurityUtil.getLoginUserId()).orElseThrow(UserException::notFound);
        Board board = findBoard(boardId);

        Post post = postRepository.save(postCreate.toEntity(user, board));
        return PostResponse.of(post);
    }

    @Override
    @Transactional
    public PostResponse edit(Long postId, PostEdit postEdit) {
        Post post = findPost(postId);
        if (!SecurityUtil.isOwnerOrAdmin(post.getUser().getId())) {
            throw PostException.updateForbidden();
        }

        post.edit(postEdit, findBoard(postEdit.getBoardId()));
        return PostResponse.of(post);
    }

    @Override
    @Transactional
    public void delete(Long postId) {
        Post post = findPost(postId);
        if (!SecurityUtil.isOwnerOrAdmin(post.getUser().getId())) {
            throw PostException.deleteForbidden();
        }
        // 댓글을 건별로 로드·삭제하지 않도록 벌크 삭제한다(대댓글 -> 부모 댓글 -> 게시글 순서, FK 제약)
        commentRepository.deleteRepliesByPostId(postId);
        commentRepository.deleteAllByPostId(postId);
        postRepository.delete(post);
    }

    private Post findPost(Long postId) {
        return postRepository.findPostById(postId).orElseThrow(PostException::notFound);
    }

    private Board findBoard(Long boardId) {
        return boardRepository.findById(boardId).orElseThrow(BoardException::notFound);
    }
}
