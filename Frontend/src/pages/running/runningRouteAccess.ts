import type { ExperienceMode } from "@/entities/run/model/types";
import {
  canReturnToActiveRun,
  type ActiveRunMarker,
} from "@/features/running/model/useActiveRunStore";

interface RunningRouteAccessInput {
  isEntry: boolean;
  experienceMode: ExperienceMode | undefined;
  userId: number;
  sessionId: number | undefined;
  marker: ActiveRunMarker | null;
  serverCurrentSessionId: number | null;
}

export function canEnterRunningRoute({
  isEntry,
  experienceMode,
  userId,
  sessionId,
  marker,
  serverCurrentSessionId,
}: RunningRouteAccessInput): boolean {
  if (isEntry) return sessionId != null;
  if (
    !userId ||
    sessionId == null ||
    marker?.ownerUserId !== userId ||
    marker.sessionId !== sessionId
  ) {
    return false;
  }

  if (experienceMode !== "COACHING_V1") return true;
  return canReturnToActiveRun(userId, serverCurrentSessionId ?? -1, marker) &&
    serverCurrentSessionId === sessionId;
}
