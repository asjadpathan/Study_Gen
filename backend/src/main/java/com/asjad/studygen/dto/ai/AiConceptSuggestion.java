package com.asjad.studygen.dto.ai;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AiConceptSuggestion(
        String title
) {}
