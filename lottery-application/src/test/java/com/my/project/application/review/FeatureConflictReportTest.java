package com.my.project.application.review;

import com.alibaba.fastjson2.JSON;
import com.my.project.llm.bo.HybridRecommendationInput;
import com.my.project.llm.bo.HybridRecommendationInput.Forecast;
import com.my.project.llm.bo.HybridRecommendationInput.TemperaturePool;
import com.my.project.llm.bo.LotteryAdjustRespBo.FinalRecommendation;
import com.my.project.llm.bo.LotteryAdjustRespBo.SingleTicket;
import com.my.project.llm.bo.LotteryAdjustViewBo;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.time.LocalDate;
import java.time.Duration;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeout;

class FeatureConflictReportTest {
    @Test
    void recalculatesConflictsWhenTemperatureMembershipChanges() {
        var forecasts = List.of(forecast("blueTemperature", "冷"), forecast("blueSize", "小"));
        var smallCold = new HybridRecommendationInput("2026140", forecasts, null,
            new TemperaturePool(List.of(2), List.of(), List.of()), Map.of(), null);
        var bigCold = new HybridRecommendationInput("2026140", forecasts, null,
            new TemperaturePool(List.of(12), List.of(), List.of()), Map.of(), null);

        assertThat(FeatureConflictReport.analyze(smallCold).conflicts()).isEmpty();
        assertThat(FeatureConflictReport.analyze(bigCold).conflicts()).singleElement()
            .satisfies(conflict -> assertThat(conflict.status()).isEqualTo("CANDIDATE_CONFLICT"));
        assertThat(FeatureConflictReport.analyze(smallCold).conflicts()).isEmpty();
    }

    @Test
    void analyzesAFullHistoricalForecastWithoutBlockingTheReviewForSeconds() throws IOException {
        try (var resource = getClass().getResourceAsStream("/review/feature-conflicts-2026140.json")) {
            assertThat(resource).isNotNull();
            var input = JSON.parseObject(new String(resource.readAllBytes(), StandardCharsets.UTF_8), HybridRecommendationInput.class);

            var report = assertTimeout(Duration.ofSeconds(2), () -> FeatureConflictReport.analyze(input));

            assertThat(report.conflicts()).hasSize(20);
            assertThat(report.conflicts()).anySatisfy(conflict -> {
                assertThat(conflict.featureCodes()).containsExactlyInAnyOrder("redParity", "redSum");
                assertThat(conflict.status()).isEqualTo("MAIN_CONFLICT");
            });
        }
    }

    @Test
    void identifiesMainConflictsThatAlternatesCanResolve() {
        var report = analyze(forecast("blueSize", "小", "大"), forecast("blueInterval", "9-12", "5-8"));

        assertThat(report.conflicts()).singleElement().satisfies(conflict -> {
            assertThat(conflict.status()).isEqualTo("MAIN_CONFLICT");
            assertThat(conflict.featureCodes()).containsExactlyInAnyOrder("blueSize", "blueInterval");
            assertThat(conflict.resolution()).hasSize(2);
            assertThat(conflict.resolution()).anySatisfy(choice -> assertThat(choice.alternate()).isTrue());
            assertThat(conflict.message()).contains("无法同时成立");
        });
    }

    @Test
    void identifiesConflictsAcrossAllCandidatesWithoutInventingAResolution() {
        var report = analyze(forecast("blueSize", "小"), forecast("blueInterval", "9-12", "13-16"));

        assertThat(report.conflicts()).singleElement().satisfies(conflict -> {
            assertThat(conflict.status()).isEqualTo("CANDIDATE_CONFLICT");
            assertThat(conflict.resolution()).isEmpty();
        });
    }

    @Test
    void detectsThreeWayConflictsWhoseEveryPairIsCompatible() {
        var input = new HybridRecommendationInput("2026138", List.of(forecast("blueSize", "小"),
            forecast("blueParity", "奇"), forecast("blueTemperature", "冷")),
            null, new TemperaturePool(List.of(2, 9), List.of(1, 3, 4, 5, 6, 7, 8), List.of(10, 11, 12, 13, 14, 15, 16)),
            Map.of(), null);
        var report = FeatureConflictReport.analyze(input);

        assertThat(report.conflicts()).singleElement().satisfies(conflict -> {
            assertThat(conflict.featureCodes()).containsExactlyInAnyOrder("blueSize", "blueParity", "blueTemperature");
            assertThat(conflict.status()).isEqualTo("CANDIDATE_CONFLICT");
        });
    }

