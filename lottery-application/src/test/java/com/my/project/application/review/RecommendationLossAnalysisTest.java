package com.my.project.application.review;

import com.alibaba.fastjson2.JSON;
import com.my.project.application.review.DrawReview.Draw;
import com.my.project.application.review.DrawReview.RedTrend;
import com.my.project.llm.bo.HybridRecommendationInput;
import com.my.project.llm.bo.HybridRecommendationInput.Forecast;
import com.my.project.llm.bo.LotteryAdjustRespBo.FinalRecommendation;
import com.my.project.llm.bo.LotteryAdjustRespBo.SingleTicket;
import com.my.project.llm.bo.LotteryAdjustViewBo;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class RecommendationLossAnalysisTest {
    private final Draw draw = new Draw("2026140", LocalDate.of(2026, 12, 6),
        List.of(1, 6, 7, 10, 12, 18), 2);

    @Test
    void explainsLostWinningCandidatesUsingOriginalInputWithoutInventingModelDecisions() {
        var input = new HybridRecommendationInput(draw.period(), List.of(
            new Forecast("redParity", "红球奇偶比", "", List.of("3:3", "2:4")),
            new Forecast("blueParity", "蓝球奇偶", "", List.of("奇", "偶"))),
            null, null, Map.of("red", List.of(18)), null, List.of(), null, List.of(10, 5, 2));
        var result = diagnose(input, new RedTrend(List.of(18, 22), List.of(18)));

        var losses = JSON.parseObject(JSON.toJSONString(result)).getJSONObject("lossAnalysis");
        assertThat(losses).as("诊断应提供可展示的候选遗漏与原因核查").isNotNull();
        var items = result.lossAnalysis().items();
        assertThat(items).anySatisfy(item -> {
            assertThat(item.kind()).isEqualTo("RED_NUMBER");
            assertThat(item.value()).isEqualTo("18");
            assertThat(item.reason()).contains("未记录");
            assertThat(item.evidence()).anyMatch(value -> value.contains("杀号软参考"));
        });
        assertThat(items).anySatisfy(item -> {
            assertThat(item.kind()).isEqualTo("BLUE_NUMBER");
            assertThat(item.value()).isEqualTo("02");
            assertThat(item.evidence()).anyMatch(value -> value.contains("差值候选第 3 位"));
        });
        assertThat(items).anySatisfy(item -> {
            assertThat(item.kind()).isEqualTo("FEATURE");
            assertThat(item.value()).isEqualTo("2:4");
            assertThat(item.evidence()).anyMatch(value -> value.contains("0 / 1"));
        });
        assertThat(items).filteredOn(item -> "RED_NUMBER".equals(item.kind())).extracting(RecommendationLossAnalysis.Item::value)
            .doesNotContain("06");
    }

    @Test
    void doesNotClaimCandidateLossWhenHistoricalInputIsMissing() {
        var result = diagnose(null, null);
        var losses = JSON.parseObject(JSON.toJSONString(result)).getJSONObject("lossAnalysis");
        assertThat(losses).isNotNull();
        var items = result.lossAnalysis().items();
        assertThat(items).singleElement().satisfies(item -> {
            assertThat(item.kind()).isEqualTo("BLUE_NUMBER");
            assertThat(item.reason()).contains("原始请求缺失");
            assertThat(item.stage()).contains("候选来源待核实");
        });
    }

    @Test
    void treatsUnrecordedBlueSourcesAsUnknownRatherThanAbsent() {
        var input = new HybridRecommendationInput(draw.period(), List.of(), null, null, null, null);
        var item = diagnose(input, null).lossAnalysis().items().getFirst();

        assertThat(item.stage()).contains("候选来源待核实");
        assertThat(item.evidence()).anyMatch(value -> value.contains("未保存差值或号码走势候选"));
    }

    @Test
    void linksActualFeatureConflictsAsEvidenceWithoutCallingThemTheCause() {
        var input = new HybridRecommendationInput(draw.period(), List.of(
            new Forecast("redParity", "红球奇偶比", "", List.of("3:3", "2:4")),
            new Forecast("redSum", "红球和值", "", List.of("54"))), null, null, null, null);
        var result = diagnose(input, null);
        var item = result.lossAnalysis().items().stream().filter(value -> value.id().equals("feature-redParity"))
            .findFirst().orElseThrow();

        assertThat(item.conflictIds()).isNotEmpty().allMatch(id -> result.featureConflicts().conflicts().stream()
            .anyMatch(conflict -> conflict.id().equals(id)));
        assertThat(item.evidence()).anyMatch(value -> value.contains("不能证明模型因此放弃"));
        assertThat(item.reason()).contains("未记录");
    }

    @Test
    void doesNotReportLossWhenWinningCandidatesAreCovered() {
        var input = new HybridRecommendationInput(draw.period(), List.of(
            new Forecast("redParity", "红球奇偶比", "", List.of("3:3", "2:4"))), null, null, null, null);
        var result = diagnose(input, new RedTrend(List.of(18), List.of(18)), draw.reds(), draw.blue());

        assertThat(result.lossAnalysis().items()).isEmpty();
    }

    private RecommendationDiagnostics diagnose(HybridRecommendationInput input, RedTrend trend) {
        return diagnose(input, trend, List.of(1, 10, 13, 21, 27, 31), 9);
    }

    private RecommendationDiagnostics diagnose(HybridRecommendationInput input, RedTrend trend, List<Integer> reds, int blue) {
        var ticket = new SingleTicket();
        ticket.setRedBalls(reds);
        ticket.setBlueBall(blue);
        var pack = new FinalRecommendation();
        pack.setSingleTickets(List.of(ticket));
        var report = new LotteryAdjustViewBo();
        report.setFinalRecommendation(pack);
        return RecommendationDiagnostics.analyze(draw, RecommendationReview.evaluate(draw, report).orElseThrow(), input, trend);
    }
}
