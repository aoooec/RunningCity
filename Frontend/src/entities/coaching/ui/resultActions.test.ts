import { describe, expect, it } from "vitest";
import type { CoachingResult } from "../model/types";
import { availableCoachingActions } from "./resultActions";

function result(overrides: Partial<CoachingResult> = {}): CoachingResult {
  return {
    sessionId: 11,
    resultKind: "PROPOSAL",
    report: { text: "report", evidenceRefs: [] },
    proposal: null,
    reportOnlyReason: null,
    decision: null,
    maintainAction: null,
    maintainAllowed: false,
    rejectAllowed: false,
    expectedActiveMissionId: null,
    seen: false,
    createdAt: "2026-09-05T00:00:00Z",
    ...overrides,
  };
}

describe("server-authoritative coaching actions", () => {
  it("uses result kind and public allow flags", () => {
    expect(availableCoachingActions(result())).toEqual(["ACCEPT"]);
    expect(availableCoachingActions(result({ maintainAllowed: true }))).toEqual([
      "ACCEPT",
      "MAINTAIN",
    ]);
    expect(availableCoachingActions(result({ rejectAllowed: true }))).toEqual([
      "ACCEPT",
      "REJECT",
    ]);
    expect(availableCoachingActions(result({ resultKind: "REPORT_ONLY", maintainAllowed: true })))
      .toEqual(["REPORT_MAINTAIN"]);
  });

  it("offers no action after a terminal action", () => {
    expect(availableCoachingActions(result({ maintainAction: { missionId: 2, maintainedAt: "now" } })))
      .toEqual([]);
  });
});
