package com.runningcity.report.coaching.activation;

import java.util.Optional;

@FunctionalInterface
public interface CoachingAdmissionSelector {
    Optional<Selection> select(long authenticatedUserId, String runType, String deviceType);

    record Selection(String lane, String policyVersion) {
        public Selection {
            if (!"COACHING_V1".equals(lane)) {
                throw new IllegalArgumentException("unsupported coaching lane");
            }
            if (!"RCV2-COACHING-ADMISSION-001".equals(policyVersion)) {
                throw new IllegalArgumentException("unsupported coaching admission policy");
            }
        }
    }
}
