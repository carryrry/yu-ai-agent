package com.yupi.yuaiagent.ticket;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class HumanChatSession {

    private String id;

    private String ticketId;

    private String userChatId;

    private String agentId;

    /** OPEN / CLOSED */
    private String status;

    private String createdAt;

    private String closedAt;
}
