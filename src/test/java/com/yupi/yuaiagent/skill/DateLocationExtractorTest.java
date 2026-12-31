package com.yupi.yuaiagent.skill;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class DateLocationExtractorTest {

    private final DateLocationExtractor extractor = new DateLocationExtractor();

    @Test
    void extractShanghaiJinganDatePlan() {
        DateLocationExtractor.DateLocation location = extractor.extract("我在上海静安区，周末想和女朋友约会，附近有什么合适的地方？");
        Assertions.assertEquals("上海", location.city());
        Assertions.assertEquals("静安区", location.district());
        Assertions.assertEquals("周末", location.time());
        Assertions.assertTrue(location.hasCity());
    }
}
