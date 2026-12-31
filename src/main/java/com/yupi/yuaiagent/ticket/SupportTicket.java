package com.yupi.yuaiagent.ticket;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 客服转人工处理后的支持工单
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SupportTicket {

    private String id;

    private String chatId;

    private String userId;

    /** 用户原始问题 */
    private String question;

    /** 工单补充说明 */
    private String description;

    /** 用户绑定邮箱 */
    private String email;

    /** WAITING / SERVING / DONE / CLOSED / WAIT_TIMEOUT / EMERGENCY */
    private String status;

    private String createdAt;

    private String updatedAt;

    /** 回执发送结果说明 */
    private String receiptInfo;

    /** 当前接入的客服账号 */
    private String assignee;

    /** 一对一人工会话 ID */
    private String sessionId;

    /** SPECIAL / NORMAL / PENDING */
    private String category;

    private String categoryReason;

    private boolean vip;

    /** 首次进入排队的时间，合并工单时保持不变 */
    private String waitStartedAt;

    private String claimedAt;

    private String lastUserMsgAt;

    private String lastAgentMsgAt;

    private boolean idlePrompted;

    private boolean csReminded;

    private String closeReason;

    private String mergedInto;
}
