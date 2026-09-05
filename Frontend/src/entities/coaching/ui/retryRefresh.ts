import type { CoachingStatus } from "../model/types";

export const MAX_RETRY_REFRESH_DELAY_MS = 2_147_000_000;

export function retryAvailabilityRefreshDelay(
  status: CoachingStatus | null,
  now: number,
): number | null {
  if (
    status?.status !== "FAILED_RETRYABLE" ||
    status.retryAllowed ||
    status.retryAvailableAt == null
  ) {
    return null;
  }

  const availableAt = Date.parse(status.retryAvailableAt);
  if (!Number.isFinite(availableAt)) return null;
  return Math.min(Math.max(availableAt - now, 0), MAX_RETRY_REFRESH_DELAY_MS);
}
