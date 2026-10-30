import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { fetchHealth } from '@/services/health';
import { streamChat } from '@/services/chat';
import { displayUrl } from '@/services/url';
import type { ChatClaim, ChatCitation } from '@/types/chat';

type MessageStatus = 'streaming' | 'done' | 'refused' | 'error';

interface Message {
  id: string;
  role: 'user' | 'assistant';
  text: string;
  status: MessageStatus;
  claims: ChatClaim[];
  error?: string;
}

export default function App() {
  const [messages, setMessages] = useState<Message[]>([]);
  const [input, setInput] = useState('');
  const [busy, setBusy] = useState(false);
  const [online, setOnline] = useState<boolean | null>(null);
  const [documents, setDocuments] = useState(0);
  const [conversationId, setConversationId] = useState<number | null>(null);

  const threadRef = useRef<HTMLDivElement>(null);
  const abortRef = useRef<AbortController | null>(null);

  useEffect(() => {
    let alive = true;

    void (async () => {
      try {
        const health = await fetchHealth();
        if (!alive) return;
        setOnline(true);
        setDocuments(health.documents);
      } catch {
        if (alive) setOnline(false);
      }
    })();

    return () => {
      alive = false;
    };
  }, []);

  useEffect(() => {
    const thread = threadRef.current;
    if (thread) thread.scrollTop = thread.scrollHeight;
  }, [messages]);

  const patch = useCallback((id: string, update: (message: Message) => Message) => {
    setMessages((previous) => previous.map((message) => (message.id === id ? update(message) : message)));
  }, []);

  const send = async () => {
    const question = input.trim();
    if (!question || busy) return;

    const assistantId = crypto.randomUUID();
    setMessages((previous) => [
      ...previous,
      { id: crypto.randomUUID(), role: 'user', text: question, status: 'done', claims: [] },
      { id: assistantId, role: 'assistant', text: '', status: 'streaming', claims: [] },
    ]);
    setInput('');
    setBusy(true);

    const controller = new AbortController();
    abortRef.current = controller;

    try {
      await streamChat(
        question,
        {
          onMeta: (meta) => setConversationId(meta.conversationId),
          onToken: (text) => patch(assistantId, (message) => ({ ...message, text: message.text + text })),
          onCitations: (claims) => patch(assistantId, (message) => ({ ...message, claims })),
          onDone: (done) =>
            patch(assistantId, (message) => ({ ...message, status: done.refused ? 'refused' : 'done' })),
          onError: (error) =>
            patch(assistantId, (message) => ({ ...message, status: 'error', error: error.message })),
        },
        { conversationId: conversationId ?? undefined, signal: controller.signal },
      );
      setOnline(true);
    } catch (error) {
      const aborted = error instanceof DOMException && error.name === 'AbortError';
      patch(assistantId, (message) => ({
        ...message,
        status: aborted ? 'done' : 'error',
        error: aborted ? undefined : error instanceof Error ? error.message : String(error),
      }));
      if (!aborted) setOnline(false);
    } finally {
      setBusy(false);
      abortRef.current = null;
    }
  };

  const stop = () => {
    abortRef.current?.abort();
  };

  const reset = () => {
    abortRef.current?.abort();
    setMessages([]);
    setConversationId(null);
    setInput('');
  };

  const onKeyDown = (event: React.KeyboardEvent<HTMLTextAreaElement>) => {
    // 中文输入法选词时的回车不能当成发送
    if (event.key === 'Enter' && !event.shiftKey && !event.nativeEvent.isComposing) {
      event.preventDefault();
      void send();
    }
  };

  return (
    <div className="app">
      <header className="masthead">
        <span className="wordmark">SourceLoop</span>
        <span className={`dot${online ? ' dot--on' : online === false ? ' dot--off' : ''}`} aria-hidden="true" />
        <span className="connection">
          {online === null ? '检测中…' : online ? '已连接' : '未连接'}
        </span>
        <span className="spacer" />
        <button className="ghost" onClick={reset} disabled={busy}>
          新对话
        </button>
      </header>

      <main className="thread" ref={threadRef}>
        {messages.length === 0 ? (
          <EmptyState documents={documents} online={online} />
        ) : (
          messages.map((message) => <MessageBlock key={message.id} message={message} />)
        )}
      </main>

      <form
        className="composer"
        onSubmit={(event) => {
          event.preventDefault();
          void send();
        }}
      >
        <textarea
          className="input"
          value={input}
          onChange={(event) => setInput(event.target.value)}
          onKeyDown={onKeyDown}
          placeholder="就资料库里的内容提一个问题…"
          rows={2}
          disabled={busy}
          aria-label="问题"
        />
        {busy ? (
          <button type="button" className="send send--stop" onClick={stop}>
            停止
          </button>
        ) : (
          <button type="submit" className="send" disabled={!input.trim()}>
            发送
          </button>
        )}
      </form>
    </div>
  );
}

