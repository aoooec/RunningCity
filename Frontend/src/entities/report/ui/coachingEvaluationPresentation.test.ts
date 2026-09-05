import { describe, expect, it } from "vitest";
import type { CoachingEvaluation } from "./coachingEvaluationPresentation";
import { presentCoachingEvaluation } from "./coachingEvaluationPresentation";

function evaluation(
  fields: Partial<CoachingEvaluation>,
): CoachingEvaluation {
  return {
    state: "EVALUATED",
    outcome: "MET",
    reason: "TARGET_REACHED",
    targetMetres: 5_000,
    completionStatus: "COMPLETED_BY_THIS_RUN",
    ...fields,
  };
}

describe("coaching evaluation presentation", () => {
  it("explains non-applicable and pending states", () => {
    expect(presentCoachingEvaluation(evaluation({ state: "NOT_APPLICABLE" }))).toEqual({
      headline: "이 러닝 당시 적용 중인 코칭 목표가 없었어요.",
      detail: null,
      target: null,
    });
    expect(presentCoachingEvaluation(evaluation({ state: "PENDING" }))).toEqual({
      headline: "이번 러닝의 목표 달성 여부를 확인하고 있어요.",
      detail: null,
      target: null,
    });
  });

  it("separates a newly completed target from an already completed target", () => {
    expect(presentCoachingEvaluation(evaluation({}))).toMatchObject({
      headline: "이번 러닝은 5.00km 목표를 충족했어요.",
      detail: "이번 러닝으로 목표가 완료됐어요.",
    });
    expect(presentCoachingEvaluation(evaluation({ completionStatus: "ALREADY_COMPLETED" }))).toMatchObject({
      headline: "이번 러닝은 5.00km 목표를 충족했어요.",
      detail: "목표는 이전 러닝에서 이미 완료됐어요.",
    });
  });

  it("states that an unmet target remains active", () => {
    expect(presentCoachingEvaluation(evaluation({
      outcome: "NOT_MET",
      reason: "BELOW_TARGET",
      completionStatus: "MISSION_REMAINS_ACTIVE",
    }))).toMatchObject({
      headline: "이번 러닝은 5.00km 목표에 미달했어요.",
      detail: "코칭 목표는 계속 진행 중이에요.",
    });
  });

  it.each([
    ["DISTANCE_MISSING", "위치 기록이 없어"],
    ["DISTANCE_INVALID", "위치 기록 오류로"],
  ] as const)("explains the %s unverifiable reason", (reason, prefix) => {
    const result = presentCoachingEvaluation(evaluation({
      outcome: "UNVERIFIABLE",
      reason,
      completionStatus: "MISSION_REMAINS_ACTIVE",
    }));
    expect(result.headline).toContain(prefix);
    expect(result.detail).toBe("코칭 목표는 계속 진행 중이에요.");
  });
});
