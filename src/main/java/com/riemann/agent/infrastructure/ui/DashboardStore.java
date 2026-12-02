package com.riemann.agent.infrastructure.ui;

import java.util.List;
import java.util.Optional;

/** Storage SPI for saved dashboards; lookups are scoped by the authenticated user. */
public interface DashboardStore {

    void save(Dashboard dashboard);

    Optional<Dashboard> find(String id, String userId);

    List<Dashboard> list(String userId);
}
