package com.runningcity.report.dto;

import java.util.List;

public record ReportResponse(
        int year,
        int month,
        MonthSummary monthSummary,
        List<CalendarDay> calendarDays,
        List<RunningRecordDto> records
) {
    public record MonthSummary(
            Double totalDistanceKm,
            int totalRuns,
            String avgPace
    ) {}

    public record CalendarDay(
            int day,
            boolean hasRecord
    ) {}

    public record RunningRecordDto(
            Long sessionId,
            String date,
            Double distanceKm,
            String avgPace,
            String runningTime,
            String runningType,
            String startTime,
            String completionClassification
    ) {}
}
