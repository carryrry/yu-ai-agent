package com.yupi.yuaiagent.ticket.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CsDeskLoginResponse {
    private boolean success;
    private String token;
    private String agentId;
    private String message;
}
