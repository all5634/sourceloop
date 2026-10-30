// @vitest-environment jsdom
import { JSDOM } from 'jsdom';
import { describe, expect, it } from 'vitest';
import { extractFromDocument, normalizeText } from '@/services/extract';

const PARAGRAPH =
  '分布式系统的可用性通常用几个九来衡量，五个九意味着全年停机时间不超过五分钟。' +
  '为了达到这个目标，系统需要冗余、故障转移和快速检测机制，同时还要避免级联故障。';

function buildDocument(body: string, head = '', url = 'https://blog.example.com/posts/cap'): Document {
  const dom = new JSDOM(
    `<!doctype html><html lang="zh-CN"><head><title>分布式系统笔记</title>${head}</head><body>${body}</body></html>`,
    { url },
  );
  return dom.window.document;
}

const ARTICLE_BODY = `
  <nav>首页 归档 关于 订阅</nav>
  <article>
    <h1>分布式系统笔记</h1>
    <p>${PARAGRAPH}</p>
    <p>${PARAGRAPH}</p>
    <p>${PARAGRAPH}</p>
  </article>
  <footer>版权所有</footer>
`;

describe('extractFromDocument', () => {
  it('提取正文与标题', () => {
    const page = extractFromDocument(buildDocument(ARTICLE_BODY), {
      baseUrl: 'https://blog.example.com/posts/cap',
    });

    expect(page).not.toBeNull();
    expect(page?.title).toContain('分布式系统笔记');
    expect(page?.content).toContain('五个九');
    expect(page?.content.length).toBeGreaterThan(200);
    expect(page?.lang).toBe('zh-CN');
  });

  it('规范化入参 URL 中的追踪参数', () => {
    const page = extractFromDocument(buildDocument(ARTICLE_BODY), {
      baseUrl: 'https://blog.example.com/posts/cap?utm_source=rss',
    });

    expect(page?.canonicalUrl).toBe('https://blog.example.com/posts/cap');
  });

  it('优先使用 link[rel=canonical]', () => {
    const doc = buildDocument(
      ARTICLE_BODY,
      '<link rel="canonical" href="/posts/cap?utm_medium=feed">',
      'https://blog.example.com/some/other/path',
    );

    const page = extractFromDocument(doc, { baseUrl: 'https://blog.example.com/some/other/path' });
    expect(page?.canonicalUrl).toBe('https://blog.example.com/posts/cap');
  });

  it('正文过短时返回 null', () => {
    const doc = buildDocument('<main><p>短</p></main>');
    expect(extractFromDocument(doc, { baseUrl: 'https://blog.example.com/x' })).toBeNull();
  });

  it('不修改传入的文档', () => {
    const doc = buildDocument(ARTICLE_BODY);
    const before = doc.body.innerHTML;
    extractFromDocument(doc, { baseUrl: 'https://blog.example.com/posts/cap' });
    expect(doc.body.innerHTML).toBe(before);
  });
});

describe('normalizeText', () => {
  it('压缩空白并合并空行', () => {
    expect(normalizeText('a  b\n\n\n\nc  ')).toBe('a b\n\nc');
  });

  it('处理全角空格与不换行空格', () => {
    expect(normalizeText('中文\u3000测试\u00a0文本')).toBe('中文 测试 文本');
  });

  it('保留段落之间的单个空行', () => {
    expect(normalizeText('第一段\n\n第二段')).toBe('第一段\n\n第二段');
  });
});
