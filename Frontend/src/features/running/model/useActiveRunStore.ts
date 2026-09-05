import type { ExperienceMode, RunningState } from "@/entities/run/model/types";
import { create } from "zustand";
import { persist } from "zustand/middleware";

export type ActiveRunMarker = {
  ownerUserId: number;
  sessionId: number;
  experienceMode: ExperienceMode;
  nativeState: RunningState;
};

type ActiveRunState = {
  active: ActiveRunMarker | null;
  lastFinished: { ownerUserId: number; sessionId: number; experienceMode: ExperienceMode } | null;
  begin: (marker: Omit<ActiveRunMarker, "nativeState">) => void;
  setNativeState: (sessionId: number | undefined, state: RunningState) => void;
  complete: (sessionId: number) => void;
  clear: () => void;
};

export const useActiveRunStore = create<ActiveRunState>()(
  persist(
    (set) => ({
      active: null,
      lastFinished: null,
      begin: (marker) => set({ active: { ...marker, nativeState: "IDLE" } }),
      setNativeState: (sessionId, nativeState) =>
        set((state) => {
          if (!state.active || (sessionId != null && state.active.sessionId !== sessionId)) {
            return state;
          }
          return { active: { ...state.active, nativeState } };
        }),
      complete: (sessionId) =>
        set((state) => {
          if (!state.active || state.active.sessionId !== sessionId) return state;
          const { ownerUserId, experienceMode } = state.active;
          return {
            active: null,
            lastFinished: { ownerUserId, sessionId, experienceMode },
          };
        }),
      clear: () => set({ active: null }),
    }),
    { name: "active-phone-run" },
  ),
);

export function canReturnToActiveRun(
  ownerUserId: number,
  serverSessionId: number,
  marker: ActiveRunMarker | null,
): boolean {
  return Boolean(
    marker &&
      marker.ownerUserId === ownerUserId &&
      marker.sessionId === serverSessionId &&
      (marker.nativeState === "RUNNING" || marker.nativeState === "PAUSED"),
  );
}
