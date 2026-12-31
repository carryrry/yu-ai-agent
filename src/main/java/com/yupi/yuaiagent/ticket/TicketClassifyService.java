package com.yupi.yuaiagent.ticket;

import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

/**
 * 用工单问题和补充说明做分类。大模型失败时回落到关键词规则。
 */
@Service
@Slf4j
public class TicketClassifyService {

    private static final String[] SPECIAL_KEYWORDS = {
            "退款", "退费", "退会员", "投诉", "扣费", "盗号", "被盗", "支付失败", "无法支付",
            "无法登录", "会员费", "紧急", "故障", "重复扣款", "账号异常"
    };

    private final ChatClient chatClient;
    private final TicketService ticketService;

    public TicketClassifyService(@Qualifier("ollamaChatModel") ChatModel ollamaChatModel,
                                 TicketService ticketService) {
        this.chatClient = ChatClient.builder(ollamaChatModel).build();
        this.ticketService = ticketService;
    }

    public void classifyAndSave(String ticketId) {
        SupportTicket ticket = ticketService.getById(ticketId);
        if (ticket == null) {
            return;
        }
        ClassifyResult result = classify(ticket.getQuestion(), ticket.getDescription());
        ticketService.updateCategory(ticketId, result.category(), result.reason());
        log.info("工单分类完成: {} -> {} ({})", ticketId, result.category(), result.reason());
    }

    public ClassifyResult classify(String question, String description) {
        String text = StrUtil.blankToDefault(question, "") + "\n" + StrUtil.blankToDefault(description, "");
        try {
            String raw = chatClient.prompt()
                    .system("""
                            你是客服工单分类器。只输出 JSON，不要输出其他文字。
                            分类只能是 SPECIAL 或 NORMAL。
                            SPECIAL：退款、扣费、投诉、账号异常、支付失败、无法登录等需要优先处理的问题。
                            NORMAL：普通咨询、一般使用问题。
                            输出格式：{"category":"SPECIAL","reason":"简短中文理由"}
                            """)
                    .user(text)
                    .call()
                    .content();
            JSONObject json = JSONUtil.parseObj(extractJson(raw));
            String category = StrUtil.blankToDefault(json.getStr("category"), "").toUpperCase();
            String reason = StrUtil.blankToDefault(json.getStr("reason"), "大模型分类");
            if (TicketService.CATEGORY_SPECIAL.equals(category) || TicketService.CATEGORY_NORMAL.equals(category)) {
                return new ClassifyResult(category, reason);
            }
        } catch (Exception e) {
            log.warn("大模型工单分类失败，改用关键词规则: {}", e.getMessage());
        }
        return fallback(text);
    }

    private ClassifyResult fallback(String text) {
        for (String keyword : SPECIAL_KEYWORDS) {
            if (StrUtil.contains(text, keyword)) {
                return new ClassifyResult(TicketService.CATEGORY_SPECIAL, "关键词命中：" + keyword);
            }
        }
        return new ClassifyResult(TicketService.CATEGORY_NORMAL, "未命中特殊需求关键词，按普通咨询处理");
    }

    private String extractJson(String raw) {
        if (StrUtil.isBlank(raw)) {
            return "{}";
        }
        int start = raw.indexOf('{');
        int end = raw.lastIndexOf('}');
        if (start >= 0 && end > start) {
            return raw.substring(start, end + 1);
        }
        return raw;
    }

    public record ClassifyResult(String category, String reason) {
    }
}
