package com.riemann.agent.infrastructure.ui;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wires the interactive-A2UI foundation. */
@Configuration
public class UiConfig {

    @Bean
    public UiActionRegistry uiActionRegistry() {
        return new UiActionRegistry();
    }

    @Bean
    public DashboardStore dashboardStore() {
        return new InMemoryDashboardStore(64);
    }
}
