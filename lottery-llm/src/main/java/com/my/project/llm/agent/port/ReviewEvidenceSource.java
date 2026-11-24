package com.my.project.llm.agent.port;

import com.my.project.llm.agent.dto.ReviewEvidence;

public interface ReviewEvidenceSource {
    ReviewEvidence load(String period);
}
