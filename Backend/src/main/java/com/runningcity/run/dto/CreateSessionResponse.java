package com.runningcity.run.dto;

import lombok.*;

import java.time.Instant;

@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CreateSessionResponse {
    private Long sessionId;
    private ExperienceMode experienceMode;

    public enum ExperienceMode {
        LEGACY,
        COACHING_V1
    }
}
