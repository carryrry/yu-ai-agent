package com.yupi.yuaiagent.ticket;

import cn.hutool.core.util.StrUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.concurrent.CompletableFuture;

/**
 * 客服转交后的智能体办事入口：合并重复工单、创建工单、发送受理回执、异步分类。
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class TicketAgentService {

    private final TicketService ticketService;
    private final MailReceiptService mailReceiptService;
    private final TicketClassifyService ticketClassifyService;
    private final HumanChatService humanChatService;

    public TicketSubmitResult submitTicketAndSendReceipt(AppUser user, String chatId, String question, String description, String email) {
        String resolvedEmail = StrUtil.blankToDefault(email, user.getEmail());
        SupportTicket openTicket = ticketService.findOpenTicketByUserId(user.getId());
        if (openTicket != null) {
            return mergeIntoOpenTicket(openTicket, question, description);
        }
        SupportTicket ticket = ticketService.createTicket(
                chatId,
                user.getId(),
                question,
                description,
                resolvedEmail,
                user.isVip()
        );
        String receiptInfo = mailReceiptService.sendAcceptedReceipt(ticket);
        ticket.setReceiptInfo(receiptInfo);
        ticket.setStatus(TicketService.STATUS_WAITING);
        ticketService.save(ticket);
        CompletableFuture.runAsync(() -> ticketClassifyService.classifyAndSave(ticket.getId()));
        log.info("工单已受理并等待人工接入: {} -> {}", ticket.getId(), receiptInfo);
        return new TicketSubmitResult(ticketService.getById(ticket.getId()), false, "工单已提交，已发送「已受理」回执，正在等待人工客服接入");
    }

    private TicketSubmitResult mergeIntoOpenTicket(SupportTicket openTicket, String question, String description) {
        String extra = StrUtil.blankToDefault(description, question);
        if (TicketService.STATUS_WAITING.equals(openTicket.getStatus())) {
            ticketService.appendDescription(openTicket.getId(), extra);
            SupportTicket latest = ticketService.getById(openTicket.getId());
            log.info("重复工单已合并到排队工单: {} -> {}", openTicket.getId(), openTicket.getUserId());
            return new TicketSubmitResult(latest, true, "检测到您已有未完成工单，本次问题已合并到原工单，请继续等待人工接入");
        }
        ticketService.appendDescription(openTicket.getId(), extra);
        if (StrUtil.isNotBlank(openTicket.getSessionId())
                && TicketService.STATUS_SERVING.equals(openTicket.getStatus())) {
            humanChatService.sendUserMessage(ticketService.getById(openTicket.getId()), openTicket.getUserId(), openTicket.getChatId(), extra);
        }
        SupportTicket latest = ticketService.getById(openTicket.getId());
        log.info("重复工单已合并到处理中工单: {}", openTicket.getId());
        return new TicketSubmitResult(latest, true, "检测到您已有处理中工单，本次补充已同步给当前客服");
    }

    public record TicketSubmitResult(SupportTicket ticket, boolean merged, String message) {
    }
}
