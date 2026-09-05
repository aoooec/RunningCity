import type { ReportDetail } from "../model/types";

export type CoachingEvaluation = NonNullable<ReportDetail["coachingEvaluation"]>;

export interface CoachingEvaluationPresentation {
  headline: string;
  detail: string | null;
  target: string | null;
}

function formatTarget(targetMetres: number | null): string | null {
  return targetMetres == null ? null : `${(targetMetres / 1_000).toFixed(2)}km`;
}

export function presentCoachingEvaluation(
  evaluation: CoachingEvaluation,
): CoachingEvaluationPresentation {
  if (evaluation.state === "NOT_APPLICABLE") {
    return {
      headline: "이 러닝 당시 적용 중인 코칭 목표가 없었어요.",
      detail: null,
      target: null,
    };
  }

  if (evaluation.state === "PENDING") {
    return {
      headline: "이번 러닝의 목표 달성 여부를 확인하고 있어요.",
      detail: null,
      target: null,
    };
  }

  const target = formatTarget(evaluation.targetMetres);
  const targetText = target ?? "코칭";

  if (evaluation.outcome === "MET") {
    const detail = evaluation.completionStatus === "COMPLETED_BY_THIS_RUN"
      ? "이번 러닝으로 목표가 완료됐어요."
      : evaluation.completionStatus === "ALREADY_COMPLETED"
        ? "목표는 이전 러닝에서 이미 완료됐어요."
        : null;
    return {
      headline: `이번 러닝은 ${targetText} 목표를 충족했어요.`,
      detail,
      target,
    };
  }

  if (evaluation.outcome === "NOT_MET") {
    return {
      headline: `이번 러닝은 ${targetText} 목표에 미달했어요.`,
      detail: "코칭 목표는 계속 진행 중이에요.",
      target,
    };
  }

  if (evaluation.outcome === "UNVERIFIABLE") {
    const headline = evaluation.reason === "DISTANCE_MISSING"
      ? "위치 기록이 없어 이번 러닝의 목표 달성 여부를 판정할 수 없어요."
      : evaluation.reason === "DISTANCE_INVALID"
        ? "위치 기록 오류로 이번 러닝의 목표 달성 여부를 판정할 수 없어요."
        : "이번 러닝의 목표 달성 여부를 판정할 수 없어요.";
    return {
      headline,
      detail: "코칭 목표는 계속 진행 중이에요.",
      target,
    };
  }

  return {
    headline: "이번 러닝의 코칭 결과를 표시할 수 없어요.",
    detail: null,
    target,
  };
}
