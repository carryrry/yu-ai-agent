package com.yupi.yuaiagent.app;

import cn.hutool.core.util.StrUtil;
import com.yupi.yuaiagent.advisor.MyLoggerAdvisor;
import com.yupi.yuaiagent.mcp.MapMcpGateway;
import com.yupi.yuaiagent.skill.DateLocationExtractor;
import com.yupi.yuaiagent.skill.DateLocationExtractor.DateLocation;
import com.yupi.yuaiagent.skill.SkillRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 约会咨询：命中 date-plan Skill 后，按手册步骤调用地图 MCP，再组织客服回复。
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class DateConsultService {

    private static final Pattern LOCATION_PATTERN = Pattern.compile("坐标(?:\\(经度,纬度\\))?：\\s*([0-9.]+\\s*,\\s*[0-9.]+)");
    private static final Pattern POI_LINE_PATTERN = Pattern.compile("^-\\s*(.+?)｜.*?坐标：\\s*([0-9.]+\\s*,\\s*[0-9.]+)", Pattern.MULTILINE);

    private final SkillRegistry skillRegistry;
    private final MapMcpGateway mapMcpGateway;
    private final DateLocationExtractor locationExtractor = new DateLocationExtractor();
    private final Map<String, DatePlanSession> sessions = new ConcurrentHashMap<>();

    public Optional<LoveApp.CustomerServiceReply> tryHandle(String message, String chatId, ChatClient chatClient) {
        DatePlanSession session = sessions.get(chatId);
        boolean followUp = session != null && isFollowUp(message);
        if (!skillRegistry.matchesDatePlan(message) && !followUp) {
            return Optional.empty();
        }

        String skill = skillRegistry.getDatePlanSkill();
        DateLocation extracted = locationExtractor.extract(message);
        DateLocation location = mergeLocation(extracted, session);
        log.info("约会 Skill 命中 chatId={}, city={}, origin={}, preference={}",
                chatId, location.city(), location.origin(), location.preference());

        if (!location.hasCity()) {
            String ask = chat(chatClient, chatId, """
                    你正在执行《约会服务手册》。
                    用户问题：%s
                    当前还不知道用户所在城市或出发区域。
                    请严格按手册先补齐信息，只追问城市、出发区域、时间和偏好，不要编造具体地点或路线。
                    
                    手册全文：
                    %s
                    """.formatted(message, skill));
            sessions.put(chatId, new DatePlanSession(location, message));
            return Optional.of(new LoveApp.CustomerServiceReply(ask, false, SkillRegistry.DATE_PLAN, false));
        }

        boolean mcpReady = mapMcpGateway.available();
        String mapFacts = mcpReady ? collectMapFacts(location, message) : "地图 MCP 当前不可用，请先启动 yu-map-mcp-server。";
        String answer = chat(chatClient, chatId, """
                你正在执行《约会服务手册》，并且必须依据下面的地图 MCP 查询结果作答。
                用户问题：%s
                已识别信息：城市=%s，出发地=%s，偏好=%s，时间=%s，预算=%s
                
                【地图 MCP 查询结果】
                %s
                
                请按手册规定的回复结构输出中文客服答复。
                距离、时间和路线只能使用上面的地图结果，禁止编造店名或通勤时间。
                
                手册全文：
                %s
                """.formatted(
                message,
                location.city(),
                location.searchArea(),
                location.preference(),
                StrUtil.blankToDefault(location.time(), "未说明"),
                StrUtil.blankToDefault(location.budget(), "未说明"),
                mapFacts,
                skill
        ));
        sessions.put(chatId, new DatePlanSession(location, message));
        boolean mapFailed = !mcpReady || mapFacts.contains("调用失败") || mapFacts.contains("未连接");
        if (mapFailed) {
            answer = answer + "\n\n【系统提示】地图服务暂时不可用。若你需要精确到店和实时路线，可提交工单由人工继续协助。";
        }
        return Optional.of(new LoveApp.CustomerServiceReply(answer, mapFailed, SkillRegistry.DATE_PLAN, mcpReady && !mapFailed));
    }

    private String collectMapFacts(DateLocation location, String message) {
        StringBuilder facts = new StringBuilder();
        String geo = mapMcpGateway.geo(location.searchArea(), location.city());
        facts.append("1) 出发地解析 maps_geo\n").append(geo).append("\n\n");
        String originLocation = firstLocation(geo);

        String weather = mapMcpGateway.weather(location.city());
        facts.append("2) 天气 maps_weather\n").append(weather).append("\n\n");

        String searchKeywords = location.preference();
        String places;
        if (StrUtil.isNotBlank(originLocation)) {
            places = mapMcpGateway.aroundSearch(originLocation, searchKeywords, "4000");
            if (containsAny(message, "吃饭", "餐厅", "美食") && !searchKeywords.contains("餐厅")) {
                String foodPlaces = mapMcpGateway.aroundSearch(originLocation, "餐厅", "3000");
                places = places + "\n" + foodPlaces;
            }
        } else {
            places = mapMcpGateway.textSearch(location.searchArea() + " " + searchKeywords, location.city());
        }
        facts.append("3) 候选地点\n").append(places).append("\n\n");

        List<PoiPoint> pois = parsePois(places);
        if (pois.isEmpty() && StrUtil.isNotBlank(originLocation)) {
            String fallback = mapMcpGateway.textSearch(searchKeywords, location.city());
            facts.append("3.1) 关键词补搜\n").append(fallback).append("\n\n");
            pois = parsePois(fallback);
        }

        int index = 1;
        for (PoiPoint poi : pois.stream().limit(3).toList()) {
            facts.append("4.").append(index++).append(") 前往 ").append(poi.name()).append(" 的通勤\n");
            if (StrUtil.isBlank(originLocation)) {
                facts.append("缺少出发地坐标，暂无法规划路线\n\n");
                continue;
            }
            facts.append(mapMcpGateway.walking(originLocation, poi.location())).append("\n");
            facts.append(mapMcpGateway.transit(originLocation, poi.location(), location.city())).append("\n");
            facts.append(mapMcpGateway.driving(originLocation, poi.location())).append("\n\n");
        }
        return facts.toString().trim();
    }

    private DateLocation mergeLocation(DateLocation extracted, DatePlanSession session) {
        if (session == null) {
            return extracted;
        }
        DateLocation previous = session.location();
        return new DateLocation(
                StrUtil.blankToDefault(extracted.city(), previous.city()),
                StrUtil.blankToDefault(extracted.district(), previous.district()),
                StrUtil.blankToDefault(extracted.origin(), previous.origin()),
                StrUtil.blankToDefault(extracted.preference(), previous.preference()),
                StrUtil.blankToDefault(extracted.time(), previous.time()),
                StrUtil.blankToDefault(extracted.budget(), previous.budget())
        );
    }

    private boolean containsAny(String text, String... keywords) {
        String source = StrUtil.blankToDefault(text, "");
        for (String keyword : keywords) {
            if (source.contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    private boolean isFollowUp(String message) {
        String text = StrUtil.blankToDefault(message, "");
        return text.contains("室内") || text.contains("便宜") || text.contains("换一")
                || text.contains("怎么走") || text.contains("下雨") || text.contains("预算")
                || text.contains("那个") || text.contains("第二个") || text.contains("首选");
    }

    private String chat(ChatClient chatClient, String chatId, String userPrompt) {
        ChatResponse chatResponse = chatClient
                .prompt()
                .user(userPrompt)
                .advisors(spec -> spec.param(ChatMemory.CONVERSATION_ID, chatId))
                .advisors(new MyLoggerAdvisor())
                .call()
                .chatResponse();
        return chatResponse.getResult().getOutput().getText();
    }

    private String firstLocation(String geoText) {
        Matcher matcher = LOCATION_PATTERN.matcher(StrUtil.blankToDefault(geoText, ""));
        if (matcher.find()) {
            return matcher.group(1).replace(" ", "");
        }
        return "";
    }

    private List<PoiPoint> parsePois(String places) {
        List<PoiPoint> pois = new ArrayList<>();
        Matcher matcher = POI_LINE_PATTERN.matcher(StrUtil.blankToDefault(places, ""));
        while (matcher.find()) {
            pois.add(new PoiPoint(matcher.group(1).trim(), matcher.group(2).replace(" ", "")));
        }
        return pois;
    }

    private record DatePlanSession(DateLocation location, String lastMessage) {
    }

    private record PoiPoint(String name, String location) {
    }
}
