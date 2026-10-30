import { ApiError, createDocument, DuplicateError, NetworkError } from '@/services/api';
import { sha256Hex } from '@/services/hash';
import {
  dueItems,
  enqueue,
  nextWakeupAt,
  pendingCount,
  recordFailure,
  removeItem,
  type OutboxState,
} from '@/services/outbox';
import { addRecent, patchRecent, readOutbox, readRecent, writeOutbox } from '@/services/store';
import type {
  CaptureOutcome,
  ExtractResponse,
  PopupState,
  SaveResponse,
} from '@/types';

const FLUSH_ALARM = 'sourceloop-flush';

/** 4xx 重试无意义：连续这么多次就判为脏数据，出队并标记失败。 */
const MAX_PERMANENT_FAILURES = 3;

const OUTCOME_MESSAGES: Record<CaptureOutcome, string> = {
  saved: '已保存到资料库',
  queued: '后端未连接，已加入上传队列',
  duplicate: '这篇资料已经收藏过了',
  failed: '保存失败',
};

export default defineBackground(() => {
  browser.runtime.onMessage.addListener((message: unknown, _sender, sendResponse) => {
    const payload = message as { type?: string; tabId?: number } | undefined;
    if (!payload?.type) return;

    if (payload.type === 'capture:save') {
      saveCurrentPage(payload.tabId).then(sendResponse, (error: unknown) => {
        sendResponse(failed(error instanceof Error ? error.message : String(error)));
      });
      return true;
    }

    if (payload.type === 'outbox:flush') {
      flushOutbox().then(
        (queued) => sendResponse({ queued }),
        () => sendResponse({ queued: 0 }),
      );
      return true;
    }

    if (payload.type === 'popup:state') {
      readPopupState().then(sendResponse, () =>
        sendResponse({ recent: [], queued: 0 } satisfies PopupState),
      );
      return true;
    }

    return;
  });

  browser.alarms.onAlarm.addListener((alarm) => {
    if (alarm.name === FLUSH_ALARM) void flushOutbox();
  });

  browser.runtime.onStartup.addListener(() => void flushOutbox());
  browser.runtime.onInstalled.addListener(() => void flushOutbox());
});

async function saveCurrentPage(tabId?: number): Promise<SaveResponse> {
  try {
    const tab = await resolveTab(tabId);
    if (!tab?.id) return failed('找不到当前标签页');

    const url = tab.url ?? '';
    if (!/^https?:\/\//i.test(url)) {
      return failed('只支持采集 http / https 页面');
    }

    const extracted = await requestExtraction(tab.id);
    if (!extracted.ok) {
      return failed(
        extracted.reason === 'insufficient-content'
          ? '页面正文太少，可能不是文章页'
          : `无法提取正文${extracted.message ? `：${extracted.message}` : ''}`,
      );
    }

    const page = {
      ...extracted.page,
      contentHash: await sha256Hex(extracted.page.content),
    };

    const before = await readOutbox();
    const { state, item, enqueued } = enqueue(before, page);

    if (enqueued) {
      await writeOutbox(state);
      await addRecent({
        localId: item.localId,
        title: page.title,
        url: page.url,
        status: 'pending',
        capturedAt: page.capturedAt,
      });
    }

    await flushOutbox();

    const recent = await readRecent();
    const entry = recent.find((candidate) => candidate.localId === item.localId);
    const outcome = toOutcome(entry?.status);
    const queued = pendingCount(await readOutbox());

    return {
      outcome,
      message: outcome === 'failed' ? (entry?.note ?? OUTCOME_MESSAGES.failed) : OUTCOME_MESSAGES[outcome],
      entry,
      queued,
    };
  } catch (error) {
    return failed(error instanceof Error ? error.message : String(error));
  }
}

function toOutcome(status: string | undefined): CaptureOutcome {
  if (status === 'saved') return 'saved';
  if (status === 'duplicate') return 'duplicate';
  if (status === 'failed') return 'failed';
  return 'queued';
}

async function resolveTab(tabId?: number) {
  if (typeof tabId === 'number') {
    try {
      return await browser.tabs.get(tabId);
    } catch {
      return undefined;
    }
  }
  const [tab] = await browser.tabs.query({ active: true, currentWindow: true });
  return tab;
}

async function requestExtraction(tabId: number): Promise<ExtractResponse> {
  try {
    const response = await browser.tabs.sendMessage(tabId, { type: 'capture:extract' });
    if (!response) {
      return { ok: false, reason: 'extract-failed', message: '内容脚本没有返回数据' };
    }
    return response as ExtractResponse;
  } catch {
    return { ok: false, reason: 'extract-failed', message: '内容脚本未就绪，刷新页面后重试' };
  }
}

/**
 * 上传队列。按顺序尝试，遇到网络错误就整体停手 —— 后端不可达时，
 * 后面每一条都注定失败，继续打只会拖慢界面并刷出一堆无意义的报错。
 */
async function flushOutbox(): Promise<number> {
  let state = await readOutbox();

  if (state.items.length === 0) {
    await browser.alarms.clear(FLUSH_ALARM);
    await updateBadge(0);
    return 0;
  }

  for (const item of dueItems(state)) {
    try {
      const { id } = await createDocument(item.payload);
      state = removeItem(state, item.localId);
      await writeOutbox(state);
      await patchRecent(item.localId, { status: 'saved', serverId: id, note: undefined });
    } catch (error) {
      if (error instanceof DuplicateError) {
        state = removeItem(state, item.localId);
        await writeOutbox(state);
        await patchRecent(item.localId, {
          status: 'duplicate',
          serverId: error.existingId,
          note: undefined,
        });
        continue;
      }

      if (error instanceof NetworkError) {
        state = recordFailure(state, item.localId, error.message);
        await writeOutbox(state);
        break;
      }

      const message = error instanceof ApiError ? `${error.status} ${error.code}` : String(error);
      const attempts = (state.items.find((candidate) => candidate.localId === item.localId)?.attempts ?? 0) + 1;
      state = recordFailure(state, item.localId, message);
      await writeOutbox(state);

      const permanent = error instanceof ApiError && error.status >= 400 && error.status < 500;
      if (permanent && attempts >= MAX_PERMANENT_FAILURES) {
        state = removeItem(state, item.localId);
        await writeOutbox(state);
        await patchRecent(item.localId, { status: 'failed', note: `${message}：请求被拒绝` });
      }
    }
  }

  await scheduleFlush(state);
  const remaining = pendingCount(state);
  await updateBadge(remaining);
  return remaining;
}

async function scheduleFlush(state: OutboxState): Promise<void> {
  const wakeAt = nextWakeupAt(state);
  if (wakeAt === null) {
    await browser.alarms.clear(FLUSH_ALARM);
    return;
  }

  // Chrome 的 alarm 最小粒度是 1 分钟，低于这个值会被静默抬升。
  const delayMs = Math.max(30_000, wakeAt - Date.now());
  await browser.alarms.create(FLUSH_ALARM, {
    delayInMinutes: Math.max(1, Math.ceil(delayMs / 60_000)),
  });
}

async function updateBadge(count: number): Promise<void> {
  try {
    await browser.action.setBadgeBackgroundColor({ color: '#a4462b' });
    await browser.action.setBadgeText({ text: count > 0 ? String(count) : '' });
  } catch {
    // badge 只是提示，失败不影响采集
  }
}

async function readPopupState(): Promise<PopupState> {
  const [recent, outbox] = await Promise.all([readRecent(), readOutbox()]);
  return { recent, queued: pendingCount(outbox) };
}

function failed(message: string): SaveResponse {
  return { outcome: 'failed', message, queued: 0 };
}
