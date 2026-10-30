import type { ChatClaim, ChatDone, ChatMeta } from '@/types/chat';
import { DEFAULT_API_BASE } from './api';
import { parseSseBlock } from './sse';

/**
 * 问答的 SSE 客户端。
 *
 * 用手写的 fetch + ReadableStream 而不是 EventSource：EventSource 只能发 GET，
 * 而问题要放在请求体里（长度和转义都更省心）。代价是自己解帧 —— 由 sse.ts 负责。
 */
export interface ChatHandlers {
  onMeta?: (meta: ChatMeta) => void;
  onToken?: (text: string) => void;
  onCitations?: (claims: ChatClaim[]) => void;
  onDone?: (done: ChatDone) => void;
  onError?: (error: { code: string; message: string }) => void;
}

export interface ChatOptions {
  baseUrl?: string;
  conversationId?: number;
  topK?: number;
  signal?: AbortSignal;
}

export async function streamChat(
  question: string,
  handlers: ChatHandlers,
  options: ChatOptions = {},
): Promise<void> {
  const baseUrl = options.baseUrl ?? DEFAULT_API_BASE;

  const response = await fetch(`${baseUrl}/api/chat`, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      Accept: 'text/event-stream',
    },
    body: JSON.stringify({
      question,
      conversationId: options.conversationId,
      topK: options.topK,
    }),
    signal: options.signal,
  });

  if (!response.ok) {
    throw new Error(`问答接口返回 ${response.status}`);
  }
  if (!response.body) {
    throw new Error('浏览器没有返回可读的流');
  }

  const reader = response.body.getReader();
  const decoder = new TextDecoder();
  let buffer = '';

  try {
    while (true) {
      const { value, done } = await reader.read();
      if (done) break;

      buffer += decoder.decode(value, { stream: true });

      let boundary = buffer.indexOf('\n\n');
      while (boundary >= 0) {
        const block = buffer.slice(0, boundary);
        buffer = buffer.slice(boundary + 2);
        dispatch(block, handlers);
        boundary = buffer.indexOf('\n\n');
      }
    }

    if (buffer.trim()) dispatch(buffer, handlers);
  } finally {
    reader.releaseLock();
  }
}

function dispatch(block: string, handlers: ChatHandlers): void {
  const parsed = parseSseBlock(block);
  if (!parsed) return;

  let payload: unknown;
  try {
    payload = JSON.parse(parsed.data);
  } catch {
    return;
  }

  switch (parsed.event) {
    case 'meta':
      handlers.onMeta?.(payload as ChatMeta);
      break;
    case 'token':
      handlers.onToken?.((payload as { text: string }).text ?? '');
      break;
    case 'citations':
      handlers.onCitations?.(payload as ChatClaim[]);
      break;
    case 'done':
      handlers.onDone?.(payload as ChatDone);
      break;
    case 'error':
      handlers.onError?.(payload as { code: string; message: string });
      break;
    default:
      break;
  }
}