    @Test
    void treatsImpliedAndCompatibleConditionsAsCompatible() {
        assertThat(analyze(forecast("blueSize", "大"), forecast("blueInterval", "9-12")).conflicts()).isEmpty();
    }

    @Test
    void detectsRedSumAndRoadConflictsAndPreservesTheOriginalCandidateOrder() {
        var report = analyze(forecast("redSum", "100", "99"), forecast("redRoad", "2:2:2"));

        assertThat(report.conflicts()).singleElement().satisfies(conflict -> {
            assertThat(conflict.status()).isEqualTo("MAIN_CONFLICT");
            assertThat(conflict.blue()).isFalse();
            assertThat(conflict.featureCodes()).containsExactlyInAnyOrder("redSum", "redRoad");
            assertThat(conflict.resolution()).anySatisfy(choice -> {
                assertThat(choice.code()).isEqualTo("redSum");
                assertThat(choice.value()).isEqualTo("99");
                assertThat(choice.alternate()).isTrue();
            });
        });
        assertThat(report.features().getFirst().candidates()).containsExactly("100", "99");
    }

    @Test
    void detectsRedConflictsThatNoAlternateCanResolve() {
        assertThat(analyze(forecast("redSum", "100"), forecast("redRoad", "2:2:2")).conflicts())
            .singleElement().satisfies(conflict -> {
                assertThat(conflict.status()).isEqualTo("CANDIDATE_CONFLICT");
                assertThat(conflict.resolution()).isEmpty();
            });
    }

    @Test
    void attachesConflictsToEachRecommendationsOwnSnapshot() {
        var draw = new DrawReview.Draw("2026138", LocalDate.of(2026, 12, 1), List.of(2, 14, 19, 21, 24, 27), 10);
        var view = new LotteryAdjustViewBo();
        var single = new SingleTicket();
        single.setRedBalls(List.of(1, 2, 3, 4, 5, 6));
        single.setBlueBall(6);
        var pack = new FinalRecommendation();
        pack.setSingleTickets(List.of(single));
        view.setFinalRecommendation(pack);
        var recommendation = RecommendationReview.evaluate(draw, view).orElseThrow();
        var conflicting = new HybridRecommendationInput(draw.period(), List.of(
            forecast("blueSize", "小", "大"), forecast("blueInterval", "9-12")), null, null, Map.of(), null);
        var compatible = new HybridRecommendationInput(draw.period(), List.of(
            forecast("blueSize", "大", "小"), forecast("blueInterval", "9-12")), null, null, Map.of(), null);

        assertThat(RecommendationDiagnostics.analyze(draw, recommendation, conflicting, null)
            .featureConflicts().conflicts()).hasSize(1);
        assertThat(RecommendationDiagnostics.analyze(draw, recommendation, compatible, null)
            .featureConflicts().conflicts()).isEmpty();
        assertThat(RecommendationDiagnostics.analyze(draw, recommendation, null, null).featureConflicts()).isNull();
    }

    @Test
    void distinguishesMissingInputsAndMissingTemperaturePoolsFromCompatibility() {
        assertThat(FeatureConflictReport.analyze(null)).isNull();
        var report = analyze(forecast("blueTemperature", "冷"), forecast("blueSize", "小"));
        assertThat(report.uncheckedFeatures()).containsExactly("蓝球冷温热");
        assertThat(report.conflicts()).isEmpty();
    }

    private static FeatureConflictReport analyze(Forecast... forecasts) {
        return FeatureConflictReport.analyze(new HybridRecommendationInput("2026138", List.of(forecasts),
            null, null, Map.of(), null));
    }

    private static Forecast forecast(String code, String... values) {
        return new Forecast(code, code, "", List.of(values));
    }
}
