package com.runningcity.report.coaching.activation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.runningcity.run.dto.CreateSessionRequest;
import com.runningcity.run.port.RunCompletionJobPort;
import com.runningcity.run.repository.RunNativeRepository;
import com.runningcity.run.service.RunService;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AllowlistCoachingAdmissionSelectorTest {
    @Test
    void admissionIsDefaultOffAndRequiresAllowlistedNormalPhoneSession() {
        CoachingAdmissionProperties properties = new CoachingAdmissionProperties();
        properties.setAllowlistedUserIds(Set.of(7L));
        AllowlistCoachingAdmissionSelector selector =
                new AllowlistCoachingAdmissionSelector(properties);

        assertTrue(selector.select(7L, "NORMAL", "PHONE").isEmpty());

        properties.setEnabled(true);
        assertTrue(selector.select(8L, "NORMAL", "PHONE").isEmpty());
        assertTrue(selector.select(7L, "ENTRY", "PHONE").isEmpty());
        assertTrue(selector.select(7L, "NORMAL", "WATCH").isEmpty());

        CoachingAdmissionSelector.Selection selected = selector.select(
                7L, "NORMAL", "PHONE"
        ).orElseThrow();
        assertEquals("COACHING_V1", selected.lane());
        assertEquals("RCV2-COACHING-ADMISSION-001", selected.policyVersion());
    }

    @Test
    void selectedLaneIsPersistedInTheOriginalSessionInsert() {
        RunNativeRepository repository = mock(RunNativeRepository.class);
        when(repository.lockOwner(7L)).thenReturn(true);
        when(repository.findActiveCoachingMissionId(7L)).thenReturn(null);
        when(repository.createSelectedSession(
                7L, "NORMAL", "PHONE", null,
                "COACHING_V1", "RCV2-COACHING-ADMISSION-001", null
        )).thenReturn(11L);
        CoachingAdmissionSelector selector = (userId, type, device) ->
                java.util.Optional.of(new CoachingAdmissionSelector.Selection(
                        "COACHING_V1", "RCV2-COACHING-ADMISSION-001"
                ));
        RunService service = new RunService(
                repository,
                new ObjectMapper(),
                mock(RunCompletionJobPort.class),
                selector
        );
        CreateSessionRequest request = CreateSessionRequest.builder()
                .type("NORMAL")
                .deviceType("PHONE")
                .build();

        assertEquals(11L, service.createSession(7L, request).getSessionId());
        verify(repository).lockOwner(7L);
        verify(repository).hasOpenSelectedSession(7L);
        verify(repository).findActiveCoachingMissionId(7L);
        verify(repository).createSelectedSession(
                7L, "NORMAL", "PHONE", null,
                "COACHING_V1", "RCV2-COACHING-ADMISSION-001", null
        );
    }
}
