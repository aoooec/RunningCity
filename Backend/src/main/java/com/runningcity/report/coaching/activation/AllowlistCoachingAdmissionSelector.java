package com.runningcity.report.coaching.activation;

import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
public class AllowlistCoachingAdmissionSelector implements CoachingAdmissionSelector {
    static final String LANE = "COACHING_V1";
    static final String POLICY_VERSION = "RCV2-COACHING-ADMISSION-001";

    private final CoachingAdmissionProperties properties;

    public AllowlistCoachingAdmissionSelector(CoachingAdmissionProperties properties) {
        this.properties = properties;
    }

    @Override
    public Optional<Selection> select(
            long authenticatedUserId,
            String runType,
            String deviceType
    ) {
        if (!properties.isEnabled()
                || !properties.getAllowlistedUserIds().contains(authenticatedUserId)
                || !"NORMAL".equals(runType)
                || !"PHONE".equals(deviceType)) {
            return Optional.empty();
        }
        return Optional.of(new Selection(LANE, POLICY_VERSION));
    }
}
