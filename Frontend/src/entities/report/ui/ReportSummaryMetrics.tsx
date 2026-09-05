import type { ReportDetail } from "../model/types";
import { formatDuration, formatPace } from "@/shared/lib/format";

interface Props {
  summary: ReportDetail["summary"];
}

function measured(value: number | null): number | string {
  return value ?? "측정 안 됨";
}

export function ReportSummaryMetrics({ summary }: Props) {
  const distance = summary.totalDistance == null
    ? null
    : (summary.totalDistance / 1_000).toFixed(2);

  return (
    <>
      {distance == null ? (
        <div className="text-xl font-bold">측정 안 됨</div>
      ) : (
        <div className="text-4xl font-bold">
          {distance}
          <span className="text-2xl">km</span>
        </div>
      )}

      <div className="mt-4 grid w-full grid-cols-3 gap-3 border-t pt-3 text-sm">
        <div>
          <div className="text-gray-500">평균 페이스</div>
          <div className="font-medium">
            {summary.avgPace == null ? "측정 안 됨" : formatPace(summary.avgPace)}
          </div>
        </div>
        <div>
          <div className="text-gray-500">시간</div>
          <div className="font-medium">
            {summary.duration == null ? "측정 안 됨" : formatDuration(summary.duration)}
          </div>
        </div>
        <div>
          <div className="text-gray-500">칼로리</div>
          <div className="font-medium">{measured(summary.totalCalories)}</div>
        </div>
        <div>
          <div className="text-gray-500">고도 상승</div>
          <div className="font-medium">{measured(summary.elevation)}</div>
        </div>
        <div>
          <div className="text-gray-500">평균 심박</div>
          <div className="font-medium">{measured(summary.avgHeartRate)}</div>
        </div>
        <div>
          <div className="text-gray-500">케이던스</div>
          <div className="font-medium">{measured(summary.avgCadence)}</div>
        </div>
        <div>
          <div className="text-gray-500">걸음 수</div>
          <div className="font-medium">{measured(summary.totalSteps)}</div>
        </div>
      </div>
    </>
  );
}
