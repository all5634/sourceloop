import type { CapturedPage, PendingCapture } from '@/types';

/**
 * 待上传队列的状态机。
 *
 * 这里只有纯函数：不碰 storage、不碰网络、不看时钟。所有副作用由
 * services/store.ts 和 entrypoints/background.ts 承担，这样重试逻辑可以被
 * 单元测试完整覆盖 —— 定时器和浏览器 API 一旦混进来，测试就只能在真浏览器里跑。
 */

export interface OutboxState {
  items: PendingCapture[];
}

export const EMPTY_OUTBOX: OutboxState = { items: [] };

/** 退避序列：15s → 1min → 3min → 10min → 30min（封顶）。 */
const BACKOFF_MS = [15_000, 60_000, 180_000, 600_000, 1_800_000];
const MAX_BACKOFF_MS = 1_800_000;

export function backoffMs(attempts: number): number {
  const index = Math.min(Math.max(attempts, 1), BACKOFF_MS.length) - 1;
  return BACKOFF_MS[index] ?? MAX_BACKOFF_MS;
}

export function pendingCount(state: OutboxState): number {
  return state.items.length;
}

export function findByHash(state: OutboxState, contentHash: string): PendingCapture | undefined {
  return state.items.find((item) => item.payload.contentHash === contentHash);
}

export interface EnqueueResult {
  state: OutboxState;
  item: PendingCapture;
  /** false 表示队列里已有同一篇内容，本次没有新增。 */
  enqueued: boolean;
}

export function enqueue(
  state: OutboxState,
  payload: CapturedPage,
  now = Date.now(),
  localId = makeLocalId(now),
): EnqueueResult {
  const existing = findByHash(state, payload.contentHash);
  if (existing) return { state, item: existing, enqueued: false };

  const item: PendingCapture = {
    localId,
    payload,
    attempts: 0,
    nextAttemptAt: now,
    createdAt: new Date(now).toISOString(),
  };

  return { state: { items: [...state.items, item] }, item, enqueued: true };
}

export function removeItem(state: OutboxState, localId: string): OutboxState {
  return { items: state.items.filter((item) => item.localId !== localId) };
}

/** 记录一次失败：累加重试次数并按退避序列推迟下次尝试。 */
export function recordFailure(
  state: OutboxState,
  localId: string,
  error: string,
  now = Date.now(),
): OutboxState {
  return {
    items: state.items.map((item) =>
      item.localId === localId
        ? {
            ...item,
            attempts: item.attempts + 1,
            nextAttemptAt: now + backoffMs(item.attempts + 1),
            lastError: error,
          }
        : item,
    ),
  };
}

/** 到点该重试的条目。未到点的保持不动，避免频繁打后端。 */
export function dueItems(state: OutboxState, now = Date.now()): PendingCapture[] {
  return state.items.filter((item) => item.nextAttemptAt <= now);
}

/** 下一次需要唤醒的时间戳；队列为空时返回 null。 */
export function nextWakeupAt(state: OutboxState): number | null {
  if (state.items.length === 0) return null;
  return Math.min(...state.items.map((item) => item.nextAttemptAt));
}

function makeLocalId(now: number): string {
  const random = Math.random().toString(36).slice(2, 8);
  return `cap_${now.toString(36)}_${random}`;
}
