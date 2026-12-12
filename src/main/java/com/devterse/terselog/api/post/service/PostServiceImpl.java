package com.devterse.terselog.api.post.service;

import com.devterse.terselog.api.auth.security.SecurityUtil;
import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.board.exception.BoardException;
import com.devterse.terselog.api.board.repository.BoardRepository;
import com.devterse.terselog.api.comment.repository.CommentRepository;
import com.devterse.terselog.api.post.dto.request.PostCreate;
import com.devterse.terselog.api.post.dto.request.PostEdit;
import com.devterse.terselog.api.post.dto.request.PostSearch;
import com.devterse.terselog.api.post.dto.response.PostLikeResponse;
import com.devterse.terselog.api.post.dto.response.PostResponse;
import com.devterse.terselog.api.post.dto.response.PostSummaryResponse;
import com.devterse.terselog.api.post.entity.Post;
import com.devterse.terselog.api.post.entity.PostLike;
import com.devterse.terselog.api.post.exception.PostException;
import com.devterse.terselog.api.post.repository.PostLikeRepository;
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
    private final PostLikeRepository postLikeRepository;

    @Override
    @Transactional(readOnly = true)
    public Page<PostSummaryResponse> getList(Long boardId, PostSearch searchDto, Pageable pageable) {
        return postRepository.getList(boardId, searchDto, pageable);
    }

    /**
     * 게시글 조회. 같은 조회자(로그인 사용자는 회원 ID, 비로그인은 IP)의 첫 조회일 때만 조회수를 올린다.
     */
    @Override
    @Transactional  // 조회수 벌크 UPDATE(쓰기 쿼리)를 실행하므로 readOnly 사용 불가
    public PostResponse get(Long postId, String clientIp) {
        // 없는 글이면 조회 기록 키(TTL)를 Redis에 남기지 않도록 존재부터 확인한다
        if (!postRepository.existsById(postId)) {
            throw PostException.notFound();
        }
        if (postViewRepository.markViewed(postId, viewerKey(clientIp))
                && postRepository.incrementViewCount(postId) == 0) {
            throw PostException.notFound();
        }
        boolean liked = SecurityUtil.findLoginUserId()
                .map(userId -> postLikeRepository.existsByPostIdAndUserId(postId, userId))
                .orElse(false);
        return PostResponse.of(findPost(postId), liked);   // 증가된 조회수를 포함해 다시 조회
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
        // 다른 변경과 같은 순서로 게시글 행 락을 먼저 잡고 최신 값을 읽는다. 잠그지 않고 읽으면 dirty checking UPDATE가
        // likeCnt·viewCnt·commentCnt까지 옛 값으로 덮어쓰거나 동시 카운터 갱신과 충돌(1020)한다.
        // fetch join을 붙이면 board·user 행까지 잠그므로 붙이지 않는다(응답 변환 시 LAZY 로딩)
        Post post = postRepository.findByIdForUpdate(postId).orElseThrow(PostException::notFound);
        if (!SecurityUtil.isOwnerOrAdmin(post.getUser().getId())) {
            throw PostException.updateForbidden();
        }

        post.edit(postEdit, findBoard(postEdit.getBoardId()));
        return PostResponse.of(post);
    }

    @Override
    @Transactional
    public void delete(Long postId) {
        // 댓글 등록·좋아요와 같은 순서로 게시글 행 락을 먼저 잡는다(댓글 벌크 삭제와 댓글 등록이 엇갈려 데드락이 나지 않게)
        Post post = postRepository.findByIdForUpdate(postId).orElseThrow(PostException::notFound);
        if (!SecurityUtil.isOwnerOrAdmin(post.getUser().getId())) {
            throw PostException.deleteForbidden();
        }
        // 댓글을 건별로 로드·삭제하지 않도록 벌크 삭제한다(대댓글 -> 부모 댓글 -> 게시글 순서, FK 제약)
        // 벌크 삭제 전에 이 트랜잭션에서 댓글·좋아요 엔티티를 영속성 컨텍스트에 올리지 않는다.
        // 올려 두면 삭제된 게시글을 참조하는 managed 엔티티가 남아 Hibernate 7 flush에서 예외가 날 수 있다(벌크 DELETE는 영속성 컨텍스트를 갱신하지 않음)
        commentRepository.deleteRepliesByPostId(postId);
        commentRepository.deleteAllByPostId(postId);
        postLikeRepository.deleteAllByPostId(postId);
        postRepository.delete(post);
    }

    /**
     * 좋아요. 이미 눌렀으면 아무것도 바꾸지 않는다(멱등).
     * 게시글 행 락을 잡은 뒤 확인하므로 같은 회원의 요청이 동시에 와도 한 건만 저장된다.
     * 유니크 제약(uk_post_like_post_user)은 최후의 안전장치다(위반 시 409).
     */
    @Override
    @Transactional
    public PostLikeResponse like(Long postId) {
        Long userId = SecurityUtil.getLoginUserId();
        Post post = postRepository.findByIdForUpdate(postId).orElseThrow(PostException::notFound);

        if (!postLikeRepository.existsByPostIdAndUserId(postId, userId)) {
            User user = userRepository.getReferenceById(userId);   // 인증 필터에서 확인한 회원이므로 조회 없이 참조만 쓴다
            postLikeRepository.save(PostLike.builder().post(post).user(user).build());
            postRepository.incrementLikeCount(postId);   // INSERT를 먼저 flush하므로 중복이면 여기서 제약 위반이 난다
        }
        return PostLikeResponse.of(true, postRepository.findLikeCountById(postId));
    }

    /** 좋아요 취소. 누르지 않은 상태면 아무것도 바꾸지 않는다(멱등). */
    @Override
    @Transactional
    public PostLikeResponse unlike(Long postId) {
        Long userId = SecurityUtil.getLoginUserId();
        // 좋아요와 같은 순서(게시글 행 락 -> 좋아요 행)로 락을 잡아 서로 데드락이 나지 않게 한다
        postRepository.findByIdForUpdate(postId).orElseThrow(PostException::notFound);

        if (postLikeRepository.deleteByPostIdAndUserId(postId, userId) > 0) {
            postRepository.decrementLikeCount(postId);
        }
        return PostLikeResponse.of(false, postRepository.findLikeCountById(postId));
    }

    @Override
    @Transactional(readOnly = true)
    public Page<PostSummaryResponse> getMyPosts(Pageable pageable) {
        return postRepository.findByUserId(SecurityUtil.getLoginUserId(), pageable);
    }

    private Post findPost(Long postId) {
        return postRepository.findPostById(postId).orElseThrow(PostException::notFound);
    }

    private Board findBoard(Long boardId) {
        return boardRepository.findById(boardId).orElseThrow(BoardException::notFound);
    }
}
