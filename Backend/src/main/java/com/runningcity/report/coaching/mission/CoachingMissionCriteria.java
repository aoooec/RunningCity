package com.runningcity.report.coaching.mission;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

public record CoachingMissionCriteria(
        String version,
        String sha256,
        String metric,
        String operator,
        String unit,
        long targetMetres
) {
    public static final String VERSION = "RCV2-COACHING-CRITERIA-001";

    public static CoachingMissionCriteria distance(long targetMetres) {
        if (targetMetres <= 0) {
            throw new IllegalArgumentException("targetMetres must be positive");
        }
        String canonical = VERSION + "|DISTANCE|GTE|METRES|" + targetMetres;
        try {
            String digest = HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256")
                            .digest(canonical.getBytes(StandardCharsets.UTF_8))
            );
            return new CoachingMissionCriteria(
                    VERSION, digest, "DISTANCE", "GTE", "METRES", targetMetres
            );
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
