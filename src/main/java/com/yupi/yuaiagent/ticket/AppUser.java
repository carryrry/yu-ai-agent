package com.yupi.yuaiagent.ticket;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AppUser {

    private String id;

    private String username;

    private String passwordHash;

    private String email;

    /** 是否会员，以数据库字段为准 */
    private boolean vip;

    private String createdAt;
}
