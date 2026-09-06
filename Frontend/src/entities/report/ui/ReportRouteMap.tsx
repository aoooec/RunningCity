// src/entities/report/ui/ReportRouteMap.tsx

import { useEffect, useRef } from "react";
import { loadKakaoMapsSDK } from "@/shared/lib/kakao/loadKakaoMapsSDK";

interface Props {
  geojson: string;
  height?: number | undefined;
}
interface LineString { type: "LineString"; coordinates: number[][] }
interface KakaoLatLng { readonly __kakaoLatLng?: true }
interface KakaoMap { setBounds(bounds: KakaoBounds): void }
interface KakaoBounds { extend(point: KakaoLatLng): void }
interface KakaoPolyline { setMap(map: KakaoMap | null): void }
interface KakaoMaps {
  LatLng: new (latitude: number, longitude: number) => KakaoLatLng;
  Map: new (container: HTMLElement, options: { center: KakaoLatLng; level: number }) => KakaoMap;
  Polyline: new (options: {
    map: KakaoMap;
    path: KakaoLatLng[];
    strokeWeight: number;
  }) => KakaoPolyline;
  LatLngBounds: new () => KakaoBounds;
}
interface KakaoWindow extends Window { kakao: { maps: KakaoMaps } }

export default function ReportRouteMap({ geojson, height = 260 }: Props) {
  const ref = useRef<HTMLDivElement>(null);

  useEffect(() => {
    let canceled = false;
    let cleanup: (() => void) | undefined;

    void (async () => {
      await loadKakaoMapsSDK();
      if (canceled || !ref.current) return;

      const kakao = (window as KakaoWindow).kakao;
      let parsed: LineString;
      try {
        parsed = JSON.parse(geojson) as LineString;
        if (parsed.type !== "LineString") throw new Error();
      } catch {
        console.warn("Invalid GeoJSON");
        return;
      }

      const path = parsed.coordinates.map(([lon, lat]) => new kakao.maps.LatLng(lat, lon));
      if (!path.length) return;

      const map = new kakao.maps.Map(ref.current, { center: path[0], level: 6 });
      const poly = new kakao.maps.Polyline({ map, path, strokeWeight: 5 });

      const bounds = new kakao.maps.LatLngBounds();
      path.forEach((point) => bounds.extend(point));
      map.setBounds(bounds);

      cleanup = () => poly.setMap(null);
    })().catch(() => undefined);

    return () => {
      canceled = true;
      cleanup?.();
    };
  }, [geojson]);

  return (
    <div
      ref={ref}
      data-testid="report-route-map"
      aria-label="러닝 경로 지도"
      style={{ width: "100%", height }}
    />
  );
}
