package com.yupi.yuaiagent.skill;

import cn.hutool.core.util.StrUtil;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 从用户约会提问中提取城市、区域和偏好。
 */
public class DateLocationExtractor {

    private static final String[] CITIES = {
            "北京", "上海", "广州", "深圳", "杭州", "南京", "成都", "重庆", "武汉", "西安",
            "苏州", "天津", "长沙", "郑州", "青岛", "厦门", "福州", "合肥", "济南", "昆明",
            "大连", "宁波", "无锡", "珠海", "东莞", "佛山", "沈阳", "哈尔滨", "长春", "南昌"
    };

    private static final Pattern DISTRICT_PATTERN = Pattern.compile("([\\u4e00-\\u9fa5]{2,6}(?:区|县))");
    private static final Pattern LANDMARK_PATTERN = Pattern.compile("(?:在|从|位于)([\\u4e00-\\u9fa5A-Za-z0-9]{2,20})");

    public DateLocation extract(String message) {
        String text = StrUtil.blankToDefault(message, "");
        String city = findCity(text);
        String district = findDistrict(text, city);
        String landmark = findLandmark(text);
        String origin = StrUtil.blankToDefault(district, landmark);
        if (StrUtil.isBlank(origin) && StrUtil.isNotBlank(city)) {
            origin = city;
        }
        return new DateLocation(city, district, origin, detectPreference(text), detectTime(text), detectBudget(text));
    }

    private String findCity(String text) {
        for (String city : CITIES) {
            if (text.contains(city)) {
                return city;
            }
        }
        return "";
    }

    private String findDistrict(String text, String city) {
        if (StrUtil.isNotBlank(city)) {
            Matcher cityDistrict = Pattern.compile(Pattern.quote(city) + "市?([\\u4e00-\\u9fa5]{2,6}(?:区|县))").matcher(text);
            if (cityDistrict.find()) {
                return cityDistrict.group(1);
            }
        }
        Matcher matcher = DISTRICT_PATTERN.matcher(text);
        while (matcher.find()) {
            String district = matcher.group(1);
            if (district.length() >= 2 && !district.equals(city)) {
                return district;
            }
        }
        return "";
    }

    private String findLandmark(String text) {
        Matcher matcher = LANDMARK_PATTERN.matcher(text);
        if (matcher.find()) {
            return matcher.group(1);
        }
        return "";
    }

    private String detectPreference(String text) {
        Map<String, String> mapping = new LinkedHashMap<>();
        mapping.put("咖啡", "咖啡馆");
        mapping.put("电影", "电影院");
        mapping.put("公园", "公园");
        mapping.put("散步", "公园");
        mapping.put("展览", "展览");
        mapping.put("博物馆", "博物馆");
        mapping.put("夜景", "夜景");
        mapping.put("吃饭", "餐厅");
        mapping.put("餐厅", "餐厅");
        mapping.put("美食", "餐厅");
        mapping.put("室内", "室内约会");
        mapping.put("室外", "户外约会");
        for (Map.Entry<String, String> entry : mapping.entrySet()) {
            if (text.contains(entry.getKey())) {
                return entry.getValue();
            }
        }
        return "情侣约会";
    }

    private String detectTime(String text) {
        if (text.contains("周末")) {
            return "周末";
        }
        if (text.contains("晚上") || text.contains("夜")) {
            return "晚上";
        }
        if (text.contains("下午")) {
            return "下午";
        }
        return "";
    }

    private String detectBudget(String text) {
        Matcher matcher = Pattern.compile("(\\d{2,5})\\s*(元|块|预算)").matcher(text);
        if (matcher.find()) {
            return matcher.group(1) + "元";
        }
        if (text.contains("便宜") || text.contains("省钱")) {
            return "偏低";
        }
        return "";
    }

    public record DateLocation(
            String city,
            String district,
            String origin,
            String preference,
            String time,
            String budget
    ) {
        public boolean hasCity() {
            return StrUtil.isNotBlank(city);
        }

        public String searchArea() {
            if (StrUtil.isNotBlank(district)) {
                return district;
            }
            if (StrUtil.isNotBlank(origin)) {
                return origin;
            }
            return city;
        }
    }
}
