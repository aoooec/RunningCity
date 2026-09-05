import { describe, expect, it } from "vitest";
import type { CoachingStatus } from "../model/types";
import {
  MAX_RETRY_REFRESH_DELAY_MS,
  retryAvailabilityRefreshDelay,
} from "./retryRefresh";

const blocked: CoachingStatus = {
  status: "FAILED_RETRYABLE",
  retryAllowed: false,
  retryAvailableAt: "2026-09-05T12:01:00.000Z",
};

describe("retry availability refresh", () => {
  it("schedules one refresh for the server-provided availability time", () => {
    expect(retryAvailabilityRefreshDelay(blocked, Date.parse("2026-09-05T12:00:00.000Z")))
      .toBe(60_000);
    expect(retryAvailabilityRefreshDelay(blocked, Date.parse("2026-09-05T12:02:00.000Z")))
      .toBe(0);
  });

  it("does not poll states that do not need an availability refresh", () => {
    expect(retryAvailabilityRefreshDelay({ ...blocked, retryAllowed: true }, Date.now())).toBeNull();
    expect(retryAvailabilityRefreshDelay({ ...blocked, status: "PENDING" }, Date.now())).toBeNull();
    expect(retryAvailabilityRefreshDelay({ ...blocked, retryAvailableAt: null }, Date.now())).toBeNull();
  });

  it("bounds browser timer delays", () => {
    expect(retryAvailabilityRefreshDelay({
      ...blocked,
      retryAvailableAt: "2099-01-01T00:00:00.000Z",
    }, 0)).toBe(MAX_RETRY_REFRESH_DELAY_MS);
  });
});
