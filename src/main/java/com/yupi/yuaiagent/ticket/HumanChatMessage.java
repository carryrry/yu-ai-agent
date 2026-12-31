package com.yupi.yuaiagent.ticket;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class HumanChatMessage {

    private String id;

    private String sessionId;

    private String ticketId;

    /** USER / AGENT / SYSTEM */
    private String senderRole;

    private String senderId;

    private String content;

    private String createdAt;
}
