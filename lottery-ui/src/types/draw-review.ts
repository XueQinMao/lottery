export type FeatureStatus = "MAIN_HIT" | "ALTERNATE_HIT" | "MISS" | "NOT_PREDICTED" | "NO_ACTUAL";

export interface FeatureReview {
  code: string;
  label: string;
  blue: boolean;
  actual: string | null;
  candidates: string[];
  matchedRank: number | null;
  status: FeatureStatus;
}

export interface TicketResult {
  reds: number[];
  blues: number[];
  redHits: number[];
  blueHit: boolean;
  totalBets: number;
  winningBets: number;
  bestPrize: number;
  prizes: { level: number; bets: number }[];
}

export interface RecommendationReview {
  fileName: string | null;
  generatedAt: string;
  llmCallLogId?: string | null;
  llmModel?: string | null;
  totalBets: number;
  winningBets: number;
  bestPrize: number;
  redTrend?: { candidates: number[]; hits: number[] } | null;
  tickets: {
    kind: "OPTIMIZED" | "RECOMMENDED" | "FULL_MATCH" | "SINGLE" | "COMPLEX";
    label: string | null;
    result: TicketResult;
    original: TicketResult | null;
    featureMatch?: { mainHits: number; alternateHits: number; misses: number } | null;
  }[];
}

export interface DrawReview {
  draw: { period: string; openDate: string; reds: number[]; blue: number };
  featureSummary: {
    mainHits: number;
    alternateHits: number;
    misses: number;
    notPredicted: number;
    noActual: number;
  };
  features: FeatureReview[];
  recommendations: RecommendationReview[];
  learning?: LearningReport | null;
}

export interface RecommendationDiagnostics {
  fileName: string | null;
  llmCallLogId: string | null;
  generatedAt: string;
  originalInputAvailable: boolean;
  totalBets: number;
  duplicateBets: number;
  winningBets: number;
  singleGroups: number;
  singleBlueCounts: Record<string, number>;
  coveredBlues: number[];
  drawnBlueCovered: boolean;
  redCoverage: {
    drawnRedsSelected: number[];
    drawnRedsOutsideTrend: number[] | null;
    drawnRedsInTrendNotSelected: number[] | null;
    bestRedHits: number;
  };
  features: {
    code: string;
    label: string;
    drawValue: string;
    drawRank: number;
    candidates: string[];
    comparableSingles: number;
    singleMainHits: number;
    singleAlternateHits: number;
    singleWithDrawValue: number;
  }[];
  lossAnalysis?: {
    items: {
      id: string;
      kind: "RED_NUMBER" | "BLUE_NUMBER" | "FEATURE";
      label: string;
      value: string;
      stage: string;
      reason: string;
      evidence: string[];
      conflictIds: string[];
    }[];
  } | null;
  featureConflicts?: {
    features: { code: string; label: string; blue: boolean; candidates: string[]; checked: boolean }[];
    conflicts: {
      id: string;
      blue: boolean;
      status: "MAIN_CONFLICT" | "CANDIDATE_CONFLICT";
      featureCodes: string[];
      message: string;
      resolution: { code: string; label: string; value: string; alternate: boolean }[];
    }[];
    uncheckedFeatures: string[];
  } | null;
}

export interface PeriodRecommendationDiagnostics {
  period: string;
  samplePeriods: number;
  recommendations: RecommendationDiagnostics[];
}

export interface LearningReport {
  requiredPeriods: number;
  blueCoverage?: {
    callLogId?: string | null;
    formalDistinct: number;
    trialDistinct: number;
    formal: LearningNumberScore;
    trial: LearningNumberScore;
  } | null;
  blueCoverageProgress?: {
    pairedPeriods: number;
    formalHitPeriods: number;
    trialHitPeriods: number;
  } | null;
  experiments: {
    scope: string;
    change: string | null;
    formalVersion: number;
    trialVersion: number;
    pairedPeriods: number;
    wins: number;
    losses: number;
    averageLift: number;
    status: "BASELINE" | "WAITING" | "RUNNING" | "PROMOTED" | "REJECTED";
    outcome: {
      formalCandidates: string[] | null;
      trialCandidates: string[] | null;
      formalRank: number | null;
      trialRank: number | null;
      formalNumbers: LearningNumberScore | null;
      trialNumbers: LearningNumberScore | null;
      randomNumbers: LearningNumberScore | null;
    } | null;
  }[];
}

export interface LearningNumberScore {
  bets: number;
  averageRedHits: number;
  blueHitBets: number;
  winningBets: number;
  bestPrize: number;
}
