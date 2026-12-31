package com.yupi.yuaiagent.ticket;

import cn.hutool.core.util.IdUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * 紧急转接记录：从哪个客服转到哪个客服
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class TicketTransferService {

    private final JdbcTemplate jdbcTemplate;
    private final TicketService ticketService;

    public void recordEmergency(String ticketId, String fromAgent) {
        jdbcTemplate.update("""
                        INSERT INTO ticket_transfer_log
                        (id, ticket_id, from_agent, to_agent, reason, created_at, claimed_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?)
                        """,
                "F" + IdUtil.getSnowflakeNextIdStr(),
                ticketId,
                fromAgent,
                null,
                "CS_REPLY_TIMEOUT",
                ticketService.now(),
                null
        );
        log.info("工单进入紧急转接: {} from={}", ticketId, fromAgent);
    }

    public void markClaimed(String ticketId, String toAgent) {
        jdbcTemplate.update("""
                        UPDATE ticket_transfer_log
                        SET to_agent = ?, claimed_at = ?
                        WHERE id = (
                          SELECT id FROM ticket_transfer_log
                          WHERE ticket_id = ? AND to_agent IS NULL
                          ORDER BY created_at DESC
                          LIMIT 1
                        )
                        """,
                toAgent,
                ticketService.now(),
                ticketId
        );
    }
}
