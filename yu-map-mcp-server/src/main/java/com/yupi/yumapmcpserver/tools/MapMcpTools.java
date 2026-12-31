package com.yupi.yumapmcpserver.tools;

import com.yupi.yumapmcpserver.client.MapFacade;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Service;

/**
 * 面向约会咨询的地图 MCP 工具。
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class MapMcpTools {

    private final MapFacade mapFacade;

    @Tool(name = "maps_geo", description = "将城市、区县、商圈或地标解析为经纬度坐标，坐标格式为 经度,纬度")
    public String mapsGeo(
            @ToolParam(description = "结构化地址，如 静安区 或 上海静安寺") String address,
            @ToolParam(description = "城市名，如 上海", required = false) String city) {
        return safeCall("maps_geo", () -> mapFacade.geo(address, city));
    }

    @Tool(name = "maps_text_search", description = "按关键词在指定城市搜索约会相关地点，如餐厅、公园、咖啡馆、电影院")
    public String mapsTextSearch(
            @ToolParam(description = "搜索关键词，如 情侣餐厅、公园、咖啡馆") String keywords,
            @ToolParam(description = "城市名，如 上海", required = false) String city) {
        return safeCall("maps_text_search", () -> mapFacade.textSearch(keywords, city));
    }

    @Tool(name = "maps_around_search", description = "在某个坐标周边搜索约会地点，location 格式为 经度,纬度")
    public String mapsAroundSearch(
            @ToolParam(description = "中心点坐标，格式 经度,纬度") String location,
            @ToolParam(description = "关键词，如 餐厅、公园、咖啡馆", required = false) String keywords,
            @ToolParam(description = "搜索半径，单位米，默认 3000", required = false) String radius) {
        return safeCall("maps_around_search", () -> mapFacade.aroundSearch(location, keywords, radius));
    }

    @Tool(name = "maps_weather", description = "查询指定城市当前天气，便于判断室内或室外约会")
    public String mapsWeather(@ToolParam(description = "城市名或区县，如 上海") String city) {
        return safeCall("maps_weather", () -> mapFacade.weather(city));
    }

    @Tool(name = "maps_direction_walking", description = "规划两点之间的步行路线，坐标格式为 经度,纬度")
    public String mapsDirectionWalking(
            @ToolParam(description = "起点坐标，格式 经度,纬度") String origin,
            @ToolParam(description = "终点坐标，格式 经度,纬度") String destination) {
        return safeCall("maps_direction_walking", () -> mapFacade.walking(origin, destination));
    }

    @Tool(name = "maps_direction_transit_integrated", description = "规划公交或地铁通勤方案，跨城时需提供起终点城市")
    public String mapsDirectionTransit(
            @ToolParam(description = "起点坐标，格式 经度,纬度") String origin,
            @ToolParam(description = "终点坐标，格式 经度,纬度") String destination,
            @ToolParam(description = "起点城市，如 上海") String city,
            @ToolParam(description = "终点城市，默认同起点城市", required = false) String cityd) {
        return safeCall("maps_direction_transit_integrated", () -> mapFacade.transit(origin, destination, city, cityd));
    }

    @Tool(name = "maps_direction_driving", description = "规划驾车或打车路线，坐标格式为 经度,纬度")
    public String mapsDirectionDriving(
            @ToolParam(description = "起点坐标，格式 经度,纬度") String origin,
            @ToolParam(description = "终点坐标，格式 经度,纬度") String destination) {
        return safeCall("maps_direction_driving", () -> mapFacade.driving(origin, destination));
    }

    @Tool(name = "maps_distance", description = "测量两点距离和预计耗时。type: 1驾车 0直线 3步行")
    public String mapsDistance(
            @ToolParam(description = "起点坐标，可多个，用分号分隔，格式 经度,纬度") String origins,
            @ToolParam(description = "终点坐标，格式 经度,纬度") String destination,
            @ToolParam(description = "距离类型：1驾车 0直线 3步行", required = false) String type) {
        return safeCall("maps_distance", () -> mapFacade.distance(origins, destination, type));
    }

    private String safeCall(String toolName, ToolAction action) {
        try {
            String result = action.run();
            log.info("{} => {}", toolName, result);
            return result;
        } catch (Exception e) {
            log.error("{} 调用失败", toolName, e);
            return toolName + " 调用失败：" + e.getMessage();
        }
    }

    @FunctionalInterface
    private interface ToolAction {
        String run();
    }
}
