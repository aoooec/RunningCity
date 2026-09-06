import { fireEvent, render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { ReportDetail } from "@/entities/report/model/types";
import ReportDetailPage from "./ReportDetailPage";

interface QueryState {
  data: ReportDetail | undefined;
  isLoading: boolean;
  isError: boolean;
  refetch: () => unknown;
}

const mocks = vi.hoisted(() => ({
  query: vi.fn<() => QueryState>(),
  refetch: vi.fn(),
}));

vi.mock("react-router-dom", () => ({
  useLocation: () => ({ state: null }),
  useParams: () => ({ sid: "41" }),
}));
vi.mock("@/entities/report/api/useReportDetailQuery", () => ({
  useReportDetailQuery: () => mocks.query(),
}));
vi.mock("@/entities/report/api/useRegenerateAiReport", () => ({
  useRegenerateAiReport: () => ({ mutate: vi.fn(), isPending: false }),
}));
vi.mock("@/features/running/model/useActiveRunStore", () => ({
  useActiveRunStore: (selector: (state: { lastFinished: null }) => unknown) =>
    selector({ lastFinished: null }),
}));
vi.mock("@/features/auth/model/useAuthStore", () => ({
  useAuthStore: (selector: (state: { user: { userId: number } }) => unknown) =>
    selector({ user: { userId: 7 } }),
}));
vi.mock("@/entities/coaching/ui/CoachingJourneyPanel", () => ({
  CoachingJourneyPanel: () => <div>coaching journey</div>,
}));
vi.mock("@/shared/ui/IconButtons", () => ({
  BackIconButton: ({ onClick }: { onClick: () => void }) => (
    <button type="button" onClick={onClick}>상세 뒤로</button>
  ),
}));

const detail = {
  type: "NORMAL" as const,
  summary: {
    totalSteps: 100,
    totalDistance: null,
    totalCalories: 20,
    avgHeartRate: 140,
    duration: 60,
    avgCadence: 165,
    avgPace: null,
    elevation: null,
  },
  rewards: { credit: 0, exp: 0 },
  aiReport: null,
  coachingEvaluation: null,
};

afterEach(() => {
  vi.clearAllMocks();
});

describe("ReportDetailPage route and recovery states", () => {
  it("omits the entire route area when no route was measured", () => {
    mocks.query.mockReturnValue({
      data: detail,
      isLoading: false,
      isError: false,
      refetch: mocks.refetch,
    });

    render(<ReportDetailPage />);

    expect(screen.queryByTestId("report-route-map")).toBeNull();
    expect(screen.queryByText("경로 측정 안 됨")).toBeNull();
    expect(screen.getByText("00:01:00")).toBeTruthy();
  });

  it("centers loading feedback in the available content area", () => {
    mocks.query.mockReturnValue({
      data: undefined,
      isLoading: true,
      isError: false,
      refetch: mocks.refetch,
    });

    render(<ReportDetailPage />);

    const status = screen.getByRole("status");
    expect(status.textContent).toContain("러닝 기록을 불러오는 중");
    expect(status.parentElement?.className).toContain("items-center");
  });

  it("offers bounded retry and back recovery after a load failure", () => {
    const back = vi.spyOn(window.history, "back").mockImplementation(() => undefined);
    mocks.query.mockReturnValue({
      data: undefined,
      isLoading: false,
      isError: true,
      refetch: mocks.refetch,
    });

    render(<ReportDetailPage />);
    fireEvent.click(screen.getByRole("button", { name: "다시 시도" }));
    fireEvent.click(screen.getByRole("button", { name: "이전으로" }));

    expect(mocks.refetch).toHaveBeenCalledTimes(1);
    expect(back).toHaveBeenCalledTimes(1);
    back.mockRestore();
  });
});
