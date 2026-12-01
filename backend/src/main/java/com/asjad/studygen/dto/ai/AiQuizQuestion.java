package com.asjad.studygen.dto.ai;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AiQuizQuestion(
        String questionText,
        List<String> options,
        int correctAnswerIndex,
        String explanation
) {}
