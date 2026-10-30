import { storage } from '#imports';

/**
 * 记住上次打开的会话，这样关掉侧边栏再打开还能接着聊。
 * 只存一个 id，不缓存消息 —— 消息永远从后端读，避免两处状态不一致。
 */
const lastConversation = storage.defineItem<number | null>('local:sourceloop.lastConversation.v1', {
  fallback: null,
});

export function readLastConversationId(): Promise<number | null> {
  return lastConversation.getValue();
}

export function rememberConversationId(id: number | null): Promise<void> {
  return lastConversation.setValue(id);
}
