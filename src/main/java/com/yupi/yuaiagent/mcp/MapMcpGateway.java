package com.yupi.yuaiagent.mcp;

import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 通过 MCP Client 调用地图工具。
 */
@Component
@Slf4j
public class MapMcpGateway {

    @Autowired(required = false)
    private ToolCallbackProvider toolCallbackProvider;

    public boolean available() {
        return findTool("maps_geo") != null;
    }

    public String geo(String address, String city) {
        return call("maps_geo", Map.of(
                "address", address,
                "city", StrUtil.blankToDefault(city, "")
        ));
    }

    public String textSearch(String keywords, String city) {
        return call("maps_text_search", Map.of(
                "keywords", keywords,
                "city", StrUtil.blankToDefault(city, "")
        ));
    }

    public String aroundSearch(String location, String keywords, String radius) {
        Map<String, Object> args = new LinkedHashMap<>();
        args.put("location", location);
        args.put("keywords", StrUtil.blankToDefault(keywords, "约会"));
        args.put("radius", StrUtil.blankToDefault(radius, "3000"));
        return call("maps_around_search", args);
    }

    public String weather(String city) {
        return call("maps_weather", Map.of("city", city));
    }

    public String walking(String origin, String destination) {
        return call("maps_direction_walking", Map.of(
                "origin", origin,
                "destination", destination
        ));
    }

    public String transit(String origin, String destination, String city) {
        return call("maps_direction_transit_integrated", Map.of(
                "origin", origin,
                "destination", destination,
                "city", city,
                "cityd", city
        ));
    }

    public String driving(String origin, String destination) {
        return call("maps_direction_driving", Map.of(
                "origin", origin,
                "destination", destination
        ));
    }

    public String call(String toolName, Map<String, ?> args) {
        ToolCallback callback = findTool(toolName);
        if (callback == null) {
            return "地图 MCP 未连接，找不到工具 " + toolName + "。请先启动 yu-map-mcp-server（端口 8128）。";
        }
        try {
            String result = callback.call(JSONUtil.toJsonStr(args));
            log.info("MCP {} args={} result={}", toolName, args, result);
            return unwrap(result);
        } catch (Exception e) {
            log.error("调用地图 MCP 失败: {}", toolName, e);
            return toolName + " 调用失败：" + e.getMessage();
        }
    }

    private ToolCallback findTool(String toolName) {
        if (toolCallbackProvider == null) {
            return null;
        }
        ToolCallback[] callbacks = toolCallbackProvider.getToolCallbacks();
        if (callbacks == null) {
            return null;
        }
        for (ToolCallback callback : callbacks) {
            String name = callback.getToolDefinition().name();
            if (toolName.equals(name) || name.endsWith("_" + toolName) || name.endsWith(toolName)) {
                return callback;
            }
        }
        return null;
    }

    /**
     * Spring AI MCP 工具返回值有时是 JSON 字符串或带引号文本，这里尽量还原成可读内容。
     */
    private String unwrap(String result) {
        if (StrUtil.isBlank(result)) {
            return "";
        }
        String text = result.trim();
        try {
            if (JSONUtil.isTypeJSONArray(text)) {
                cn.hutool.json.JSONArray array = JSONUtil.parseArray(text);
                if (!array.isEmpty() && array.get(0) instanceof cn.hutool.json.JSONObject obj && obj.containsKey("text")) {
                    text = obj.getStr("text");
                }
            }
        } catch (Exception ignored) {
            // 保持原始返回
        }
        if (text.startsWith("\"") && text.endsWith("\"") && text.length() >= 2) {
            try {
                Object parsed = JSONUtil.parse(text);
                return parsed == null ? text : parsed.toString();
            } catch (Exception ignored) {
                return text.substring(1, text.length() - 1).replace("\\n", "\n");
            }
        }
        return text.replace("\\n", "\n");
    }
}
