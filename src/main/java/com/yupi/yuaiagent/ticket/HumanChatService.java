package com.yupi.yuaiagent.ticket;

import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 人工一对一会话：消息落库，并通过 SSE 推送给用户和客服
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class HumanChatService {

    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final JdbcTemplate jdbcTemplate;
    private final TicketService ticketService;

    private final Map<String, CopyOnWriteArrayList<SseEmitter>> sessionEmitters = new ConcurrentHashMap<>();

    private final RowMapper<HumanChatSession> sessionMapper = (rs, rowNum) -> HumanChatSession.builder()
            .id(rs.getString("id"))
            .ticketId(rs.getString("ticket_id"))
            .userChatId(rs.getString("user_chat_id"))
            .agentId(rs.getString("agent_id"))
            .status(rs.getString("status"))
            .createdAt(rs.getString("created_at"))
            .closedAt(rs.getString("closed_at"))
            .build();

    private final RowMapper<HumanChatMessage> messageMapper = (rs, rowNum) -> HumanChatMessage.builder()
            .id(rs.getString("id"))
            .sessionId(rs.getString("session_id"))
            .ticketId(rs.getString("ticket_id"))
            .senderRole(rs.getString("sender_role"))
            .senderId(rs.getString("sender_id"))
            .content(rs.getString("content"))
            .createdAt(rs.getString("created_at"))
            .build();

    public String nextSessionId() {
        return "S" + IdUtil.getSnowflakeNextIdStr();
    }

    public HumanChatSession createSession(String sessionId, SupportTicket ticket, String agentId) {
        HumanChatSession session = HumanChatSession.builder()
                .id(sessionId)
                .ticketId(ticket.getId())
                .userChatId(ticket.getChatId())
                .agentId(agentId)
                .status("OPEN")
                .createdAt(now())
                .build();
        jdbcTemplate.update("""
                        INSERT INTO human_chat_session
                        (id, ticket_id, user_chat_id, agent_id, status, created_at, closed_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?)
                        """,
                session.getId(),
                session.getTicketId(),
                session.getUserChatId(),
                session.getAgentId(),
                session.getStatus(),
                session.getCreatedAt(),
                session.getClosedAt()
        );
        appendSystemMessage(session, "人工客服已接入，开始一对一处理。");
        return session;
    }

    public void reassignSession(SupportTicket ticket, String newAgentId) {
        if (ticket == null || StrUtil.isBlank(ticket.getSessionId())) {
            return;
        }
        jdbcTemplate.update(
                "UPDATE human_chat_session SET agent_id = ?, status = ?, closed_at = NULL WHERE id = ?",
                newAgentId,
                "OPEN",
                ticket.getSessionId()
        );
        HumanChatSession session = getSession(ticket.getSessionId());
        if (session != null) {
            appendSystemMessage(session, "当前客服繁忙，已为您紧急转接，请继续沟通。");
        }
    }

    public HumanChatSession getSession(String sessionId) {
        List<HumanChatSession> list = jdbcTemplate.query(
                "SELECT * FROM human_chat_session WHERE id = ?",
                sessionMapper,
                sessionId
        );
        return list.isEmpty() ? null : list.get(0);
    }

    public List<HumanChatMessage> listMessages(String sessionId) {
        return jdbcTemplate.query(
                "SELECT * FROM human_chat_message WHERE session_id = ? ORDER BY created_at ASC, id ASC",
                messageMapper,
                sessionId
        );
    }

    public HumanChatMessage sendUserMessage(SupportTicket ticket, String userId, String chatId, String content) {
        validateServingTicket(ticket, userId, chatId, null);
        HumanChatMessage message = appendMessage(ticket.getSessionId(), ticket.getId(), "USER", userId, content);
        ticketService.touchUserMessage(ticket.getId());
        return message;
    }

    public HumanChatMessage sendAgentMessage(SupportTicket ticket, String agentId, String content) {
        validateServingTicket(ticket, null, null, agentId);
        HumanChatMessage message = appendMessage(ticket.getSessionId(), ticket.getId(), "AGENT", agentId, content);
        ticketService.touchAgentMessage(ticket.getId());
        return message;
    }

    public HumanChatMessage appendSystemMessage(SupportTicket ticket, String content) {
        HumanChatSession session = getSession(ticket.getSessionId());
        if (session == null) {
            throw new IllegalArgumentException("人工会话尚未建立");
        }
        return appendSystemMessage(session, content);
    }

    public void closeSession(SupportTicket ticket, String reasonMessage) {
        if (ticket == null || StrUtil.isBlank(ticket.getSessionId())) {
            return;
        }
        HumanChatSession session = getSession(ticket.getSessionId());
        if (session == null) {
            return;
        }
        jdbcTemplate.update(
                "UPDATE human_chat_session SET status = ?, closed_at = ? WHERE id = ?",
                "CLOSED",
                now(),
                session.getId()
        );
        appendSystemMessage(session, StrUtil.blankToDefault(reasonMessage, "人工客服已结束本次处理。"));
        completeEmitters(session.getId());
    }

    public SseEmitter subscribe(String sessionId) {
        SseEmitter emitter = new SseEmitter(0L);
        sessionEmitters.computeIfAbsent(sessionId, key -> new CopyOnWriteArrayList<>()).add(emitter);
        emitter.onCompletion(() -> removeEmitter(sessionId, emitter));
        emitter.onTimeout(() -> removeEmitter(sessionId, emitter));
        emitter.onError(ex -> removeEmitter(sessionId, emitter));
        try {
            emitter.send(SseEmitter.event().name("ready").data("connected"));
        } catch (IOException e) {
            removeEmitter(sessionId, emitter);
        }
        return emitter;
    }

    public boolean canUserAccess(SupportTicket ticket, String userId, String chatId) {
        if (ticket == null || StrUtil.isBlank(ticket.getSessionId())) {
            return false;
        }
        if (StrUtil.isNotBlank(userId) && StrUtil.equals(ticket.getUserId(), userId)) {
            return true;
        }
        return StrUtil.equals(ticket.getChatId(), chatId);
    }

    public boolean canAgentAccess(SupportTicket ticket, String agentId) {
        return ticket != null
                && StrUtil.equals(ticket.getAssignee(), agentId)
                && StrUtil.isNotBlank(ticket.getSessionId());
    }

    private void validateServingTicket(SupportTicket ticket, String userId, String chatId, String agentId) {
        if (ticket == null) {
            throw new IllegalArgumentException("工单不存在");
        }
        if (!TicketService.STATUS_SERVING.equals(ticket.getStatus())) {
            throw new IllegalArgumentException("当前工单未处于人工处理中");
        }
        if (userId != null && !StrUtil.equals(ticket.getUserId(), userId)
                && (chatId == null || !StrUtil.equals(ticket.getChatId(), chatId))) {
            throw new IllegalArgumentException("无权访问该工单会话");
        }
        if (agentId != null && !StrUtil.equals(ticket.getAssignee(), agentId)) {
            throw new IllegalArgumentException("该工单不属于当前客服");
        }
        if (StrUtil.isBlank(ticket.getSessionId())) {
            throw new IllegalArgumentException("人工会话尚未建立");
        }
    }

    private HumanChatMessage appendSystemMessage(HumanChatSession session, String content) {
        return appendMessage(session.getId(), session.getTicketId(), "SYSTEM", "system", content);
    }

    private HumanChatMessage appendMessage(String sessionId, String ticketId, String role, String senderId, String content) {
        if (StrUtil.isBlank(content)) {
            throw new IllegalArgumentException("消息内容不能为空");
        }
        HumanChatMessage message = HumanChatMessage.builder()
                .id("M" + IdUtil.getSnowflakeNextIdStr())
                .sessionId(sessionId)
                .ticketId(ticketId)
                .senderRole(role)
                .senderId(senderId)
                .content(content.trim())
                .createdAt(now())
                .build();
        jdbcTemplate.update("""
                        INSERT INTO human_chat_message
                        (id, session_id, ticket_id, sender_role, sender_id, content, created_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?)
                        """,
                message.getId(),
                message.getSessionId(),
                message.getTicketId(),
                message.getSenderRole(),
                message.getSenderId(),
                message.getContent(),
                message.getCreatedAt()
        );
        broadcast(sessionId, message);
        return message;
    }

    private void broadcast(String sessionId, HumanChatMessage message) {
        CopyOnWriteArrayList<SseEmitter> emitters = sessionEmitters.get(sessionId);
        if (emitters == null || emitters.isEmpty()) {
            return;
        }
        String payload = JSONUtil.toJsonStr(message);
        for (SseEmitter emitter : emitters) {
            try {
                emitter.send(SseEmitter.event().name("message").data(payload));
            } catch (Exception e) {
                removeEmitter(sessionId, emitter);
            }
        }
    }

    private void completeEmitters(String sessionId) {
        CopyOnWriteArrayList<SseEmitter> emitters = sessionEmitters.remove(sessionId);
        if (emitters == null) {
            return;
        }
        for (SseEmitter emitter : emitters) {
            try {
                emitter.send(SseEmitter.event().name("closed").data("DONE"));
                emitter.complete();
            } catch (Exception ignored) {
                emitter.complete();
            }
        }
    }

    private void removeEmitter(String sessionId, SseEmitter emitter) {
        CopyOnWriteArrayList<SseEmitter> emitters = sessionEmitters.get(sessionId);
        if (emitters != null) {
            emitters.remove(emitter);
        }
    }

    private String now() {
        return LocalDateTime.now().format(FORMATTER);
    }
}
