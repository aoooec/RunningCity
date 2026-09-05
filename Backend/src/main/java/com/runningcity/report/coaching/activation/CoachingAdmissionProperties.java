package com.runningcity.report.coaching.activation;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.LinkedHashSet;
import java.util.Set;

@Component
@ConfigurationProperties(prefix = "runningcity.coaching.admission")
public class CoachingAdmissionProperties {
    private boolean enabled;
    private Set<Long> allowlistedUserIds = new LinkedHashSet<>();

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public Set<Long> getAllowlistedUserIds() {
        return Set.copyOf(allowlistedUserIds);
    }

    public void setAllowlistedUserIds(Set<Long> allowlistedUserIds) {
        this.allowlistedUserIds = allowlistedUserIds == null
                ? new LinkedHashSet<>()
                : new LinkedHashSet<>(allowlistedUserIds);
    }
}
