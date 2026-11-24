package com.my.project.application.feature.impl;

import com.my.project.application.event.AdjustCompleteEvent;
import com.my.project.application.feature.support.RecommendationFeatureHits;
import com.my.project.application.learning.DrawLearningService;
import com.my.project.application.report.LotteryReportService;
import com.my.project.llm.bo.HybridRecommendationInput;
import com.my.project.llm.bo.LotteryAdjustRespBo;
import com.my.project.llm.bo.LotteryAdjustViewBo;
import com.my.project.llm.client.LlmCallLogCapture;
import com.my.project.llm.service.HybridRecommendationModelService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class HybridRecommendationWorkflow {
    private final RecommendationInputFactory inputs;
    private final HybridRecommendationModelService model;
    private final LotteryReportService reports;
    private final DrawLearningService learning;

    public LotteryAdjustViewBo recommend(boolean useNumberTrend, Runnable onGenerating) {
        var context = inputs.loadContext(useNumberTrend);
        onGenerating.run();
        var input = inputs.create(context);

        var call = LlmCallLogCapture.capture(() -> model.recommend(input));
        var result = call.result();
        // 复盘继续记录策略对照，实际推荐直接使用模型票组。
        learning.publishNumbers(context.sourcePeriod(), input, result);
        var view = toView(context, input, result);

        if (call.callLogId() != null) {
            view.setLlmCallLogId(call.callLogId().toString());
        }
        AdjustCompleteEvent.of(this, result, context.drawDate(), call.callLogId()).publish();
        var saved = reports.saveRecommendation(view);
        try {
            learning.publishBlueCoverage(context.sourcePeriod(), input, result, call.callLogId());
        } catch (RuntimeException e) {
            log.warn("蓝球复盘对照保存失败 period={} llmCallLogId={}", input.targetPeriod(), call.callLogId(), e);
        }
        return saved;
    }

    private static LotteryAdjustViewBo toView(RecommendationInputFactory.Context context,
            HybridRecommendationInput input, LotteryAdjustRespBo result) {
        var view = new LotteryAdjustViewBo();
        view.setTargetPeriod(input.targetPeriod());
        view.setSourcePeriod(context.sourcePeriod());
        view.setNumberTrendObservations(context.numberTrendObservations());
        view.setAdjustedTickets(result.getAdjustedTickets());
        view.setFinalRecommendation(result.getFinalRecommendation());
        view.setAdjustedTicketHits(result.getAdjustedTickets().stream()
            .map(ticket -> RecommendationFeatureHits.single(ticket.getAdjustedRedBalls(), ticket.getAdjustedBlueBall(), input))
            .toList());
        view.setComplexHits(RecommendationFeatureHits.complex(result.getFinalRecommendation().getComplexTicket(), input));
        return view;
    }
}
