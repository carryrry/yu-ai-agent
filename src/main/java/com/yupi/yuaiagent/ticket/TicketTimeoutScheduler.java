package com.yupi.yuaiagent.ticket;

import cn.hutool.core.util.StrUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 三种超时：等待超时、用户未回复、客服未回复后紧急转接。
 */
@Component
@Profile("pgvector")
@Slf4j
@RequiredArgsConstructor
public class TicketTimeoutScheduler {

    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final TicketService ticketService;
    private final HumanChatService humanChatService;
    private final TicketTransferService ticketTransferService;

    @Value("${ticket.timeout.wait-minutes:10}")
    private int waitMinutes;

    @Value("${ticket.timeout.user-prompt-minutes:3}")
    private int userPromptMinutes;

    @Value("${ticket.timeout.user-close-minutes:5}")
    private int userCloseMinutes;

    @Value("${ticket.timeout.agent-remind-minutes:3}")
    private int agentRemindMinutes;

    @Value("${ticket.timeout.agent-transfer-minutes:5}")
    private int agentTransferMinutes;

    @Scheduled(fixedDelay = 15000)
    public void scan() {
        handleWaitTimeout();
        handleServingTimeout();
    }

    private void handleWaitTimeout() {
        List<SupportTicket> waiting = ticketService.listByStatus(TicketService.STATUS_WAITING);
        for (SupportTicket ticket : waiting) {
            String start = StrUtil.blankToDefault(ticket.getWaitStartedAt(), ticket.getCreatedAt());
            if (olderThan(start, waitMinutes) && ticketService.markWaitTimeout(ticket.getId())) {
                log.info("工单等待超时: {}", ticket.getId());
            }
        }
    }

    private void handleServingTimeout() {
        List<SupportTicket> serving = ticketService.listByStatus(TicketService.STATUS_SERVING);
        for (SupportTicket ticket : serving) {
            handleUserIdle(ticket);
            SupportTicket latest = ticketService.getById(ticket.getId());
            if (latest != null && TicketService.STATUS_SERVING.equals(latest.getStatus())) {
                handleAgentIdle(latest);
            }
        }
    }

    private void handleUserIdle(SupportTicket ticket) {
        if (StrUtil.isBlank(ticket.getLastAgentMsgAt())) {
            return;
        }
        if (isAfter(ticket.getLastUserMsgAt(), ticket.getLastAgentMsgAt())) {
            return;
        }
        if (!ticket.isIdlePrompted() && olderThan(ticket.getLastAgentMsgAt(), userPromptMinutes)) {
            if (ticketService.markIdlePrompted(ticket.getId())) {
                humanChatService.appendSystemMessage(ticket, "如还有什么需要帮助的吗？");
                log.info("已提示用户是否还需要帮助: {}", ticket.getId());
            }
        }
        if (olderThan(ticket.getLastAgentMsgAt(), userCloseMinutes)
                && ticketService.markUserIdleClosed(ticket.getId())) {
            SupportTicket latest = ticketService.getById(ticket.getId());
            humanChatService.closeSession(latest, "由于长时间未回复，本次人工服务已自动结束。");
            log.info("用户未回复超时，工单已关闭: {}", ticket.getId());
        }
    }

    private void handleAgentIdle(SupportTicket ticket) {
        String waitFrom = StrUtil.blankToDefault(ticket.getLastUserMsgAt(), ticket.getClaimedAt());
        if (StrUtil.isBlank(waitFrom)) {
            return;
        }
        if (isAfter(ticket.getLastAgentMsgAt(), waitFrom)) {
            return;
        }
        if (!ticket.isCsReminded() && olderThan(waitFrom, agentRemindMinutes) && ticketService.markCsReminded(ticket.getId())) {
            log.info("客服未回复，已催办: {} assignee={}", ticket.getId(), ticket.getAssignee());
        }
        if (olderThan(waitFrom, agentTransferMinutes)
                && ticketService.markEmergency(ticket.getId(), ticket.getAssignee())) {
            ticketTransferService.recordEmergency(ticket.getId(), ticket.getAssignee());
            SupportTicket latest = ticketService.getById(ticket.getId());
            if (latest != null && StrUtil.isNotBlank(latest.getSessionId())) {
                humanChatService.appendSystemMessage(latest, "当前客服繁忙，工单已进入紧急转接，请稍候。");
            }
            log.info("客服长时间未回复，工单转为紧急转接: {}", ticket.getId());
        }
    }

    private boolean olderThan(String time, int minutes) {
        if (StrUtil.isBlank(time)) {
            return false;
        }
        LocalDateTime point = LocalDateTime.parse(time, FORMATTER);
        return !point.plusMinutes(minutes).isAfter(LocalDateTime.now());
    }

    private boolean isAfter(String left, String right) {
        if (StrUtil.isBlank(left) || StrUtil.isBlank(right)) {
            return false;
        }
        return left.compareTo(right) > 0;
    }
}
