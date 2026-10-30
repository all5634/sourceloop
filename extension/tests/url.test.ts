import { describe, expect, it } from 'vitest';
import { canonicalizeUrl, displayUrl } from '@/services/url';

describe('canonicalizeUrl', () => {
  it('去掉锚点', () => {
    expect(canonicalizeUrl('https://a.com/x#section')).toBe('https://a.com/x');
  });

  it('去掉追踪参数，其余参数排序', () => {
    expect(canonicalizeUrl('https://a.com/p?b=2&utm_source=x&a=1')).toBe('https://a.com/p?a=1&b=2');
  });

  it('保留有语义的查询参数', () => {
    expect(canonicalizeUrl('https://a.com/p?id=7')).toBe('https://a.com/p?id=7');
  });

  it('去掉末尾斜杠，但根路径保留', () => {
    expect(canonicalizeUrl('https://a.com/p/')).toBe('https://a.com/p');
    expect(canonicalizeUrl('https://a.com/')).toBe('https://a.com/');
  });

  it('scheme 与 host 大小写归一，路径保持原样', () => {
    expect(canonicalizeUrl('HTTPS://Example.COM/Path')).toBe('https://example.com/Path');
  });

  it('非法 URL 原样返回', () => {
    expect(canonicalizeUrl('not a url')).toBe('not a url');
  });

  it('非 http(s) 协议原样返回', () => {
    expect(canonicalizeUrl('chrome://extensions')).toBe('chrome://extensions');
  });

  it('空字符串返回空字符串', () => {
    expect(canonicalizeUrl('   ')).toBe('');
  });
});

describe('displayUrl', () => {
  it('过长时截断并加省略号', () => {
    const out = displayUrl(`https://example.com/${'a'.repeat(100)}`, 20);
    expect(out.length).toBeLessThanOrEqual(20);
    expect(out.endsWith('…')).toBe(true);
  });

  it('保留 host 与路径', () => {
    expect(displayUrl('https://example.com/docs/intro/')).toBe('example.com/docs/intro');
  });
});
