import { useCallback, useEffect, useState } from 'react';
import { pingHealth } from '@/services/api';
import { displayUrl } from '@/services/url';
import type { PopupState, RecentEntry, SaveResponse } from '@/types';

type Tone = 'ok' | 'warn' | 'error';

interface TabInfo {
  id?: number;
  title: string;
  url: string;
}

const STATUS_LABEL: Record<RecentEntry['status'], string> = {
  pending: '待上传',
  saved: '已保存',
  duplicate: '已存在',
  failed: '失败',
};

const OUTCOME_TONE: Record<SaveResponse['outcome'], Tone> = {
  saved: 'ok',
  queued: 'warn',
  duplicate: 'warn',
  failed: 'error',
};

export default function App() {
  const [tab, setTab] = useState<TabInfo | null>(null);
  const [recent, setRecent] = useState<RecentEntry[]>([]);
  const [queued, setQueued] = useState(0);
  const [busy, setBusy] = useState(false);
  const [feedback, setFeedback] = useState<{ tone: Tone; text: string } | null>(null);
  const [online, setOnline] = useState<boolean | null>(null);
  const [ready, setReady] = useState(false);

  const refresh = useCallback(async () => {
    const state = (await browser.runtime.sendMessage({ type: 'popup:state' })) as PopupState | undefined;
    if (!state) return;
    setRecent(state.recent);
    setQueued(state.queued);
  }, []);

  useEffect(() => {
    let alive = true;

    void (async () => {
      const [active] = await browser.tabs.query({ active: true, currentWindow: true });
      if (!alive) return;

      setTab(
        active
          ? { id: active.id, title: active.title || '未命名页面', url: active.url ?? '' }
          : null,
      );

      await refresh();
      if (!alive) return;
      setReady(true);

      const healthy = await pingHealth();
      if (alive) setOnline(healthy);
    })();

    return () => {
      alive = false;
    };
  }, [refresh]);

  const onSave = async () => {
    setBusy(true);
    setFeedback(null);
    try {
      const response = (await browser.runtime.sendMessage({
        type: 'capture:save',
        tabId: tab?.id,
      })) as SaveResponse | undefined;

      if (!response) {
        setFeedback({ tone: 'error', text: '后台没有响应，试着重启扩展' });
        return;
      }

      setFeedback({ tone: OUTCOME_TONE[response.outcome], text: response.message });
      await refresh();
    } catch (error) {
      setFeedback({ tone: 'error', text: error instanceof Error ? error.message : '保存失败' });
    } finally {
      setBusy(false);
    }
  };

  const onFlush = async () => {
    setBusy(true);
    try {
      const result = (await browser.runtime.sendMessage({ type: 'outbox:flush' })) as
        | { queued: number }
        | undefined;
      await refresh();
      setFeedback(
        result && result.queued === 0
          ? { tone: 'ok', text: '队列已清空' }
          : { tone: 'warn', text: '后端仍未连接，稍后自动重试' },
      );
    } finally {
      setBusy(false);
    }
  };

  const onOpenPanel = async () => {
    const sidePanel = (
      browser as unknown as {
        sidePanel?: { open(options: { windowId?: number }): Promise<void> };
      }
    ).sidePanel;

    if (!sidePanel) {
      setFeedback({ tone: 'warn', text: '当前浏览器不支持侧边栏，需要 Chrome 114 以上' });
      return;
    }

    try {
      // sidePanel.open 必须在用户手势中调用；按钮点击本身满足这个条件
      const [active] = await browser.tabs.query({ active: true, currentWindow: true });
      await sidePanel.open({ windowId: active?.windowId });
      window.close();
    } catch {
      setFeedback({ tone: 'warn', text: '打不开侧边栏，试试工具栏里的侧边栏菜单' });
    }
  };

  const blocked = !tab || !/^https?:\/\//i.test(tab.url);
  const version = browser.runtime.getManifest().version;

  return (
    <div className={`app${ready ? ' is-ready' : ''}`}>
      <header className="masthead">
        <span className="wordmark">SourceLoop</span>
        {queued > 0 ? (
          <span className="queue-chip">{queued} 待上传</span>
        ) : (
          <span className="queue-chip is-idle">已同步</span>
        )}
      </header>

      <section className="current">
        <p className="eyebrow">当前页面</p>
        <h1 className="page-title" title={tab?.title}>
          {tab?.title ?? '读取中…'}
        </h1>
        <p className="page-url">{tab ? displayUrl(tab.url) : ''}</p>

        <button className="primary" onClick={onSave} disabled={busy || blocked}>
          {busy ? '保存中…' : blocked ? '此页面无法采集' : '保存到资料库'}
        </button>

        {feedback && (
          <p className={`feedback feedback--${feedback.tone}`} role="status">
            {feedback.text}
          </p>
        )}
      </section>

      <section className="recent">
        <div className="section-head">
          <span>最近</span>
          <span className="section-count">{String(recent.length).padStart(2, '0')}</span>
        </div>

        {recent.length === 0 ? (
          <p className="empty">还没有资料。打开一篇技术文档，按上面的按钮试试。</p>
        ) : (
          <ul className="list">
            {recent.map((entry, index) => (
              <li className="row" key={entry.localId} style={{ animationDelay: `${index * 26}ms` }}>
                <div className="row-main">
                  <span className="row-title" title={entry.title}>
                    {entry.title}
                  </span>
                  <span className="row-meta">
                    {displayUrl(entry.url, 34)} · {formatTime(entry.capturedAt)}
                  </span>
                </div>
                <span className={`stamp stamp--${entry.status}`}>{STATUS_LABEL[entry.status]}</span>
              </li>
            ))}
          </ul>
        )}
      </section>

      <footer className="footer">
        <span
          className={`dot${online ? ' dot--on' : online === false ? ' dot--off' : ''}`}
          aria-hidden="true"
        />
        <span>{online === null ? '检测后端…' : online ? '后端已连接' : '后端未连接'}</span>
        <span className="spacer" />
        {queued > 0 && (
          <button className="link" onClick={onFlush} disabled={busy}>
            立即重试
          </button>
        )}
        <button className="link" onClick={onOpenPanel} disabled={busy}>
          研究面板 →
        </button>
        <span className="version">v{version}</span>
      </footer>
    </div>
  );
}

function formatTime(iso: string): string {
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return '';
  const hours = String(date.getHours()).padStart(2, '0');
  const minutes = String(date.getMinutes()).padStart(2, '0');
  return `${hours}:${minutes}`;
}
