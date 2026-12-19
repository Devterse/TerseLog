package com.devterse.terselog.api.post.service;

import com.devterse.terselog.api.common.security.SecurityUtil;
import com.devterse.terselog.api.common.web.ClientIp;
import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.board.exception.BoardException;
import com.devterse.terselog.api.board.repository.BoardRepository;
import com.devterse.terselog.api.post.dto.request.PostCreate;
import com.devterse.terselog.api.post.dto.request.PostEdit;
import com.devterse.terselog.api.post.dto.request.PostSearch;
import com.devterse.terselog.api.post.dto.response.PostLikeResponse;
import com.devterse.terselog.api.post.dto.response.PostResponse;
import com.devterse.terselog.api.post.dto.response.PostSummaryResponse;
import com.devterse.terselog.api.post.entity.Post;
import com.devterse.terselog.api.post.entity.PostLike;
import com.devterse.terselog.api.post.event.PostDeletingEvent;
import com.devterse.terselog.api.post.exception.PostException;
import com.devterse.terselog.api.post.repository.PostLikeRepository;
import com.devterse.terselog.api.post.repository.PostRepository;
import com.devterse.terselog.api.post.repository.PostViewRepository;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Service
@RequiredArgsConstructor
public class PostServiceImpl implements PostService {

    private static final String VIEWER_USER_PREFIX = "user:";
    private static final String VIEWER_IP_PREFIX = "ip:";

    private final PostRepository postRepository;
    private final BoardRepository boardRepository;
    private final UserRepository userRepository;
    private final PostViewRepository postViewRepository;
    private final PostLikeRepository postLikeRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final PostCreateRateLimiter postCreateRateLimiter;

    @Override
    @Transactional(readOnly = true)
    public Page<PostSummaryResponse> getList(Long boardId, PostSearch searchDto, Pageable pageable) {
        // 없는 게시판을 빈 목록(200)으로 답하지 않는다. 클라이언트가 "글 없음"과 "잘못된 게시판"을 구분하게 404로 알린다
        if (!boardRepository.existsById(boardId)) {
            throw BoardException.notFound();
        }
        return postRepository.getList(boardId, searchDto, pageable);
    }

    /**
     * 게시글 조회. 같은 조회자(로그인 사용자는 회원 ID, 비로그인은 IP)의 첫 조회일 때만 조회수를 올린다.
     * 조회수는 DB에 바로 쓰지 않고 Redis 버퍼에 쌓아 PostViewCountFlusher가 주기적으로 반영한다(같은 글 행 락 경합 제거).
     */
    @Override
    // DB에 쓰지 않지만 readOnly는 쓰지 않는다: MariaDB 드라이버가 연결을 읽기 전용으로 바꿨다 되돌리는 SET 왕복 2번이 요청마다 더해져
    // 쿼리 1~2개짜리 조회에서는 처리량이 25% 떨어졌다(측정). 일반 트랜잭션이면 안쪽 리포지토리 호출도 이 트랜잭션에 합류해 전환이 없다
    @Transactional
    public PostResponse get(Long postId, String clientIp) {
        // 먼저 읽는다. 없는 글이면 여기서 404가 나므로 조회 기록 키(TTL)·증가분을 Redis에 남기지 않는다
        PostResponse detail = postRepository.findDetailById(postId).orElseThrow(PostException::notFound);
        Optional<Long> loginUserId = SecurityUtil.findLoginUserId();
        boolean liked = loginUserId
                .map(userId -> postLikeRepository.existsByPostIdAndUserId(postId, userId))
                .orElse(false);

        String viewerKey = loginUserId.map(userId -> VIEWER_USER_PREFIX + userId)
                .orElseGet(() -> VIEWER_IP_PREFIX + ClientIp.normalize(clientIp));
        // DB 값에 아직 반영되지 않은 증가분(첫 조회면 이번 조회 포함)을 더해 응답한다. Redis 오류면 0이라 DB 값 그대로다
        long pending = postViewRepository.recordView(postId, viewerKey);
        return detail.withLiked(liked).withViewCnt((int) Math.min(Integer.MAX_VALUE, detail.getViewCnt() + pending));
    }

    @Override
    @Transactional
    public Long save(Long boardId, PostCreate postCreate) {
        Long userId = SecurityUtil.getLoginUserId();
        postCreateRateLimiter.check(userId);   // DB 작업 전에 센다
        User user = userRepository.getReferenceById(userId);   // 인증 필터에서 확인한 회원이므로 조회 없이 참조만 쓴다
        Board board = findWritableBoard(boardId);

        return postRepository.save(postCreate.toEntity(user, board)).getId();
    }

