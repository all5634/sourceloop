import type { CapturedPage } from '@/types';

/**
 * 后端 HTTP 客户端。错误分成三类，因为调用方对它们的处理完全不同：
 * - NetworkError  → 后端没起或网络不通，应当排队重试
 * - DuplicateError → 内容已存在，属于正常结果，出队即可
 * - ApiError      → 请求本身有问题，重试多少次都一样
 */

export const DEFAULT_API_BASE = 'http://127.0.0.1:8080';

const CREATE_TIMEOUT_MS = 8_000;
const HEALTH_TIMEOUT_MS = 1_200;

export class NetworkError extends Error {
  constructor(message: string) {
    super(message);
    this.name = 'NetworkError';
  }
}

export class DuplicateError extends Error {
  readonly existingId?: number;

  constructor(existingId?: number) {
    super('内容已存在');
    this.name = 'DuplicateError';
    this.existingId = existingId;
  }
}

export class ApiError extends Error {
  readonly status: number;
  readonly code: string;

  constructor(status: number, code: string, message: string) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.code = code;
  }
}

export interface CreateDocumentResult {
  id: number;
}

export async function createDocument(
  payload: CapturedPage,
  baseUrl: string = DEFAULT_API_BASE,
): Promise<CreateDocumentResult> {
  const response = await request(`${baseUrl}/api/documents`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({
      title: payload.title,
      url: payload.url,
      canonicalUrl: payload.canonicalUrl,
      content: payload.content,
      contentHash: payload.contentHash,
      sourceType: 'web',
      lang: payload.lang ?? null,
      fetchedAt: payload.capturedAt,
    }),
  }, CREATE_TIMEOUT_MS);

  const body = await readJson(response);

  if (response.status === 409) {
    const existingId = typeof body?.existingId === 'number' ? body.existingId : undefined;
    throw new DuplicateError(existingId);
  }

  if (!response.ok) {
    throw new ApiError(
      response.status,
      typeof body?.code === 'string' ? body.code : 'http_error',
      typeof body?.message === 'string' ? body.message : `HTTP ${response.status}`,
    );
  }

  const id = typeof body?.id === 'number' ? body.id : undefined;
  if (id === undefined) {
    throw new ApiError(response.status, 'invalid_response', '后端返回的数据缺少 id');
  }

  return { id };
}

/** 后端是否在线。仅用于界面状态提示，失败不影响采集。 */
export async function pingHealth(baseUrl: string = DEFAULT_API_BASE): Promise<boolean> {
  try {
    const response = await request(`${baseUrl}/api/health`, { method: 'GET' }, HEALTH_TIMEOUT_MS);
    return response.ok;
  } catch {
    return false;
  }
}

async function request(url: string, init: RequestInit, timeoutMs: number): Promise<Response> {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);

  try {
    return await fetch(url, { ...init, signal: controller.signal });
  } catch (error) {
    if (error instanceof DOMException && error.name === 'AbortError') {
      throw new NetworkError(`请求超时（${timeoutMs}ms）`);
    }
    throw new NetworkError(error instanceof Error ? error.message : '网络请求失败');
  } finally {
    clearTimeout(timer);
  }
}

async function readJson(response: Response): Promise<Record<string, unknown> | null> {
  try {
    const text = await response.text();
    return text ? (JSON.parse(text) as Record<string, unknown>) : null;
  } catch {
    return null;
  }
}
