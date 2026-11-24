import type { ApiResult } from "@/types/api-result";

export interface AgentRun {
  id: string;
  question: string;
  requestedPeriod: string | null;
  status: "QUEUED" | "RUNNING" | "COMPLETED" | "FAILED" | "CANCELLED" | "TIMED_OUT";
  result: { period: string; answer: string; evidence: { id: string; label: string; path: string }[] } | null;
  error: string | null;
  events: { sequence: number; type: string; message: string }[];
}

const BASE = (process.env.NEXT_PUBLIC_API_BASE ?? "http://localhost:8866") + "/api/agent";

export function agentEventsUrl(id: string, after: number) {
  return `${BASE}/runs/${encodeURIComponent(id)}/events?after=${after}`;
}

export function isAgentRunning(run: AgentRun) {
  return run.status === "QUEUED" || run.status === "RUNNING";
}

export async function agentEnabled(signal: AbortSignal) {
  const response = await fetch(BASE + "/capabilities", { signal, cache: "no-store" });
  if (response.status === 404) return false;
  if (!response.ok) throw new Error("无法连接复盘助手，请稍后重试");
  return true;
}

export async function agentRequest(path: string, signal: AbortSignal, init?: RequestInit): Promise<AgentRun> {
  const response = await fetch(BASE + path, { ...init, signal, cache: "no-store" });
  const body = await response.json() as ApiResult<AgentRun>;
  if (!response.ok || body.code !== 200 || !body.data) {
    throw new Error(body.message || `复盘请求失败（${response.status}）`);
  }
  return body.data;
}
