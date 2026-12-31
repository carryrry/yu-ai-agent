package com.yupi.yuaiagent.ticket.dto;

import lombok.Data;

@Data
public class HumanChatSendRequest {
    private String ticketId;
    private String chatId;
    private String content;
}
