import { useCallback, useEffect, useMemo, useState } from "react";
import { useLocation, useNavigate } from "react-router-dom";
import { finishPhoneRun, getCurrentCoachingSession } from "@/entities/run/api";
import type {
  ExperienceMode,
  PhoneFinishPayload,
  RunningMetrics as RunningMetricsType,
  RunningState,
} from "@/entities/run/model/types";
import { RunningMetrics } from "@/entities/run/ui/RunningMetrics";
import { useAuthStore } from "@/features/auth/model/useAuthStore";
import { useActiveRunStore } from "@/features/running/model/useActiveRunStore";
import { AndroidBridge, initializeAndroidListener } from "@/shared/lib";
import { canEnterRunningRoute } from "./runningRouteAccess";

interface RunningRouteState {
  sessionId?: number;
  mode?: "entry";
  experienceMode?: ExperienceMode;
}

const RunningPage = () => {
  const navigate = useNavigate();
  const location = useLocation();
  const routeState = location.state as RunningRouteState | null;
  const userId = useAuthStore((auth) => auth.user?.userId ?? 0);
  const active = useActiveRunStore((run) => run.active);
  const setNativeState = useActiveRunStore((run) => run.setNativeState);
  const completeRun = useActiveRunStore((run) => run.complete);
  const isEntry = routeState?.mode === "entry";
  const sessionId = routeState?.sessionId ?? (!isEntry ? active?.sessionId : undefined);
  const experienceMode = routeState?.experienceMode ?? active?.experienceMode;
  const isCoachingExperience = !isEntry && experienceMode === "COACHING_V1";

  const [state, setState] = useState<RunningState>(() =>
    isCoachingExperience && active ? active.nativeState : "RUNNING",
  );
  const [routeAllowed, setRouteAllowed] = useState(isEntry);
  const [metrics, setMetrics] = useState<RunningMetricsType>({
    heartRate: 0,
    pace: 0,
    time: 0,
    distance: 0,
  });
  const [isFinishing, setIsFinishing] = useState(false);
  const [finishError, setFinishError] = useState<string | null>(null);
  const [terminalPayload, setTerminalPayload] = useState<PhoneFinishPayload | null>(null);

  const submitFinish = useCallback(async (payload: PhoneFinishPayload) => {
    if (sessionId == null) return;
    setIsFinishing(true);
    setFinishError(null);
    try {
      await finishPhoneRun(sessionId, payload);
      completeRun(sessionId);
      void navigate(`/report/${sessionId}`, {
        replace: true,
        state: { experienceMode: routeState?.experienceMode ?? active?.experienceMode },
      });
    } catch {
      setFinishError("러닝 저장에 실패했습니다. 같은 기록으로 다시 시도해 주세요.");
      setIsFinishing(false);
    }
  }, [active?.experienceMode, completeRun, navigate, routeState?.experienceMode, sessionId]);

  useEffect(() => {
    return initializeAndroidListener((message) => {
      if (message.type === "RUNNING_STATE") {
        if (message.sessionId != null && message.sessionId !== sessionId) return;
        if (message.state === "PAUSED") setState("PAUSED");
        else if (message.state === "STOPPED" || message.isRunning === false) setState("STOPPED");
        else if (message.state === "STARTED" || message.state === "RUNNING" || message.isRunning) {
          setState("RUNNING");
        }
        setMetrics((previous) => ({
          ...previous,
          distance: message.distanceKm ?? previous.distance,
          time: message.durationSec ?? previous.time,
          pace: message.avgPace != null ? Math.round(message.avgPace * 60) : previous.pace,
        }));
      }

      if (message.type === "RUNNING_TERMINAL_RESULT" && message.sessionId === sessionId) {
        setTerminalPayload(message.payload);
        void submitFinish(message.payload);
      }

      if (message.type === "RUNNING_TERMINAL_ERROR" && message.sessionId === sessionId) {
        setFinishError(message.message);
        setIsFinishing(false);
        setState("STOPPED");
      }
    });
  }, [sessionId, submitFinish]);

  useEffect(() => {
    let current = true;
    const checkRoute = async () => {
      if (isEntry) {
        setRouteAllowed(sessionId != null);
        return;
      }

      const serverCurrentSessionId = isCoachingExperience
        ? (await getCurrentCoachingSession()).session?.sessionId ?? null
        : null;
      if (!current) return;
      const allowed = canEnterRunningRoute({
        isEntry,
        experienceMode,
        userId,
        sessionId,
        marker: active,
        serverCurrentSessionId,
      });
      setRouteAllowed(allowed);
      if (!allowed) void navigate("/", { replace: true });
    };

    void checkRoute().catch(() => {
      if (!current) return;
      setRouteAllowed(false);
      void navigate("/", { replace: true });
    });
    return () => {
      current = false;
    };
  }, [active, experienceMode, isCoachingExperience, isEntry, navigate, sessionId, userId]);

  useEffect(() => {
    if (state !== "RUNNING" || AndroidBridge.isAndroid()) return;
    const interval = window.setInterval(() => {
      setMetrics((previous) => ({ ...previous, time: previous.time + 1 }));
    }, 1_000);
    return () => window.clearInterval(interval);
  }, [state]);

  const progress = useMemo(
    () => Math.min((metrics.distance / 5) * 100, 100),
    [metrics.distance],
  );

  const handlePause = () => {
    if (sessionId == null) return;
    setState("PAUSED");
    setNativeState(sessionId, "PAUSED");
    AndroidBridge.pauseRunning(String(sessionId));
  };

  const handleResume = () => {
    if (sessionId == null) return;
    setState("RUNNING");
    setNativeState(sessionId, "RUNNING");
    AndroidBridge.resumeRunning(String(sessionId));
  };

  const handleStop = () => {
    if (sessionId == null || isFinishing) return;
    AndroidBridge.stopRunning(String(sessionId));
    if (isEntry) {
      void navigate(`/entry/${sessionId}`, { replace: true });
      return;
    }
    setIsFinishing(true);
    setState("STOPPED");
  };

  if (sessionId == null) {
    return <div className="p-5 text-red-400">유효한 러닝 세션이 없습니다.</div>;
  }

  if (!routeAllowed) {
    return <div className="p-5 text-sm text-gray-300">열린 러닝 상태를 확인하고 있어요…</div>;
  }

  return (
    <div className="bg-custom-black relative box-border flex h-full min-h-screen w-full flex-col items-center justify-center overflow-hidden p-5">
      <div className="relative z-10 flex w-full max-w-[400px] flex-col gap-16">
        <div className="text-center">
          <h1 className="text-subtitle text-custom-white mb-3">
            {isEntry ? "개인 잠입" : "에너지 모으기"}
          </h1>
          <div className="bg-section-bg border-custom-gray h-2 w-full overflow-hidden rounded-full border">
            <div className="bg-primary h-full transition-all" style={{ width: `${progress}%` }} />
          </div>
        </div>

        <RunningMetrics metrics={metrics} />

        {finishError && (
          <div className="rounded-lg border border-red-500 p-3 text-sm text-red-300">
            <p>{finishError}</p>
            {terminalPayload && (
              <button
                type="button"
                className="mt-3 w-full rounded border border-red-400 px-3 py-2"
                onClick={() => void submitFinish(terminalPayload)}
              >
                같은 기록 다시 저장
              </button>
            )}
            {!terminalPayload && (
              <button
                type="button"
                className="mt-3 w-full rounded border border-red-400 px-3 py-2"
                onClick={() => void navigate("/", { replace: true })}
              >
                홈에서 열린 러닝 확인
              </button>
            )}
          </div>
        )}

        <div className="flex justify-center gap-4">
          {state === "RUNNING" && !isFinishing ? (
            <button
              type="button"
              onClick={handlePause}
              className="bg-section-bg border-primary flex h-24 w-24 items-center justify-center rounded-full border"
            >
              <span className="text-content text-custom-white">일시정지</span>
            </button>
          ) : state === "PAUSED" && !isFinishing ? (
            <>
              <button
                type="button"
                onClick={handleStop}
                className="bg-section-bg border-accent-red flex h-24 w-24 items-center justify-center rounded-full border"
              >
                <span className="text-content text-custom-white">종료</span>
              </button>
              <button
                type="button"
                onClick={handleResume}
                className="bg-section-bg border-primary flex h-24 w-24 items-center justify-center rounded-full border"
              >
                <span className="text-content text-custom-white">재개</span>
              </button>
            </>
          ) : (
            <p className="text-custom-white text-sm">러닝 기록을 안전하게 저장하는 중…</p>
          )}
        </div>
      </div>
    </div>
  );
};

export default RunningPage;
