package com.riemann.agent.auth;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** Opt-in access for a shared, approved SeekDB catalog. */
@Component
public class PilotAccess {
    private final boolean enabled;
    private final Set<String> phones;

    public PilotAccess(
            @Value("${agent.pilot.enabled:false}") boolean enabled,
            @Value("${agent.pilot.phones:}") String members,
            Environment environment) {
        this.enabled = enabled;
        phones =
                Arrays.stream(members.split(","))
                        .map(String::trim)
                        .filter(value -> !value.isEmpty())
                        .collect(Collectors.toUnmodifiableSet());
        if (!enabled) return;
        if (phones.isEmpty()
                || phones.stream().anyMatch(phone -> !phone.matches("1[3-9][0-9]{9}"))) {
            throw new IllegalArgumentException("Pilot requires valid invited phone numbers");
        }
        if (!Arrays.equals(environment.getActiveProfiles(), new String[] {"seekdb"})
                || !"http".equalsIgnoreCase(environment.getProperty("agent.auth.sms.mode"))
                || environment.getProperty("agent.auth.wechat.demo-confirm", Boolean.class, true)
                || environment.getProperty("agent.a2a.client.enabled", Boolean.class, true)) {
            throw new IllegalStateException(
                    "Pilot requires SeekDB, HTTP SMS, disabled WeChat demo and disabled peer tools");
        }
    }

    public boolean enabled() {
        return enabled;
    }

    public boolean allows(String phone) {
        return !enabled || (phone != null && phones.contains(phone));
    }

    public void require(String phone) {
        if (!allows(phone))
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Invitation required");
    }
}
