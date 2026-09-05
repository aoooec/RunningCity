import { describe, expect, it } from "vitest";
import type { ActiveRunMarker } from "@/features/running/model/useActiveRunStore";
import { canEnterRunningRoute } from "./runningRouteAccess";

const marker: ActiveRunMarker = {
  ownerUserId: 7,
  sessionId: 11,
  experienceMode: "COACHING_V1",
  nativeState: "RUNNING",
};

function coaching(overrides: Partial<Parameters<typeof canEnterRunningRoute>[0]> = {}) {
  return canEnterRunningRoute({
    isEntry: false,
    experienceMode: "COACHING_V1",
    userId: 7,
    sessionId: 11,
    marker,
    serverCurrentSessionId: 11,
    ...overrides,
  });
}

describe("running route access", () => {
  it("requires owner marker, native active state, and current server session for coaching", () => {
    expect(coaching()).toBe(true);
    expect(coaching({ marker: { ...marker, nativeState: "PAUSED" } })).toBe(true);
    expect(coaching({ marker: { ...marker, ownerUserId: 8 } })).toBe(false);
    expect(coaching({ marker: { ...marker, nativeState: "STOPPED" } })).toBe(false);
    expect(coaching({ marker: { ...marker, nativeState: "IDLE" } })).toBe(false);
    expect(coaching({ serverCurrentSessionId: 12 })).toBe(false);
    expect(coaching({ serverCurrentSessionId: null })).toBe(false);
  });

  it("preserves legacy marker ownership and entry route behavior", () => {
    expect(coaching({
      experienceMode: "LEGACY",
      marker: { ...marker, experienceMode: "LEGACY", nativeState: "IDLE" },
      serverCurrentSessionId: null,
    })).toBe(true);
    expect(coaching({ isEntry: true, marker: null, serverCurrentSessionId: null })).toBe(true);
    expect(coaching({ isEntry: true, sessionId: undefined })).toBe(false);
  });
});
