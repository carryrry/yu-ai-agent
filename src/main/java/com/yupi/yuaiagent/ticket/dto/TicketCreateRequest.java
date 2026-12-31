package com.yupi.yuaiagent.ticket.dto;

import lombok.Data;

@Data
public class TicketCreateRequest {
    private String chatId;
    private String question;
    private String description;
    /** 用户绑定邮箱 */
    private String email;
}
