package com.yupi.yuaiagent.controller;

import cn.hutool.core.util.StrUtil;
import com.yupi.yuaiagent.ticket.CsDeskAuthService;
import com.yupi.yuaiagent.ticket.HumanChatMessage;
import com.yupi.yuaiagent.ticket.HumanChatService;
import com.yupi.yuaiagent.ticket.HumanChatSession;
import com.yupi.yuaiagent.ticket.MailReceiptService;
import com.yupi.yuaiagent.ticket.SupportTicket;
import com.yupi.yuaiagent.ticket.TicketService;
import com.yupi.yuaiagent.ticket.TicketTransferService;
import com.yupi.yuaiagent.ticket.dto.CsDeskLoginRequest;
import com.yupi.yuaiagent.ticket.dto.CsDeskLoginResponse;
import com.yupi.yuaiagent.ticket.dto.HumanChatSendRequest;
import com.yupi.yuaiagent.ticket.dto.TicketDeskActionResponse;
import com.yupi.yuaiagent.ticket.dto.TimeoutReplyRequest;
import jakarta.annotation.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 人工客服工作台接口
 */
@RestController
@RequestMapping("/ai/cs/desk")
public class CsDeskController {

    @Resource
    private CsDeskAuthService csDeskAuthService;

    @Resource
    private TicketService ticketService;

    @Resource
    private HumanChatService humanChatService;

    @Resource
    private TicketTransferService ticketTransferService;

    @Resource
    private MailReceiptService mailReceiptService;

    @PostMapping("/login")
    public CsDeskLoginResponse login(@RequestBody CsDeskLoginRequest request) {
        String token = csDeskAuthService.login(request.getUsername(), request.getPassword());
        if (token == null) {
            return CsDeskLoginResponse.builder()
                    .success(false)
                    .message("客服账号或密码错误")
                    .build();
        }
        return CsDeskLoginResponse.builder()
                .success(true)
                .token(token)
                .agentId(request.getUsername())
                .message("登录成功")
                .build();
    }

    @GetMapping("/tickets")
    public Map<String, Object> listTickets(@RequestHeader(value = "X-Cs-Token", required = false) String token) {
        String agentId = requireAgent(token);
        List<SupportTicket> waiting = ticketService.listWaitingQueue();
        List<SupportTicket> serving = ticketService.listByAssigneeAndStatus(agentId, TicketService.STATUS_SERVING);
        Map<String, Object> result = new HashMap<>();
        result.put("waiting", waiting);
        result.put("special", waiting.stream().filter(item -> TicketService.CATEGORY_SPECIAL.equals(item.getCategory())).toList());
        result.put("normal", waiting.stream().filter(item -> !TicketService.CATEGORY_SPECIAL.equals(item.getCategory())).toList());
        result.put("serving", serving);
        result.put("timeout", ticketService.listByStatus(TicketService.STATUS_WAIT_TIMEOUT));
        result.put("emergency", ticketService.listByStatus(TicketService.STATUS_EMERGENCY));
        result.put("alerts", serving.stream().filter(SupportTicket::isCsReminded).toList());
        return result;
    }

    @PostMapping("/ticket/{ticketId}/claim")
    public TicketDeskActionResponse claim(@PathVariable String ticketId,
                                          @RequestHeader(value = "X-Cs-Token", required = false) String token) {
        String agentId = requireAgent(token);
        SupportTicket ticket = ticketService.getById(ticketId);
        if (ticket == null) {
            return TicketDeskActionResponse.builder().success(false).message("工单不存在").build();
        }
        if (TicketService.STATUS_SERVING.equals(ticket.getStatus()) && StrUtil.equals(ticket.getAssignee(), agentId)) {
            return TicketDeskActionResponse.builder()
                    .success(true)
                    .message("该工单已由你接入")
                    .ticket(ticket)
                    .build();
        }
        boolean emergency = TicketService.STATUS_EMERGENCY.equals(ticket.getStatus());
        String sessionId = emergency && StrUtil.isNotBlank(ticket.getSessionId())
                ? ticket.getSessionId()
                : humanChatService.nextSessionId();
        boolean claimed = ticketService.claim(ticketId, agentId, sessionId);
        if (!claimed) {
            return TicketDeskActionResponse.builder()
                    .success(false)
                    .message("工单已被其他客服接入，或当前不可领取")
                    .build();
        }
        SupportTicket latest = ticketService.getById(ticketId);
        if (emergency) {
            humanChatService.reassignSession(latest, agentId);
            ticketTransferService.markClaimed(ticketId, agentId);
        } else {
            humanChatService.createSession(sessionId, latest, agentId);
        }
        return TicketDeskActionResponse.builder()
                .success(true)
                .message(emergency ? "已接入紧急转接工单" : "已接入工单，开始一对一处理")
                .ticket(latest)
                .build();
    }

