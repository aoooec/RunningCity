import { act, render, screen, waitFor } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { getCoachingResult, getCoachingStatus, getReflection, submitReflection } from "../api";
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
  it("drops the previous result when the route changes to another session", async () => {
    vi.mocked(getReflection).mockImplementation((sessionId) => Promise.resolve({
      sessionId,
      state: "SKIPPED_BY_USER",
      waitStartedAt: "2026-09-05T11:59:00.000Z",
      deadlineAt: "2026-09-05T12:10:00.000Z",
      terminalAt: "2026-09-05T12:00:00.000Z",
      latestVersion: null,
    }));
    vi.mocked(getCoachingStatus).mockImplementation((sessionId) => Promise.resolve(sessionId === 11
      ? { status: "SUCCEEDED", retryAllowed: false, retryAvailableAt: null }
      : {
          status: "FAILED_RETRYABLE",
          retryAllowed: true,
          retryAvailableAt: "2026-09-05T12:01:00.000Z",
        }));
    vi.mocked(getCoachingResult).mockResolvedValue({
      sessionId: 11,
      resultKind: "PROPOSAL",
      report: { text: "이전 러닝 코칭", evidenceRefs: [] },
      proposal: {
        metric: "DISTANCE",
        operator: "GTE",
        unit: "M",
        targetMetres: 5_000,
        reason: "이전 목표",
        evidenceRefs: [],
      },
      reportOnlyReason: null,
      decision: null,
      maintainAction: null,
      maintainAllowed: false,
      rejectAllowed: true,
      expectedActiveMissionId: null,
      seen: true,
      createdAt: "2026-09-05T12:00:00.000Z",
    });

    const view = render(<CoachingJourneyPanel sessionId={11} />);
    await waitFor(() => expect(screen.getByText("이전 러닝 코칭")).toBeTruthy());

    view.rerender(<CoachingJourneyPanel sessionId={12} />);

    await waitFor(() => expect(screen.getByRole("button", { name: "같은 기록으로 다시 시도" })).toBeTruthy());
    expect(screen.queryByText("이전 러닝 코칭")).toBeNull();
    expect(getCoachingResult).toHaveBeenCalledTimes(1);
  });

  it("recovers a result that becomes readable after the succeeded status", async () => {
    vi.useFakeTimers();
    vi.mocked(getReflection).mockResolvedValue({
      sessionId: 11,
      state: "SUBMITTED",
      waitStartedAt: "2026-09-05T11:59:00.000Z",
      deadlineAt: "2026-09-05T12:10:00.000Z",
      terminalAt: "2026-09-05T12:00:00.000Z",
      latestVersion: null,
    });
    vi.mocked(getCoachingStatus).mockResolvedValue({
      status: "SUCCEEDED",
      retryAllowed: false,
      retryAvailableAt: null,
    });
    vi.mocked(getCoachingResult)
      .mockRejectedValueOnce(new Error("result projection pending"))
      .mockResolvedValueOnce({
        sessionId: 11,
        resultKind: "REPORT_ONLY",
        report: { text: "이번 달리기 기록을 바탕으로 다음 목표를 준비했어요.", evidenceRefs: [] },
        proposal: null,
        reportOnlyReason: "DISTANCE_MISSING",
        decision: null,
        maintainAction: null,
        maintainAllowed: false,
        rejectAllowed: false,
        expectedActiveMissionId: null,
        seen: true,
        createdAt: "2026-09-05T12:00:00.000Z",
      });

    await act(async () => {
      render(<CoachingJourneyPanel sessionId={11} />);
      await Promise.resolve();
      await Promise.resolve();
      await Promise.resolve();
    });
    expect(screen.getByRole("status").textContent).toContain("코칭 결과를 불러오는 중");

    await act(async () => {
      await vi.advanceTimersByTimeAsync(1_500);
    });
    expect(screen.getByText("이번 달리기 기록을 바탕으로 다음 목표를 준비했어요.")).toBeTruthy();
  });

  it("keeps a saved reflection and polls when the first status read is unavailable", async () => {
    vi.mocked(getReflection).mockResolvedValue({
      sessionId: 11,
      state: "WAITING",
      waitStartedAt: "2026-09-05T11:59:00.000Z",
      deadlineAt: "2026-09-05T12:10:00.000Z",
      terminalAt: null,
      latestVersion: null,
    });
    vi.mocked(submitReflection).mockResolvedValue({
      sessionId: 11,
      state: "SUBMITTED",
      waitStartedAt: "2026-09-05T11:59:00.000Z",
      deadlineAt: "2026-09-05T12:10:00.000Z",
      terminalAt: "2026-09-05T12:00:00.000Z",
      latestVersion: {
        version: 1,
        perceivedEffort: 3,
        satisfaction: 2,
        note: null,
        submittedAt: "2026-09-05T12:00:00.000Z",
        updatedAt: "2026-09-05T12:00:00.000Z",
      },
    });
    vi.mocked(getCoachingStatus).mockRejectedValueOnce(new Error("projection pending"));

    await act(async () => {
      render(<CoachingJourneyPanel sessionId={11} />);
      await Promise.resolve();
      await Promise.resolve();
    });
    await act(async () => {
      screen.getByRole("button", { name: "회고 저장" }).click();
      await Promise.resolve();
      await Promise.resolve();
    });

    expect(screen.queryByText("회고를 저장하지 못했습니다.")).toBeNull();
    expect(screen.getByText("러닝 기록을 바탕으로 코칭을 준비하고 있어요.")).toBeTruthy();
  });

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
    const availability = screen.getByText(/부터 다시 시도할 수 있어요/).textContent ?? "";
    expect(availability).toContain("월");
    expect(availability).toContain("일");
    expect(availability).not.toMatch(/AM|PM|\//);

    await act(async () => {
      await vi.advanceTimersByTimeAsync(60_000);
    });

    expect(getCoachingStatus).toHaveBeenCalledTimes(2);
    expect(screen.getByRole("button", { name: "같은 기록으로 다시 시도" })).toBeTruthy();
  });
});
