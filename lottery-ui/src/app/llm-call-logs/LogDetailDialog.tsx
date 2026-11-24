import { useEffect, useRef, useState } from "react";
import { X } from "@phosphor-icons/react";
import { fetchLlmCallLogDetail } from "@/lib/api";
import { llmCallTypeLabels, type LlmCallLogDetail } from "@/types/llm-call-log";
import JsonBody from "./JsonBody";
import styles from "./call-logs.module.css";

export default function LogDetailDialog({ id, onClose }: { id: string; onClose: () => void }) {
  const dialog = useRef<HTMLDialogElement>(null);
  const [detail, setDetail] = useState<LlmCallLogDetail>();
  const [error, setError] = useState("");
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    if (!dialog.current?.open) dialog.current?.showModal();
    const controller = new AbortController();
    void fetchLlmCallLogDetail(id, controller.signal)
      .then((data) => { if (!controller.signal.aborted) setDetail(data); })
      .catch((failure: unknown) => {
        if (!controller.signal.aborted) setError(failure instanceof Error ? failure.message : "详情加载失败");
      });
    return () => controller.abort();
  }, [id, attempt]);

  const metadata = detail && [
    ["记录 ID", id],
    ["类型", llmCallTypeLabels[detail.summary.callType] ?? llmCallTypeLabels.UNKNOWN],
    ["响应模型", detail.responseModelName],
    ["结束原因", detail.finishReason],
    ["异常类型", detail.errorType],
    ["链路 ID", detail.traceId],
    ["视觉调用 ID", detail.visionCallId],
    ["供应商请求 ID", detail.providerRequestId],
    ["响应 ID", detail.responseId],
  ].filter(([, value]) => value);

  return (
    <dialog ref={dialog} className={styles.dialog} onClose={onClose} aria-labelledby="llm-call-detail-title">
      <div className={styles.dialogHeader}>
        <div>
          <h2 id="llm-call-detail-title">调用详情</h2>
          {detail && <p className="muted">{detail.summary.modelName} · {detail.summary.durationMs.toLocaleString()} ms</p>}
        </div>
        <button className="ghost-btn" type="button" onClick={() => dialog.current?.close()} aria-label="关闭详情">
          <X size={20} aria-hidden="true" />
        </button>
      </div>
      {error ? (
        <div className="status error" role="alert">
          {error}
          <button className="ghost-btn" type="button" onClick={() => { setError(""); setAttempt(attempt + 1); }}>重试</button>
        </div>
      ) : detail ? (
        <div className={styles.dialogContent}>
          <dl className={styles.metadata}>
            {metadata?.map(([label, value]) => (
              <div key={label}><dt>{label}</dt><dd>{value}</dd></div>
            ))}
          </dl>
          <div className={styles.payloads}>
            <JsonBody label="请求体" body={detail.requestBody} />
            <JsonBody label="响应体" body={detail.responseBody} />
          </div>
        </div>
      ) : <p className="status" role="status">正在加载调用详情…</p>}
    </dialog>
  );
}
