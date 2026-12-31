package com.yupi.yuaiagent.ticket.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CustomerServiceChatResponse {
    private String chatId;
    private String content;
    /** 知识库无法有效回答时为 true，前端应引导提交工单 */
    private boolean needTicket;
    /** 命中的 Skill 名称，例如 date-plan */
    private String skillName;
    /** 本次是否实际调用了地图 MCP */
    private boolean usedMapMcp;
}
