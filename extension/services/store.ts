import { storage } from '#imports';
import type { RecentEntry } from '@/types';
import type { OutboxState } from './outbox';

/**
 * 浏览器 storage 绑定层。只做读写和「读-改-写」，不含业务判断，
 * 这样 outbox 的纯逻辑可以在 node 里测。
 */

const MAX_RECENT = 20;

export const outboxStorage = storage.defineItem<OutboxState>('local:sourceloop.outbox.v1', {
  fallback: { items: [] },
});

export const recentStorage = storage.defineItem<RecentEntry[]>('local:sourceloop.recent.v1', {
  fallback: [],
});

export function readOutbox(): Promise<OutboxState> {
  return outboxStorage.getValue();
}

export function writeOutbox(state: OutboxState): Promise<void> {
  return outboxStorage.setValue(state);
}

export function readRecent(): Promise<RecentEntry[]> {
  return recentStorage.getValue();
}

export async function addRecent(entry: RecentEntry): Promise<RecentEntry[]> {
  const list = await readRecent();
  const next = [entry, ...list.filter((item) => item.localId !== entry.localId)].slice(0, MAX_RECENT);
  await recentStorage.setValue(next);
  return next;
}

export async function patchRecent(
  localId: string,
  patch: Partial<RecentEntry>,
): Promise<RecentEntry[]> {
  const list = await readRecent();
  const next = list.map((item) => (item.localId === localId ? { ...item, ...patch } : item));
  await recentStorage.setValue(next);
  return next;
}
