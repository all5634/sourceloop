/** 一次问答相关的类型，与后端 ChatResult 的 JSON 结构一一对应。 */

export interface ChatCitation {
  chunkId: number;
  documentId: number;
  title?: string | null;
  url?: string | null;
  quote: string;
  verified: boolean;
  note?: string | null;
  content?: string | null;
  startOffset: number;
  endOffset: number;
}

export interface ChatClaim {
  index: number;
  text: string;
  supported: boolean;
  citations: ChatCitation[];
}

export interface ChatMeta {
  conversationId: number;
  userMessageId: number;
  answerId: number;
  model: string;
  promptVersion: string;
  retriever: string;
  topK: number;
  hitCount: number;
}

export interface ChatDone {
  answerId: number;
  refused: boolean;
  latencyMs: number;
  tokensIn?: number | null;
  tokensOut?: number | null;
}
