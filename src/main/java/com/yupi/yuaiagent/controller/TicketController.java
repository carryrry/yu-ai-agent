package com.yupi.yuaiagent.controller;

import cn.hutool.core.util.StrUtil;
import com.yupi.yuaiagent.app.LoveApp;
import com.yupi.yuaiagent.ticket.AppUser;
import com.yupi.yuaiagent.ticket.HumanChatMessage;
import com.yupi.yuaiagent.ticket.HumanChatService;
import com.yupi.yuaiagent.ticket.SupportTicket;
import com.yupi.yuaiagent.ticket.TicketAgentService;
import com.yupi.yuaiagent.ticket.TicketService;
import com.yupi.yuaiagent.ticket.UserAuthService;
import com.yupi.yuaiagent.ticket.dto.CustomerServiceChatRequest;
import com.yupi.yuaiagent.ticket.dto.CustomerServiceChatResponse;
import com.yupi.yuaiagent.ticket.dto.HumanChatSendRequest;
import com.yupi.yuaiagent.ticket.dto.TicketCreateRequest;
import com.yupi.yuaiagent.ticket.dto.TicketCreateResponse;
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

import java.util.List;

/**
 * 客服 + 智能体工单联动接口
 */
@RestController
@RequestMapping("/ai/cs")
public class TicketController {

    @Resource
    private LoveApp loveApp;

    @Resource
    private TicketAgentService ticketAgentService;

    @Resource
    private TicketService ticketService;

    @Resource
    private HumanChatService humanChatService;

    @Resource
    private UserAuthService userAuthService;

    /**
     * 客服问答（RAG）并返回是否需要转工单
     */
    @PostMapping("/chat")
    public CustomerServiceChatResponse chat(@RequestBody CustomerServiceChatRequest request) {
        String chatId = StrUtil.blankToDefault(request.getChatId(), "cs_" + System.currentTimeMillis());
        LoveApp.CustomerServiceReply reply = loveApp.doChatWithRagForCustomerService(request.getMessage(), chatId);
        return CustomerServiceChatResponse.builder()
                .chatId(chatId)
                .content(reply.content())
                .needTicket(reply.needTicket())
                .skillName(reply.skillName())
                .usedMapMcp(reply.usedMapMcp())
                .build();
    }

    /**
     * 提交工单：必须先登录。VIP 以数据库用户字段为准。
     */
    @PostMapping("/ticket")
    public TicketCreateResponse createTicket(@RequestBody TicketCreateRequest request,
                                             @RequestHeader(value = "X-User-Token", required = false) String token) {
        AppUser user = requireUser(token);
        if (StrUtil.isBlank(request.getEmail()) && StrUtil.isBlank(user.getEmail())) {
            return TicketCreateResponse.builder()
                    .message("请填写绑定邮箱，用于接收受理回执")
                    .build();
        }
        if (StrUtil.isBlank(request.getQuestion()) && StrUtil.isBlank(request.getDescription())) {
            return TicketCreateResponse.builder()
                    .message("请填写问题描述")
                    .build();
        }
        TicketAgentService.TicketSubmitResult result = ticketAgentService.submitTicketAndSendReceipt(
                user,
                request.getChatId(),
                request.getQuestion(),
                StrUtil.blankToDefault(request.getDescription(), request.getQuestion()),
                StrUtil.blankToDefault(request.getEmail(), user.getEmail())
        );
        SupportTicket ticket = result.ticket();
        return TicketCreateResponse.builder()
                .ticketId(ticket.getId())
                .status(ticket.getStatus())
                .receiptInfo(ticket.getReceiptInfo())
                .merged(result.merged())
                .vip(ticket.isVip())
                .category(ticket.getCategory())
                .message(result.message())
                .build();
    }

    @GetMapping("/ticket/{ticketId}")
    public SupportTicket getTicket(@PathVariable String ticketId,
                                   @RequestHeader(value = "X-User-Token", required = false) String token,
                                   @RequestParam(required = false) String chatId) {
        AppUser user = requireUser(token);
        SupportTicket ticket = ticketService.getById(ticketId);
        if (ticket == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "工单不存在");
        }
        if (!canUserSee(ticket, user, chatId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "无权查看该工单");
        }
        return ticket;
    }

    @GetMapping("/ticket/{ticketId}/messages")
    public List<HumanChatMessage> listUserMessages(@PathVariable String ticketId,
                                                   @RequestHeader(value = "X-User-Token", required = false) String token,
                                                   @RequestParam(required = false) String chatId) {
        AppUser user = requireUser(token);
        SupportTicket ticket = ticketService.getById(ticketId);
        if (ticket == null || !canUserSee(ticket, user, chatId) || StrUtil.isBlank(ticket.getSessionId())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "人工会话尚未建立");
        }
        return humanChatService.listMessages(ticket.getSessionId());
    }

    @PostMapping("/ticket/{ticketId}/messages")
    public HumanChatMessage sendUserMessage(@PathVariable String ticketId,
                                            @RequestHeader(value = "X-User-Token", required = false) String token,
                                            @RequestBody HumanChatSendRequest request) {
        AppUser user = requireUser(token);
        SupportTicket ticket = ticketService.getById(ticketId);
        try {
            return humanChatService.sendUserMessage(ticket, user.getId(), request.getChatId(), request.getContent());
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    @GetMapping(value = "/session/{sessionId}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter userStream(@PathVariable String sessionId,
                                 @RequestParam String ticketId,
                                 @RequestParam(required = false) String chatId,
                                 @RequestParam String userToken) {
        AppUser user = requireUser(userToken);
        SupportTicket ticket = ticketService.getById(ticketId);
        if (!humanChatService.canUserAccess(ticket, user.getId(), chatId) || !StrUtil.equals(ticket.getSessionId(), sessionId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "无权订阅该会话");
        }
        return humanChatService.subscribe(sessionId);
    }

    private AppUser requireUser(String token) {
        AppUser user = userAuthService.getByToken(token);
        if (user == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "请先登录后再使用人工客服");
        }
        return user;
    }

    private boolean canUserSee(SupportTicket ticket, AppUser user, String chatId) {
        if (StrUtil.equals(ticket.getUserId(), user.getId())) {
            return true;
        }
        return StrUtil.isNotBlank(chatId) && StrUtil.equals(ticket.getChatId(), chatId);
    }
}
