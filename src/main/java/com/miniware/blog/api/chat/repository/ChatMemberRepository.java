package com.miniware.blog.api.chat.repository;

import com.miniware.blog.api.chat.entity.ChatMember;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ChatMemberRepository extends JpaRepository<ChatMember, Long>, ChatMemberRepositoryCustom {

}
