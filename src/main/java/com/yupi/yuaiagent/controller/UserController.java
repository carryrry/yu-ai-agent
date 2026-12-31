package com.yupi.yuaiagent.controller;

import com.yupi.yuaiagent.ticket.AppUser;
import com.yupi.yuaiagent.ticket.UserAuthService;
import com.yupi.yuaiagent.ticket.dto.UserLoginRequest;
import com.yupi.yuaiagent.ticket.dto.UserLoginResponse;
import jakarta.annotation.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * 人工客服用户登录
 */
@RestController
@RequestMapping("/ai/cs/user")
public class UserController {

    @Resource
    private UserAuthService userAuthService;

    @PostMapping("/login")
    public UserLoginResponse login(@RequestBody UserLoginRequest request) {
        AppUser user = userAuthService.login(request.getUsername(), request.getPassword());
        if (user == null) {
            return UserLoginResponse.builder()
                    .success(false)
                    .message("用户名或密码错误")
                    .build();
        }
        return UserLoginResponse.builder()
                .success(true)
                .token(userAuthService.issueToken(user))
                .userId(user.getId())
                .username(user.getUsername())
                .email(user.getEmail())
                .vip(user.isVip())
                .message(user.isVip() ? "登录成功，当前为 VIP 用户" : "登录成功")
                .build();
    }

    @GetMapping("/me")
    public UserLoginResponse me(@RequestHeader(value = "X-User-Token", required = false) String token) {
        AppUser user = userAuthService.getByToken(token);
        if (user == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "请先登录");
        }
        return UserLoginResponse.builder()
                .success(true)
                .token(token)
                .userId(user.getId())
                .username(user.getUsername())
                .email(user.getEmail())
                .vip(user.isVip())
                .message("ok")
                .build();
    }
}
