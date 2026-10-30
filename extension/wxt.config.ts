import { defineConfig } from 'wxt';

// See https://wxt.dev/api/reference/wxt/interfaces/inlineconfig.html
export default defineConfig({
  modules: ['@wxt-dev/module-react'],

  // Chrome MV3 only for v1. Firefox is deferred: the side panel has no
  // equivalent API there, so keeping Firefox build scripts would suggest
  // support that does not exist.
  manifest: {
    name: 'SourceLoop',
    description:
      'Evidence-grounded AI research assistant: capture sources, build a personal knowledge base, and get answers with verifiable citations.',

    // activeTab 而不是 tabs：只需要读取用户点击时那一个标签页的标题和 URL，
    // 不必获得「读取全部浏览历史」的权限。
    permissions: ['storage', 'alarms', 'activeTab', 'sidePanel'],

    host_permissions: ['http://127.0.0.1:8080/*', 'http://localhost:8080/*'],
  },
});
