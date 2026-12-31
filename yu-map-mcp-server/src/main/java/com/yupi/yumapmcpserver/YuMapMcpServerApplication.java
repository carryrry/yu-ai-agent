package com.yupi.yumapmcpserver;

import com.yupi.yumapmcpserver.client.MapHttpClient;
import com.yupi.yumapmcpserver.tools.MapMcpTools;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class YuMapMcpServerApplication {

    public static void main(String[] args) {
        MapHttpClient.enableSystemProxy();
        SpringApplication.run(YuMapMcpServerApplication.class, args);
    }

    @Bean
    public ToolCallbackProvider mapTools(MapMcpTools mapMcpTools) {
        return MethodToolCallbackProvider.builder()
                .toolObjects(mapMcpTools)
                .build();
    }
}
