package com.asjad.studygen.dto.ai;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AiRemediationSuggestion(
        String diagnosis,
        String simplifiedExplanation,
        List<AiQuizQuestion> retestQuestions
) {}
