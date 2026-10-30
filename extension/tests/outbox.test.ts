import { describe, expect, it } from 'vitest';
import {
  backoffMs,
  dueItems,
  EMPTY_OUTBOX,
  enqueue,
  nextWakeupAt,
  pendingCount,
  recordFailure,
  removeItem,
} from '@/services/outbox';
import type { CapturedPage } from '@/types';

const NOW = 1_700_000_000_000;

function makePage(contentHash: string): CapturedPage {
  return {
    title: '测试页面',
    url: 'https://example.com/post',
    canonicalUrl: 'https://example.com/post',
    content: 'x'.repeat(300),
    contentHash,
    capturedAt: new Date(NOW).toISOString(),
  };
}

describe('enqueue', () => {
  it('新内容进入队列，首次立即可尝试', () => {
    const result = enqueue(EMPTY_OUTBOX, makePage('h1'), NOW, 'id-1');

    expect(result.enqueued).toBe(true);
    expect(result.state.items).toHaveLength(1);
    expect(result.item).toMatchObject({ localId: 'id-1', attempts: 0, nextAttemptAt: NOW });
  });

  it('同一内容重复入队被忽略', () => {
    const first = enqueue(EMPTY_OUTBOX, makePage('h1'), NOW, 'id-1');
    const second = enqueue(first.state, makePage('h1'), NOW + 1000, 'id-2');

    expect(second.enqueued).toBe(false);
    expect(second.state.items).toHaveLength(1);
    expect(second.item.localId).toBe('id-1');
  });

  it('不同内容分别入队', () => {
    const first = enqueue(EMPTY_OUTBOX, makePage('h1'), NOW, 'id-1');
    const second = enqueue(first.state, makePage('h2'), NOW, 'id-2');

    expect(second.enqueued).toBe(true);
    expect(pendingCount(second.state)).toBe(2);
  });
});

describe('recordFailure', () => {
  it('累加重试次数并按退避推迟', () => {
    const { state } = enqueue(EMPTY_OUTBOX, makePage('h1'), NOW, 'id-1');
    const failed = recordFailure(state, 'id-1', 'connection refused', NOW);

    const [item] = failed.items;
    expect(item?.attempts).toBe(1);
    expect(item?.lastError).toBe('connection refused');
    expect(item?.nextAttemptAt).toBe(NOW + backoffMs(1));
  });

  it('退避递增但封顶三十分钟', () => {
    expect(backoffMs(1)).toBe(15_000);
    expect(backoffMs(2)).toBeGreaterThan(backoffMs(1));
    expect(backoffMs(99)).toBe(30 * 60_000);
  });

  it('只影响目标条目', () => {
    const first = enqueue(EMPTY_OUTBOX, makePage('h1'), NOW, 'id-1');
    const second = enqueue(first.state, makePage('h2'), NOW, 'id-2');
    const failed = recordFailure(second.state, 'id-1', 'boom', NOW);

    expect(failed.items.find((item) => item.localId === 'id-1')?.attempts).toBe(1);
    expect(failed.items.find((item) => item.localId === 'id-2')?.attempts).toBe(0);
  });
});

describe('dueItems', () => {
  it('只返回到点的条目', () => {
    const { state } = enqueue(EMPTY_OUTBOX, makePage('h1'), NOW, 'id-1');
    const delayed = recordFailure(state, 'id-1', 'boom', NOW);

    expect(dueItems(delayed, NOW)).toHaveLength(0);
    expect(dueItems(delayed, NOW + backoffMs(1))).toHaveLength(1);
  });

  it('新入队条目立即到期', () => {
    const { state } = enqueue(EMPTY_OUTBOX, makePage('h1'), NOW, 'id-1');
    expect(dueItems(state, NOW)).toHaveLength(1);
  });
});

describe('removeItem', () => {
  it('移除指定条目，其余保留', () => {
    const first = enqueue(EMPTY_OUTBOX, makePage('h1'), NOW, 'id-1');
    const second = enqueue(first.state, makePage('h2'), NOW, 'id-2');
    const removed = removeItem(second.state, 'id-1');

    expect(removed.items.map((item) => item.localId)).toEqual(['id-2']);
  });
});

describe('nextWakeupAt', () => {
  it('空队列返回 null', () => {
    expect(nextWakeupAt(EMPTY_OUTBOX)).toBeNull();
  });

  it('返回最早的可重试时间', () => {
    const first = enqueue(EMPTY_OUTBOX, makePage('h1'), NOW, 'id-1');
    const second = enqueue(first.state, makePage('h2'), NOW + 5000, 'id-2');
    const failed = recordFailure(second.state, 'id-2', 'boom', NOW + 5000);

    expect(nextWakeupAt(failed)).toBe(NOW);
  });
});
