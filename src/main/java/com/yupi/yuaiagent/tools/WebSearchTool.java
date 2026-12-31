package com.yupi.yuaiagent.tools;

import cn.hutool.core.util.StrUtil;
import cn.hutool.http.HttpUtil;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.util.HashMap;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 网页搜索工具
 */
public class WebSearchTool {

    // SearchAPI 的搜索接口地址
    private static final String SEARCH_API_URL = "https://www.searchapi.io/api/v1/search";

    private final String apiKey;

    public WebSearchTool(String apiKey) {
        this.apiKey = apiKey;
    }

    @Tool(description = "Search for information from Baidu Search Engine")
    public String searchWeb(
            @ToolParam(description = "Search query keyword") String query) {
        if (StrUtil.isBlank(apiKey) || "你的 API Key".equals(apiKey.trim()) || "your-api-key".equalsIgnoreCase(apiKey.trim())) {
            return "Error searching Baidu: 未配置有效的 search-api.api-key，请到 https://www.searchapi.io 申请后写入 application.yml";
        }
        if (StrUtil.isBlank(query)) {
            return "Error searching Baidu: 搜索关键词不能为空";
        }

        Map<String, Object> paramMap = new HashMap<>();
        paramMap.put("q", query);
        paramMap.put("api_key", apiKey);
        paramMap.put("engine", "baidu");
        try {
            String response = HttpUtil.get(SEARCH_API_URL, paramMap);
            if (StrUtil.isBlank(response) || !JSONUtil.isTypeJSONObject(response)) {
                return "Error searching Baidu: 搜索接口返回为空或非 JSON";
            }

            JSONObject jsonObject = JSONUtil.parseObj(response);
            String apiError = firstNonBlank(
                    jsonObject.getStr("error"),
                    jsonObject.getStr("message"),
                    jsonObject.getByPath("search_metadata.status", String.class)
            );
            JSONArray organicResults = jsonObject.getJSONArray("organic_results");
            if (organicResults == null || organicResults.isEmpty()) {
                if (StrUtil.isNotBlank(apiError) && !"Success".equalsIgnoreCase(apiError)) {
                    return "Error searching Baidu: " + apiError;
                }
                return "Error searching Baidu: 未返回搜索结果，请检查 SearchAPI Key、额度和网络";
            }

            int limit = Math.min(5, organicResults.size());
            return organicResults.subList(0, limit).stream()
                    .map(obj -> ((JSONObject) obj).toString())
                    .collect(Collectors.joining(","));
        } catch (Exception e) {
            return "Error searching Baidu: " + e.getMessage();
        }
    }

    private String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            if (StrUtil.isNotBlank(value)) {
                return value;
            }
        }
        return null;
    }
}
