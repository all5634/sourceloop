/**
 * URL 规范化：决定「这两条资料是不是同一篇」。
 *
 * 规则刻意保守 —— 只处理确定无语义的差异（大小写、默认端口、追踪参数、锚点、
 * 末尾斜杠）。猜错方向会误合并两篇不同文章，比漏合并更糟。
 */

const TRACKING_PARAMS = new Set([
  'fbclid',
  'gclid',
  'msclkid',
  'mc_cid',
  'mc_eid',
  'spm',
  'scm',
  '_hsenc',
  '_hsmi',
  'igshid',
  'ref_src',
  'share_token',
  '__twitter_impression',
]);

function isTrackingParam(key: string): boolean {
  const k = key.toLowerCase();
  return k.startsWith('utm_') || TRACKING_PARAMS.has(k);
}

export function canonicalizeUrl(raw: string): string {
  const trimmed = raw.trim();
  if (!trimmed) return '';

  let url: URL;
  try {
    url = new URL(trimmed);
  } catch {
    return trimmed;
  }

  if (url.protocol !== 'http:' && url.protocol !== 'https:') return trimmed;

  url.hash = '';

  const params = [...url.searchParams.entries()]
    .filter(([key]) => !isTrackingParam(key))
    .sort(([a], [b]) => a.localeCompare(b));

  const search = params.length
    ? '?' +
      params
        .map(([k, v]) => `${encodeURIComponent(k)}=${encodeURIComponent(v)}`)
        .join('&')
    : '';

  // 末尾斜杠对服务端通常等价，但根路径 "/" 必须保留。
  const path = url.pathname.replace(/\/+$/, '') || '/';

  return `${url.protocol}//${url.host.toLowerCase()}${path}${search}`;
}

/** 取展示用的 host + path，过长的路径截断。 */
export function displayUrl(raw: string, maxLength = 46): string {
  try {
    const url = new URL(raw);
    const text = `${url.host}${url.pathname}`.replace(/\/$/, '');
    return text.length > maxLength ? `${text.slice(0, maxLength - 1)}…` : text;
  } catch {
    return raw;
  }
}
