"use client";

import Link from "next/link";
import { useSearchParams } from "next/navigation";
import { useCallback, useEffect, useRef, useState, type FormEvent } from "react";
import { agentEnabled, agentEventsUrl, agentRequest, isAgentRunning, type AgentRun } from "@/lib/agentApi";
import styles from "./agent.module.css";

const STORAGE_KEY = "lottery-agent-last-run";
const EXAMPLES = ["蓝球两期差值预测命中了吗？单式和复式有没有覆盖？", "哪些特征主推命中，哪些只是备选命中？"];

function failureMessage(failure: unknown) {
  return failure instanceof Error ? failure.message : "复盘请求失败，请重试";
}

function remember(id: string) {
  try {
    localStorage.setItem(STORAGE_KEY, id);
  } catch {
    // 浏览器禁用存储时仍可完成当前分析。
  }
}

export default function AgentPage() {
  const searchParams = useSearchParams();
  const requestedPeriod = searchParams.get("period") ?? "";
  const initialPeriod = /^[1-9][0-9]{6}$/.test(requestedPeriod) && !requestedPeriod.endsWith("000") ? requestedPeriod : "";
  const [enabled, setEnabled] = useState<boolean | null>(null);
  const [question, setQuestion] = useState("");
  const [period, setPeriod] = useState(initialPeriod);
  const [runs, setRuns] = useState<AgentRun[]>([]);
  const [active, setActive] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState("");
  const [attempt, setAttempt] = useState(0);
  const request = useRef<AbortController | null>(null);

  const update = useCallback((run: AgentRun) => {
    setRuns((previous) => previous.some((entry) => entry.id === run.id)
      ? previous.map((entry) => entry.id === run.id ? run : entry)
      : [...previous.slice(-9), run]);
  }, []);

  useEffect(() => {
    const controller = new AbortController();
    request.current = controller;
    void (async () => {
      try {
        const available = await agentEnabled(controller.signal);
        if (controller.signal.aborted) return;
        setEnabled(available);
        setPeriod(initialPeriod);
        if (!available) return;
        if (initialPeriod) return;
        let id: string | null = null;
        try { id = localStorage.getItem(STORAGE_KEY); } catch { /* 存储可选。 */ }
        if (id) {
          try {
            const run = await agentRequest(`/runs/${encodeURIComponent(id)}`, controller.signal);
            if (controller.signal.aborted) return;
            setRuns([run]);
            if (isAgentRunning(run)) setActive(run.id);
          } catch { /* 已过期的任务可开始新的分析。 */ }
        }
      } catch (failure) {
        if (!controller.signal.aborted) setError(failureMessage(failure));
      }
    })();
    return () => controller.abort();
  }, [attempt, initialPeriod]);

  useEffect(() => {
    if (!active) return;
    const controller = new AbortController();
    let timer: ReturnType<typeof setTimeout> | undefined;
    let fetching = false;
    const events = new EventSource(agentEventsUrl(active, 0));
    const refresh = async () => {
      if (fetching || controller.signal.aborted) return;
      fetching = true;
      try {
        const run = await agentRequest(`/runs/${encodeURIComponent(active)}`, controller.signal);
        if (controller.signal.aborted) return;
        update(run);
        if (!isAgentRunning(run)) {
          events.close();
          setActive(null);
          return;
        }
      } catch (failure) {
        if (!controller.signal.aborted) {
          events.close();
          setError(failureMessage(failure));
          setActive(null);
        }
        return;
      } finally {
        fetching = false;
      }
      if (!controller.signal.aborted) timer = setTimeout(() => void refresh(), 2500);
    };
    events.addEventListener("progress", () => {
      if (timer) clearTimeout(timer);
      void refresh();
    });
    events.onerror = () => events.close();
    void refresh();
    return () => {
      controller.abort();
      events.close();
      if (timer) clearTimeout(timer);
    };
  }, [active, update]);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const signal = request.current?.signal;
    if (!signal || submitting || active) return;
    if (!question.trim() || (period && (!/^[1-9][0-9]{6}$/.test(period) || period.endsWith("000")))) {
      setError("请输入复盘问题，期号留空或填写有效的7位期号。");
      return;
    }
    setSubmitting(true);
    setError("");
    try {
      const run = await agentRequest("/runs", signal, {
        method: "POST", headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ question: question.trim(), period: period || null }),
      });
      if (signal.aborted) return;
      update(run);
      remember(run.id);
      setQuestion("");
      if (isAgentRunning(run)) setActive(run.id);
    } catch (failure) {
      if (!signal.aborted) setError(failureMessage(failure));
    } finally {
      if (!signal.aborted) setSubmitting(false);
    }
  }

  async function cancel() {
    const signal = request.current?.signal;
    if (!active || !signal) return;
    try {
      const run = await agentRequest(`/runs/${encodeURIComponent(active)}`, signal, { method: "DELETE" });
      if (signal.aborted) return;
      update(run);
      setActive(null);
    } catch (failure) {
      if (!signal.aborted) setError(failureMessage(failure));
    }
  }

  return (
    <div className={`page ${styles.page}`}>
      <header className={styles.heading}><h1>复盘助手</h1><p>查询已开奖期的特征预测，核对蓝球在单式和复式中的覆盖。</p></header>
      {enabled === false && <div className="status" role="status">
        <p>复盘助手服务尚未就绪，暂时无法发起分析。</p>
        <div className={styles.actions}>
          <button type="button" className="ghost-btn" onClick={() => setAttempt((value) => value + 1)}>重新检查</button>
          <Link className="ghost-btn" href={initialPeriod ? `/review?period=${initialPeriod}` : "/review"}>查看开奖复盘</Link>
        </div>
      </div>}
      {enabled === null && !error && <p className="status" role="status">正在连接复盘助手…</p>}
      {error && <div className="status error" role="alert">{error} <button type="button" className="ghost-btn" onClick={() => { setError(""); setAttempt((value) => value + 1); }}>重新连接</button></div>}
      {enabled && <>
        <form className={`filter-card ${styles.form}`} onSubmit={submit}>
          <label htmlFor="agent-period">复盘期号</label>
          <input id="agent-period" value={period} maxLength={7} inputMode="numeric" placeholder="留空查询最新已开奖期" onChange={(event) => setPeriod(event.target.value.trim())} />
          <label htmlFor="agent-question">想核对什么？</label>
          <textarea id="agent-question" value={question} maxLength={1200} rows={3} required placeholder="例如：蓝球差值命中了，为什么单式没有覆盖？" onChange={(event) => setQuestion(event.target.value)} />
          <div className={styles.actions}>
            <button type="submit" className="primary-btn" disabled={submitting || !!active}>{submitting ? "提交中…" : active ? "正在复盘…" : "开始复盘"}</button>
            {active && <button type="button" className="ghost-btn" onClick={() => void cancel()}>取消分析</button>}
          </div>
          {runs.length === 0 && <div className={styles.examples}>{EXAMPLES.map((text) => <button className="ghost-btn" key={text} type="button" onClick={() => setQuestion(text)}>{text}</button>)}</div>}
        </form>
        <section className={styles.results} aria-label="复盘对话" aria-live="polite">
          {runs.map((run) => <article key={run.id} className={`filter-card ${styles.answer}`}>
            <h2>{run.question}</h2>
            {run.result ? <>
              <p className={styles.period}>{run.result.period} 期</p>
              <p className={styles.text}>{run.result.answer}</p>
              <div className={styles.evidence}>{run.result.evidence.map((item) => <Link key={item.id} href={item.path}>{item.label} [{item.id}]</Link>)}</div>
            </> : <p role="status">{run.error ?? run.events.at(-1)?.message ?? "等待分析"}</p>}
            <details><summary>查看执行过程</summary><ol>{run.events.map((event) => <li key={event.sequence}>{event.message}</li>)}</ol></details>
          </article>)}
        </section>
      </>}
    </div>
  );
}
