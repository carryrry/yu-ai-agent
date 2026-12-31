package com.yupi.yumapmcpserver.client;

import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 免费地图兜底：Nominatim 地理编码、Overpass 周边检索、OSRM 路径、Open-Meteo 天气。
 */
@Component
@Slf4j
public class OsmMapClient {

    private static final String USER_AGENT = "yu-ai-agent-map-mcp/0.0.1 (educational demo)";

    public String geo(String address, String city) {
        String query = joinQuery(address, city);
        JSONArray results = nominatimSearch(query, 3);
        if (results.isEmpty()) {
            return "未找到地址坐标：" + query;
        }
        return results.stream()
                .map(item -> {
                    JSONObject place = (JSONObject) item;
                    return "地址：" + place.getStr("display_name")
                            + "；坐标(经度,纬度)：" + toAmapLocation(place)
                            + "；数据源：免费地图";
                })
                .collect(Collectors.joining("\n"));
    }

    public String textSearch(String keywords, String city) {
        String query = joinQuery(keywords, city);
        JSONArray results = nominatimSearch(query, 6);
        if (results.isEmpty()) {
            return "关键词搜索：" + keywords + "：没有找到合适地点";
        }
        String lines = results.stream()
                .map(item -> formatNominatimPoi((JSONObject) item))
                .collect(Collectors.joining("\n"));
        return "关键词搜索：" + keywords + "（免费地图）：\n" + lines;
    }

    public String aroundSearch(String location, String keywords, String radius) {
        double[] lonLat = parseLocation(location);
        int radiusMeter = parseRadius(radius);
        String amenityFilter = buildOverpassFilter(keywords);
        String query = """
                [out:json][timeout:20];
                (
                  node%s(around:%d,%.6f,%.6f);
                  way%s(around:%d,%.6f,%.6f);
                );
                out center 12;
                """.formatted(amenityFilter, radiusMeter, lonLat[1], lonLat[0],
                amenityFilter, radiusMeter, lonLat[1], lonLat[0]);
        String body = MapHttpClient.postForm(
                "https://overpass-api.de/api/interpreter",
                Map.of("data", query),
                USER_AGENT
        );
        JSONObject json = JSONUtil.parseObj(body);
        JSONArray elements = json.getJSONArray("elements");
        if (elements == null || elements.isEmpty()) {
            return textSearch(StrUtil.blankToDefault(keywords, "公园"), "");
        }
        List<String> lines = new ArrayList<>();
        for (int i = 0; i < elements.size() && lines.size() < 6; i++) {
            JSONObject element = elements.getJSONObject(i);
            JSONObject tags = element.getJSONObject("tags");
            if (tags == null || StrUtil.isBlank(tags.getStr("name"))) {
                continue;
            }
            String lat = element.getStr("lat");
            String lon = element.getStr("lon");
            JSONObject center = element.getJSONObject("center");
            if (center != null) {
                lat = center.getStr("lat");
                lon = center.getStr("lon");
            }
            String type = StrUtil.blankToDefault(tags.getStr("amenity"),
                    StrUtil.blankToDefault(tags.getStr("leisure"), tags.getStr("tourism")));
            lines.add("- " + tags.getStr("name")
                    + "｜类型：" + StrUtil.blankToDefault(type, "地点")
                    + "｜地址：" + StrUtil.blankToDefault(tags.getStr("addr:street"), "附近")
                    + "｜坐标：" + lon + "," + lat);
        }
        if (lines.isEmpty()) {
            return textSearch(StrUtil.blankToDefault(keywords, "公园"), "");
        }
        return "周边搜索：" + keywords + "（免费地图）：\n" + String.join("\n", lines);
    }

    public String weather(String city) {
        JSONArray results = nominatimSearch(city, 1);
        if (results.isEmpty()) {
            return "未查询到天气：" + city;
        }
        JSONObject place = results.getJSONObject(0);
        String url = "https://api.open-meteo.com/v1/forecast?latitude=" + place.getStr("lat")
                + "&longitude=" + place.getStr("lon")
                + "&current=temperature_2m,weather_code,wind_speed_10m&timezone=Asia%2FShanghai";
        JSONObject json = getJson(url);
        JSONObject current = json.getJSONObject("current");
        if (current == null) {
            return city + "天气查询失败";
        }
        return city + "天气：" + weatherText(current.getInt("weather_code", 0))
                + "，温度 " + current.getStr("temperature_2m") + "℃，风速 "
                + current.getStr("wind_speed_10m") + " km/h（免费气象数据）";
    }

