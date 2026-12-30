package com.datasoft.uir.chat;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ChatMentionRepository extends JpaRepository<ChatMention, ChatMention.Id> {
}
