"use client";

import { useEffect, useState } from "react";
import { ArrowClockwise, CaretLeft, CaretRight } from "@phosphor-icons/react";
import { fetchLlmCallLogs } from "@/lib/api";
import { llmCallTypeLabels, type LlmCallLogPage, type LlmCallLogSummary, type LlmCallType } from "@/types/llm-call-log";
import LogDetailDialog from "./LogDetailDialog";
import styles from "./call-logs.module.css";

const timeFormat = new Intl.DateTimeFormat("zh-CN", {
  year: "numeric", month: "2-digit", day: "2-digit", hour: "2-digit",
  minute: "2-digit", second: "2-digit", hour12: false,
});
const statusLabels: Record<string, string> = {
  SUCCESS: "成功",
  HTTP_ERROR: "HTTP 错误",
  TRANSPORT_ERROR: "请求失败",
  INVALID_RESPONSE: "响应异常",
};
const clientLabels: Record<string, string> = { text: "文本", vision: "视觉" };
const filterTypes: LlmCallType[] = ["FEATURE_ANALYSIS", "NUMBER_RECOMMENDATION", "UNKNOWN"];

function count(value: number | null) {
  return value?.toLocaleString("zh-CN") ?? "—";
}

export default function LlmCallLogsPage() {
  const [page, setPage] = useState(1);
  const [type, setType] = useState<LlmCallType | "">("");
  const [revision, setRevision] = useState(0);
  const [data, setData] = useState<LlmCallLogPage>();
  const [error, setError] = useState("");
  const [selected, setSelected] = useState<LlmCallLogSummary>();

  useEffect(() => {
    const controller = new AbortController();
    void fetchLlmCallLogs(page, controller.signal, type || undefined)
      .then((result) => { if (!controller.signal.aborted) setData(result); })
      .catch((failure: unknown) => {
        if (!controller.signal.aborted) setError(failure instanceof Error ? failure.message : "LLM 记录加载失败");
      });
    return () => controller.abort();
  }, [page, revision, type]);

  function load(nextPage: number) {
    setError("");
    setData(undefined);
    setPage(nextPage);
    setRevision((value) => value + 1);
  }

  return (
    <div className={styles.page}>
      <div className={styles.pageHeader}>
        <h1>LLM记录</h1>
        <div className={styles.actions}>
          <label className={styles.typeFilter}>
            类型
            <select value={type} onChange={(event) => {
              setType(event.target.value as LlmCallType | "");
              load(1);
            }}>
              <option value="">全部</option>
              {filterTypes.map((value) => <option key={value} value={value}>{llmCallTypeLabels[value]}</option>)}
            </select>
          </label>
          <button className="ghost-btn" type="button" onClick={() => load(1)} disabled={!data && !error}>
            <ArrowClockwise size={17} aria-hidden="true" /> 刷新
          </button>
        </div>
      </div>
      <section className={styles.records} aria-label="LLM 调用记录" aria-busy={!data && !error}>
        {error ? <p className="status error" role="alert">{error}</p> : data ? (
          <>
            <div className={styles.tableScroll}>
              <table className={"data-table " + styles.table}>
                <thead><tr>
                  <th scope="col">调用时间</th><th scope="col">类型</th><th scope="col">请求模型</th><th scope="col">状态</th>
                  <th scope="col" className={styles.numeric}>输入 Token</th>
                  <th scope="col" className={styles.numeric}>输出 Token</th>
                  <th scope="col" className={styles.numeric}>总 Token</th>
                  <th scope="col" className={styles.numeric}>耗时</th><th scope="col">操作</th>
                </tr></thead>
                <tbody>
                  {data.records.map((row) => (
                    <tr key={row.id}>
                      <td><time dateTime={row.startedAt}>{timeFormat.format(new Date(row.startedAt))}</time></td>
                      <td>{llmCallTypeLabels[row.callType] ?? llmCallTypeLabels.UNKNOWN}</td>
                      <td><strong>{row.modelName}</strong><small>{clientLabels[row.clientName] ?? row.clientName}</small></td>
                      <td>
                        <span className={row.status === "SUCCESS" ? styles.success : styles.failure}>
                          {statusLabels[row.status] ?? row.status}
                        </span>
                        {row.httpStatus !== null && <small>HTTP {row.httpStatus}</small>}
                      </td>
                      <td className={styles.numeric}>{count(row.inputTokens)}</td>
                      <td className={styles.numeric}>{count(row.outputTokens)}</td>
                      <td className={styles.numeric}>{count(row.totalTokens)}</td>
                      <td className={styles.numeric}>{count(row.durationMs)} ms</td>
                      <td><button className="ghost-btn" type="button" onClick={() => setSelected(row)}>查看详情</button></td>
                    </tr>
                  ))}
                  {data.records.length === 0 && <tr><td colSpan={9} className={styles.empty}>暂无调用记录</td></tr>}
                </tbody>
              </table>
            </div>
            {data.total > 0 && (
              <div className={styles.pagination}>
                <span>共 {count(data.total)} 条</span>
                <div>
                  <button className="ghost-btn" type="button" disabled={page <= 1} onClick={() => load(page - 1)} aria-label="上一页">
                    <CaretLeft size={16} aria-hidden="true" />
                  </button>
                  <span aria-live="polite">第 {data.current} / {data.pages} 页</span>
                  <button className="ghost-btn" type="button" disabled={page >= data.pages} onClick={() => load(page + 1)} aria-label="下一页">
                    <CaretRight size={16} aria-hidden="true" />
                  </button>
                </div>
              </div>
            )}
          </>
        ) : <p className="status" role="status">正在加载调用记录…</p>}
      </section>
      {selected && <LogDetailDialog key={selected.id} id={selected.id} onClose={() => setSelected(undefined)} />}
    </div>
  );
}
