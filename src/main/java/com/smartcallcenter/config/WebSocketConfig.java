package com.smartcallcenter.config;

import com.smartcallcenter.call.SessionRegistry;
import com.smartcallcenter.media.AudioForkEndpoint;
import jakarta.annotation.PostConstruct;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.server.standard.ServerEndpointExporter;

@Configuration
public class WebSocketConfig {

    private final SessionRegistry registry;

    public WebSocketConfig(SessionRegistry registry) {
        this.registry = registry;
    }

    @PostConstruct
    public void bindEndpointRegistry() {
        AudioForkEndpoint.bindRegistry(registry);
    }

    @Bean
    public ServerEndpointExporter serverEndpointExporter() {
        return new ServerEndpointExporter();
    }
}
