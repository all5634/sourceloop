import { DEFAULT_API_BASE } from './api';
import type { ChatClaim } from '@/types/chat';

export interface ConversationSummary {
  id: number;
  title: string;
  createdAt: string;
  messageCount: number;
}

export interface StoredMessage {
  id: number;
  role: 'user' | 'assistant';
  content: string;
  createdAt: string;
  refused: boolean;
  claims: ChatClaim[];
}

export interface ConversationDetail {
  id: number;
  title: string;
  createdAt: string;
  messages: StoredMessage[];
}

export async function listConversations(
  limit = 30,
  baseUrl: string = DEFAULT_API_BASE,
): Promise<ConversationSummary[]> {
  const response = await fetch(`${baseUrl}/api/conversations?limit=${limit}`, {
    signal: AbortSignal.timeout(4000),
  });
  if (!response.ok) throw new Error(`会话列表读取失败：${response.status}`);
  return (await response.json()) as ConversationSummary[];
}

export async function getConversation(
  id: number,
  baseUrl: string = DEFAULT_API_BASE,
): Promise<ConversationDetail> {
  const response = await fetch(`${baseUrl}/api/conversations/${id}`, {
    signal: AbortSignal.timeout(6000),
  });
  if (!response.ok) throw new Error(`会话读取失败：${response.status}`);
  return (await response.json()) as ConversationDetail;
}
