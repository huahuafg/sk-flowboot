import { IncrementalSha256 } from "./sha256.worker";

const SLICE_SIZE = 2 * 1024 * 1024;

/**
 * 增量分块计算文件 SHA-256：
 * - 优先在独立 Web Worker 线程按 2MB 分片流式计算，不阻塞 UI 主线程、避免大文件 OOM；
 * - 不依赖 HTTPS 专属的 crypto.subtle，内网 HTTP 环境 100% 可用；
 * - Worker 不可用时自动降级为主线程按片流式计算。
 */
export async function computeFileSha256Incremental(file: File): Promise<string> {
  if (typeof Worker !== "undefined") {
    try {
      return await new Promise<string>((resolve, reject) => {
        const worker = new Worker(new URL("./sha256.worker.ts", import.meta.url), {
          type: "module",
        });
        worker.onmessage = (event: MessageEvent<{ ok: boolean; hash?: string; error?: string }>) => {
          worker.terminate();
          if (event.data?.ok && event.data.hash) {
            resolve(event.data.hash);
          } else {
            reject(new Error(event.data?.error || "计算文件摘要失败"));
          }
        };
        worker.onerror = (err) => {
          worker.terminate();
          reject(err);
        };
        worker.postMessage({ file });
      });
    } catch {
      // 降级到主线程按片流式计算
    }
  }

  const hasher = new IncrementalSha256();
  let offset = 0;
  while (offset < file.size) {
    const end = Math.min(file.size, offset + SLICE_SIZE);
    const buf = await file.slice(offset, end).arrayBuffer();
    hasher.update(new Uint8Array(buf));
    offset = end;
  }
  return hasher.hex();
}
