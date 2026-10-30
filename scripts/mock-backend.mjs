#!/usr/bin/env node
/**
 * SourceLoop 开发期假后端。
 *
 * 真正的 Spring Boot 服务要到 M2 才有，这个脚本只实现 M1 需要的三个接口，
 * 用来验证「采集 → 入队 → 上传 → 去重」整条链路。
 * 数据只存在内存里，重启即清空；不要拿它当后端用。
 *
 *   node scripts/mock-backend.mjs
 *   PORT=8090 node scripts/mock-backend.mjs
 */
import { createServer } from 'node:http';

const PORT = Number(process.env.PORT ?? 8080);
const HOST = process.env.HOST ?? '127.0.0.1';
const MAX_BODY_BYTES = 5 * 1024 * 1024;

/** contentHash -> document */
const documents = new Map();
let nextId = 1;

const CORS_HEADERS = {
  'Access-Control-Allow-Origin': '*',
  'Access-Control-Allow-Headers': 'content-type',
  'Access-Control-Allow-Methods': 'GET,POST,OPTIONS',
};

function send(res, status, body) {
  const payload = JSON.stringify(body);
  res.writeHead(status, {
    ...CORS_HEADERS,
    'Content-Type': 'application/json; charset=utf-8',
    'Content-Length': Buffer.byteLength(payload),
  });
  res.end(payload);
}

async function readJson(req) {
  const chunks = [];
  let size = 0;

  for await (const chunk of req) {
    size += chunk.length;
    if (size > MAX_BODY_BYTES) throw new Error('请求体超过 5MB');
    chunks.push(chunk);
  }

  if (chunks.length === 0) return {};
  return JSON.parse(Buffer.concat(chunks).toString('utf8'));
}

const server = createServer(async (req, res) => {
  if (req.method === 'OPTIONS') {
    res.writeHead(204, CORS_HEADERS);
    res.end();
    return;
  }

  const url = new URL(req.url ?? '/', `http://${req.headers.host ?? 'localhost'}`);
  const route = `${req.method} ${url.pathname}`;

  try {
    if (route === 'GET /api/health') {
      return send(res, 200, { status: 'ok', documents: documents.size });
    }

    if (route === 'GET /api/documents') {
      return send(res, 200, {
        items: [...documents.values()].reverse(),
        total: documents.size,
      });
    }

    if (route === 'POST /api/documents') {
      const body = await readJson(req);

      const title = typeof body.title === 'string' ? body.title.trim() : '';
      const content = typeof body.content === 'string' ? body.content : '';
      const contentHash = typeof body.contentHash === 'string' ? body.contentHash : '';

      if (!title || !content) {
        return send(res, 400, { code: 'VALIDATION_ERROR', message: 'title 与 content 不能为空' });
      }
      if (!contentHash) {
        return send(res, 400, { code: 'VALIDATION_ERROR', message: 'contentHash 不能为空' });
      }

      const existing = documents.get(contentHash);
      if (existing) {
        console.log(`[mock] 409 duplicate id=${existing.id}`);
        return send(res, 409, {
          code: 'DUPLICATE_DOCUMENT',
          message: '内容已存在',
          existingId: existing.id,
        });
      }

      const document = {
        id: nextId++,
        title,
        url: body.url ?? null,
        canonicalUrl: body.canonicalUrl ?? null,
        contentHash,
        sourceType: body.sourceType ?? 'web',
        lang: body.lang ?? null,
        fetchedAt: body.fetchedAt ?? null,
        contentLength: content.length,
        createdAt: new Date().toISOString(),
      };

      documents.set(contentHash, document);
      console.log(
        `[mock] 201 created id=${document.id} chars=${document.contentLength} title="${title.slice(0, 40)}"`,
      );
      return send(res, 201, { id: document.id });
    }

    return send(res, 404, { code: 'NOT_FOUND', message: `没有这个接口：${route}` });
  } catch (error) {
    console.error('[mock] 500', error);
    return send(res, 500, {
      code: 'INTERNAL_ERROR',
      message: error instanceof Error ? error.message : String(error),
    });
  }
});

server.listen(PORT, HOST, () => {
  console.log(`SourceLoop mock backend  http://${HOST}:${PORT}`);
  console.log('  GET  /api/health');
  console.log('  GET  /api/documents');
  console.log('  POST /api/documents');
  console.log('数据仅存内存，重启即清空。');
});
