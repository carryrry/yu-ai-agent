package com.yupi.yumapmcpserver.client;

import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 高德 Web 服务封装，返回给模型可读的中文摘要。
 */
@Component
public class AmapMapClient {

    private static final String BASE = "https://restapi.amap.com/v3";

    private final String apiKey;

    public AmapMapClient(@Value("${amap.api-key:}") String apiKey) {
        this.apiKey = apiKey;
    }

    public String geo(String address, String city) {
        Map<String, Object> params = baseParams();
        params.put("address", address);
        if (StrUtil.isNotBlank(city)) {
            params.put("city", city);
        }
        JSONObject json = get("/geocode/geo", params);
        JSONArray geocodes = json.getJSONArray("geocodes");
        if (geocodes == null || geocodes.isEmpty()) {
            return "未找到地址坐标：" + address;
        }
        return geocodes.stream()
                .limit(3)
                .map(item -> {
                    JSONObject geo = (JSONObject) item;
                    return "地址：" + geo.getStr("formatted_address")
                            + "；坐标(经度,纬度)：" + geo.getStr("location")
                            + "；城市：" + geo.getStr("city")
                            + "；区县：" + geo.getStr("district");
                })
                .collect(Collectors.joining("\n"));
    }

    public String textSearch(String keywords, String city) {
        Map<String, Object> params = baseParams();
        params.put("keywords", keywords);
        params.put("offset", 8);
        params.put("page", 1);
        params.put("extensions", "base");
        if (StrUtil.isNotBlank(city)) {
            params.put("city", city);
            params.put("citylimit", true);
        }
        return formatPois(get("/place/text", params), "关键词搜索：" + keywords);
    }

    public String aroundSearch(String location, String keywords, String radius) {
        Map<String, Object> params = baseParams();
        params.put("location", location);
        params.put("keywords", StrUtil.blankToDefault(keywords, "约会"));
        params.put("radius", StrUtil.blankToDefault(radius, "3000"));
        params.put("offset", 8);
        params.put("page", 1);
        params.put("extensions", "base");
        return formatPois(get("/place/around", params), "周边搜索：" + keywords);
    }

    public String weather(String city) {
        Map<String, Object> params = baseParams();
        params.put("city", city);
        params.put("extensions", "base");
        JSONObject json = get("/weather/weatherInfo", params);
        JSONArray lives = json.getJSONArray("lives");
        if (lives == null || lives.isEmpty()) {
            return "未查询到天气：" + city;
        }
        JSONObject live = lives.getJSONObject(0);
        return live.getStr("city") + "天气：" + live.getStr("weather")
                + "，温度 " + live.getStr("temperature") + "℃，风向 "
                + live.getStr("winddirection") + "，风力 " + live.getStr("windpower")
                + "，湿度 " + live.getStr("humidity") + "%";
    }

    public String walking(String origin, String destination) {
        Map<String, Object> params = baseParams();
        params.put("origin", origin);
        params.put("destination", destination);
        JSONObject json = get("/direction/walking", params);
        return formatPath("步行", json.getJSONObject("route"));
    }

    public String driving(String origin, String destination) {
        Map<String, Object> params = baseParams();
        params.put("origin", origin);
        params.put("destination", destination);
        params.put("extensions", "base");
        JSONObject json = get("/direction/driving", params);
        return formatPath("驾车/打车", json.getJSONObject("route"));
    }

    public String transit(String origin, String destination, String city, String cityd) {
        Map<String, Object> params = baseParams();
        params.put("origin", origin);
        params.put("destination", destination);
        params.put("city", city);
        params.put("cityd", StrUtil.blankToDefault(cityd, city));
        params.put("strategy", 0);
        JSONObject json = get("/direction/transit/integrated", params);
        JSONObject route = json.getJSONObject("route");
        if (route == null) {
            return "未规划到公交方案";
        }
        JSONArray transits = route.getJSONArray("transits");
        if (transits == null || transits.isEmpty()) {
            return "未规划到公交/地铁方案，可改查步行或打车";
        }
        StringBuilder sb = new StringBuilder("公交/地铁方案：\n");
        int limit = Math.min(3, transits.size());
        for (int i = 0; i < limit; i++) {
            JSONObject transit = transits.getJSONObject(i);
            sb.append(i + 1).append(". 约 ")
                    .append(secondsToMinutes(transit.getStr("duration")))
                    .append(" 分钟，步行 ")
                    .append(transit.getStr("walking_distance"))
                    .append(" 米，票价约 ")
                    .append(StrUtil.blankToDefault(transit.getStr("cost"), "未知"))
                    .append(" 元；线路：")
                    .append(summarizeTransit(transit))
                    .append("\n");
        }
        return sb.toString().trim();
    }

