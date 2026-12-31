package com.devterse.terselog.api.post.service;

import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.board.exception.BoardException;
import com.devterse.terselog.api.board.repository.BoardRepository;
import com.devterse.terselog.api.common.security.SecurityUtil;
import com.devterse.terselog.api.post.dto.request.PostDraftSave;
import com.devterse.terselog.api.post.dto.response.PostDraftResponse;
import com.devterse.terselog.api.post.dto.response.PostDraftSummaryResponse;
import com.devterse.terselog.api.post.entity.PostDraft;
import com.devterse.terselog.api.post.exception.PostException;
import com.devterse.terselog.api.post.repository.PostDraftRepository;
import com.devterse.terselog.api.user.event.UserWithdrawnEvent;
import com.devterse.terselog.api.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** 임시저장(docs/post.md "임시저장"). 모두 로그인한 본인의 것만 다룬다. 게시하면 {@link PostService#save}가 지운다 */
@Service
@RequiredArgsConstructor
public class PostDraftService {

    private final PostDraftRepository postDraftRepository;
    private final BoardRepository boardRepository;
    private final UserRepository userRepository;

    @Transactional(readOnly = true)
    public List<PostDraftSummaryResponse> getList() {
        return postDraftRepository.findSummaries(SecurityUtil.getLoginUserId());
    }

    @Transactional(readOnly = true)
    public PostDraftResponse get(Long draftId) {
        return new PostDraftResponse(findMine(draftId));
    }

    // 개수 확인과 저장 사이를 잠그지 않는다. 동시에 저장하면 한도를 조금 넘을 수 있지만 용량을 막는 목적에는 충분하다
    @Transactional
    public Long save(PostDraftSave request) {
        Long userId = SecurityUtil.getLoginUserId();
        if (postDraftRepository.countByUserId(userId) >= PostDraft.MAX_PER_USER) {
            throw PostException.draftLimitExceeded();
        }
        return postDraftRepository.save(PostDraft.builder()
                .title(request.getTitle())
                .content(request.getContent())
                .board(findBoard(request.getBoardId()))
                .user(userRepository.getReferenceById(userId))
                .visibility(request.getVisibility())
                .build()).getId();
    }

    @Transactional
    public void edit(Long draftId, PostDraftSave request) {
        findMine(draftId).edit(request.getTitle(), request.getContent(), findBoard(request.getBoardId()), request.getVisibility());
    }

    @Transactional
    public void delete(Long draftId) {
        if (postDraftRepository.deleteMine(draftId, SecurityUtil.getLoginUserId()) == 0) {
            throw PostException.draftNotFound();
        }
    }

    /** 탈퇴하면 임시저장도 지운다(같은 트랜잭션). 공개된 글과 달리 본인만 보던 내용이라 남기지 않는다 */
    @EventListener
    public void onUserWithdrawn(UserWithdrawnEvent event) {
        postDraftRepository.deleteAllByUserId(event.userId());
    }

    private PostDraft findMine(Long draftId) {
        return postDraftRepository.findByIdAndUserId(draftId, SecurityUtil.getLoginUserId())
                .orElseThrow(PostException::draftNotFound);
    }

    // 글쓰기 권한은 게시할 때 확인한다
    private Board findBoard(Long boardId) {
        return boardId == null ? null : boardRepository.findById(boardId).orElseThrow(BoardException::notFound);
    }
}
