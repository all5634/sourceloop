import { DEFAULT_API_BASE } from './api';

export interface HealthInfo {
  status: string;
  documents: number;
  version: string;
}

export async function fetchHealth(baseUrl: string = DEFAULT_API_BASE): Promise<HealthInfo> {
  const response = await fetch(`${baseUrl}/api/health`, { signal: AbortSignal.timeout(1500) });
  if (!response.ok) {
    throw new Error(`健康检查失败：${response.status}`);
  }
  return (await response.json()) as HealthInfo;
}
