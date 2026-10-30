/**
 * 正文哈希。后台页面是安全上下文，crypto.subtle 一定可用；
 * 内容脚本可能运行在 http 页面上，那里没有 crypto.subtle，所以哈希放在后台算。
 */
export async function sha256Hex(text: string): Promise<string> {
  const digest = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(text));
  return [...new Uint8Array(digest)]
    .map((byte) => byte.toString(16).padStart(2, '0'))
    .join('');
}
