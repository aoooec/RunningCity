import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import type { ReportDetail } from "../model/types";
import { ReportSummaryMetrics } from "./ReportSummaryMetrics";

function summary(
  overrides: Partial<ReportDetail["summary"]> = {},
): ReportDetail["summary"] {
  return {
    totalSteps: null,
    totalDistance: null,
    totalCalories: null,
    avgHeartRate: null,
    duration: null,
    avgCadence: null,
    avgPace: null,
    elevation: null,
    ...overrides,
  };
}

describe("report summary metrics", () => {
  it("labels missing measurements instead of inventing zero values", () => {
    render(<ReportSummaryMetrics summary={summary()} />);
    expect(screen.getAllByText("측정 안 됨")).toHaveLength(8);
    expect(screen.queryByText("0.00km")).toBeNull();
  });

  it("shows only values that were actually collected", () => {
    render(<ReportSummaryMetrics summary={summary({
      duration: 61,
      avgHeartRate: 142,
      totalSteps: 320,
    })} />);
    expect(screen.getByText("00:01:01")).toBeTruthy();
    expect(screen.getByText("142")).toBeTruthy();
    expect(screen.getAllByText("측정 안 됨")).toHaveLength(5);
  });

  it("retains measured zero rather than calling it unavailable", () => {
    render(<ReportSummaryMetrics summary={summary({
      totalDistance: 0,
      avgPace: 0,
      elevation: 0,
    })} />);
    expect(screen.getByText("0.00")).toBeTruthy();
    expect(screen.getByText("0'00\"")).toBeTruthy();
    expect(screen.getByText("0")).toBeTruthy();
  });
});
