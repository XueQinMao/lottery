package com.my.project.infrastructure.persistence.repository;

import com.baomidou.mybatisplus.extension.service.IService;
import com.my.project.infrastructure.persistence.entity.DrawLearningState;
import com.my.project.infrastructure.persistence.mapper.DrawLearningReviewMapper.BlueCoverageTotals;

import java.util.List;
import java.util.Optional;

public interface DrawLearningRepository extends IService<DrawLearningState> {

    String lockState();

    void saveState(String payload);

    void savePrediction(String period, String scope, String payload);

    Optional<String> findPrediction(String period, String scope);

    List<Prediction> findPredictions(String period);

    Optional<String> findReview(String period);

    List<String> recentReviews(String before, int limit);

    void saveReview(String period, String payload);

    List<String> pendingPeriods(int initialWindow);

    BlueCoverageTotals countBlueCoverage(String through);

    record Prediction(String scope, String payload) { }
}
