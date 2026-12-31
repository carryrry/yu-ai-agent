package com.yupi.yuaiagent.ticket;

import cn.hutool.core.util.IdUtil;
import cn.hutool.crypto.digest.DigestUtil;
import cn.hutool.core.util.StrUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 人工客服用户登录。VIP 以 app_user.vip 为准。
 */
@Service
@Profile("pgvector")
@RequiredArgsConstructor
public class UserAuthService {

    private final JdbcTemplate jdbcTemplate;

    private final Map<String, String> tokenUserMap = new ConcurrentHashMap<>();

    private final RowMapper<AppUser> userMapper = (rs, rowNum) -> AppUser.builder()
            .id(rs.getString("id"))
            .username(rs.getString("username"))
            .passwordHash(rs.getString("password_hash"))
            .email(rs.getString("email"))
            .vip(rs.getBoolean("vip"))
            .createdAt(rs.getString("created_at"))
            .build();

    public AppUser login(String username, String password) {
        if (StrUtil.hasBlank(username, password)) {
            return null;
        }
        List<AppUser> list = jdbcTemplate.query(
                "SELECT * FROM app_user WHERE username = ?",
                userMapper,
                username.trim()
        );
        if (list.isEmpty()) {
            return null;
        }
        AppUser user = list.get(0);
        if (!StrUtil.equals(user.getPasswordHash(), hash(password))) {
            return null;
        }
        return user;
    }

    public String issueToken(AppUser user) {
        String token = IdUtil.fastSimpleUUID();
        tokenUserMap.put(token, user.getId());
        return token;
    }

    public AppUser getByToken(String token) {
        if (StrUtil.isBlank(token)) {
            return null;
        }
        String userId = tokenUserMap.get(token);
        if (userId == null) {
            return null;
        }
        return getById(userId);
    }

    public AppUser getById(String userId) {
        if (StrUtil.isBlank(userId)) {
            return null;
        }
        List<AppUser> list = jdbcTemplate.query(
                "SELECT * FROM app_user WHERE id = ?",
                userMapper,
                userId
        );
        return list.isEmpty() ? null : list.get(0);
    }

    public static String hash(String password) {
        return DigestUtil.sha256Hex(password);
    }
}
