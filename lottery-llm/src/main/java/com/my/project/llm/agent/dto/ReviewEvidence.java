package com.my.project.llm.agent.dto;

import java.time.Instant;
import java.util.List;

public record ReviewEvidence(String period, int blue, Integer previousBlue, List<Integer> reds,
                             List<Feature> features, List<Recommendation> recommendations,
                             boolean recommendationsTruncated) {
    public ReviewEvidence {
        reds = List.copyOf(reds);
        features = List.copyOf(features);
        recommendations = List.copyOf(recommendations);
    }

    public record Feature(String code, String label, String actual, List<String> candidates,
                          String status, String sourcePeriod, Instant generatedAt) {
        public Feature {
            candidates = List.copyOf(candidates);
        }
    }

    public record Recommendation(String id, Instant generatedAt, List<Integer> singleBlues,
                                 List<Integer> compoundBlues, boolean singleCovered, boolean compoundCovered) {
        public Recommendation {
            singleBlues = List.copyOf(singleBlues);
            compoundBlues = List.copyOf(compoundBlues);
        }
    }
}
