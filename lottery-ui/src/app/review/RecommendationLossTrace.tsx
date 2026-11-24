import { ArrowRight, CheckCircle, Detective, Info, WarningCircle } from "@phosphor-icons/react";
import type { DrawReview, RecommendationDiagnostics } from "@/types/draw-review";
import styles from "./review.module.css";

type LossItem = NonNullable<RecommendationDiagnostics["lossAnalysis"]>["items"][number];

function LossDetail({ item, report }: { item: LossItem; report: RecommendationDiagnostics }) {
  const conflicts = report.featureConflicts?.conflicts.filter((conflict) => item.conflictIds.includes(conflict.id)) ?? [];
  const number = item.kind !== "FEATURE";
  return (
    <article className={styles.lossItem}>
      <div className={styles.lossItemHeading}>
        <span className={number ? `${styles.lossBall} ${item.kind === "BLUE_NUMBER" ? styles.lossBlueBall : ""}` : styles.lossValue}>
          {item.value}
        </span>
        <div className={styles.lossItemTitle}>
          <h4>{item.label}</h4>
          <span>{item.stage}</span>
        </div>
        <span className={styles.lossStatus}>未覆盖</span>
      </div>
      <ul className={styles.lossEvidence}>
        {item.evidence.map((evidence) => <li key={evidence}>{evidence}</li>)}
      </ul>
      <p className={styles.lossReason}><Info size={15} aria-hidden="true" /><span><strong>原因核查</strong>{item.reason}</span></p>
      {conflicts.length > 0 && (
        <details className={styles.lossConflictDetails}>
          <summary>查看关联条件冲突 · {conflicts.length} 项</summary>
          <ul>{conflicts.map((conflict) => <li key={conflict.id}>{conflict.message}</li>)}</ul>
        </details>
      )}
    </article>
  );
}

