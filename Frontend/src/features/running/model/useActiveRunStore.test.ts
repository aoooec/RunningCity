import { describe, expect, it } from "vitest";
import { canReturnToActiveRun, type ActiveRunMarker } from "./useActiveRunStore";

const marker: ActiveRunMarker = {
  ownerUserId: 7,
  sessionId: 11,
  experienceMode: "COACHING_V1",
  nativeState: "RUNNING",
};

describe("same-device active run return", () => {
  it("requires owner, local marker, native running state, and server session to all match", () => {
    expect(canReturnToActiveRun(7, 11, marker)).toBe(true);
    expect(canReturnToActiveRun(8, 11, marker)).toBe(false);
    expect(canReturnToActiveRun(7, 12, marker)).toBe(false);
    expect(canReturnToActiveRun(7, 11, { ...marker, nativeState: "PAUSED" })).toBe(true);
    expect(canReturnToActiveRun(7, 11, { ...marker, nativeState: "STOPPED" })).toBe(false);
    expect(canReturnToActiveRun(7, 11, null)).toBe(false);
  });
});
