import { apiGet, apiPost } from "@/shared/api/http";
import type { ApiResponse } from "@/shared/api/types";
import type { ActiveMission, CoachingResult, CoachingStatus, Reflection } from "../model/types";

const data = <T>(response: ApiResponse<T>) => response.data;

function idempotencyKey(): string {
  if (typeof globalThis.crypto?.randomUUID === "function") {
    return globalThis.crypto.randomUUID();
  }
  return "xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx".replace(/[xy]/g, (character) => {
    const random = Math.floor(Math.random() * 16);
    const value = character === "x" ? random : (random & 0x3) | 0x8;
    return value.toString(16);
  });
}

export async function getReflection(sessionId: number): Promise<Reflection> {
  return data(await apiGet<ApiResponse<Reflection>>(`/v2/sessions/${sessionId}/reflection`));
}

export async function submitReflection(
  sessionId: number,
  body: { perceivedEffort: number; satisfaction: number; note?: string },
): Promise<Reflection> {
  return data(await apiPost<ApiResponse<Reflection>, typeof body>(
    `/v2/sessions/${sessionId}/reflection`,
    body,
    "PUT",
    { "Idempotency-Key": idempotencyKey() },
  ));
}

export async function skipReflection(sessionId: number): Promise<Reflection> {
  return data(await apiPost<ApiResponse<Reflection>>(`/v2/sessions/${sessionId}/reflection/skip`));
}

export async function getCoachingStatus(sessionId: number): Promise<CoachingStatus> {
  return data(await apiGet<ApiResponse<CoachingStatus>>(`/v2/sessions/${sessionId}/coaching`));
}

export async function retryCoaching(sessionId: number): Promise<CoachingStatus> {
  return data(await apiPost<ApiResponse<CoachingStatus>>(`/v2/sessions/${sessionId}/coaching/retry`));
}

export async function getCoachingResult(sessionId: number): Promise<CoachingResult> {
  return data(await apiGet<ApiResponse<CoachingResult>>(`/v2/sessions/${sessionId}/coaching/result`));
}

export async function markCoachingResultSeen(sessionId: number): Promise<void> {
  await apiPost<ApiResponse<unknown>>(
    `/v2/sessions/${sessionId}/coaching/result/seen`,
    undefined,
    "PUT",
  );
}

export async function decideCoachingProposal(
  sessionId: number,
  type: "ACCEPT" | "MAINTAIN" | "REJECT",
  expectedActiveMissionId: number | null,
): Promise<void> {
  await apiPost<ApiResponse<unknown>>(`/v2/sessions/${sessionId}/coaching/proposal/decision`, {
    type,
    expectedActiveMissionId: type === "ACCEPT" ? expectedActiveMissionId : null,
    profileSync: "NONE",
  });
}

export async function maintainReportOnlyMission(sessionId: number): Promise<void> {
  await apiPost<ApiResponse<unknown>>(`/v2/sessions/${sessionId}/coaching/result/maintain`);
}

export async function getActiveMission(): Promise<ActiveMission> {
  return data(await apiGet<ApiResponse<ActiveMission>>("/v2/coaching/missions/active"));
}
