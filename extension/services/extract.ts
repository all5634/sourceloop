import { Readability } from '@mozilla/readability';
import type { ExtractedPage } from '@/types';
import { canonicalizeUrl } from './url';

/** 少于这个字符数的页面不作为资料保存：多半是 404、登录墙或纯导航页。 */
const MIN_CONTENT_LENGTH = 200;

const INLINE_WHITESPACE = /[ \t\u00a0\u3000\u200b]+/g;

/**
 * 归一化正文：统一换行、压缩行内空白、去掉行尾空格、最多保留一个空行。
 * 刻意不动中文标点，也不做繁简或全半角转换 —— 那是检索阶段的事，
 * 这里改了就破坏了「chunk 是原文子串」的前提。
 */
export function normalizeText(input: string): string {
  return input
    .replace(/\r\n?/g, '\n')
    .replace(INLINE_WHITESPACE, ' ')
    .split('\n')
    .map((line) => line.trim())
    .join('\n')
    .replace(/\n{3,}/g, '\n\n')
    .trim();
}

/**
 * 从 DOM 提取正文。纯函数，不访问全局 document，便于用 jsdom 测试。
 * 正文过短时返回 null，由调用方决定如何提示用户。
 */
export function extractFromDocument(
  doc: Document,
  options: { baseUrl?: string } = {},
): ExtractedPage | null {
  const baseUrl = options.baseUrl ?? doc.URL ?? '';

  let article: ReturnType<Readability['parse']> = null;
  try {
    // Readability 会修改传入的文档，必须克隆，否则会把页面内容「吃」掉。
    const clone = doc.cloneNode(true) as Document;
    article = new Readability(clone, { charThreshold: 120 }).parse();
  } catch {
    article = null;
  }

  const rawText = article?.textContent ?? doc.body?.innerText ?? doc.body?.textContent ?? '';
  const content = normalizeText(rawText);
  if (content.length < MIN_CONTENT_LENGTH) return null;

  const title = (article?.title ?? doc.title ?? '').trim() || baseUrl;

  const canonicalHref = doc.querySelector('link[rel="canonical"]')?.getAttribute('href')?.trim();
  const canonicalSource = canonicalHref ? resolveHref(canonicalHref, baseUrl) : baseUrl;

  const excerpt = normalizeText(article?.excerpt ?? '').slice(0, 300);

  return {
    title,
    url: baseUrl,
    canonicalUrl: canonicalizeUrl(canonicalSource),
    content,
    excerpt: excerpt || undefined,
    byline: article?.byline?.trim() || undefined,
    siteName: article?.siteName?.trim() || undefined,
    lang: (article?.lang ?? doc.documentElement?.lang ?? '').trim() || undefined,
    capturedAt: new Date().toISOString(),
  };
}

function resolveHref(href: string, base: string): string {
  try {
    return new URL(href, base).toString();
  } catch {
    return href;
  }
}
