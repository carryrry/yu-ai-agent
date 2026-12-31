package com.yupi.yuaiagent.ticket;

import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.StrUtil;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 客服工作台简易登录。支持多名客服同时在线。
 */
@Service
public class CsDeskAuthService {

    @Value("${ticket.desk.username:kefu}")
    private String deskUsername;

    @Value("${ticket.desk.password:kefu123}")
    private String deskPassword;

    @Value("${ticket.desk.extra-username:kefu2}")
    private String extraUsername;

    @Value("${ticket.desk.extra-password:kefu123}")
    private String extraPassword;

    private final Map<String, String> tokenAgentMap = new ConcurrentHashMap<>();

    public String login(String username, String password) {
        if (match(deskUsername, deskPassword, username, password)
                || match(extraUsername, extraPassword, username, password)) {
            String token = IdUtil.fastSimpleUUID();
            tokenAgentMap.put(token, username);
            return token;
        }
        return null;
    }

    public String getAgentId(String token) {
        if (StrUtil.isBlank(token)) {
            return null;
        }
        return tokenAgentMap.get(token);
    }

    public boolean valid(String token) {
        return getAgentId(token) != null;
    }

    private boolean match(String expectedUser, String expectedPassword, String username, String password) {
        return StrUtil.equals(expectedUser, username) && StrUtil.equals(expectedPassword, password);
    }
}
