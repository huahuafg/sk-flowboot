/**
 * 富文本 HTML 轻量安全清洗工具（防止 v-html 触发存储型 XSS）
 *
 * 移除危险标签（script/iframe/object/embed/style/form/base/meta/link）、
 * 内联事件处理器（on*）以及 javascript:/vbscript:/data:text/html 等危险协议。
 */
const DANGEROUS_TAG_RE =
  /<\s*(script|iframe|object|embed|style|form|base|meta|link|svg|math)\b[^>]*>[\s\S]*?<\s*\/\s*\1\s*>|<\s*(script|iframe|object|embed|style|form|base|meta|link|svg|math)\b[^>]*\/?\s*>/gi;

const EVENT_HANDLER_RE = /\s+on[a-z]+\s*=\s*(?:"[^"]*"|'[^']*'|[^\s>]+)/gi;

const DANGEROUS_URI_RE =
  /\b(href|src|action|formaction|xlink:href)\s*=\s*(?:"\s*(?:javascript|vbscript|data\s*:\s*text\/html)[^"]*"|'\s*(?:javascript|vbscript|data\s*:\s*text\/html)[^']*')/gi;

export function sanitizeHtml(html?: string | null): string {
  if (!html) {
    return "";
  }
  return html
    .replace(DANGEROUS_TAG_RE, "")
    .replace(EVENT_HANDLER_RE, "")
    .replace(DANGEROUS_URI_RE, '$1="#"');
}