    public String route(String profile, String origin, String destination, String modeName) {
        double[] from = parseLocation(origin);
        double[] to = parseLocation(destination);
        String url = String.format(Locale.US,
                "https://router.project-osrm.org/route/v1/%s/%.6f,%.6f;%.6f,%.6f?overview=false&steps=true",
                profile, from[0], from[1], to[0], to[1]);
        JSONObject json = getJson(url);
        JSONArray routes = json.getJSONArray("routes");
        if (routes == null || routes.isEmpty()) {
            return modeName + "路线规划失败";
        }
        JSONObject route = routes.getJSONObject(0);
        double distanceMeter = route.getDouble("distance", 0d);
        double durationSeconds = route.getDouble("duration", 0d);
        // 公共 OSRM 演示服务经常只有驾车路网，foot 结果会接近车速，这里按步行速度校正
        if ("foot".equals(profile) && distanceMeter > 0) {
            double speedKmh = durationSeconds <= 0 ? 99 : (distanceMeter / durationSeconds) * 3.6;
            if (speedKmh > 7.5) {
                durationSeconds = distanceMeter / 1.25;
            }
        }
        double minutes = Math.max(1, Math.round(durationSeconds / 60.0));
        long distance = Math.round(distanceMeter);
        return modeName + "：约 " + (long) minutes + " 分钟，" + distance + " 米（免费路径规划）";
    }

    public String transit(String origin, String destination) {
        String walking = route("foot", origin, destination, "步行");
        String driving = route("driving", origin, destination, "驾车/打车");
        return "当前未配置高德 Key，免费地图暂不提供完整公交/地铁换乘明细。可参考：\n"
                + walking + "\n" + driving
                + "\n若路程超过 2 公里，约会通勤通常优先地铁/公交，其次打车。配置高德 Key 后可返回具体换乘方案。";
    }

    public String distance(String origins, String destination, String type) {
        String profile = "3".equals(type) ? "foot" : "driving";
        String mode = "3".equals(type) ? "步行" : "驾车";
        return route(profile, origins.split(";")[0], destination, mode);
    }

    private JSONArray nominatimSearch(String query, int limit) {
        sleepQuietly();
        String url = "https://nominatim.openstreetmap.org/search?format=json&addressdetails=0&limit="
                + limit + "&q=" + URLEncoder.encode(query, StandardCharsets.UTF_8);
        String body = MapHttpClient.get(url, USER_AGENT);
        if (!JSONUtil.isTypeJSONArray(body)) {
            log.warn("Nominatim 返回异常: {}", body);
            return new JSONArray();
        }
        return JSONUtil.parseArray(body);
    }

    private JSONObject getJson(String url) {
        String body = MapHttpClient.get(url, USER_AGENT);
        return JSONUtil.parseObj(body);
    }

    private String formatNominatimPoi(JSONObject place) {
        String name = StrUtil.blankToDefault(place.getStr("name"), place.getStr("display_name"));
        return "- " + name
                + "｜类型：" + StrUtil.blankToDefault(place.getStr("type"), "地点")
                + "｜地址：" + place.getStr("display_name")
                + "｜坐标：" + toAmapLocation(place);
    }

    private String toAmapLocation(JSONObject place) {
        return place.getStr("lon") + "," + place.getStr("lat");
    }

    private String joinQuery(String primary, String city) {
        if (StrUtil.isBlank(city)) {
            return primary + ", 中国";
        }
        if (StrUtil.contains(primary, city)) {
            return primary + ", 中国";
        }
        return primary + ", " + city + ", 中国";
    }

    private double[] parseLocation(String location) {
        String[] parts = location.split(",");
        if (parts.length < 2) {
            throw new IllegalArgumentException("坐标格式应为 经度,纬度");
        }
        return new double[]{Double.parseDouble(parts[0].trim()), Double.parseDouble(parts[1].trim())};
    }

    private int parseRadius(String radius) {
        try {
            int value = Integer.parseInt(StrUtil.blankToDefault(radius, "3000"));
            return Math.min(Math.max(value, 500), 8000);
        } catch (Exception e) {
            return 3000;
        }
    }

    private String buildOverpassFilter(String keywords) {
        String text = StrUtil.blankToDefault(keywords, "");
        if (text.contains("咖啡")) {
            return "[amenity=cafe]";
        }
        if (text.contains("餐") || text.contains("吃") || text.contains("饭")) {
            return "[amenity=restaurant]";
        }
        if (text.contains("电影") || text.contains("影院")) {
            return "[amenity=cinema]";
        }
        if (text.contains("公园") || text.contains("散步")) {
            return "[leisure=park]";
        }
        if (text.contains("博物") || text.contains("展")) {
            return "[tourism=museum]";
        }
        return "[name]";
    }

    private String weatherText(int code) {
        if (code == 0) {
            return "晴";
        }
        if (code <= 3) {
            return "多云";
        }
        if (code <= 48) {
            return "有雾";
        }
        if (code <= 67) {
            return "有雨";
        }
        if (code <= 77) {
            return "有雪";
        }
        if (code <= 82) {
            return "阵雨";
        }
        return "天气复杂，建议出行前再确认";
    }

    private void sleepQuietly() {
        try {
            Thread.sleep(1100);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
