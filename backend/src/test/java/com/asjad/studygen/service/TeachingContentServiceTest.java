package com.asjad.studygen.service;

import com.asjad.studygen.controller.ModuleController.ModuleSubPartDTO;
import com.asjad.studygen.dto.ai.AiModuleSuggestion;
import com.asjad.studygen.dto.ai.AiRoadmapSuggestion;
import com.asjad.studygen.entity.Module;
import com.asjad.studygen.exception.AiServiceUnavailableException;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class TeachingContentServiceTest {

    @Test
    void buildCurriculumForTopicUsesAiModulesWhenAvailable() {
        GeminiClientService stubClient = new GeminiClientService() {
            @Override
            public <T> T generateEntity(String prompt, Class<T> responseType) {
                if (responseType == AiRoadmapSuggestion.class) {
                    return responseType.cast(new AiRoadmapSuggestion(
                            "Machine Learning",
                            List.of(
                                    new AiModuleSuggestion("Module 1: Linear Algebra & Calculus for ML", "Vectors, matrices, and gradients", 0),
                                    new AiModuleSuggestion("Module 2: Supervised Learning & Regression", "Linear/logistic regression and loss functions", 1)
                            )
                    ));
                }
                throw new AiServiceUnavailableException("unexpected");
            }
        };

        TeachingContentService service = new TeachingContentService(stubClient);
        List<Module> modules = service.buildCurriculumForTopic("Machine Learning");

        assertThat(modules).hasSize(2);
        assertThat(modules.get(0).getTitle()).isEqualTo("Module 1: Linear Algebra & Calculus for ML");
        assertThat(modules.get(0).isLocked()).isFalse();
        assertThat(modules.get(1).getTitle()).isEqualTo("Module 2: Supervised Learning & Regression");
        assertThat(modules.get(1).isLocked()).isTrue();
    }

    @Test
    void buildCurriculumForTopicFallsBackToSubjectSpecificMlModulesWhenAiFails() {
        GeminiClientService failingClient = new GeminiClientService() {
            @Override
            public <T> T generateEntity(String prompt, Class<T> responseType) {
                throw new AiServiceUnavailableException("offline");
            }
        };

        TeachingContentService service = new TeachingContentService(failingClient);
        List<Module> modules = service.buildCurriculumForTopic("Machine Learning");

        assertThat(modules).hasSize(10);
        assertThat(modules.get(1).getTitle()).contains("Data Preprocessing");
        assertThat(modules.get(1).getTitle()).doesNotContain("Basic Concepts & Primary Building Blocks");
    }

    @Test
    void generateDetailedTeachingSubPartsGeneratesAndCachesAiLessonsPerModule() {
        AtomicInteger callCount = new AtomicInteger(0);
        GeminiClientService stubClient = new GeminiClientService() {
            @Override
            public <T> T generateEntity(String prompt, Class<T> responseType) {
                callCount.incrementAndGet();
                if (responseType == TeachingContentService.AiModuleLessonSuggestion.class) {
                    return responseType.cast(new TeachingContentService.AiModuleLessonSuggestion(List.of(
                            new TeachingContentService.AiSubPart("Part 1: Gradient Descent Intuition", "BASIC", "### Cost Landscapes\nMinimizing loss.", "Follow the negative gradient.", "w = w - lr * grad", "Too large lr diverges."),
                            new TeachingContentService.AiSubPart("Part 2: Mini-Batch SGD & Momentum", "INTERMEDIATE", "### Momentum\nSmooths updates.", "Combine momentum with mini-batches.", "v = beta * v + grad", "Forgetting to shuffle batches."),
                            new TeachingContentService.AiSubPart("Part 3: AdamW & Learning Rate Schedules", "ADVANCED", "### Adaptive Rates\nDecoupled weight decay.", "Use cosine warmup schedules.", "optimizer = AdamW(params, lr=1e-3)", "Coupling L2 decay with Adam moments.")
                    )));
                }
                throw new AiServiceUnavailableException("unexpected");
            }
        };

        TeachingContentService service = new TeachingContentService(stubClient);
        Module mod = new Module();
        mod.setId(99L);
        mod.setTitle("Module 3: Optimization in Neural Networks");
        mod.setDescription("Gradient descent, momentum, and AdamW");

        List<ModuleSubPartDTO> firstCall = service.generateDetailedTeachingSubParts(mod, "Machine Learning");
        List<ModuleSubPartDTO> secondCall = service.generateDetailedTeachingSubParts(mod, "Machine Learning");

        assertThat(firstCall).hasSize(3);
        assertThat(firstCall.get(0).title()).isEqualTo("Part 1: Gradient Descent Intuition");
        assertThat(firstCall.get(1).title()).isEqualTo("Part 2: Mini-Batch SGD & Momentum");
        assertThat(firstCall.get(2).title()).isEqualTo("Part 3: AdamW & Learning Rate Schedules");
        assertThat(secondCall).hasSize(3);
        assertThat(callCount.get()).isEqualTo(1);
    }

    @Test
    void generateDetailedTeachingSubPartsUsesModuleSpecificFallbackWhenAiFails() {
        GeminiClientService failingClient = new GeminiClientService() {
            @Override
            public <T> T generateEntity(String prompt, Class<T> responseType) {
                throw new AiServiceUnavailableException("offline");
            }
        };

        TeachingContentService service = new TeachingContentService(failingClient);
        Module mod = new Module();
        mod.setId(42L);
        mod.setTitle("Module 3: Transformer Attention Mechanisms");
        mod.setDescription("Self-attention, multi-head attention, and positional encoding");

        List<ModuleSubPartDTO> fallbackParts = service.generateDetailedTeachingSubParts(mod, "Rust Systems");
        assertThat(fallbackParts).hasSize(3);
        assertThat(fallbackParts.get(0).title()).isEqualTo("Part 1: Foundations of Transformer Attention Mechanisms");
        assertThat(fallbackParts.get(1).title()).isEqualTo("Part 2: Mechanics & Implementation of Transformer Attention Mechanisms");
        assertThat(fallbackParts.get(2).title()).isEqualTo("Part 3: Optimization, Edge Cases & Scaling in Transformer Attention Mechanisms");
    }
}
