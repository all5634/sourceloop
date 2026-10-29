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
  },
});
