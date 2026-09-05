import { useState, useEffect, useMemo, useCallback } from "react";
import { useNavigate } from "react-router-dom";
import { AndroidBridge } from "../../shared/lib";
import { FloatingMenu } from "./ui/FloatingMenu";
import UserProfileHeader from "./ui/UserProfileHeader";
import { fetchGetEquippedItems } from "@/entities/showroom/api/customize";
import { LPCCharacterRenderer } from "@/entities/showroom/ui/LPCCharacterRenderer";
import { useAvatarStore } from "@/features/avatar/model/avatarStore";
import { slotsToArray } from "@/entities/showroom/model/slotUtils";
import {
  cancelCurrentCoachingSession,
  createPhoneRun,
  getCurrentCoachingSession,
} from "@/entities/run/api";
import { useAuthStore } from "@/features/auth/model/useAuthStore";
import {
  canReturnToActiveRun,
  useActiveRunStore,
} from "@/features/running/model/useActiveRunStore";

const HomePage = () => {
  const navigate = useNavigate();
  const userId = useAuthStore((state) => state.user?.userId ?? 0);
  const activeRun = useActiveRunStore((state) => state.active);
  const beginRun = useActiveRunStore((state) => state.begin);
  const setNativeState = useActiveRunStore((state) => state.setNativeState);
  const clearRun = useActiveRunStore((state) => state.clear);
  const [gpsData, setGpsData] = useState<{ lat: number; lng: number } | null>(null);
  const [currentSessionId, setCurrentSessionId] = useState<number | null>(null);
  const [isStarting, setIsStarting] = useState(false);
  const [startError, setStartError] = useState<string | null>(null);

  const refreshCurrent = useCallback(async () => {
    const current = await getCurrentCoachingSession();
    setCurrentSessionId(current.session?.sessionId ?? null);
    return current.session?.sessionId ?? null;
  }, []);

  useEffect(() => {
    if (!userId) return;
    if (activeRun && activeRun.ownerUserId !== userId) clearRun();
    void refreshCurrent().catch(() => setStartError("진행 중인 러닝을 확인하지 못했습니다."));
  }, [activeRun, clearRun, refreshCurrent, userId]);

  /** 캐릭터 로딩 */
  const slots = useAvatarStore((s) => s.slots);
  const sync = useAvatarStore((s) => s.syncFromServer);
  const equippedItems = useMemo(() => slotsToArray(slots), [slots]);

  const [loading, setLoading] = useState(true);

  useEffect(() => {
    void fetchGetEquippedItems().then((data) => {
      sync(data);
      setLoading(false);
    });
  }, [sync]);

  if (loading) {
    return (
      <div className="flex h-full items-center justify-center text-white">
        캐릭터 불러오는 중...
      </div>
    );
  }

  const returnAllowed = currentSessionId != null &&
    canReturnToActiveRun(userId, currentSessionId, activeRun);

  const handleStartRunning = async () => {
    if (!userId || isStarting) return;
    setStartError(null);
    setIsStarting(true);
    try {
      const current = await refreshCurrent();
      if (current != null) {
        if (canReturnToActiveRun(userId, current, useActiveRunStore.getState().active)) {
          const marker = useActiveRunStore.getState().active!;
          void navigate("/running", {
            state: { sessionId: current, experienceMode: marker.experienceMode },
          });
        }
        return;
      }

      const created = await createPhoneRun();
      beginRun({
        ownerUserId: userId,
        sessionId: created.sessionId,
        experienceMode: created.experienceMode,
      });
      AndroidBridge.startRunning(String(created.sessionId));
      setNativeState(created.sessionId, "RUNNING");
      AndroidBridge.showToast("러닝을 시작합니다! 🏃");
      setGpsData(AndroidBridge.getGPSData());
      void navigate("/running", {
        state: {
          sessionId: created.sessionId,
          experienceMode: created.experienceMode,
        },
      });
    } catch (error) {
      const status = (error as { response?: { status?: number } }).response?.status;
      if (status === 409) {
        await refreshCurrent().catch(() => undefined);
      } else {
        setStartError("러닝을 시작하지 못했습니다. 잠시 후 다시 시도해 주세요.");
      }
    } finally {
      setIsStarting(false);
    }
  };

  const handleCancelCurrent = async () => {
    if (currentSessionId == null || isStarting) return;
    setIsStarting(true);
    setStartError(null);
    try {
      await cancelCurrentCoachingSession(currentSessionId);
      clearRun();
      setCurrentSessionId(null);
    } catch {
      setStartError("진행 중인 러닝을 취소하지 못했습니다.");
    } finally {
      setIsStarting(false);
    }
  };

  return (
    <div className="flex h-full w-full flex-col gap-4">
      <UserProfileHeader />
      <FloatingMenu />
      {/* ----------------------------- */}
      {/* 캐릭터 + 포탈 영역 */}
      {/* ----------------------------- */}
      <div className="flex flex-1 items-end justify-center pb-6">
        <div className="relative flex items-center justify-center">
          <div className="relative z-10 mb-10 scale-130">
            <LPCCharacterRenderer items={equippedItems} direction={2} animation="walk" />
          </div>
        </div>
      </div>
      {currentSessionId != null && (
        <div className="bg-section-bg border-custom-gray mx-4 rounded-lg border p-4 text-sm">
          <p className="text-custom-white mb-3">
            {returnAllowed
              ? "이 기기에서 진행 중인 러닝이 있습니다."
              : "다른 실행 상태에서 열린 코칭 러닝이 있습니다. 자동으로 연결하지 않습니다."}
          </p>
          <div className="flex gap-2">
            {returnAllowed && (
              <button
                type="button"
                className="bg-primary text-custom-black flex-1 rounded-lg px-3 py-2 font-semibold"
                onClick={() => void handleStartRunning()}
                disabled={isStarting}
              >
                러닝으로 돌아가기
              </button>
            )}
            <button
              type="button"
              className="border-accent-red text-custom-white flex-1 rounded-lg border px-3 py-2"
              onClick={() => void handleCancelCurrent()}
              disabled={isStarting}
            >
              열린 러닝 취소
            </button>
          </div>
        </div>
      )}
      {startError && <p className="px-4 text-sm text-red-400">{startError}</p>}
      {currentSessionId == null && (
        <button
          type="button"
          onClick={() => void handleStartRunning()}
          disabled={isStarting}
          className="border-primary bg-section-bg text-primary shadow-primary/20 mb-8 flex w-full justify-center rounded-lg border-2 px-5 py-5 text-lg font-bold shadow-lg disabled:opacity-50"
        >
          {isStarting ? "러닝 준비 중…" : "러닝 에너지 모으기 ▶"}
        </button>
      )}
      {/* GPS Debug */}
      {gpsData && (
        <div
          style={{
            position: "absolute",
            bottom: "20px",
            left: "20px",
            fontSize: "clamp(10px, 2.5vw, 12px)",
            color: "#9ca3af",
            backgroundColor: "rgba(255,255,255,0.8)",
            padding: "8px 12px",
            borderRadius: "8px",
            backdropFilter: "blur(4px)",
          }}
        >
          <p style={{ margin: 0 }}>
            GPS: {gpsData.lat.toFixed(4)}, {gpsData.lng.toFixed(4)}
          </p>
        </div>
      )}
    </div>
  );
};

export default HomePage;
