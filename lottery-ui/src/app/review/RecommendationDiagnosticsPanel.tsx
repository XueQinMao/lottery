import { Fragment, useEffect, useId, useState } from "react";
import { CaretDown, WarningCircle } from "@phosphor-icons/react";
import { fetchRecommendationDiagnostics } from "@/lib/api";
import type { DrawReview, PeriodRecommendationDiagnostics, RecommendationDiagnostics } from "@/types/draw-review";
import styles from "./review.module.css";
import RecommendationLossTrace from "./RecommendationLossTrace";

const REPORT_TIME = new Intl.DateTimeFormat("zh-CN", {
  timeZone: "Asia/Shanghai", dateStyle: "medium", timeStyle: "short", hour12: false,
});

function formatNumber(number: number) {
  return String(number).padStart(2, "0");
}

function formatBalls(balls: number[]) {
  return balls.map(formatNumber).join("、") || "无";
}

function FeatureUse({ report }: { report: RecommendationDiagnostics }) {
  if (!report.originalInputAvailable) return <p className={styles.muted}>原始预测输入缺失，以下仅展示号码覆盖。</p>;
  if (report.features.length === 0) return <p className={styles.muted}>本次原始推荐输入没有可核实的命中特征。</p>;
  return (
    <div className="table-wrap">
      <table className={`data-table ${styles.attributionTable}`} aria-label="命中特征与单式票匹配情况">
        <thead>
          <tr><th>命中特征</th><th>开奖实际值</th><th>开奖前候选</th><th>满足主推</th><th>满足备选</th><th>与实际值相同</th></tr>
        </thead>
        <tbody>
          {report.features.map((feature) => (
            <tr key={feature.code}>
              <td>{feature.label}</td>
              <td>{feature.drawValue} · {feature.drawRank === 1 ? "主推命中" : `备选第 ${feature.drawRank - 1} 位命中`}</td>
              <td className={styles.value}>{feature.candidates.join(" · ")}</td>
              <td>{feature.singleMainHits} / {feature.comparableSingles} 组</td>
              <td>{feature.singleAlternateHits} / {feature.comparableSingles} 组</td>
              <td>{feature.singleWithDrawValue} / {feature.comparableSingles} 组</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

function FeatureConflicts({ report }: { report: RecommendationDiagnostics }) {
  const [expandedFeature, setExpandedFeature] = useState<string | null>(null);
  const detailsId = useId();
  const analysis = report.featureConflicts;
  if (!analysis) {
    return <p className={styles.muted}>{report.originalInputAvailable
      ? "特征冲突分析暂不可用。" : "原始预测输入缺失，无法核对特征冲突。"}</p>;
  }
  const labels = new Map(analysis.features.map((feature) => [feature.code, feature.label]));
  const conflicted = analysis.features.filter((feature) =>
    analysis.conflicts.some((conflict) => conflict.featureCodes.includes(feature.code)));
  return (
    <section className={styles.featureGroup} aria-label="本次推荐原始特征冲突">
      <h3>开奖前特征冲突</h3>
      {analysis.conflicts.length === 0
        ? <p className={styles.muted}>{analysis.features.some((feature) => feature.checked)
          ? "已检查的特征主推条件可同时成立。" : "暂无可核对的特征。"}</p>
        : (
          <>
            <p className={styles.muted}>按本次推荐的原始输入检查。点击冲突标记查看原因和备选示例。</p>
            <div className="table-wrap">
              <table className={`data-table ${styles.conflictTable}`} aria-label="原始预测特征冲突对照">
                <thead><tr><th>特征</th><th>当时主推</th><th>当时备选</th><th>冲突标记</th></tr></thead>
                <tbody>
                  {conflicted.map((feature) => {
                    const conflicts = analysis.conflicts.filter((conflict) => conflict.featureCodes.includes(feature.code));
                    const hard = conflicts.some((conflict) => conflict.status === "CANDIDATE_CONFLICT");
                    const expanded = expandedFeature === feature.code;
                    const panelId = `${detailsId}-${feature.code}`;
                    return (
                      <Fragment key={feature.code}>
                        <tr className={expanded ? styles.conflictExpandedRow : undefined}>
                          <td>{feature.label}</td>
                          <td className={styles.value}>{feature.candidates[0]}</td>
                          <td className={styles.value}>{feature.candidates.slice(1).join(" · ") || "无"}</td>
                          <td>
                            <button type="button"
                              className={`hit-kpi ${hard ? "miss" : "alt"} ${styles.conflictToggle}`}
                              aria-label={`${expanded ? "收起" : "查看"}${feature.label}的 ${conflicts.length} 项冲突`}
                              aria-expanded={expanded} aria-controls={panelId}
                              onClick={() => setExpandedFeature(expanded ? null : feature.code)}>
                              <WarningCircle size={14} aria-hidden="true" />
                              {conflicts.length} 项冲突
                              <CaretDown size={12} className={styles.conflictCaret} aria-hidden="true" />
                            </button>
                          </td>
                        </tr>
                        <tr hidden={!expanded}>
                          <td colSpan={4} className={styles.conflictDetailCell}>
                            <div id={panelId} className={styles.conflictDetails}>
                              {conflicts.map((conflict) => {
                                const hard = conflict.status === "CANDIDATE_CONFLICT";
                                const others = conflict.featureCodes.filter((code) => code !== feature.code)
                                  .map((code) => labels.get(code) ?? code).join("、");
                                return (
                                  <article key={conflict.id} className={styles.conflictItem}>
                                    <div className={styles.conflictHeading}>
                                      <span className={`hit-kpi ${hard ? "miss" : "alt"}`}>
                                        {hard ? "含备选仍冲突" : "主推冲突，备选可解"}
                                      </span>
                                      <span>{others ? `与${others}` : "本项无可行取值"}</span>
                                    </div>
                                    <p>{conflict.message}</p>
                                    {conflict.resolution.length > 0 && (
                                      <p>可行条件示例为{conflict.resolution.map((choice) =>
                                        `${choice.label}${choice.value}（${choice.alternate ? "备选" : "主推"}）`).join("、")}。</p>
                                    )}
                                  </article>
                                );
                              })}
                            </div>
                          </td>
                        </tr>
                      </Fragment>
                    );
                  })}
                </tbody>
              </table>
            </div>
          </>
        )}
      {analysis.uncheckedFeatures.length > 0 && (
        <p className={styles.muted}>{analysis.uncheckedFeatures.join("、")}缺少计算上下文，尚未检查。</p>
      )}
    </section>
  );
}

function DiagnosticsResult({ report, draw, open, showCall }: {
  report: RecommendationDiagnostics;
  draw: DrawReview["draw"];
  open: boolean;
  showCall: (id: string) => void;
}) {
  const reds = report.redCoverage;
  const callId = report.llmCallLogId;
  const singleBlues = Object.entries(report.singleBlueCounts)
    .map(([number, groups]) => `${formatNumber(Number(number))} × ${groups}`).join("、");
  return (
    <details className={styles.recommendation} open={open}>
      <summary>
        <span className={styles.reportTime}>{report.generatedAt ? REPORT_TIME.format(new Date(report.generatedAt)) : "推荐记录"}</span>
        <span className={styles.muted}>{report.originalInputAvailable ? `${report.features.length} 项特征命中 · ` : ""}
          {report.winningBets}/{report.totalBets} 注中奖</span>
      </summary>
      <div className={styles.attributionBody}>
        {callId && <button type="button" className="ghost-btn" onClick={() => showCall(callId)}>查看原始调用</button>}
        <RecommendationLossTrace report={report} draw={draw} />
        <details className={styles.attributionDetails}>
          <summary>查看原始覆盖数据与特征匹配</summary>
          <dl className={styles.attributionFacts}>
            <dt>开奖红球</dt>
            <dd>整批覆盖 {reds.drawnRedsSelected.length} 个（{formatBalls(reds.drawnRedsSelected)}），单注最多中 {reds.bestRedHits} 个</dd>
            <dt>走势候选</dt>
            <dd>{reds.drawnRedsOutsideTrend === null
              ? "暂无开奖前的走势候选记录"
              : `未进候选池 ${formatBalls(reds.drawnRedsOutsideTrend)} · 已进候选池但未入票 ${formatBalls(reds.drawnRedsInTrendNotSelected ?? [])}`}</dd>
            <dt>开奖蓝球 {formatNumber(draw.blue)}</dt>
            <dd>{report.drawnBlueCovered ? "已覆盖" : "未覆盖"} · 整批覆盖 {report.coveredBlues.length} 个（{formatBalls(report.coveredBlues)}）</dd>
            <dt>单式蓝球分布</dt>
            <dd>{report.singleGroups > 0 ? `${report.singleGroups} 组单式 · ${singleBlues}` : "本次无单式"}</dd>
            <dt>完整组合覆盖</dt>
            <dd>{report.totalBets} 注去重后覆盖 {report.totalBets - report.duplicateBets} 种完整红蓝组合，重复 {report.duplicateBets} 注</dd>
          </dl>
          <FeatureUse report={report} />
        </details>
        <details className={styles.attributionDetails}>
          <summary>查看开奖前特征冲突</summary>
          <FeatureConflicts report={report} />
        </details>
      </div>
    </details>
  );
}

export default function RecommendationDiagnosticsPanel({ draw, showCall }: {
  draw: DrawReview["draw"];
  showCall: (id: string) => void;
}) {
  const [result, setResult] = useState<PeriodRecommendationDiagnostics | null>(null);
  const [error, setError] = useState(false);
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    const request = new AbortController();
    fetchRecommendationDiagnostics(draw.period, request.signal)
      .then((data) => { if (!request.signal.aborted) setResult(data); })
      .catch(() => { if (!request.signal.aborted) setError(true); });
    return () => request.abort();
  }, [draw.period, attempt]);

  function retry() {
    setError(false);
    setAttempt((previous) => previous + 1);
  }

  return (
    <section className={`filter-card ${styles.section}`} aria-labelledby="review-attribution">
      <h2 id="review-attribution">推荐命中归因</h2>
      {error ? (
        <div className={styles.ticketLine} role="alert">
          <span className={styles.muted}>归因加载失败。</span>
          <button type="button" className="ghost-btn" onClick={retry}>重试归因</button>
        </div>
      ) : result ? (
        <>
          <p className={styles.muted}>截至本期累计 {result.samplePeriods} 期有开奖前推荐票和关联调用记录。同一期多次推荐计 1 期。</p>
          {result.recommendations.length === 0 && <p className={styles.muted}>本期暂无可归因的推荐记录。</p>}
          {result.recommendations.map((report, index) => (
            <DiagnosticsResult key={report.llmCallLogId ?? report.fileName ?? index}
              report={report} draw={draw} open={index === 0} showCall={showCall} />
          ))}
        </>
      ) : <p className={styles.muted} role="status">正在加载推荐归因…</p>}
    </section>
  );
}
