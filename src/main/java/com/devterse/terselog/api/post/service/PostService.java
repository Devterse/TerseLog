package com.devterse.terselog.api.post.service;

import com.devterse.terselog.api.common.security.SecurityUtil;
import com.devterse.terselog.api.common.web.ClientIp;
import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.board.exception.BoardException;
import com.devterse.terselog.api.board.repository.BoardRepository;
import com.devterse.terselog.api.post.constants.PostVisibility;
import com.devterse.terselog.api.post.dto.request.PostCreate;
import com.devterse.terselog.api.post.dto.request.PostEdit;
import com.devterse.terselog.api.post.dto.request.PostSearch;
import com.devterse.terselog.api.post.dto.request.PostSearchAll;
import com.devterse.terselog.api.post.dto.response.AdjacentPostsResponse;
import com.devterse.terselog.api.post.dto.response.PostResponse;
import com.devterse.terselog.api.post.dto.response.PostSummaryResponse;
import com.devterse.terselog.api.post.entity.Post;
import com.devterse.terselog.api.post.event.PostDeletingEvent;
import com.devterse.terselog.api.post.exception.PostException;
import com.devterse.terselog.api.post.repository.PostDraftRepository;
import com.devterse.terselog.api.post.repository.PostRepository;
import com.devterse.terselog.api.post.repository.PostViewRepository;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.event.UserWithdrawnEvent;
import com.devterse.terselog.api.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataAccessException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;

