package com.yupi.yuaiagent.skill;

import cn.hutool.core.io.IoUtil;
import cn.hutool.core.util.StrUtil;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

/**
 * 加载并匹配客服 Skills 手册。
 */
@Component
@Slf4j
public class SkillRegistry {

    public static final String DATE_PLAN = "date-plan";

    private static final List<String> DATE_KEYWORDS = List.of(
            "约会", "去哪", "去哪儿", "哪里玩", "打卡", "二人世界", "约她", "约他",
            "约女", "约男", "情侣", "附近有", "路线", "怎么走", "通勤", "推荐几个地方",
            "约会餐厅", "咖啡馆", "看电影", "散步", "夜景", "周末去"
    );

    private String datePlanSkill = "";

    @PostConstruct
    public void loadSkills() {
        this.datePlanSkill = readClasspath("skills/date-plan/SKILL.md");
        log.info("已加载 Skill: date-plan, 长度={}", datePlanSkill.length());
    }

    public boolean matchesDatePlan(String message) {
        if (StrUtil.isBlank(message) || StrUtil.isBlank(datePlanSkill)) {
            return false;
        }
        String text = message.toLowerCase(Locale.ROOT);
        return DATE_KEYWORDS.stream().anyMatch(text::contains);
    }

    public String getDatePlanSkill() {
        return datePlanSkill;
    }

    private String readClasspath(String path) {
        ClassPathResource resource = new ClassPathResource(path);
        try {
            return IoUtil.read(resource.getInputStream(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("无法加载 Skill: " + path, e);
        }
    }
}
