import { describe, expect, it } from 'vitest';
import { parseSseBlock } from '@/services/sse';

describe('parseSseBlock', () => {
  it('解析事件名与数据', () => {
    expect(parseSseBlock('event: token\ndata: {"text":"你好"}')).toEqual({
      event: 'token',
      data: '{"text":"你好"}',
    });
  });

  it('把多行 data 拼成一条', () => {
    expect(parseSseBlock('event: citations\ndata: [\ndata: {"a":1}\ndata: ]')).toEqual({
      event: 'citations',
      data: '[\n{"a":1}\n]',
    });
  });

  it('忽略注释与空行', () => {
    expect(parseSseBlock(': keep-alive\n\nevent: done\ndata: {}')).toEqual({
      event: 'done',
      data: '{}',
    });
  });

  it('没有 data 时返回 null', () => {
    expect(parseSseBlock('event: ping')).toBeNull();
    expect(parseSseBlock(': heartbeat')).toBeNull();
  });

  it('没有 event 字段时默认 message', () => {
    expect(parseSseBlock('data: hello')).toEqual({ event: 'message', data: 'hello' });
  });
});
