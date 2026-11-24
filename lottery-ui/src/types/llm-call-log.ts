export const llmCallTypeLabels = {
  FEATURE_ANALYSIS: "特征分析",
  NUMBER_RECOMMENDATION: "号码推荐",
  AGENT_CHAT: "Agent 聊天",
  UNKNOWN: "未分类",
} as const;

export type LlmCallType = keyof typeof llmCallTypeLabels;

export interface LlmCallLogSummary {
  id: string;
  callType: LlmCallType;
  clientName: string;
  modelName: string;
  startedAt: string;
  durationMs: number;
  status: string;
  httpStatus: number | null;
  inputTokens: number | null;
  outputTokens: number | null;
  totalTokens: number | null;
}

export interface LlmCallLogPage {
  records: LlmCallLogSummary[];
  current: number;
  size: number;
  total: number;
  pages: number;
}

export interface LlmCallLogDetail {
  summary: LlmCallLogSummary;
  responseModelName: string | null;
  finishedAt: string;
  finishReason: string | null;
  errorType: string | null;
  traceId: string | null;
  visionCallId: string | null;
  providerRequestId: string | null;
  responseId: string | null;
  requestBody: string;
  responseBody: string | null;
}
