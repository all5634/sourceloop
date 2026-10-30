import type { ExtractRequest, ExtractResponse } from '@/types';
import { extractFromDocument } from '@/services/extract';

/**
 * 内容脚本只做一件事：把当前页面读成结构化数据。
 * 它不做哈希（http 页面没有 crypto.subtle）、不发请求（跨域由后台负责）。
 */
export default defineContentScript({
  matches: ['http://*/*', 'https://*/*'],
  runAt: 'document_idle',

  main() {
    browser.runtime.onMessage.addListener((message: unknown, _sender, sendResponse) => {
      const request = message as ExtractRequest | undefined;
      if (request?.type !== 'capture:extract') return;

      let response: ExtractResponse;
      try {
        const page = extractFromDocument(document, { baseUrl: location.href });
        response = page ? { ok: true, page } : { ok: false, reason: 'insufficient-content' };
      } catch (error) {
        response = {
          ok: false,
          reason: 'extract-failed',
          message: error instanceof Error ? error.message : String(error),
        };
      }

      sendResponse(response);
    });
  },
});
