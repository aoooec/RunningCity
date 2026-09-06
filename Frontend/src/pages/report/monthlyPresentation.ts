export function presentDistanceKm(value: number | null, digits: number): string {
  return value === null ? "측정 안 됨" : `${Number(value.toFixed(digits))}km`;
}

export function presentMeasuredText(value: string | null): string {
  return value ?? "측정 안 됨";
}
