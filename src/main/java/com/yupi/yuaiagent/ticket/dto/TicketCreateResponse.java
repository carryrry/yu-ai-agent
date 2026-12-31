package com.yupi.yuaiagent.ticket.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TicketCreateResponse {
    private String ticketId;
    private String status;
    private String receiptInfo;
    private String message;
    private boolean merged;
    private boolean vip;
    private String category;
}
