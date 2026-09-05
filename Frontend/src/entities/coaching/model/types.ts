export type ReflectionState = "WAITING" | "SUBMITTED" | "SKIPPED_BY_USER" | "TIMED_OUT";

export interface Reflection {
  sessionId: number;
  state: ReflectionState;
  waitStartedAt: string;
  deadlineAt: string;
  terminalAt: string | null;
  latestVersion: {
    version: number;
    perceivedEffort: number;
    satisfaction: number;
    note: string | null;
    submittedAt: string;
    updatedAt: string;
  } | null;
}

export type CoachingJobState =
  | "WAITING_FOR_INPUTS"
  | "PENDING"
  | "PROCESSING"
  | "SUCCEEDED"
  | "FAILED_RETRYABLE"
  | "FAILED_FINAL";

export interface CoachingStatus {
  status: CoachingJobState;
  retryAllowed: boolean;
  retryAvailableAt: string | null;
}

export interface CoachingResult {
  sessionId: number;
  resultKind: "PROPOSAL" | "REPORT_ONLY";
  report: { text: string; evidenceRefs: string[] };
  proposal: {
    metric: string;
    operator: string;
    unit: string;
    targetMetres: number;
    reason: string;
    evidenceRefs: string[];
  } | null;
  reportOnlyReason: string | null;
  decision: {
    type: "ACCEPT" | "MAINTAIN" | "REJECT";
    proposalStatus: string;
    missionId: number | null;
    decidedAt: string;
  } | null;
  maintainAction: { missionId: number; maintainedAt: string } | null;
  maintainAllowed: boolean;
  rejectAllowed: boolean;
  expectedActiveMissionId: number | null;
  seen: boolean;
  createdAt: string;
}

export interface ActiveMission {
  activeMission: {
    missionId: number;
    metric: string;
    operator: string;
    unit: string;
    targetMetres: number;
    status: string;
    activatedAt: string;
  } | null;
}
