package com.my.project.application.learning;

import java.util.List;

public record LearningReport(int requiredPeriods, List<Experiment> experiments,
                             BlueCoverage blueCoverage, BlueCoverageProgress blueCoverageProgress) {
    public LearningReport withBlueCoverageProgress(BlueCoverageProgress progress) {
        return new LearningReport(requiredPeriods, experiments, blueCoverage, progress);
    }

    public record Experiment(String scope, String change, int formalVersion, int trialVersion, int pairedPeriods,
                             int wins, int losses, double averageLift, String status, Outcome outcome) { }

    public record Outcome(List<String> formalCandidates, List<String> trialCandidates,
                          Integer formalRank, Integer trialRank, NumberScore formalNumbers, NumberScore trialNumbers,
                          NumberScore randomNumbers) { }

    public record NumberScore(long bets, double averageRedHits, long blueHitBets, long winningBets, int bestPrize) { }

    public record BlueCoverage(String callLogId, int formalDistinct, int trialDistinct,
                               NumberScore formal, NumberScore trial) { }

    public record BlueCoverageProgress(long pairedPeriods, long formalHitPeriods, long trialHitPeriods) { }
}
