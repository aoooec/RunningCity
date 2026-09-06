import { beforeEach, describe, expect, it, vi } from "vitest";
import { apiPost } from "@/shared/api/http";
import { decideCoachingProposal } from "./coaching";

vi.mock("@/shared/api/http", () => ({
  apiGet: vi.fn(),
  apiPost: vi.fn(),
}));

describe("decideCoachingProposal", () => {
  beforeEach(() => {
    vi.mocked(apiPost).mockReset().mockResolvedValue({});
  });

  it.each(["MAINTAIN", "REJECT"] as const)(
    "omits the accept-only mission precondition for %s",
    async (type) => {
      await decideCoachingProposal(11, type, 31);

      expect(apiPost).toHaveBeenCalledWith(
        "/v2/sessions/11/coaching/proposal/decision",
        { type, expectedActiveMissionId: null, profileSync: "NONE" },
      );
    },
  );

  it("retains the active mission precondition for acceptance", async () => {
    await decideCoachingProposal(11, "ACCEPT", 31);

    expect(apiPost).toHaveBeenCalledWith(
      "/v2/sessions/11/coaching/proposal/decision",
      { type: "ACCEPT", expectedActiveMissionId: 31, profileSync: "NONE" },
    );
  });
});
