package com.yupi.yuaiagent.skill;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class SkillRegistryMatchTest {

    @Test
    void dateKeywordsCoverTypicalQuestions() {
        SkillRegistry registry = new SkillRegistry();
        registry.loadSkills();
        Assertions.assertTrue(registry.matchesDatePlan("我在上海静安区，周末想和女朋友约会"));
        Assertions.assertTrue(registry.matchesDatePlan("附近有什么适合情侣的地方"));
        Assertions.assertFalse(registry.matchesDatePlan("我们吵架了该怎么沟通"));
        Assertions.assertTrue(registry.getDatePlanSkill().contains("约会服务手册"));
    }
}
