package com.devterse.terselog.api.chat.service;

import com.devterse.terselog.api.common.time.UtcTime;
import com.devterse.terselog.api.chat.repository.ChatMemberRepository;
import com.devterse.terselog.api.user.event.UserWithdrawnEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;


/**
 * 회원이 탈퇴하면 참여 중인 채팅방에서 모두 나가게 한다.
 * 탈퇴 트랜잭션 안에서 동기로 실행해(MANDATORY: 트랜잭션 밖 호출은 실패) 퇴장에 실패하면 탈퇴도 롤백된다.
 */
@Component
@RequiredArgsConstructor
public class ChatMemberWithdrawalListener {

    private final ChatMemberRepository chatMemberRepository;

    @EventListener
    @Transactional(propagation = Propagation.MANDATORY)
    public void onUserWithdrawn(UserWithdrawnEvent event) {
        chatMemberRepository.deactivateAllByUserId(event.userId(), UtcTime.now());
    }
}