    @GetMapping("/ticket/{ticketId}/messages")
    public List<HumanChatMessage> listMessages(@PathVariable String ticketId,
                                               @RequestHeader(value = "X-Cs-Token", required = false) String token) {
        String agentId = requireAgent(token);
        SupportTicket ticket = ticketService.getById(ticketId);
        if (ticket != null && TicketService.STATUS_WAIT_TIMEOUT.equals(ticket.getStatus())) {
            return List.of();
        }
        if (!humanChatService.canAgentAccess(ticket, agentId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "无权查看该工单消息");
        }
        return humanChatService.listMessages(ticket.getSessionId());
    }

    @PostMapping("/ticket/{ticketId}/messages")
    public HumanChatMessage sendMessage(@PathVariable String ticketId,
                                        @RequestHeader(value = "X-Cs-Token", required = false) String token,
                                        @RequestBody HumanChatSendRequest request) {
        String agentId = requireAgent(token);
        SupportTicket ticket = ticketService.getById(ticketId);
        try {
            return humanChatService.sendAgentMessage(ticket, agentId, request.getContent());
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    @PostMapping("/ticket/{ticketId}/complete")
    public TicketDeskActionResponse complete(@PathVariable String ticketId,
                                             @RequestHeader(value = "X-Cs-Token", required = false) String token) {
        String agentId = requireAgent(token);
        SupportTicket ticket = ticketService.getById(ticketId);
        if (ticket == null) {
            return TicketDeskActionResponse.builder().success(false).message("工单不存在").build();
        }
        boolean completed = ticketService.complete(ticketId, agentId);
        if (!completed) {
            return TicketDeskActionResponse.builder().success(false).message("只能完成自己正在处理的工单").build();
        }
        SupportTicket latest = ticketService.getById(ticketId);
        humanChatService.closeSession(latest, "人工客服已结束本次处理。");
        return TicketDeskActionResponse.builder()
                .success(true)
                .message("工单已完成")
                .ticket(latest)
                .build();
    }

    @PostMapping("/ticket/{ticketId}/timeout-reply")
    public TicketDeskActionResponse timeoutReply(@PathVariable String ticketId,
                                                 @RequestHeader(value = "X-Cs-Token", required = false) String token,
                                                 @RequestBody TimeoutReplyRequest request) {
        requireAgent(token);
        SupportTicket ticket = ticketService.getById(ticketId);
        if (ticket == null || !TicketService.STATUS_WAIT_TIMEOUT.equals(ticket.getStatus())) {
            return TicketDeskActionResponse.builder().success(false).message("只能回复等待超时工单").build();
        }
        if (StrUtil.isBlank(request.getContent())) {
            return TicketDeskActionResponse.builder().success(false).message("请填写邮件回复内容").build();
        }
        String mailInfo = mailReceiptService.sendFollowUp(ticket, request.getContent().trim());
        ticketService.completeTimeoutTicket(ticketId);
        SupportTicket latest = ticketService.getById(ticketId);
        latest.setReceiptInfo(mailInfo);
        ticketService.save(latest);
        return TicketDeskActionResponse.builder()
                .success(true)
                .message(mailInfo)
                .ticket(ticketService.getById(ticketId))
                .build();
    }

    @GetMapping(value = "/session/{sessionId}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@PathVariable String sessionId, @RequestParam String token) {
        String agentId = requireAgent(token);
        HumanChatSession session = humanChatService.getSession(sessionId);
        if (session == null || !StrUtil.equals(session.getAgentId(), agentId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "无权订阅该会话");
        }
        return humanChatService.subscribe(sessionId);
    }

    private String requireAgent(String token) {
        String agentId = csDeskAuthService.getAgentId(token);
        if (agentId == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "请先登录客服工作台");
        }
        return agentId;
    }
}
