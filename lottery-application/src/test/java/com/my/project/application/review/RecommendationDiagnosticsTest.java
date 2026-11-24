package com.my.project.application.review;

import com.my.project.application.review.DrawReview.Draw;
import com.my.project.application.review.DrawReview.RedTrend;
import com.my.project.llm.bo.HybridRecommendationInput;
import com.my.project.llm.bo.HybridRecommendationInput.Forecast;
import com.my.project.llm.bo.LotteryAdjustRespBo.ComplexTicket;
import com.my.project.llm.bo.LotteryAdjustRespBo.FinalRecommendation;
import com.my.project.llm.bo.LotteryAdjustRespBo.SingleTicket;
import com.my.project.llm.bo.LotteryAdjustViewBo;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RecommendationDiagnosticsTest {
    private final Draw draw = new Draw("2026133", LocalDate.of(2026, 11, 22),
        List.of(1, 2, 3, 4, 5, 6), 12);

    @Test
    void tracesWinningRedsAndCountsOverlapBetweenSinglesAndComplexBets() {
        var report = new LotteryAdjustViewBo();
        var pack = new FinalRecommendation();
        pack.setSingleTickets(List.of(single(List.of(1, 2, 9, 10, 11, 12), 8),
            single(List.of(1, 2, 9, 10, 11, 12), 8), single(List.of(3, 7, 8, 9, 10, 11), 7)));
        var complex = new ComplexTicket();
        complex.setRedBalls(List.of(1, 2, 9, 10, 11, 12, 13));
        complex.setBlueBalls(List.of(8, 12));
        pack.setComplexTicket(complex);
        report.setFinalRecommendation(pack);
        var recommendation = RecommendationReview.evaluate(draw, report).orElseThrow();
        var input = new HybridRecommendationInput(draw.period(), List.of(
            new Forecast("blueParity", "蓝球奇偶", "", List.of("偶", "奇"))), null, null, null, null);

        var result = RecommendationDiagnostics.analyze(draw, recommendation, input,
            new RedTrend(List.of(1, 2, 4, 5), List.of(1, 2, 4, 5)));

        assertThat(result.redCoverage().drawnRedsOutsideTrend()).containsExactly(3, 6);
        assertThat(result.redCoverage().drawnRedsInTrendNotSelected()).containsExactly(4, 5);
        assertThat(result.redCoverage().drawnRedsSelected()).containsExactly(1, 2, 3);
        assertThat(result.redCoverage().bestRedHits()).isEqualTo(2);
        assertThat(result.duplicateBets()).isEqualTo(2);
        assertThat(result.singleBlueCounts()).containsEntry(8, 2L).containsEntry(7, 1L);
        assertThat(result.drawnBlueCovered()).isTrue();
        assertThat(result.features()).singleElement().satisfies(feature -> {
            assertThat(feature.drawRank()).isEqualTo(1);
            assertThat(feature.singleMainHits()).isEqualTo(2);
            assertThat(feature.singleAlternateHits()).isEqualTo(1);
            assertThat(feature.singleWithDrawValue()).isEqualTo(2);
        });
    }

    @Test
    void stillShowsCoverageWhenOriginalInputAndTrendAreMissing() {
        var report = new LotteryAdjustViewBo();
        var pack = new FinalRecommendation();
        pack.setSingleTickets(List.of(single(List.of(1, 2, 9, 10, 11, 12), 8)));
        report.setFinalRecommendation(pack);

        var result = RecommendationDiagnostics.analyze(draw, RecommendationReview.evaluate(draw, report).orElseThrow(),
            null, null);

        assertThat(result.originalInputAvailable()).isFalse();
        assertThat(result.redCoverage().drawnRedsOutsideTrend()).isNull();
        assertThat(result.redCoverage().drawnRedsInTrendNotSelected()).isNull();
        assertThat(result.redCoverage().drawnRedsSelected()).containsExactly(1, 2);
        assertThat(result.drawnBlueCovered()).isFalse();
        assertThat(result.duplicateBets()).isZero();
    }

    private static SingleTicket single(List<Integer> reds, int blue) {
        var ticket = new SingleTicket();
        ticket.setRedBalls(reds);
        ticket.setBlueBall(blue);
        return ticket;
    }
}