    public String distance(String origins, String destination, String type) {
        Map<String, Object> params = baseParams();
        params.put("origins", origins);
        params.put("destination", destination);
        params.put("type", StrUtil.blankToDefault(type, "1"));
        JSONObject json = get("/distance", params);
        JSONArray results = json.getJSONArray("results");
        if (results == null || results.isEmpty()) {
            return "距离测量失败";
        }
        JSONObject first = results.getJSONObject(0);
        return "距离 " + first.getStr("distance") + " 米，预计 "
                + secondsToMinutes(first.getStr("duration")) + " 分钟";
    }

    private JSONObject get(String path, Map<String, Object> params) {
        String body = MapHttpClient.getDirect(BASE + path + "?" + toQuery(params));
        JSONObject json = JSONUtil.parseObj(body);
        if (!"1".equals(json.getStr("status"))) {
            throw new IllegalStateException("高德接口失败：" + json.getStr("info") + " / " + json.getStr("infocode"));
        }
        return json;
    }

    private Map<String, Object> baseParams() {
        Map<String, Object> params = new HashMap<>();
        params.put("key", apiKey);
        params.put("output", "JSON");
        return params;
    }

    private String formatPois(JSONObject json, String title) {
        JSONArray pois = json.getJSONArray("pois");
        if (pois == null || pois.isEmpty()) {
            return title + "：没有找到合适地点";
        }
        String lines = pois.stream()
                .limit(6)
                .map(item -> {
                    JSONObject poi = (JSONObject) item;
                    return "- " + poi.getStr("name")
                            + "｜类型：" + poi.getStr("type")
                            + "｜地址：" + poi.getStr("address")
                            + "｜坐标：" + poi.getStr("location")
                            + (StrUtil.isBlank(poi.getStr("tel")) ? "" : "｜电话：" + poi.getStr("tel"));
                })
                .collect(Collectors.joining("\n"));
        return title + "：\n" + lines;
    }

    private String formatPath(String mode, JSONObject route) {
        if (route == null) {
            return mode + "路线规划失败";
        }
        JSONArray paths = route.getJSONArray("paths");
        if (paths == null || paths.isEmpty()) {
            return mode + "路线规划失败";
        }
        JSONObject path = paths.getJSONObject(0);
        String steps = "";
        JSONArray stepArr = path.getJSONArray("steps");
        if (stepArr != null) {
            steps = stepArr.stream()
                    .limit(6)
                    .map(item -> ((JSONObject) item).getStr("instruction"))
                    .filter(StrUtil::isNotBlank)
                    .collect(Collectors.joining(" → "));
        }
        return mode + "：约 " + secondsToMinutes(path.getStr("duration")) + " 分钟，"
                + path.getStr("distance") + " 米"
                + (StrUtil.isBlank(steps) ? "" : "。路线：" + steps);
    }

    private String summarizeTransit(JSONObject transit) {
        JSONArray segments = transit.getJSONArray("segments");
        if (segments == null) {
            return "详见地图";
        }
        return segments.stream()
                .map(item -> {
                    JSONObject segment = (JSONObject) item;
                    JSONObject bus = segment.getJSONObject("bus");
                    if (bus != null) {
                        JSONArray lines = bus.getJSONArray("buslines");
                        if (lines != null && !lines.isEmpty()) {
                            return lines.getJSONObject(0).getStr("name");
                        }
                    }
                    JSONObject railway = segment.getJSONObject("railway");
                    if (railway != null && StrUtil.isNotBlank(railway.getStr("name"))) {
                        return railway.getStr("name");
                    }
                    return "步行";
                })
                .collect(Collectors.joining(" → "));
    }

    private String toQuery(Map<String, Object> params) {
        return params.entrySet().stream()
                .map(entry -> java.net.URLEncoder.encode(entry.getKey(), java.nio.charset.StandardCharsets.UTF_8)
                        + "="
                        + java.net.URLEncoder.encode(String.valueOf(entry.getValue()), java.nio.charset.StandardCharsets.UTF_8))
                .reduce((a, b) -> a + "&" + b)
                .orElse("");
    }

    private String secondsToMinutes(String seconds) {
        try {
            int value = Integer.parseInt(seconds);
            return String.valueOf(Math.max(1, Math.round(value / 60.0)));
        } catch (Exception e) {
            return seconds;
        }
    }
}