    @Override
    @Transactional
    public void edit(Long postId, PostEdit postEdit) {
        // 다른 변경과 같은 순서로 게시글 행 락을 먼저 잡고 최신 값을 읽는다. 잠그지 않고 읽으면 dirty checking UPDATE가
        // likeCnt·viewCnt·commentCnt까지 옛 값으로 덮어쓰거나 동시 카운터 갱신과 충돌(1020)한다.
        // fetch join을 붙이면 board·user 행까지 잠그므로 붙이지 않는다(작성자 id는 프록시에서 읽어 추가 조회 없음)
        Post post = postRepository.findByIdForUpdate(postId).orElseThrow(PostException::notFound);
        if (!SecurityUtil.isOwnerOrAdmin(post.getUser().getId())) {
            throw PostException.updateForbidden();
        }

        // 같은 게시판에 남으면 글쓰기 권한을 다시 보지 않는다(권한이 바뀐 뒤에도 자기 글은 고칠 수 있게).
        // 다른 게시판으로 옮기면 새로 쓰는 것과 같으므로 대상 게시판의 글쓰기 권한을 확인한다
        Long boardId = postEdit.getBoardId();
        Board board = boardId.equals(post.getBoard().getId()) ? post.getBoard() : findWritableBoard(boardId);
        post.edit(postEdit.getTitle(), postEdit.getContent(), board);
    }

    @Override
    @Transactional
    public void delete(Long postId) {
        // 댓글 등록·좋아요와 같은 순서로 게시글 행 락을 먼저 잡는다(댓글 벌크 삭제와 댓글 등록이 엇갈려 데드락이 나지 않게)
        Post post = postRepository.findByIdForUpdate(postId).orElseThrow(PostException::notFound);
        if (!SecurityUtil.isOwnerOrAdmin(post.getUser().getId())) {
            throw PostException.deleteForbidden();
        }
        // 딸린 행을 벌크 삭제한 뒤 게시글을 지운다(댓글 -> 좋아요 -> 게시글 순서, FK 제약).
        // 댓글은 comment가 이 이벤트를 받아 같은 트랜잭션에서 지운다(CommentPostDeletionListener, post는 comment를 모른다).
        // 벌크 삭제 전에 이 트랜잭션에서 댓글·좋아요 엔티티를 영속성 컨텍스트에 올리지 않는다.
        // 올려 두면 삭제된 게시글을 참조하는 managed 엔티티가 남아 Hibernate 7 flush에서 예외가 날 수 있다(벌크 DELETE는 영속성 컨텍스트를 갱신하지 않음)
        eventPublisher.publishEvent(new PostDeletingEvent(postId));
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
        // 게시글 행 락을 먼저 잡는다. 엔티티는 필요 없으므로 잠근 시점의 좋아요 수만 읽는다
        int likeCnt = postRepository.findLikeCountByIdForUpdate(postId).orElseThrow(PostException::notFound);

        if (postLikeRepository.existsByPostIdAndUserId(postId, userId)) {
            return PostLikeResponse.of(true, likeCnt);
        }
        Post post = postRepository.getReferenceById(postId);   // 위에서 잠근 글이므로 조회 없이 참조만 쓴다
        User user = userRepository.getReferenceById(userId);   // 인증 필터에서 확인한 회원이므로 조회 없이 참조만 쓴다
        postLikeRepository.save(PostLike.builder().post(post).user(user).build());
        postRepository.incrementLikeCount(postId);   // INSERT를 먼저 flush하므로 중복이면 여기서 제약 위반이 난다
        // 행 락을 잡고 있어 그사이 다른 변경이 없으므로 다시 읽지 않고 증가분을 더한다
        return PostLikeResponse.of(true, likeCnt + 1);
    }

    /** 좋아요 취소. 누르지 않은 상태면 아무것도 바꾸지 않는다(멱등). */
    @Override
    @Transactional
    public PostLikeResponse unlike(Long postId) {
        Long userId = SecurityUtil.getLoginUserId();
        // 좋아요와 같은 순서(게시글 행 락 -> 좋아요 행)로 락을 잡아 서로 데드락이 나지 않게 한다
        int likeCnt = postRepository.findLikeCountByIdForUpdate(postId).orElseThrow(PostException::notFound);

        if (postLikeRepository.deleteByPostIdAndUserId(postId, userId) == 0) {
            return PostLikeResponse.of(false, likeCnt);
        }
        postRepository.decrementLikeCount(postId);
        // 행 락을 잡고 있어 다시 읽지 않고 감소분을 뺀다(decrementLikeCount와 같이 0 아래로 내리지 않는다)
        return PostLikeResponse.of(false, Math.max(0, likeCnt - 1));
    }

    // 글을 쓸(옮길) 게시판. 없으면 404, 글쓰기 권한(BoardWritePermission)이 없으면 403
    private Board findWritableBoard(Long boardId) {
        Board board = boardRepository.findById(boardId).orElseThrow(BoardException::notFound);
        if (!board.canWrite(SecurityUtil.isAdmin())) {
            throw PostException.writeForbidden();
        }
        return board;
    }
}
