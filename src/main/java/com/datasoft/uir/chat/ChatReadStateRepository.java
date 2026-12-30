package com.datasoft.uir.chat;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ChatReadStateRepository extends JpaRepository<ChatReadState, ChatReadState.Id> {
}
