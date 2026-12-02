package com.asjad.studygen.service;

import com.asjad.studygen.entity.Concept;
import com.asjad.studygen.entity.Module;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PracticeServiceTest {

    private final PracticeService service = new PracticeService(null, null, null, null, null, null);

    @Test
    void convertsLegacyPartTitlesIntoSpecificQuestions() {
        Module module = new Module();
        module.setTitle("Module 1: Foundations & Core Principles of Backend Development");
        module.setDescription("REST APIs, HTTP lifecycle, and stateless request handling");

        Concept c1 = new Concept(module, "Part 1.1: Core Concepts & Architectural Theory", "body");
        Concept c2 = new Concept(module, "Part 1.2: Hands-On Code Patterns & Implementation", "body");
        Concept c3 = new Concept(module, "Part 1.3: Production Pitfalls, Optimization & Edge Cases", "body");

        String q1 = service.buildFlashcardQuestion(module, c1);
        String q2 = service.buildFlashcardQuestion(module, c2);
        String q3 = service.buildFlashcardQuestion(module, c3);

        assertThat(q1)
                .endsWith("?")
                .contains("Foundations & Core Principles of Backend Development")
                .contains("REST APIs, HTTP lifecycle, and stateless request handling")
                .doesNotStartWith("Part 1.1");

        assertThat(q2)
                .endsWith("?")
                .contains("implement Foundations & Core Principles of Backend Development");

        assertThat(q3)
                .endsWith("?")
                .contains("production pitfalls")
                .contains("Foundations & Core Principles of Backend Development");
    }

    @Test
    void convertsAiSectionTitlesIntoActiveRecallQuestions() {
        Module module = new Module();
        module.setTitle("Module 3: Optimization in Neural Networks");
        module.setDescription("Gradient descent, momentum, and AdamW");

        Concept c1 = new Concept(module, "Part 1: Gradient Descent Intuition", "body");
        Concept c2 = new Concept(module, "Part 2: Mini-Batch SGD & Momentum", "body");
        Concept c3 = new Concept(module, "Part 3: AdamW & Learning Rate Schedules", "body");

        assertThat(service.buildFlashcardQuestion(module, c1))
                .isEqualTo("What are the foundational concepts of Gradient Descent Intuition in Optimization in Neural Networks, and why do they matter?");
        assertThat(service.buildFlashcardQuestion(module, c2))
                .isEqualTo("How does Mini-Batch SGD & Momentum work under the hood, and how is it implemented in Optimization in Neural Networks?");
        assertThat(service.buildFlashcardQuestion(module, c3))
                .isEqualTo("What optimization techniques, edge cases, and scaling trade-offs apply to AdamW & Learning Rate Schedules?");
    }

    @Test
    void preservesExistingQuestionsAndDistinguishesChapterTitles() {
        Module module = new Module();
        module.setTitle("Module 2: Dynamic Programming");

        Concept existingQ = new Concept(module, "When should you prefer memoization over tabulation?", "body");
        assertThat(service.buildFlashcardQuestion(module, existingQ))
                .isEqualTo("When should you prefer memoization over tabulation?");

        assertThat(service.isChapterOrPartTitle("Part 1.1: Core Concepts & Architectural Theory")).isTrue();
        assertThat(service.isChapterOrPartTitle("Module 1: Intro - Core Principles")).isTrue();
        assertThat(service.isChapterOrPartTitle("Optimal Substructure")).isFalse();
    }
}
