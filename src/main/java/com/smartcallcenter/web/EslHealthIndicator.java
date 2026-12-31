package com.smartcallcenter.web;

import com.smartcallcenter.fs.EslGateway;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

@Component
public class EslHealthIndicator implements HealthIndicator {

    private final EslGateway esl;

    public EslHealthIndicator(EslGateway esl) {
        this.esl = esl;
    }

    @Override
    public Health health() {
        return esl.isConnected()
                ? Health.up().withDetail("addr", esl.serverAddr()).build()
                : Health.down().withDetail("reason", "ESL inbound connection is not established").build();
    }
}
