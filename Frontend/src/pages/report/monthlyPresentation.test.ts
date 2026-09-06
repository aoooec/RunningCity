import { describe, expect, it } from "vitest";
import { presentDistanceKm, presentMeasuredText } from "./monthlyPresentation";

describe("monthly measurement presentation", () => {
  it("labels missing measurements without inventing zero values", () => {
    expect(presentDistanceKm(null, 1)).toBe("측정 안 됨");
    expect(presentMeasuredText(null)).toBe("측정 안 됨");
  });

  it("preserves an actually measured zero", () => {
    expect(presentDistanceKm(0, 2)).toBe("0km");
    expect(presentMeasuredText("0:00:00")).toBe("0:00:00");
  });
});
