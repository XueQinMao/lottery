package com.my.project.application.review;

import com.alibaba.fastjson2.JSON;
import com.my.project.application.feature.FeatureTrendForecastService;
import com.my.project.application.feature.dto.FeatureTrendForecast.Summary;
import com.my.project.application.history.HistoryRecordService;
import com.my.project.application.learning.DrawLearningService;
import com.my.project.application.report.LotteryReportService;
import com.my.project.infrastructure.persistence.entity.NumberRecord;
import com.my.project.infrastructure.persistence.entity.HistoryRecord;
import com.my.project.infrastructure.persistence.mapper.LlmCallLogMapper.ReviewCall;
import com.my.project.infrastructure.persistence.repository.NumberRecordRepository;
import com.my.project.infrastructure.persistence.repository.LlmCallLogRepository;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.my.project.llm.bo.LotteryAdjustRespBo.AdjustedTicket;
import com.my.project.llm.bo.LotteryAdjustRespBo.ComplexTicket;
import com.my.project.llm.bo.LotteryAdjustRespBo.FinalRecommendation;
import com.my.project.llm.bo.LotteryAdjustRespBo.TicketCategory;
import com.my.project.llm.bo.LotteryAdjustViewBo;
import com.my.project.llm.bo.NumberTrendObservation;
import com.my.project.llm.bo.NumberTrendObservation.Ball;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DrawReviewServiceTest {
    private static final String PERIOD = "2026132";
    private static final Instant BEFORE = Instant.parse("2026-11-19T13:14:59Z");
    private static final Instant CUTOFF = Instant.parse("2026-11-19T13:15:00Z");
    private static final List<Integer> WINNING_REDS = List.of(1, 2, 3, 12, 13, 23);

    private final HistoryRecordService history = mock(HistoryRecordService.class);
    private final FeatureTrendForecastService forecasts = mock(FeatureTrendForecastService.class);
    private final LotteryReportService reports = mock(LotteryReportService.class);
    private final DrawLearningService learning = mock(DrawLearningService.class);
    private final LlmCallLogRepository calls = mock(LlmCallLogRepository.class);
    private final NumberRecordRepository tickets = mock(NumberRecordRepository.class);
    private final DrawReviewService service = new DrawReviewService(history, forecasts, reports, learning,
        new RecommendationReviewSessions(calls, tickets));

    @Test
    void evaluatesSavedCandidatesAndExcludesPredictionsAtOrAfterDrawTime() {
        var draw = draw();
        when(history.getLatestRecords(31)).thenReturn(List.of(draw));
        when(forecasts.findPeriod(PERIOD)).thenReturn(List.of(
            forecast("redZones", List.of("2:2:2", "3:2:1"), BEFORE),
            forecast("redSum", List.of("54"), BEFORE),
            forecast("blueParity", List.of("奇"), BEFORE),
            forecast("redSpan", List.of("22"), CUTOFF),
            forecast("blueTemperature", List.of("热"), BEFORE)));

        var review = service.find(null).orElseThrow();
        assertThat(review.draw().reds()).isEqualTo(WINNING_REDS);
        assertThat(review.features()).filteredOn(feature -> feature.code().equals("redZones"))
            .singleElement().satisfies(feature -> {
                assertThat(feature.actual()).isEqualTo("3:2:1");
                assertThat(feature.status()).isEqualTo(DrawReview.FeatureStatus.ALTERNATE_HIT);
            });
        assertThat(review.featureSummary())
            .isEqualTo(new DrawReview.FeatureSummary(1, 1, 1, 13, 1));
    }

    @Test
    void reviewsBlueDeltaAgainstThePreviousDraw() {
        var previous = HistoryRecord.builder().period("2026131").special(8).build();
        when(history.findRecordsEndingAt(PERIOD, 31)).thenReturn(List.of(draw(), previous));
        when(forecasts.findPeriod(PERIOD)).thenReturn(List.of(forecast("blueDelta", List.of("0", "-4"), BEFORE)));

        assertThat(service.find(PERIOD).orElseThrow().features()).filteredOn(feature -> feature.code().equals("blueDelta"))
            .singleElement().satisfies(feature -> {
                assertThat(feature.actual()).isEqualTo("-4");
                assertThat(feature.matchedRank()).isEqualTo(2);
                assertThat(feature.status()).isEqualTo(DrawReview.FeatureStatus.ALTERNATE_HIT);
            });
    }

    @Test
    void countsEachComplexBetAndKeepsTheOriginalTicketOutsideRecommendationTotals() {
        when(history.getLatestRecords(31)).thenReturn(List.of(draw()));
        var report = new LotteryAdjustViewBo();
        report.setTargetPeriod(PERIOD);
        report.setFileName("adjust_test.json");
        report.setGeneratedAt(BEFORE);
        var ticket = new AdjustedTicket();
        ticket.setOriginalRedBalls(List.of(1, 2, 4, 5, 6, 7));
        ticket.setOriginalBlueBall(4);
        ticket.setAdjustedRedBalls(WINNING_REDS);
        ticket.setAdjustedBlueBall(4);
        report.setAdjustedTickets(List.of(ticket));
        var complex = new ComplexTicket();
        complex.setRedBalls(List.of(1, 2, 3, 12, 13, 23, 33));
        complex.setBlueBalls(List.of(4, 5));
        var finalRecommendation = new FinalRecommendation();
        finalRecommendation.setComplexTicket(complex);
        report.setFinalRecommendation(finalRecommendation);
        when(reports.findRecommendations(PERIOD, CUTOFF)).thenReturn(List.of(report));

        var recommendation = service.find(null).orElseThrow().recommendations().getFirst();
        assertThat(recommendation.totalBets()).isEqualTo(15);
        assertThat(recommendation.winningBets()).isEqualTo(15);
        assertThat(recommendation.redTrend()).isNull();
        assertThat(recommendation.tickets().getFirst().original().bestPrize()).isEqualTo(6);
        assertThat(recommendation.tickets().getLast().result().prizes()).containsExactly(
            new DrawReview.PrizeCount(1, 1), new DrawReview.PrizeCount(2, 1),
            new DrawReview.PrizeCount(3, 6), new DrawReview.PrizeCount(4, 6));
    }

    @Test
    void reviewsTheSavedRedTrendCandidatesAgainstTheDraw() {
        when(history.getLatestRecords(31)).thenReturn(List.of(draw()));
        var report = ordinaryRecommendation();
        report.setNumberTrendObservations(List.of(new NumberTrendObservation(Ball.RED, 13),
            new NumberTrendObservation(Ball.RED, 20), new NumberTrendObservation(Ball.RED, 2),
            new NumberTrendObservation(Ball.BLUE, 4), new NumberTrendObservation(Ball.RED, 13)));
        when(reports.findRecommendations(PERIOD, CUTOFF)).thenReturn(List.of(report));

        var review = service.find(null).orElseThrow();
        var reloaded = JSON.parseObject(JSON.toJSONString(review), DrawReview.class);
        assertThat(reloaded.recommendations().getFirst().redTrend())
            .isEqualTo(new DrawReview.RedTrend(List.of(13, 20, 2), List.of(13, 2)));
    }

    @Test
    void restoresTrendHitsForAnArchivedReviewFromItsOriginalRecommendationFile() {
        var actual = new DrawReview.Draw(PERIOD, draw().getOpenDate(), WINNING_REDS, 4);
        var report = ordinaryRecommendation();
        var recommendation = RecommendationReview.evaluate(actual, report).orElseThrow();
        var archived = new DrawReview(actual, new DrawReview.FeatureSummary(0, 0, 0, 0, 0), List.of(),
            List.of(recommendation));
        report.setNumberTrendObservations(List.of(new NumberTrendObservation(Ball.RED, 2),
            new NumberTrendObservation(Ball.RED, 20)));
        when(learning.archivedReview(PERIOD)).thenReturn(Optional.of(archived));
        when(history.findRecordsEndingAt(PERIOD, 2)).thenReturn(List.of(draw(),
            HistoryRecord.builder().period("2026131").special(8).build()));
        when(reports.findRecommendation(report.getFileName(), PERIOD, CUTOFF)).thenReturn(Optional.of(report));

        var restored = service.find(PERIOD).orElseThrow().recommendations().getFirst();
        assertThat(restored.redTrend()).isEqualTo(new DrawReview.RedTrend(List.of(2, 20), List.of(2)));
        assertThat(restored.tickets()).isEqualTo(recommendation.tickets());
        assertThat(recommendation.redTrend()).isNull();
        assertThat(service.find(PERIOD).orElseThrow().features()).singleElement().satisfies(feature -> {
            assertThat(feature.actual()).isEqualTo("-4");
            assertThat(feature.status()).isEqualTo(DrawReview.FeatureStatus.NOT_PREDICTED);
        });
    }

    @Test
    void linksExistingReportsOnceAndExcludesCallsCompletedAfterTheDrawDeadline() {
        var date = draw().getOpenDate();
        var report = ordinaryRecommendation();
        var hits = new LotteryAdjustViewBo.FeatureHitSummary();
        hits.setMainHitCount(7);
        hits.setAltHitCount(5);
        hits.setMissCount(4);
        report.setAdjustedTicketHits(List.of(hits));
        long link = 9_007_199_254_740_993L;
        when(history.getLatestRecords(31)).thenReturn(List.of(draw()));
        when(reports.findRecommendations(PERIOD, CUTOFF)).thenReturn(List.of(report));
        when(calls.findReviewCalls(date, date)).thenReturn(List.of(
            new ReviewCall(date, link, BEFORE.minusSeconds(1), "qwen4-max"),
            new ReviewCall(date, link + 1, CUTOFF, "late-model")));
        when(tickets.list(argThat((Wrapper<NumberRecord> query) -> query != null))).thenReturn(List.of(
            linkedTicket(link), linkedTicket(link + 1)));

        assertThat(service.find(null).orElseThrow().recommendations()).singleElement().satisfies(item -> {
            assertThat(item.fileName()).isEqualTo(report.getFileName());
            assertThat(item.llmCallLogId()).isEqualTo(Long.toString(link));
            assertThat(item.llmModel()).isEqualTo("qwen4-max");
            assertThat(item.tickets().getFirst().featureMatch()).isEqualTo(new DrawReview.FeatureMatch(7, 5, 4));
        });
    }

    @Test
    void includesAnArchivedPeriodsLinkedTicketsWhenTheReportFileIsMissing() {
        var date = draw().getOpenDate();
        var actual = new DrawReview.Draw(PERIOD, date, WINNING_REDS, 4);
        when(learning.archivedReview(PERIOD)).thenReturn(Optional.of(new DrawReview(actual,
            new DrawReview.FeatureSummary(0, 0, 0, 0, 0), List.of(), List.of())));
        when(calls.findReviewCalls(date, date)).thenReturn(List.of(new ReviewCall(date, 123L, BEFORE, "qwen4-max")));
        when(tickets.list(argThat((Wrapper<NumberRecord> query) -> query != null))).thenReturn(List.of(linkedTicket(123L)));

        assertThat(service.find(PERIOD).orElseThrow().recommendations()).singleElement().satisfies(item -> {
            assertThat(item.llmCallLogId()).isEqualTo("123");
            assertThat(item.tickets()).singleElement().satisfies(ticket -> {
                assertThat(ticket.kind()).isEqualTo(DrawReview.TicketKind.RECOMMENDED);
                assertThat(ticket.result().redHits()).containsExactly(2, 12, 23);
            });
        });
    }

    private static NumberRecord linkedTicket(long id) {
        return NumberRecord.builder().llmCallLogId(id).llmTicketIndex(2).redBalls("2,8,12,19,20,23")
            .blueBalls("4").build();
    }

    private static LotteryAdjustViewBo ordinaryRecommendation() {
        var report = new LotteryAdjustViewBo();
        report.setTargetPeriod(PERIOD);
        report.setSourcePeriod("2026131");
        report.setFileName("adjust_20261119211459.json");
        report.setGeneratedAt(BEFORE);
        var ticket = new AdjustedTicket();
        ticket.setCategory(TicketCategory.RECOMMENDED);
        ticket.setAdjustedRedBalls(List.of(2, 8, 12, 19, 20, 23));
        ticket.setAdjustedBlueBall(4);
        report.setAdjustedTickets(List.of(ticket));
        return report;
    }

    private static Summary forecast(String code, List<String> values, Instant generatedAt) {
        return new Summary("2026131", PERIOD, code, code, code.startsWith("blue"), "test", values, generatedAt);
    }

    private static HistoryRecord draw() {
        return HistoryRecord.builder().period(PERIOD).openDate(LocalDate.of(2026, 11, 19))
            .num1(1).num2(2).num3(3).num4(12).num5(13).num6(23).special(4).build();
    }
}
