/** 扩展内部传递的页面数据结构。字段与后端 documents 表对应。 */
export interface CapturedPage {
  title: string;
  url: string;
  /** 去掉追踪参数、锚点后的规范 URL，用于去重。 */
  canonicalUrl: string;
  /** 清洗后的纯文本正文。 */
  content: string;
  contentHash: string;
  excerpt?: string;
  byline?: string;
  siteName?: string;
  lang?: string;
  /** 采集时间，ISO-8601 UTC。 */
  capturedAt: string;
}

/** 正文提取的结果，哈希由后台线程补上（页面可能是 http，没有 crypto.subtle）。 */
export type ExtractedPage = Omit<CapturedPage, 'contentHash'>;

/** 待上传队列里的一条记录。 */
export interface PendingCapture {
  localId: string;
  payload: CapturedPage;
  attempts: number;
  /** 下次允许重试的时间戳（毫秒）。 */
  nextAttemptAt: number;
  lastError?: string;
  createdAt: string;
}

export type RecentStatus = 'pending' | 'saved' | 'duplicate' | 'failed';

/** 界面上的「最近」列表条目。 */
export interface RecentEntry {
  localId: string;
  title: string;
  url: string;
  status: RecentStatus;
  capturedAt: string;
  serverId?: number;
  note?: string;
}

export type CaptureOutcome = 'saved' | 'queued' | 'duplicate' | 'failed';

export interface SaveResponse {
  outcome: CaptureOutcome;
  message: string;
  entry?: RecentEntry;
  queued: number;
}

export interface PopupState {
  recent: RecentEntry[];
  queued: number;
}

/** 内容脚本收到的提取请求。 */
export interface ExtractRequest {
  type: 'capture:extract';
}

export type ExtractResponse =
  | { ok: true; page: ExtractedPage }
  | { ok: false; reason: 'insufficient-content' | 'extract-failed'; message?: string };