export default function RecommendationLossTrace({ report, draw }: {
  report: RecommendationDiagnostics;
  draw: DrawReview["draw"];
}) {
  const red = report.redCoverage;
  const hasTrend = red.drawnRedsOutsideTrend !== null && red.drawnRedsInTrendNotSelected !== null;
  const candidateHits = hasTrend ? draw.reds.filter((number) => !red.drawnRedsOutsideTrend!.includes(number)) : [];
  const retained = candidateHits.filter((number) => red.drawnRedsSelected.includes(number));
  const items = report.lossAnalysis?.items;
  const redLosses = items?.filter((item) => item.kind === "RED_NUMBER") ?? [];
  const blueLosses = items?.filter((item) => item.kind === "BLUE_NUMBER") ?? [];
  const featureLosses = items?.filter((item) => item.kind === "FEATURE") ?? [];
  const lostFeatures = report.features.filter((feature) => feature.comparableSingles > 0 && feature.singleWithDrawValue === 0);
  const missingReds = red.drawnRedsInTrendNotSelected;

  return (
    <section className={styles.lossTrace} aria-label="候选遗漏追踪与原因核查">
      <header className={styles.lossHeader}>
        <div className={styles.lossTitle}>
          <span className={styles.lossTitleIcon}><Detective size={20} aria-hidden="true" /></span>
          <div><h3>候选遗漏追踪</h3><p>对照开奖前候选与最终票组，查看遗漏位置及可核实的原因。</p></div>
        </div>
        <span className={styles.lossScope}>本次推荐</span>
      </header>

      <div className={styles.lossMetrics}>
        <div><span>红球候选未入票</span><strong>{hasTrend ? missingReds!.length : "—"}<small>个</small></strong><p>核对全部单式与复式</p></div>
        <div><span>命中特征未入单式</span><strong>{report.originalInputAvailable ? lostFeatures.length : "—"}<small>项</small></strong><p>实际值命中候选，但单式未覆盖</p></div>
        <div><span>开奖蓝球覆盖</span><strong className={report.drawnBlueCovered ? styles.lossPositive : styles.lossNegative}>{report.drawnBlueCovered ? "已覆盖" : "未覆盖"}<small>{String(draw.blue).padStart(2, "0")}</small></strong><p>整批覆盖 {report.coveredBlues.length} 个不同蓝球</p></div>
      </div>

      <div className={styles.lossFlow} aria-label="开奖红球在走势候选和票组中的去向">
        <div><span>01 · 开奖红球</span><strong>{draw.reds.length}<small>个</small></strong><p>{draw.reds.map((n) => String(n).padStart(2, "0")).join(" · ")}</p></div>
        <ArrowRight className={styles.lossFlowArrow} size={18} aria-hidden="true" />
        <div><span>02 · 进入走势候选</span><strong>{hasTrend ? candidateHits.length : "—"}<small>个</small></strong><p>{hasTrend ? candidateHits.map((n) => String(n).padStart(2, "0")).join(" · ") || "无开奖红球进入" : "缺少原始走势候选"}</p></div>
        <ArrowRight className={styles.lossFlowArrow} size={18} aria-hidden="true" />
        <div><span>03 · 候选保留入票</span><strong>{hasTrend ? retained.length : "—"}<small>个</small></strong><p>{hasTrend ? retained.map((n) => String(n).padStart(2, "0")).join(" · ") || (candidateHits.length ? "命中候选均未入票" : "无命中候选可追踪") : "无法核对候选去向"}</p></div>
      </div>
      {hasTrend && red.drawnRedsOutsideTrend!.length > 0 && (
        <p className={styles.lossFlowNote}>未进入走势候选的开奖红球：{red.drawnRedsOutsideTrend!.map((n) => String(n).padStart(2, "0")).join("、")}。
          全部票组实际覆盖 {red.drawnRedsSelected.length} 个开奖红球，包含从其他来源选入的号码。</p>
      )}

      {items ? (
        <>
          <div className={styles.lossColumns}>
            <div className={styles.lossColumn}>
              <h4 className={styles.lossColumnTitle}>号码去向<span>{redLosses.length + blueLosses.length} 项未覆盖</span></h4>
              {redLosses.length + blueLosses.length > 0 ? [...redLosses, ...blueLosses].map((item) =>
                <LossDetail key={item.id} item={item} report={report} />)
                : <p className={styles.lossEmpty}><CheckCircle size={17} aria-hidden="true" />{hasTrend ? "未发现走势命中红球在组票中遗漏，开奖蓝球已覆盖。" : "开奖蓝球已覆盖，红球候选去向待核实。"}</p>}
              {!hasTrend && <p className={styles.lossUnavailable}>缺少原始走势候选，红球候选去向暂无法核实。</p>}
            </div>
            <div className={styles.lossColumn}>
              <h4 className={styles.lossColumnTitle}>命中特征去向<span>{featureLosses.length} 项未覆盖</span></h4>
              {featureLosses.length > 0 ? featureLosses.map((item) => <LossDetail key={item.id} item={item} report={report} />)
                : <p className={styles.lossEmpty}><CheckCircle size={17} aria-hidden="true" />{!report.originalInputAvailable ? "缺少原始请求，暂无法核实特征候选去向。" : report.singleGroups === 0 ? "本次没有单式票，无法比较单式特征覆盖。" : report.features.length === 0 ? "本次没有可核实的预测命中特征。" : "已命中的特征值均有单式覆盖。"}</p>}
            </div>
          </div>
          <p className={styles.lossFootnote}><Info size={14} aria-hidden="true" />条件冲突与杀号软参考仅作为核查依据。未保存的模型取舍原因会如实标注。</p>
        </>
      ) : (
        <p className={styles.lossUnavailable}><WarningCircle size={16} aria-hidden="true" />{missingReds?.length ? `走势候选 ${missingReds.map((n) => String(n).padStart(2, "0")).join("、")} 未进入票组。` : ""}
          {lostFeatures.length > 0 ? `${lostFeatures.map((feature) => `${feature.label} ${feature.drawValue}`).join("、")} 未被单式覆盖。` : ""}详细原因核查暂不可用。</p>
      )}
    </section>
  );
}