function MessageBlock({ message }: { message: Message }) {
  if (message.role === 'user') {
    return (
      <article className="msg msg--question">
        <span className="msg-label">问</span>
        <p className="question">{message.text}</p>
      </article>
    );
  }

  return (
    <article className="msg msg--answer">
      <span className="msg-label">答</span>
      <p className="answer">
        {message.text}
        {message.status === 'streaming' && <span className="caret" aria-hidden="true" />}
      </p>

      {message.status === 'refused' && (
        <p className="note">资料库里没有能支撑这个问题的内容，已拒答。</p>
      )}
      {message.status === 'error' && <p className="note note--error">{message.error}</p>}

      {message.claims.length > 0 && <CitationPanel claims={message.claims} />}
    </article>
  );
}

function CitationPanel({ claims }: { claims: ChatClaim[] }) {
  const citations = useMemo(() => dedupeCitations(claims), [claims]);
  const verified = citations.filter((citation) => citation.verified).length;

  return (
    <section className="citations">
      <div className="citations-head">
        <span>引用</span>
        <span className={`citations-count${verified < citations.length ? ' is-warn' : ''}`}>
          {verified}/{citations.length} 通过核验
        </span>
      </div>
      {citations.map((citation, index) => (
        <CitationCard key={`${citation.chunkId}-${index}`} citation={citation} ordinal={index + 1} />
      ))}
    </section>
  );
}

function CitationCard({ citation, ordinal }: { citation: ChatCitation; ordinal: number }) {
  const [open, setOpen] = useState(false);
  const content = citation.content ?? '';
  const matchIndex = citation.quote ? content.indexOf(citation.quote) : -1;

  return (
    <div className={`citation${citation.verified ? ' is-verified' : ' is-unverified'}`}>
      <button className="citation-head" onClick={() => setOpen((value) => !value)} aria-expanded={open}>
        <span className="citation-ordinal">[{ordinal}]</span>
        <span className="citation-title">{citation.title || '未知来源'}</span>
        <span className={`stamp ${citation.verified ? 'stamp--ok' : 'stamp--bad'}`}>
          {citation.verified ? '已核验' : '未通过'}
        </span>
      </button>

      <blockquote className="citation-quote">{citation.quote}</blockquote>

      {open && content && (
        <div className="citation-source">
          <p className="citation-meta">
            {citation.url ? displayUrl(citation.url, 60) : '来源不可用'} · 字符 {citation.startOffset}–
            {citation.endOffset}
          </p>
          <p className="citation-content">
            {matchIndex >= 0 ? (
              <>
                {content.slice(0, matchIndex)}
                <mark>{content.slice(matchIndex, matchIndex + citation.quote.length)}</mark>
                {content.slice(matchIndex + citation.quote.length)}
              </>
            ) : (
              content
            )}
          </p>
        </div>
      )}
    </div>
  );
}

function EmptyState({ documents, online }: { documents: number; online: boolean | null }) {
  return (
    <div className="empty">
      <p className="empty-title">问一句，答案会带着原文出处。</p>
      <p className="empty-hint">
        {online === false
          ? '后端没有连上，先在 backend 目录运行 mvn spring-boot:run。'
          : documents === 0
            ? '资料库还是空的。先在扩展里收藏几篇文章，再回来提问。'
            : `资料库里已有 ${documents} 篇资料，可以直接开始。`}
      </p>
      <ul className="empty-tips">
        <li>结论按句给出，每句绑定原文片段</li>
        <li>引用逐条做子串核验，对不上的会标成「未通过」</li>
        <li>资料不够时直接拒答，而不是编一个看起来合理的答案</li>
      </ul>
    </div>
  );
}

function dedupeCitations(claims: ChatClaim[]): ChatCitation[] {
  const seen = new Set<string>();
  const result: ChatCitation[] = [];

  for (const claim of claims) {
    for (const citation of claim.citations) {
      const key = `${citation.chunkId}:${citation.quote}`;
      if (seen.has(key)) continue;
      seen.add(key);
      result.push(citation);
    }
  }

  return result;
}
