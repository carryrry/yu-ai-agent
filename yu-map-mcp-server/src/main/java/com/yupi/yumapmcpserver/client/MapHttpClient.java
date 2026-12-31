package com.yupi.yumapmcpserver.client;

import cn.hutool.core.util.StrUtil;
import lombok.extern.slf4j.Slf4j;

import java.net.InetSocketAddress;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;

/**
 * 地图 HTTP 调用。优先使用系统代理，兼容本机需要代理才能访问的免费地图接口。
 */
@Slf4j
public final class MapHttpClient {

    private static volatile HttpClient client;

    private MapHttpClient() {
    }

    public static synchronized void enableSystemProxy() {
        System.setProperty("java.net.useSystemProxies", "true");
        HttpClient.Builder builder = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NORMAL);
        ProxySelector selector = ProxySelector.getDefault();
        InetSocketAddress windowsProxy = readWindowsUserProxy();
        if (windowsProxy != null) {
            builder.proxy(ProxySelector.of(windowsProxy));
            log.info("地图 HTTP 使用 Windows 用户代理: {}", windowsProxy);
        } else if (selector != null) {
            builder.proxy(selector);
            log.info("地图 HTTP 使用系统 ProxySelector: {}", selector.select(URI.create("https://nominatim.openstreetmap.org")));
        }
        client = builder.build();
    }

    public static String get(String url, String userAgent) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(20))
                    .header("User-Agent", userAgent)
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            HttpResponse<String> response = client().send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() >= 400) {
                throw new IllegalStateException("HTTP " + response.statusCode() + " / " + url);
            }
            return response.body();
        } catch (Exception e) {
            throw new IllegalStateException("请求失败: " + e.getMessage(), e);
        }
    }

    public static String getDirect(String url) {
        try {
            HttpClient directClient = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(15))
                    .followRedirects(HttpClient.Redirect.NORMAL)
                    .build();
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(20))
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            HttpResponse<String> response = directClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() >= 400) {
                throw new IllegalStateException("HTTP " + response.statusCode() + " / " + url);
            }
            return response.body();
        } catch (Exception e) {
            throw new IllegalStateException("请求失败: " + e.getMessage(), e);
        }
    }

    public static String postForm(String url, Map<String, String> form, String userAgent) {
        try {
            String body = form.entrySet().stream()
                    .map(entry -> encode(entry.getKey()) + "=" + encode(entry.getValue()))
                    .reduce((a, b) -> a + "&" + b)
                    .orElse("");
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(25))
                    .header("User-Agent", userAgent)
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            HttpResponse<String> response = client().send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() >= 400) {
                throw new IllegalStateException("HTTP " + response.statusCode() + " / " + url);
            }
            return response.body();
        } catch (Exception e) {
            throw new IllegalStateException("请求失败: " + e.getMessage(), e);
        }
    }

    private static HttpClient client() {
        if (client == null) {
            enableSystemProxy();
        }
        return client;
    }

    private static InetSocketAddress readWindowsUserProxy() {
        String proxy = System.getProperty("https.proxyHost");
        String port = System.getProperty("https.proxyPort");
        if (StrUtil.isNotBlank(proxy) && StrUtil.isNotBlank(port)) {
            return new InetSocketAddress(proxy, Integer.parseInt(port));
        }
        try {
            Process process = new ProcessBuilder("reg", "query",
                    "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Internet Settings")
                    .redirectErrorStream(true)
                    .start();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            process.waitFor();
            if (!output.contains("ProxyEnable") || !output.matches("(?s).*ProxyEnable\\s+REG_DWORD\\s+0x1.*")) {
                return null;
            }
            var matcher = java.util.regex.Pattern.compile("ProxyServer\\s+REG_SZ\\s+(\\S+)").matcher(output);
            if (!matcher.find()) {
                return null;
            }
            String server = matcher.group(1).replace("http://", "").replace("https://", "");
            String[] parts = server.split(":");
            if (parts.length == 2) {
                return new InetSocketAddress(parts[0], Integer.parseInt(parts[1]));
            }
        } catch (Exception e) {
            log.warn("读取 Windows 代理失败: {}", e.getMessage());
        }
        return null;
    }

    private static String encode(String value) {
        return java.net.URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
