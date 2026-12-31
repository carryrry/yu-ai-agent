package com.yupi.yumapmcpserver.client;

import cn.hutool.core.util.StrUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * 地图能力门面：配置了高德 Key 走高德，否则走免费地图。
 */
@Service
@Slf4j
public class MapFacade {

    private final AmapMapClient amapMapClient;
    private final OsmMapClient osmMapClient;
    private final boolean useAmap;

    public MapFacade(AmapMapClient amapMapClient,
                     OsmMapClient osmMapClient,
                     @Value("${amap.api-key:}") String amapApiKey) {
        this.amapMapClient = amapMapClient;
        this.osmMapClient = osmMapClient;
        this.useAmap = isValidKey(amapApiKey);
        log.info("地图 MCP 数据源: {}", useAmap ? "高德地图" : "免费地图 OpenStreetMap/OSRM/Open-Meteo");
    }

    public boolean isUseAmap() {
        return useAmap;
    }

    public String geo(String address, String city) {
        return useAmap ? amapMapClient.geo(address, city) : osmMapClient.geo(address, city);
    }

    public String textSearch(String keywords, String city) {
        return useAmap ? amapMapClient.textSearch(keywords, city) : osmMapClient.textSearch(keywords, city);
    }

    public String aroundSearch(String location, String keywords, String radius) {
        return useAmap ? amapMapClient.aroundSearch(location, keywords, radius) : osmMapClient.aroundSearch(location, keywords, radius);
    }

    public String weather(String city) {
        return useAmap ? amapMapClient.weather(city) : osmMapClient.weather(city);
    }

    public String walking(String origin, String destination) {
        return useAmap ? amapMapClient.walking(origin, destination) : osmMapClient.route("foot", origin, destination, "步行");
    }

    public String driving(String origin, String destination) {
        return useAmap ? amapMapClient.driving(origin, destination) : osmMapClient.route("driving", origin, destination, "驾车/打车");
    }

    public String transit(String origin, String destination, String city, String cityd) {
        return useAmap ? amapMapClient.transit(origin, destination, city, cityd) : osmMapClient.transit(origin, destination);
    }

    public String distance(String origins, String destination, String type) {
        return useAmap ? amapMapClient.distance(origins, destination, type) : osmMapClient.distance(origins, destination, type);
    }

    private boolean isValidKey(String key) {
        if (StrUtil.isBlank(key)) {
            return false;
        }
        String trimmed = key.trim();
        return !"你的 API Key".equals(trimmed)
                && !"your-api-key".equalsIgnoreCase(trimmed)
                && !"改为你的 API Key".equals(trimmed);
    }
}
