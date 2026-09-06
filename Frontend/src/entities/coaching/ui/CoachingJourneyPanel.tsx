import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import {
  decideCoachingProposal,
  getActiveMission,
  getCoachingResult,
  getCoachingStatus,
  getReflection,
  maintainReportOnlyMission,
  markCoachingResultSeen,
  retryCoaching,
  skipReflection,
  submitReflection,
} from "../api";
import type { ActiveMission, CoachingResult, CoachingStatus, Reflection } from "../model/types";
import { availableCoachingActions, type CoachingAction } from "./resultActions";
import { retryAvailabilityRefreshDelay } from "./retryRefresh";

interface Props { sessionId: number }

const actionLabels: Record<CoachingAction, string> = {
  ACCEPT: "새 목표 수락",
  MAINTAIN: "현재 목표 유지",
  REJECT: "제안 거절",
  REPORT_MAINTAIN: "현재 목표 유지",
};

function retryAvailableText(value: string): string {
  const availableAt = new Intl.DateTimeFormat("ko-KR", {
    month: "long",
    day: "numeric",
    hour: "numeric",
    minute: "2-digit",
  }).format(new Date(value));
  return `${availableAt}부터 다시 시도할 수 있어요.`;
}

export function CoachingJourneyPanel({ sessionId }: Props) {
  const activeSessionId = useRef(sessionId);
  const [stateSessionId, setStateSessionId] = useState(sessionId);
  const [reflection, setReflection] = useState<Reflection | null>(null);
  const [status, setStatus] = useState<CoachingStatus | null>(null);
  const [result, setResult] = useState<CoachingResult | null>(null);
  const [mission, setMission] = useState<ActiveMission | null>(null);
  const [effort, setEffort] = useState(3);
  const [satisfaction, setSatisfaction] = useState(2);
  const [note, setNote] = useState("");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  activeSessionId.current = sessionId;
  if (stateSessionId !== sessionId) {
    setStateSessionId(sessionId);
    setReflection(null);
    setStatus(null);
    setResult(null);
    setMission(null);
    setBusy(false);
    setError(null);
  }

  const loadResult = useCallback(async () => {
    const next = await getCoachingResult(sessionId);
    if (activeSessionId.current !== sessionId) return;
    setResult(next);
  }, [sessionId]);

  const loadStatus = useCallback(async () => {
    const next = await getCoachingStatus(sessionId);
    if (activeSessionId.current !== sessionId) return;
    setStatus(next);
    if (next.status === "SUCCEEDED") await loadResult();
  }, [loadResult, sessionId]);

  useEffect(() => {
    let active = true;
    void getReflection(sessionId)
      .then(async (next) => {
        if (!active) return;
        setReflection(next);
        if (next.state !== "WAITING") await loadStatus();
      })
      .catch(() => active && setError("코칭 진행 상태를 불러오지 못했습니다."));
    return () => {
      active = false;
    };
  }, [loadStatus, sessionId]);

  useEffect(() => {
    if (!status || result) return;
    const waitingForJob = ["WAITING_FOR_INPUTS", "PENDING", "PROCESSING"]
      .includes(status.status);
    const waitingForResult = status.status === "SUCCEEDED";
    if (!waitingForJob && !waitingForResult) return;
    const timer = window.setTimeout(() => {
      const refresh = waitingForResult ? loadResult : loadStatus;
      void refresh().catch(() => setError(
        waitingForResult
          ? "코칭 결과를 불러오지 못했습니다. 잠시 후 다시 확인해 주세요."
          : "코칭 진행 상태를 갱신하지 못했습니다.",
      ));
    }, 1_500);
    return () => window.clearTimeout(timer);
  }, [loadResult, loadStatus, result, status]);

  useEffect(() => {
    if (result) return;
    const delay = retryAvailabilityRefreshDelay(status, Date.now());
    if (delay == null) return;
    const timer = window.setTimeout(() => {
      void loadStatus().catch(() => setError("코칭 진행 상태를 갱신하지 못했습니다."));
    }, delay);
    return () => window.clearTimeout(timer);
  }, [loadStatus, result, status]);

  useEffect(() => {
    if (!result || result.seen) return;
    void markCoachingResultSeen(sessionId)
      .then(() => {
        if (activeSessionId.current !== sessionId) return;
        setResult((current) => current ? { ...current, seen: true } : current);
      })
      .catch(() => undefined);
  }, [result, sessionId]);

  const actions = useMemo(() => result ? availableCoachingActions(result) : [], [result]);

  const finishReflection = async (skip: boolean) => {
    setBusy(true);
    setError(null);
    try {
      const next = skip
        ? await skipReflection(sessionId)
        : await submitReflection(sessionId, { perceivedEffort: effort, satisfaction, note });
      setReflection(next);
      setStatus({
        status: "WAITING_FOR_INPUTS",
        retryAllowed: false,
        retryAvailableAt: null,
      });
    } catch {
      setError("회고를 저장하지 못했습니다.");
      setBusy(false);
      return;
    }
    try {
      await loadStatus();
    } catch {
      // The reflection is already terminal. Keep the truthful waiting state and
      // let the normal status poll recover a briefly unavailable job projection.
    } finally {
      setBusy(false);
    }
  };

  const retry = async () => {
    setBusy(true);
    setError(null);
    try {
      setStatus(await retryCoaching(sessionId));
    } catch {
      setError("지금은 코칭 생성을 다시 시도할 수 없습니다.");
    } finally {
      setBusy(false);
    }
  };

  const act = async (action: CoachingAction) => {
    if (!result) return;
    setBusy(true);
    setError(null);
    try {
      if (action === "REPORT_MAINTAIN") {
        await maintainReportOnlyMission(sessionId);
      } else {
        await decideCoachingProposal(sessionId, action, result.expectedActiveMissionId);
      }
      await Promise.all([loadResult(), getActiveMission().then(setMission)]);
    } catch {
      setError("목표 선택을 반영하지 못했습니다. 최신 상태를 다시 확인해 주세요.");
    } finally {
      setBusy(false);
    }
  };

  return (
    <section className="mt-6 rounded-lg border border-cyan-700 p-4" aria-label="러닝 코칭">
      <h2 className="mb-3 text-base font-semibold">러닝 코칭</h2>

      {!reflection && !error && <p className="text-sm text-gray-400">코칭 준비 상태 확인 중…</p>}

      {reflection?.state === "WAITING" && (
        <div className="space-y-4">
          <p className="text-sm">이번 러닝은 어땠나요?</p>
          <label className="block text-sm">
            체감 난이도 {effort}/5
            <input
              aria-label="체감 난이도"
              className="mt-1 w-full"
              type="range"
              min="1"
              max="5"
              value={effort}
              onChange={(event) => setEffort(Number(event.target.value))}
            />
          </label>
          <label className="block text-sm">
            만족도
            <select
              aria-label="만족도"
              className="bg-section-bg mt-1 w-full rounded border p-2"
              value={satisfaction}
              onChange={(event) => setSatisfaction(Number(event.target.value))}
            >
              <option value={1}>아쉬워요</option>
              <option value={2}>보통이에요</option>
              <option value={3}>만족해요</option>
            </select>
          </label>
          <label className="block text-sm">
            메모 (선택)
            <textarea
              className="bg-section-bg mt-1 w-full rounded border p-2"
              value={note}
              maxLength={500}
              onChange={(event) => setNote(event.target.value)}
            />
          </label>
          <div className="flex gap-2">
            <button
              type="button"
              className="bg-primary text-custom-black flex-1 rounded px-3 py-2 font-semibold"
              disabled={busy}
              onClick={() => void finishReflection(false)}
            >
              회고 저장
            </button>
            <button
              type="button"
              className="flex-1 rounded border px-3 py-2"
              disabled={busy}
              onClick={() => void finishReflection(true)}
            >
              건너뛰기
            </button>
          </div>
        </div>
      )}

      {status && !result && ["WAITING_FOR_INPUTS", "PENDING", "PROCESSING"].includes(status.status) && (
        <p className="text-sm text-gray-300">러닝 기록을 바탕으로 코칭을 준비하고 있어요.</p>
      )}

      {status?.status === "SUCCEEDED" && !result && (
        <p role="status" className="text-sm text-gray-300">코칭 결과를 불러오는 중…</p>
      )}

      {status?.status === "FAILED_RETRYABLE" && !result && (
        <div className="space-y-3 text-sm">
          <p>코칭 생성이 잠시 지연됐습니다.</p>
          {status.retryAvailableAt && (
            <p className="text-gray-400">{retryAvailableText(status.retryAvailableAt)}</p>
          )}
          {status.retryAllowed && (
            <button type="button" className="w-full rounded border px-3 py-2" disabled={busy} onClick={() => void retry()}>
              같은 기록으로 다시 시도
            </button>
          )}
        </div>
      )}

      {status?.status === "FAILED_FINAL" && !result && (
        <p className="text-sm">이번 러닝의 코칭 결과를 만들지 못했습니다. 러닝 기록은 정상 저장됐습니다.</p>
      )}

      {result && (
        <div className="space-y-4">
          <p className="whitespace-pre-line text-sm leading-relaxed">{result.report.text}</p>
          {result.proposal && (
            <div className="bg-section-bg rounded border p-3">
              <p className="text-sm text-gray-400">제안 목표</p>
              <p className="text-lg font-semibold">{(result.proposal.targetMetres / 1_000).toFixed(2)}km</p>
              <p className="mt-1 text-sm">{result.proposal.reason}</p>
            </div>
          )}
          {actions.length > 0 && (
            <div className="flex flex-col gap-2">
              {actions.map((action) => (
                <button
                  key={action}
                  type="button"
                  className="border-primary rounded border px-3 py-2 text-sm"
                  disabled={busy}
                  onClick={() => void act(action)}
                >
                  {actionLabels[action]}
                </button>
              ))}
            </div>
          )}
          {(result.decision ?? result.maintainAction) && (
            <p className="text-sm text-emerald-400">목표 선택이 반영됐습니다.</p>
          )}
          {mission?.activeMission && (
            <p className="text-sm text-gray-300">
              현재 목표: {(mission.activeMission.targetMetres / 1_000).toFixed(2)}km
            </p>
          )}
        </div>
      )}

      {error && <p role="alert" className="mt-3 text-sm text-red-400">{error}</p>}
    </section>
  );
}
