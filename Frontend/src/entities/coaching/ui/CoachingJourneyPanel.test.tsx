import { act, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { getCoachingStatus, getReflection } from "../api";
import { CoachingJourneyPanel } from "./CoachingJourneyPanel";

vi.mock("../api", () => ({
  decideCoachingProposal: vi.fn(),
  getActiveMission: vi.fn(),
  getCoachingResult: vi.fn(),
  getCoachingStatus: vi.fn(),
  getReflection: vi.fn(),
  maintainReportOnlyMission: vi.fn(),
  markCoachingResultSeen: vi.fn(),
  retryCoaching: vi.fn(),
  skipReflection: vi.fn(),
  submitReflection: vi.fn(),
}));

afterEach(() => {
  vi.useRealTimers();
});

describe("CoachingJourneyPanel retry availability", () => {
  it("refetches once when the server-provided retry time arrives", async () => {
    vi.useFakeTimers();
    vi.setSystemTime("2026-09-05T12:00:00.000Z");
    vi.mocked(getReflection).mockResolvedValue({
      sessionId: 11,
      state: "SKIPPED_BY_USER",
      waitStartedAt: "2026-09-05T11:59:00.000Z",
      deadlineAt: "2026-09-05T12:10:00.000Z",
      terminalAt: "2026-09-05T12:00:00.000Z",
      latestVersion: null,
    });
    vi.mocked(getCoachingStatus)
      .mockResolvedValueOnce({
        status: "FAILED_RETRYABLE",
        retryAllowed: false,
        retryAvailableAt: "2026-09-05T12:01:00.000Z",
      })
      .mockResolvedValueOnce({
        status: "FAILED_RETRYABLE",
        retryAllowed: true,
        retryAvailableAt: "2026-09-05T12:01:00.000Z",
      });

    await act(async () => {
      render(<CoachingJourneyPanel sessionId={11} />);
      await Promise.resolve();
      await Promise.resolve();
    });
    expect(getCoachingStatus).toHaveBeenCalledTimes(1);
    expect(screen.queryByRole("button", { name: "같은 기록으로 다시 시도" })).toBeNull();

    await act(async () => {
      await vi.advanceTimersByTimeAsync(60_000);
    });

    expect(getCoachingStatus).toHaveBeenCalledTimes(2);
    expect(screen.getByRole("button", { name: "같은 기록으로 다시 시도" })).toBeTruthy();
  });
});