import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class PostService {

    private static final String VIEWER_USER_PREFIX = "user:";
    private static final String VIEWER_IP_PREFIX = "ip:";

    private final PostRepository postRepository;
    private final PostDraftRepository postDraftRepository;
    private final BoardRepository boardRepository;
    private final UserRepository userRepository;
    private final PostImageLinker postImageLinker;
    private final PostViewRepository postViewRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final PostCreateRateLimiter postCreateRateLimiter;
    // Redis 호출이 있는 메서드에서 DB 작업만 감싼다(Boot가 구성한 transactionTemplate 빈, 기본 전파·격리)
    private final TransactionOperations transaction;

    @Transactional(readOnly = true)
    public Page<PostSummaryResponse> getList(Long boardId, PostSearch searchDto, Pageable pageable) {
        // 없는 게시판을 빈 목록(200)으로 답하지 않는다. 클라이언트가 "글 없음"과 "잘못된 게시판"을 구분하게 404로 알린다
        if (!boardRepository.existsById(boardId)) {
            throw BoardException.notFound();
        }
        return postRepository.getList(boardId, searchDto, pageable, viewerId());
    }

    // 모든 게시판의 글(최근순)
    @Transactional(readOnly = true)
    public Page<PostSummaryResponse> getAll(PostSearchAll searchDto, Pageable pageable) {
        return postRepository.getList(null, searchDto.toPostSearch(), pageable, viewerId());
    }

    /**
     * 게시글 조회. 같은 조회자(로그인 사용자는 회원 ID, 비로그인은 IP)의 첫 조회일 때만 조회수를 올린다.
     * <p>
     * {@code @Transactional}을 붙이지 않는다(조회 readOnly 규칙의 예외). 트랜잭션은 시작할 때 DB 연결을 잡고 끝날 때까지 놓지 않으므로,
     * 안에서 Redis를 부르면 Redis가 응답하지 않을 때 타임아웃 동안 연결을 쥐어 Redis를 쓰지 않는 다른 API까지 연결 풀에서 기다린다.
     * 글 읽기와 조회수 올리기는 하나로 묶을 필요가 없어, 읽은 뒤 연결을 돌려주고 첫 조회일 때만 짧은 트랜잭션으로 올린다.
     */
    public PostResponse get(Long postId, String clientIp) {
        // 먼저 읽는다. 없는 글이면 여기서 404가 나므로 조회 기록 키(TTL)를 Redis에 남기지 않는다
        PostResponse detail = postRepository.findDetailById(postId, viewerId()).orElseThrow(PostException::notFound);
        String viewerKey = SecurityUtil.findLoginUserId().map(userId -> VIEWER_USER_PREFIX + userId)
                .orElseGet(() -> VIEWER_IP_PREFIX + ClientIp.normalize(clientIp));
        if (postViewRepository.recordFirstView(postId, viewerKey) && increaseViewCount(postId)) {
            return detail.withViewCnt(detail.getViewCnt() + 1);
        }
        return detail;
    }

    // 조회수를 못 올려도(행 락 대기 초과, DB 오류) 이미 읽은 글은 보여 준다. 그 사이 글이 지워졌으면 0행이다
    private boolean increaseViewCount(Long postId) {
        try {
            return transaction.execute(status -> postRepository.incrementViewCount(postId)) == 1;
        } catch (DataAccessException | TransactionException e) {
            log.warn("조회수 올리기 실패 postId={} 원인={}", postId, e.getClass().getSimpleName());
            return false;
        }
    }

    // 조회수를 올리지 않는 조회(공유 미리보기를 만드는 화면 서버용). 사람이 본 것이 아니므로 조회 기록도 남기지 않는다
    @Transactional(readOnly = true)
    public PostResponse getWithoutView(Long postId) {
        return postRepository.findDetailById(postId, viewerId()).orElseThrow(PostException::notFound);
    }

    @Transactional(readOnly = true)
    public AdjacentPostsResponse getAdjacent(Long postId) {
        return postRepository.findAdjacent(postId, viewerId()).orElseThrow(PostException::notFound);
    }

    // 횟수 제한(Redis)은 트랜잭션 밖에서 먼저 센다(Redis 장애 때 DB 연결을 쥔 채 기다리지 않게). DB 작업만 트랜잭션으로 감싼다
    public Long save(Long boardId, PostCreate postCreate) {
        Long userId = SecurityUtil.getLoginUserId();
        postCreateRateLimiter.check(userId);
        return transaction.execute(status -> {
            User user = userRepository.getReferenceById(userId);   // 인증 필터에서 확인한 회원이므로 조회 없이 참조만 쓴다
            Board board = findWritableBoard(boardId);
            Post post = postRepository.save(postCreate.toEntity(user, board));
            postImageLinker.linkNew(post, userId);
            // 등록과 임시저장 삭제를 함께 커밋한다: 등록이 실패하면 쓰던 글이 남는다
            if (postCreate.getDraftId() != null) {
                postDraftRepository.deleteMine(postCreate.getDraftId(), userId);
            }
            return post.getId();
        });
    }

    @Transactional
    public void edit(Long postId, PostEdit postEdit) {
        // 다른 변경과 같은 순서로 게시글 행 락을 먼저 잡고 최신 값을 읽는다. 잠그지 않고 읽으면 dirty checking UPDATE가
        // viewCnt·commentCnt까지 옛 값으로 덮어쓰거나 동시 카운터 갱신과 충돌(1020)한다.
        // fetch join을 붙이면 board·user 행까지 잠그므로 붙이지 않는다(작성자 id는 프록시에서 읽어 추가 조회 없음)
        Post post = findVisibleForUpdate(postId);
        Long authorId = post.getUser().getId();
        if (!SecurityUtil.isOwnerOrAdmin(authorId)) {
            throw PostException.updateForbidden();
        }
        // 공개 범위는 작성자만 바꾼다. 관리자가 남의 글을 나만 보기로 바꾸면 되돌릴 수 있는 사람이 작성자뿐이다
        PostVisibility visibility = postEdit.getVisibility() == null ? post.getVisibility() : postEdit.getVisibility();
        if (visibility != post.getVisibility() && !SecurityUtil.isCurrentUser(authorId)) {
            throw PostException.updateForbidden();
        }

        // 같은 게시판에 남으면 글쓰기 권한을 다시 보지 않는다(권한이 바뀐 뒤에도 자기 글은 고칠 수 있게).
        // 다른 게시판으로 옮기면 새로 쓰는 것과 같으므로 대상 게시판의 글쓰기 권한을 확인한다
        Long boardId = postEdit.getBoardId();
        Board board = boardId.equals(post.getBoard().getId()) ? post.getBoard() : findWritableBoard(boardId);
        post.edit(postEdit.getTitle(), postEdit.getContent(), board);
        post.changeVisibility(visibility);
        postImageLinker.relink(post, SecurityUtil.getLoginUserId());
    }

    @Transactional
    public void delete(Long postId) {
        // 댓글 등록·삭제와 같은 순서로 게시글 행 락을 먼저 잡는다(댓글 벌크 삭제와 댓글 등록이 엇갈려 데드락이 나지 않게)
        Post post = findVisibleForUpdate(postId);
        if (!SecurityUtil.isOwnerOrAdmin(post.getUser().getId())) {
            throw PostException.deleteForbidden();
        }
        // 딸린 행을 벌크 삭제한 뒤 게시글을 지운다(댓글 -> 게시글 순서, FK 제약).
        // 댓글은 comment가 이 이벤트를 받아 같은 트랜잭션에서 지운다(CommentService.onPostDeleting, post는 comment를 모른다).
        // 벌크 삭제 전에 이 트랜잭션에서 댓글 엔티티를 영속성 컨텍스트에 올리지 않는다.
        // 올려 두면 삭제된 게시글을 참조하는 managed 엔티티가 남아 Hibernate 7 flush에서 예외가 날 수 있다(벌크 DELETE는 영속성 컨텍스트를 갱신하지 않음)
        eventPublisher.publishEvent(new PostDeletingEvent(postId));
        postRepository.delete(post);
    }

    /**
     * 탈퇴하면 나만 보기 글을 지운다(같은 트랜잭션). 공개 글과 달리 본인만 보던 내용이고, 남겨도 볼 수 있는 사람이 없다.
     * 순서는 글 삭제와 같다(게시글 행 락 → 댓글 → 게시글). 드문 작업이라 댓글은 글마다 지운다
     */
    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void onUserWithdrawn(UserWithdrawnEvent event) {
        List<Long> postIds = postRepository.lockPrivateIdsByUserId(event.userId());
        if (postIds.isEmpty()) {
            return;
        }
        postIds.forEach(postId -> eventPublisher.publishEvent(new PostDeletingEvent(postId)));
        postRepository.deleteAllByIds(postIds);
    }

    // 보는 회원의 id. 비로그인이면 null(공개 글만 보인다)
    private static Long viewerId() {
        return SecurityUtil.findLoginUserId().orElse(null);
    }

    // 남의 나만 보기 글은 403이 아니라 없는 글과 같은 404다(글이 있다는 것도 알리지 않는다)
    private Post findVisibleForUpdate(Long postId) {
        return postRepository.findByIdForUpdate(postId)
                .filter(post -> post.isVisibleTo(viewerId()))
                .orElseThrow(PostException::notFound);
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
