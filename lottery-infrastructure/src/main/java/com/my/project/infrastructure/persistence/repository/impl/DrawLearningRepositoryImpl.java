package com.my.project.infrastructure.persistence.repository.impl;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.my.project.infrastructure.persistence.entity.DrawLearningPrediction;
import com.my.project.infrastructure.persistence.entity.DrawLearningReview;
import com.my.project.infrastructure.persistence.entity.DrawLearningState;
import com.my.project.infrastructure.persistence.mapper.DrawLearningPredictionMapper;
import com.my.project.infrastructure.persistence.mapper.DrawLearningReviewMapper;
import com.my.project.infrastructure.persistence.mapper.DrawLearningReviewMapper.BlueCoverageTotals;
import com.my.project.infrastructure.persistence.mapper.DrawLearningStateMapper;
import com.my.project.infrastructure.persistence.repository.DrawLearningRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.DependsOn;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@DependsOn("drawLearningSchemaMigration")
public class DrawLearningRepositoryImpl extends ServiceImpl<DrawLearningStateMapper, DrawLearningState>
    implements DrawLearningRepository {

    private final DrawLearningPredictionMapper predictionMapper;
    private final DrawLearningReviewMapper reviewMapper;

    @Override
    public String lockState() {
        var state = lambdaQuery().select(DrawLearningState::getPayload)
            .eq(DrawLearningState::getStateKey, DrawLearningState.SINGLETON_KEY)
            .last("FOR UPDATE")
            .one();
        if (state == null) {
            throw new IllegalStateException("策略学习状态未初始化");
        }
        return state.getPayload();
    }

    @Override
    public void saveState(String payload) {
        lambdaUpdate()
            .eq(DrawLearningState::getStateKey, DrawLearningState.SINGLETON_KEY)
            .set(DrawLearningState::getPayload, payload)
            .update();
    }

    @Override
    public void savePrediction(String period, String scope, String payload) {
        predictionMapper.insert(DrawLearningPrediction.builder()
            .period(period)
            .scope(scope)
            .payload(payload)
            .build());
    }

    @Override
    public Optional<String> findPrediction(String period, String scope) {
        return Optional.ofNullable(predictionMapper.selectOne(Wrappers.lambdaQuery(DrawLearningPrediction.class)
                .select(DrawLearningPrediction::getPayload)
                .eq(DrawLearningPrediction::getPeriod, period)
                .eq(DrawLearningPrediction::getScope, scope)))
            .map(DrawLearningPrediction::getPayload);
    }

    @Override
    public List<Prediction> findPredictions(String period) {
        return predictionMapper.selectList(Wrappers.lambdaQuery(DrawLearningPrediction.class)
                .select(DrawLearningPrediction::getScope, DrawLearningPrediction::getPayload)
                .eq(DrawLearningPrediction::getPeriod, period)
                .orderByAsc(DrawLearningPrediction::getScope))
            .stream().map(row -> new Prediction(row.getScope(), row.getPayload())).toList();
    }

    @Override
    public Optional<String> findReview(String period) {
        return Optional.ofNullable(reviewMapper.selectOne(Wrappers.lambdaQuery(DrawLearningReview.class)
                .select(DrawLearningReview::getPayload)
                .eq(DrawLearningReview::getPeriod, period)))
            .map(DrawLearningReview::getPayload);
    }

    @Override
    public List<String> recentReviews(String before, int limit) {
        if (limit <= 0) {
            return List.of();
        }
        return reviewMapper.selectPage(Page.of(1, limit, false), Wrappers.lambdaQuery(DrawLearningReview.class)
                .select(DrawLearningReview::getPayload)
                .lt(DrawLearningReview::getPeriod, before)
                .orderByDesc(DrawLearningReview::getPeriod))
            .getRecords().stream().map(DrawLearningReview::getPayload).toList();
    }

    @Override
    public void saveReview(String period, String payload) {
        reviewMapper.insert(DrawLearningReview.builder().period(period).payload(payload).build());
    }

    @Override
    public List<String> pendingPeriods(int initialWindow) {
        return reviewMapper.findPendingPeriods(initialWindow);
    }

    @Override
    public BlueCoverageTotals countBlueCoverage(String through) {
        return reviewMapper.countBlueCoverage(through);
    }
}
