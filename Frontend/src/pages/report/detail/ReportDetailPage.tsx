// src/pages/report/detail/ReportDetailPage.tsx
import { BackIconButton } from "@/shared/ui/IconButtons";
import { useMemo } from "react";
import { useLocation, useParams } from "react-router-dom";
import { useReportDetailQuery } from "@/entities/report/api/useReportDetailQuery";
import ReportRouteMap from "@/entities/report/ui/ReportRouteMap";
import { formatPace, formatDuration } from "@/shared/lib/format";
import { CommonButton } from "@/shared/ui";
import { useRegenerateAiReport } from "@/entities/report/api/useRegenerateAiReport";
import { CoachingJourneyPanel } from "@/entities/coaching/ui/CoachingJourneyPanel";
import type { ExperienceMode } from "@/entities/run/model/types";
import { useActiveRunStore } from "@/features/running/model/useActiveRunStore";
import { useAuthStore } from "@/features/auth/model/useAuthStore";
import { presentCoachingEvaluation } from "@/entities/report/ui/coachingEvaluationPresentation";

export default function ReportDetailPage() {
  const { sid } = useParams();
  const location = useLocation();
  const sessionId = Number(sid);
  const routeState = location.state as { experienceMode?: ExperienceMode } | null;
  const userId = useAuthStore((state) => state.user?.userId);
  const lastFinished = useActiveRunStore((state) => state.lastFinished);
  const { data, isLoading, isError } = useReportDetailQuery(sessionId);
  const { mutate: regenerateAiReport, isPending: isRegenerating } =
    useRegenerateAiReport(sessionId);

  const s = data?.summary;
  const hasAiReport = !!data?.aiReport?.content;
  const isCoachingExperience = data?.coachingEvaluation != null ||
    routeState?.experienceMode === "COACHING_V1" || Boolean(
    lastFinished &&
      lastFinished.ownerUserId === userId &&
      lastFinished.sessionId === sessionId &&
      lastFinished.experienceMode === "COACHING_V1",
  );
  const evaluationPresentation = data?.coachingEvaluation
    ? presentCoachingEvaluation(data.coachingEvaluation)
    : null;

  const bigDistance = useMemo(
    () => (s?.totalDistance ? (s.totalDistance / 1000).toFixed(2) : "-"),
    [s?.totalDistance],
  );

  if (isLoading) return <div className="p-4">불러오는 중…</div>;
  if (isError || !data) return <div className="p-4 text-red-600">기록을 불러오지 못했습니다.</div>;

  return (
    <div className="mx-auto max-w-md p-4">
      <div className="relative mb-4 flex justify-center flex-col items-center text-center">
        <div className="absolute left-0 bottom-0">
          <BackIconButton onClick={() => history.back()} />
        </div>
        <div className="mb-1 text-sm text-gray-500"></div>

        <div className="flex flex-col justify-center items-center gap-2">
          <span className="rounded-full border px-2 py-1 text-xs">
            {data.type === "ENTRY" ? "기지 잠입" : "에너지"}
          </span>
          <div className="text-4xl font-bold">
            {bigDistance}
            <span className="text-2xl">km</span>
          </div>
        </div>
        
      </div>

      <div className="mt-4 grid grid-cols-3 gap-3 border-t pt-3 text-sm">
        <div>
          <div className="text-gray-500">평균 페이스</div>
          <div className="font-medium">{formatPace(s?.avgPace)}</div>
        </div>
        <div>
          <div className="text-gray-500">시간</div>
          <div className="font-medium">{formatDuration(s?.duration)}</div>
        </div>
        <div>
          <div className="text-gray-500">칼로리</div>
          <div className="font-medium">{s?.totalCalories ?? "-"}</div>
        </div>
        <div>
          <div className="text-gray-500">고도 상승</div>
          <div className="font-medium">{s?.elevation ?? 0}</div>
        </div>
        <div>
          <div className="text-gray-500">평균 심박</div>
          <div className="font-medium">{s?.avgHeartRate ?? 0}</div>
        </div>
        <div>
          <div className="text-gray-500">케이던스</div>
          <div className="font-medium">{s?.avgCadence ?? 0}</div>
        </div>
      </div>

      <div className="mt-4">
        <ReportRouteMap geojson={data.route?.geojson} height={260} />
      </div>

      {evaluationPresentation && (
        <div className="mt-4 rounded border border-cyan-700 p-3 text-sm">
          {evaluationPresentation.target && (
            <p className="mb-1 text-gray-400">목표 {evaluationPresentation.target}</p>
          )}
          <p>{evaluationPresentation.headline}</p>
          {evaluationPresentation.detail && (
            <p className="mt-1 text-gray-300">{evaluationPresentation.detail}</p>
          )}
        </div>
      )}

      {/* AI Report: 줄글 그대로 렌더링 */}
      {!isCoachingExperience && <div className="mt-6 rounded border p-4">
        <div className="mb-2 text-sm font-semibold">AI Report</div>
        {hasAiReport ? (
          <p className="text-content leading-relaxed whitespace-pre-line">
            {data.aiReport!.content}
          </p>
        ) : (
          <div className="text-content flex flex-col gap-4">
            <p className="text-content">아직 생성된 AI Report가 없어요.</p>
            <CommonButton
              variant="outline"
              onClick={() => regenerateAiReport()}
              disabled={isRegenerating}
            >
              {isRegenerating ? "생성 중..." : "생성 요청하기"}
            </CommonButton>
          </div>
        )}
      </div>}

      {isCoachingExperience && <CoachingJourneyPanel sessionId={sessionId} />}

      <div className="mt-4">
        <div className="mb-2 text-base font-semibold">획득 보상</div>
        <div className="grid grid-cols-2 gap-2">
          <div className="rounded border p-3">
            <div className="text-sm text-gray-500">크레딧</div>
            <div className="text-lg font-bold">{data.rewards?.credit ?? 0}</div>
          </div>
          <div className="rounded border p-3">
            <div className="text-sm text-gray-500">경험치</div>
            <div className="text-lg font-bold">{data.rewards?.exp ?? 0}</div>
          </div>
        </div>
      </div>

    </div>
  );
}
