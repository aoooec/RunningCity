import type { CoachingResult } from "../model/types";

export type CoachingAction = "ACCEPT" | "MAINTAIN" | "REJECT" | "REPORT_MAINTAIN";

export function availableCoachingActions(result: CoachingResult): CoachingAction[] {
  if (result.decision || result.maintainAction) return [];
  if (result.resultKind === "REPORT_ONLY") {
    return result.maintainAllowed ? ["REPORT_MAINTAIN"] : [];
  }
  const actions: CoachingAction[] = ["ACCEPT"];
  if (result.maintainAllowed) actions.push("MAINTAIN");
  if (result.rejectAllowed) actions.push("REJECT");
  return actions;
}
