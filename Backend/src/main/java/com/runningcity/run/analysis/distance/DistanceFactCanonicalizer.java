package com.runningcity.run.analysis.distance;

import java.math.BigDecimal;
import java.math.RoundingMode;

public final class DistanceFactCanonicalizer {

    public DistanceFact canonicalize(Double routeLengthMetres) {
        if (routeLengthMetres == null) {
            return DistanceFact.missing();
        }
        if (!Double.isFinite(routeLengthMetres)) {
            return DistanceFact.invalid(DistanceFact.Reason.NON_FINITE);
        }
        if (routeLengthMetres < 0) {
            return DistanceFact.invalid(DistanceFact.Reason.NEGATIVE);
        }

        try {
            long canonicalMetres = BigDecimal.valueOf(routeLengthMetres)
                    .setScale(0, RoundingMode.HALF_UP)
                    .longValueExact();
            return DistanceFact.available(canonicalMetres);
        } catch (ArithmeticException exception) {
            return DistanceFact.invalid(DistanceFact.Reason.OUT_OF_RANGE);
        }
    }
}
