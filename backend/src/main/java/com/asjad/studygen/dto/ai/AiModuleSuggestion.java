package com.asjad.studygen.dto.ai;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AiModuleSuggestion(
        String title,
        String description,
        int sequenceOrder,
        List<AiConceptSuggestion> concepts
) {
    public AiModuleSuggestion(String title, String description, int sequenceOrder) {
        this(title, description, sequenceOrder, List.of());
    }
}
