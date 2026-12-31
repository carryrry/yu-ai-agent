package com.yupi.yuaiagent.ticket;

import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.IdUtil;
import cn.hutool.json.JSONUtil;
import com.yupi.yuaiagent.constant.FileConstant;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 工单持久化到 PostgreSQL，兼容读取旧的本地 JSON 工单
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class TicketService {

    public static final String STATUS_WAITING = "WAITING";
    public static final String STATUS_SERVING = "SERVING";
    public static final String STATUS_DONE = "DONE";
    public static final String STATUS_CLOSED = "CLOSED";
    public static final String STATUS_WAIT_TIMEOUT = "WAIT_TIMEOUT";
    public static final String STATUS_EMERGENCY = "EMERGENCY";

    public static final String CATEGORY_PENDING = "PENDING";
    public static final String CATEGORY_SPECIAL = "SPECIAL";
    public static final String CATEGORY_NORMAL = "NORMAL";

    private static final String TICKET_DIR = FileConstant.FILE_SAVE_DIR + "/tickets";
    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final JdbcTemplate jdbcTemplate;

    private final RowMapper<SupportTicket> ticketMapper = (rs, rowNum) -> SupportTicket.builder()
            .id(rs.getString("id"))
            .chatId(rs.getString("chat_id"))
            .userId(rs.getString("user_id"))
            .question(rs.getString("question"))
            .description(rs.getString("description"))
            .email(rs.getString("email"))
            .status(rs.getString("status"))
            .createdAt(rs.getString("created_at"))
            .updatedAt(rs.getString("updated_at"))
            .receiptInfo(rs.getString("receipt_info"))
            .assignee(rs.getString("assignee"))
            .sessionId(rs.getString("session_id"))
            .category(rs.getString("category"))
            .categoryReason(rs.getString("category_reason"))
            .vip(rs.getBoolean("vip"))
            .waitStartedAt(rs.getString("wait_started_at"))
            .claimedAt(rs.getString("claimed_at"))
            .lastUserMsgAt(rs.getString("last_user_msg_at"))
            .lastAgentMsgAt(rs.getString("last_agent_msg_at"))
            .idlePrompted(rs.getBoolean("idle_prompted"))
            .csReminded(rs.getBoolean("cs_reminded"))
            .closeReason(rs.getString("close_reason"))
            .mergedInto(rs.getString("merged_into"))
            .build();

    public SupportTicket createTicket(String chatId, String userId, String question, String description, String email, boolean vip) {
        String now = now();
        SupportTicket ticket = SupportTicket.builder()
                .id("T" + IdUtil.getSnowflakeNextIdStr())
                .chatId(chatId)
                .userId(userId)
                .question(question)
                .description(description)
                .email(email)
                .status(STATUS_WAITING)
                .createdAt(now)
                .updatedAt(now)
                .category(CATEGORY_PENDING)
                .vip(vip)
                .waitStartedAt(now)
                .build();
        save(ticket);
        log.info("工单已创建: {} userId={} vip={}", ticket.getId(), userId, vip);
        return ticket;
    }

    public SupportTicket getById(String ticketId) {
        List<SupportTicket> list = jdbcTemplate.query(
                "SELECT * FROM support_ticket WHERE id = ?",
                ticketMapper,
                ticketId
        );
        if (!list.isEmpty()) {
            return list.get(0);
        }
        return readLegacyFile(ticketId);
    }

    public SupportTicket findOpenTicketByUserId(String userId) {
        List<SupportTicket> list = jdbcTemplate.query("""
                        SELECT * FROM support_ticket
                        WHERE user_id = ? AND status IN (?, ?, ?)
                        ORDER BY created_at DESC
                        """,
                ticketMapper,
                userId,
                STATUS_WAITING,
                STATUS_SERVING,
                STATUS_EMERGENCY
        );
        return list.isEmpty() ? null : list.get(0);
    }

    public void save(SupportTicket ticket) {
        ticket.setUpdatedAt(now());
        jdbcTemplate.update("""
                        INSERT INTO support_ticket
                        (id, chat_id, user_id, question, description, email, status, created_at, updated_at, receipt_info,
                         assignee, session_id, category, category_reason, vip, wait_started_at, claimed_at,
                         last_user_msg_at, last_agent_msg_at, idle_prompted, cs_reminded, close_reason, merged_into)
                        VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        ON CONFLICT (id) DO UPDATE SET
                          chat_id = EXCLUDED.chat_id,
                          user_id = EXCLUDED.user_id,
                          question = EXCLUDED.question,
                          description = EXCLUDED.description,
                          email = EXCLUDED.email,
                          status = EXCLUDED.status,
                          updated_at = EXCLUDED.updated_at,
                          receipt_info = EXCLUDED.receipt_info,
                          assignee = EXCLUDED.assignee,
                          session_id = EXCLUDED.session_id,
                          category = EXCLUDED.category,
                          category_reason = EXCLUDED.category_reason,
                          vip = EXCLUDED.vip,
                          wait_started_at = EXCLUDED.wait_started_at,
                          claimed_at = EXCLUDED.claimed_at,
                          last_user_msg_at = EXCLUDED.last_user_msg_at,
                          last_agent_msg_at = EXCLUDED.last_agent_msg_at,
                          idle_prompted = EXCLUDED.idle_prompted,
                          cs_reminded = EXCLUDED.cs_reminded,
                          close_reason = EXCLUDED.close_reason,
                          merged_into = EXCLUDED.merged_into
                        """,
                ticket.getId(),
                ticket.getChatId(),
                ticket.getUserId(),
                ticket.getQuestion(),
                ticket.getDescription(),
                ticket.getEmail(),
                ticket.getStatus(),
                ticket.getCreatedAt(),
                ticket.getUpdatedAt(),
                ticket.getReceiptInfo(),
                ticket.getAssignee(),
                ticket.getSessionId(),
                ticket.getCategory(),
                ticket.getCategoryReason(),
                ticket.isVip(),
                ticket.getWaitStartedAt(),
                ticket.getClaimedAt(),
                ticket.getLastUserMsgAt(),
                ticket.getLastAgentMsgAt(),
                ticket.isIdlePrompted(),
                ticket.isCsReminded(),
                ticket.getCloseReason(),
                ticket.getMergedInto()
        );
    }

    public List<SupportTicket> listWaitingQueue() {
        return jdbcTemplate.query("""
                        SELECT * FROM support_ticket
                        WHERE status = ?
                        ORDER BY CASE WHEN category = 'SPECIAL' THEN 0 ELSE 1 END,
                                 vip DESC,
                                 COALESCE(wait_started_at, created_at) ASC
                        """,
                ticketMapper,
                STATUS_WAITING
        );
    }

    public List<SupportTicket> listByStatus(String status) {
        return jdbcTemplate.query(
                "SELECT * FROM support_ticket WHERE status = ? ORDER BY created_at ASC",
                ticketMapper,
                status
        );
    }

    public List<SupportTicket> listByAssigneeAndStatus(String assignee, String status) {
        return jdbcTemplate.query(
                "SELECT * FROM support_ticket WHERE assignee = ? AND status = ? ORDER BY updated_at DESC",
                ticketMapper,
                assignee,
                status
        );
    }

    /**
     * 互斥领取：WAITING 或 EMERGENCY 才能被接入
     */
    public boolean claim(String ticketId, String assignee, String sessionId) {
        int updated = jdbcTemplate.update("""
                        UPDATE support_ticket
                        SET status = ?, assignee = ?, session_id = ?, claimed_at = ?, cs_reminded = FALSE, updated_at = ?
                        WHERE id = ? AND status IN (?, ?)
                        """,
                STATUS_SERVING,
                assignee,
                sessionId,
                now(),
                now(),
                ticketId,
                STATUS_WAITING,
                STATUS_EMERGENCY
        );
        return updated == 1;
    }

    public boolean complete(String ticketId, String assignee) {
        int updated = jdbcTemplate.update("""
                        UPDATE support_ticket
                        SET status = ?, close_reason = ?, updated_at = ?
                        WHERE id = ? AND status = ? AND assignee = ?
                        """,
                STATUS_DONE,
                "AGENT_COMPLETE",
                now(),
                ticketId,
                STATUS_SERVING,
                assignee
        );
        return updated == 1;
    }

    public boolean closeByStatus(String ticketId, String fromStatus, String toStatus, String closeReason) {
        int updated = jdbcTemplate.update("""
                        UPDATE support_ticket
                        SET status = ?, close_reason = ?, assignee = CASE WHEN ? = ? THEN assignee ELSE NULL END, updated_at = ?
                        WHERE id = ? AND status = ?
                        """,
                toStatus,
                closeReason,
                toStatus,
                STATUS_WAIT_TIMEOUT,
                now(),
                ticketId,
                fromStatus
        );
        return updated == 1;
    }

    public boolean markWaitTimeout(String ticketId) {
        return closeByStatus(ticketId, STATUS_WAITING, STATUS_WAIT_TIMEOUT, "WAIT_TIMEOUT");
    }

    public boolean markUserIdleClosed(String ticketId) {
        return closeByStatus(ticketId, STATUS_SERVING, STATUS_CLOSED, "USER_IDLE");
    }

    public boolean markIdlePrompted(String ticketId) {
        int updated = jdbcTemplate.update("""
                        UPDATE support_ticket
                        SET idle_prompted = TRUE, updated_at = ?
                        WHERE id = ? AND status = ? AND idle_prompted = FALSE
                        """,
                now(),
                ticketId,
                STATUS_SERVING
        );
        return updated == 1;
    }

    public boolean markCsReminded(String ticketId) {
        int updated = jdbcTemplate.update("""
                        UPDATE support_ticket
                        SET cs_reminded = TRUE, updated_at = ?
                        WHERE id = ? AND status = ? AND cs_reminded = FALSE
                        """,
                now(),
                ticketId,
                STATUS_SERVING
        );
        return updated == 1;
    }

    public boolean markEmergency(String ticketId, String fromAgent) {
        int updated = jdbcTemplate.update("""
                        UPDATE support_ticket
                        SET status = ?, assignee = NULL, cs_reminded = FALSE, updated_at = ?
                        WHERE id = ? AND status = ? AND assignee = ?
                        """,
                STATUS_EMERGENCY,
                now(),
                ticketId,
                STATUS_SERVING,
                fromAgent
        );
        return updated == 1;
    }

    public boolean completeTimeoutTicket(String ticketId) {
        int updated = jdbcTemplate.update("""
                        UPDATE support_ticket
                        SET status = ?, close_reason = ?, updated_at = ?
                        WHERE id = ? AND status = ?
                        """,
                STATUS_DONE,
                "TIMEOUT_EMAIL_REPLIED",
                now(),
                ticketId,
                STATUS_WAIT_TIMEOUT
        );
        return updated == 1;
    }

    public void appendDescription(String ticketId, String extra) {
        SupportTicket ticket = getById(ticketId);
        if (ticket == null) {
            return;
        }
        String merged = (ticket.getDescription() == null ? "" : ticket.getDescription())
                + "\n【用户补充】" + extra;
        ticket.setDescription(merged.trim());
        save(ticket);
    }

    public void updateCategory(String ticketId, String category, String reason) {
        jdbcTemplate.update(
                "UPDATE support_ticket SET category = ?, category_reason = ?, updated_at = ? WHERE id = ?",
                category,
                reason,
                now(),
                ticketId
        );
    }

    public void touchUserMessage(String ticketId) {
        jdbcTemplate.update("""
                        UPDATE support_ticket
                        SET last_user_msg_at = ?, idle_prompted = FALSE, updated_at = ?
                        WHERE id = ?
                        """,
                now(),
                now(),
                ticketId
        );
    }

    public void touchAgentMessage(String ticketId) {
        jdbcTemplate.update("""
                        UPDATE support_ticket
                        SET last_agent_msg_at = ?, cs_reminded = FALSE, idle_prompted = FALSE, updated_at = ?
                        WHERE id = ?
                        """,
                now(),
                now(),
                ticketId
        );
    }

    public String now() {
        return LocalDateTime.now().format(FORMATTER);
    }

    private SupportTicket readLegacyFile(String ticketId) {
        String path = TICKET_DIR + "/" + ticketId + ".json";
        if (!FileUtil.exist(path)) {
            return null;
        }
        return JSONUtil.toBean(FileUtil.readString(path, StandardCharsets.UTF_8), SupportTicket.class);
    }
}
