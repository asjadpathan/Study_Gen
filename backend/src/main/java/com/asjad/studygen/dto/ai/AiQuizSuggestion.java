package com.asjad.studygen.dto.ai;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AiQuizSuggestion(
        String title,
        List<AiQuizQuestion> questions
) {}
