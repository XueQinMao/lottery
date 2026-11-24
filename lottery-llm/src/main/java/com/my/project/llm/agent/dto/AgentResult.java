package com.my.project.llm.agent.dto;

import java.util.List;

public record AgentResult(String period, String answer, List<EvidenceLink> evidence) {
    public AgentResult {
        evidence = List.copyOf(evidence);
    }

    public record EvidenceLink(String id, String label, String path) { }
}
