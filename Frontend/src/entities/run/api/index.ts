// src/entities/run/api/index.ts

import { useAuthStore } from "@/features/auth/model/useAuthStore";
import { apiGet, apiPost } from "@/shared/api/http";
import type { ApiResponse } from "@/shared/api/types";
import type { ExperienceMode, PhoneFinishPayload } from "../model/types";

export interface CreateRunSessionResponse {
  sessionId: number;
  experienceMode: ExperienceMode;
}

export interface CurrentCoachingSession {
  session: { sessionId: number; openedAt: string } | null;
}

function currentUserId(): number {
  const userId = useAuthStore.getState().user?.userId;
  if (!userId) throw new Error("로그인이 필요합니다.");
  return userId;
}

export async function createPhoneRun(): Promise<CreateRunSessionResponse> {
  const userId = currentUserId();
  const response = await apiPost<ApiResponse<CreateRunSessionResponse>>(
    `/sessions?userId=${userId}`,
    { type: "NORMAL", deviceType: "PHONE" },
  );
  return response.data;
}

export async function finishPhoneRun(
  sessionId: number,
  payload: PhoneFinishPayload,
): Promise<void> {
  const userId = currentUserId();
  await apiPost<ApiResponse<boolean>, PhoneFinishPayload>(
    `/sessions/${sessionId}/finish?userId=${userId}`,
    payload,
  );
}

export async function getCurrentCoachingSession(): Promise<CurrentCoachingSession> {
  return (await apiGet<ApiResponse<CurrentCoachingSession>>(
    "/v2/coaching/sessions/current",
  )).data;
}

export async function cancelCurrentCoachingSession(sessionId: number): Promise<void> {
  await apiPost<ApiResponse<unknown>>(`/v2/coaching/sessions/${sessionId}/cancel`);
}
