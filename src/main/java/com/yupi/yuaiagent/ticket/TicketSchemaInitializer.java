package com.yupi.yuaiagent.ticket;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * 工单、人工会话、聊天记录、用户表初始化
 */
@Component
@Profile("pgvector")
@Slf4j
@RequiredArgsConstructor
public class TicketSchemaInitializer {

    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final JdbcTemplate jdbcTemplate;

    @PostConstruct
    public void init() {
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS app_user (
                    id VARCHAR(64) PRIMARY KEY,
                    username VARCHAR(64) NOT NULL UNIQUE,
                    password_hash VARCHAR(128) NOT NULL,
                    email VARCHAR(255),
                    vip BOOLEAN NOT NULL DEFAULT FALSE,
                    created_at VARCHAR(32)
                )
                """);
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS support_ticket (
                    id VARCHAR(64) PRIMARY KEY,
                    chat_id VARCHAR(64),
                    question TEXT,
                    description TEXT,
                    email VARCHAR(255),
                    status VARCHAR(32) NOT NULL,
                    created_at VARCHAR(32),
                    updated_at VARCHAR(32),
                    receipt_info TEXT,
                    assignee VARCHAR(64),
                    session_id VARCHAR(64)
                )
                """);
        addTicketColumn("user_id VARCHAR(64)");
        addTicketColumn("category VARCHAR(32)");
        addTicketColumn("category_reason TEXT");
        addTicketColumn("vip BOOLEAN NOT NULL DEFAULT FALSE");
        addTicketColumn("wait_started_at VARCHAR(32)");
        addTicketColumn("claimed_at VARCHAR(32)");
        addTicketColumn("last_user_msg_at VARCHAR(32)");
        addTicketColumn("last_agent_msg_at VARCHAR(32)");
        addTicketColumn("idle_prompted BOOLEAN NOT NULL DEFAULT FALSE");
        addTicketColumn("cs_reminded BOOLEAN NOT NULL DEFAULT FALSE");
        addTicketColumn("close_reason VARCHAR(64)");
        addTicketColumn("merged_into VARCHAR(64)");
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS human_chat_session (
                    id VARCHAR(64) PRIMARY KEY,
                    ticket_id VARCHAR(64) NOT NULL,
                    user_chat_id VARCHAR(64),
                    agent_id VARCHAR(64),
                    status VARCHAR(32) NOT NULL,
                    created_at VARCHAR(32),
                    closed_at VARCHAR(32)
                )
                """);
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS human_chat_message (
                    id VARCHAR(64) PRIMARY KEY,
                    session_id VARCHAR(64) NOT NULL,
                    ticket_id VARCHAR(64) NOT NULL,
                    sender_role VARCHAR(16) NOT NULL,
                    sender_id VARCHAR(64),
                    content TEXT NOT NULL,
                    created_at VARCHAR(32)
                )
                """);
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS ticket_transfer_log (
                    id VARCHAR(64) PRIMARY KEY,
                    ticket_id VARCHAR(64) NOT NULL,
                    from_agent VARCHAR(64),
                    to_agent VARCHAR(64),
                    reason VARCHAR(64),
                    created_at VARCHAR(32),
                    claimed_at VARCHAR(32)
                )
                """);
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_support_ticket_status ON support_ticket(status)");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_support_ticket_user ON support_ticket(user_id, status)");
        jdbcTemplate.execute("CREATE INDEX IF NOT EXISTS idx_human_chat_message_session ON human_chat_message(session_id, created_at)");
        seedUser("U_USER1", "user1", "user123", "user1@example.com", false);
        seedUser("U_VIP1", "vip1", "vip123", "vip1@example.com", true);
        log.info("已确保客服用户、工单与人工会话表存在");
    }

    private void addTicketColumn(String columnDef) {
        jdbcTemplate.execute("ALTER TABLE support_ticket ADD COLUMN IF NOT EXISTS " + columnDef);
    }

    private void seedUser(String id, String username, String password, String email, boolean vip) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM app_user WHERE username = ?",
                Integer.class,
                username
        );
        if (count != null && count > 0) {
            return;
        }
        jdbcTemplate.update(
                "INSERT INTO app_user (id, username, password_hash, email, vip, created_at) VALUES (?, ?, ?, ?, ?, ?)",
                id,
                username,
                UserAuthService.hash(password),
                email,
                vip,
                LocalDateTime.now().format(FORMATTER)
        );
        log.info("已预置人工客服用户: {} vip={}", username, vip);
    }
}
