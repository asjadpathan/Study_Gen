package com.asjad.studygen.service;

import com.asjad.studygen.dto.ai.AiQuizSuggestion;
import com.asjad.studygen.dto.ai.AiRoadmapSuggestion;
import com.asjad.studygen.exception.AiServiceUnavailableException;
import com.asjad.studygen.exception.GlobalExceptionHandler;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.ExpectedCount.times;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withBadRequest;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class GeminiClientServiceTest {

    private static final String SUCCESS_BODY = """
            {
              "candidates": [
                {
                  "content": {
                    "parts": [
                      { "text": "Hello from Gemini" }
                    ]
                  }
                }
              ]
            }
            """;

    @Test
    void throwsImmediatelyWhenApiKeyIsMissing() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        GeminiClientService service = new GeminiClientService(
                builder.build(),
                "   ",
                "gemini-3.5-flash-lite",
                "gemini-3.5-flash-lite,gemini-3.1-flash-lite",
                10000,
                25000
        );

        assertThatThrownBy(() -> service.generateContent("Test prompt"))
                .isInstanceOf(AiServiceUnavailableException.class)
                .hasMessageContaining("API key");

        server.verify();
    }

    @Test
    void deduplicatesOrderedModelListWithPrimaryFirst() {
        GeminiClientService service = new GeminiClientService(
                null,
                "test-key",
                "gemini-3.5-flash-lite",
                "gemini-3.5-flash-lite, gemini-3.1-flash-lite, gemini-4-neon, gemini-3.1-flash-lite",
                10000,
                25000
        );

        List<String> models = service.resolveOrderedModels();
        assertThat(models).containsExactly(
                "gemini-3.5-flash-lite",
                "gemini-3.1-flash-lite",
                "gemini-4-neon"
        );
    }

    @Test
    void doesNotRetrySameModelOn429AndFallsBackImmediately() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        server.expect(once(), requestTo("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent?key=test-key"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));

        server.expect(once(), requestTo("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.1-flash-lite:generateContent?key=test-key"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess(SUCCESS_BODY, MediaType.APPLICATION_JSON));

        GeminiClientService service = new GeminiClientService(
                builder.build(),
                "test-key",
                "gemini-3.5-flash-lite",
                "gemini-3.5-flash-lite,gemini-3.1-flash-lite",
                10000,
                25000
        );

        String result = service.generateContent("Explain indexing");
        assertThat(result).isEqualTo("Hello from Gemini");
        server.verify();
    }

    @Test
    void retriesAtMostOnceOn503ThenFallsBack() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        server.expect(times(2), requestTo("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent?key=test-key"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        server.expect(once(), requestTo("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.1-flash-lite:generateContent?key=test-key"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess(SUCCESS_BODY, MediaType.APPLICATION_JSON));

        GeminiClientService service = new GeminiClientService(
                builder.build(),
                "test-key",
                "gemini-3.5-flash-lite",
                "gemini-3.5-flash-lite,gemini-3.1-flash-lite",
                10000,
                25000
        );

        String result = service.generateContent("Explain indexing");
        assertThat(result).isEqualTo("Hello from Gemini");
        server.verify();
    }

    @Test
    void doesNotRetryOtherModelsOn400BadRequest() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        server.expect(once(), requestTo("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent?key=test-key"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withBadRequest());

        GeminiClientService service = new GeminiClientService(
                builder.build(),
                "test-key",
                "gemini-3.5-flash-lite",
                "gemini-3.5-flash-lite,gemini-3.1-flash-lite",
                10000,
                25000
        );

        assertThatThrownBy(() -> service.generateContent("Bad payload"))
                .isInstanceOf(AiServiceUnavailableException.class)
                .hasMessageContaining("400");
        server.verify();
    }

    @Test
    void stripsMarkdownFencesExtractsJsonAndOmitsThinkingConfig() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        String fencedBody = """
                {
                  "candidates": [
                    {
                      "content": {
                        "parts": [
                          { "text": "Here is the JSON:\\n```json\\n{\\"title\\":\\"Quiz\\"}\\n```" }
                        ]
                      }
                    }
                  ]
                }
                """;

        server.expect(once(), requestTo("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent?key=test-key"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().string(Matchers.allOf(
                        Matchers.containsString("\"maxOutputTokens\":8192"),
                        Matchers.containsString("\"temperature\":0.25"),
                        Matchers.not(Matchers.containsString("thinkingConfig")),
                        Matchers.not(Matchers.containsString("thinkingBudget"))
                )))
                .andRespond(withSuccess(fencedBody, MediaType.APPLICATION_JSON));

        GeminiClientService service = new GeminiClientService(
                builder.build(),
                "test-key",
                "gemini-3.5-flash-lite",
                "gemini-3.5-flash-lite,gemini-3.1-flash-lite",
                10000,
                25000
        );

        @SuppressWarnings("unchecked")
        Map<String, Object> result = service.generateEntity("Generate quiz", Map.class);
        assertThat(result).containsEntry("title", "Quiz");
        server.verify();
    }

    @Test
    void normalizesQuizJsonWithQuestionKeyAndUnknownFields() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        String body = """
                {
                  "candidates": [
                    {
                      "content": {
                        "parts": [
                          {
                            "text": "{\\"title\\":\\"AI ML Diagnostic\\",\\"difficulty\\":\\"beginner\\",\\"question\\":[{\\"question\\":\\"What is gradient descent?\\",\\"choices\\":[\\"An optimizer\\",\\"A dataset\\",\\"A loss\\",\\"A layer\\"],\\"correctIndex\\":0,\\"explanation\\":\\"It minimizes loss.\\",\\"topic\\":\\"Optimization\\"}]}"
                          }
                        ]
                      }
                    }
                  ]
                }
                """;

        server.expect(once(), requestTo("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent?key=test-key"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));

        GeminiClientService service = new GeminiClientService(
                builder.build(),
                "test-key",
                "gemini-3.5-flash-lite",
                "gemini-3.5-flash-lite",
                10000,
                25000
        );

        AiQuizSuggestion suggestion = service.generateEntity("Generate quiz", AiQuizSuggestion.class);
        assertThat(suggestion.title()).isEqualTo("AI ML Diagnostic");
        assertThat(suggestion.questions()).hasSize(1);
        assertThat(suggestion.questions().get(0).questionText()).isEqualTo("What is gradient descent?");
        assertThat(suggestion.questions().get(0).options()).containsExactly("An optimizer", "A dataset", "A loss", "A layer");
        assertThat(suggestion.questions().get(0).correctAnswerIndex()).isEqualTo(0);
        server.verify();
    }

    @Test
    void normalizesQuizJsonWhenResponseIsTopLevelArray() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        String body = """
                {
                  "candidates": [
                    {
                      "content": {
                        "parts": [
                          {
                            "text": "[{\\"questionText\\":\\"What is overfitting?\\",\\"options\\":[\\"Memorizing noise\\",\\"Undertraining\\",\\"Normalization\\",\\"Batching\\"],\\"correctAnswerIndex\\":0,\\"explanation\\":\\"Poor generalization.\\"}]"
                          }
                        ]
                      }
                    }
                  ]
                }
                """;

        server.expect(once(), requestTo("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent?key=test-key"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));

        GeminiClientService service = new GeminiClientService(
                builder.build(),
                "test-key",
                "gemini-3.5-flash-lite",
                "gemini-3.5-flash-lite",
                10000,
                25000
        );

        AiQuizSuggestion suggestion = service.generateEntity("Generate quiz", AiQuizSuggestion.class);
        assertThat(suggestion.questions()).hasSize(1);
        assertThat(suggestion.questions().get(0).questionText()).isEqualTo("What is overfitting?");
        server.verify();
    }

    @Test
    void normalizesRoadmapJsonWithStringConceptsAndUnknownFields() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        String body = """
                {
                  "candidates": [
                    {
                      "content": {
                        "parts": [
                          {
                            "text": "{\\"title\\":\\"AI ML\\",\\"extraMeta\\":true,\\"modules\\":[{\\"title\\":\\"Module 1: Math\\",\\"description\\":\\"Linear algebra\\",\\"sequenceOrder\\":0,\\"level\\":\\"BEGINNER\\",\\"concepts\\":[\\"Matrices and Vectors\\",{\\"name\\":\\"Eigenvalues\\"}]}]}"
                          }
                        ]
                      }
                    }
                  ]
                }
                """;

        server.expect(once(), requestTo("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent?key=test-key"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));

        GeminiClientService service = new GeminiClientService(
                builder.build(),
                "test-key",
                "gemini-3.5-flash-lite",
                "gemini-3.5-flash-lite",
                10000,
                25000
        );

        AiRoadmapSuggestion roadmap = service.generateEntity("Generate roadmap", AiRoadmapSuggestion.class);
        assertThat(roadmap.title()).isEqualTo("AI ML");
        assertThat(roadmap.modules()).hasSize(1);
        assertThat(roadmap.modules().get(0).concepts())
                .extracting("title")
                .containsExactly("Matrices and Vectors", "Eigenvalues");
        server.verify();
    }

    @Test
    void throwsAiServiceUnavailableWhenAllModelsFail() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();

        server.expect(once(), requestTo("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent?key=test-key"))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        server.expect(once(), requestTo("https://generativelanguage.googleapis.com/v1beta/models/gemini-3.1-flash-lite:generateContent?key=test-key"))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));

        GeminiClientService service = new GeminiClientService(
                builder.build(),
                "test-key",
                "gemini-3.5-flash-lite",
                "gemini-3.5-flash-lite,gemini-3.1-flash-lite",
                10000,
                25000
        );

        assertThatThrownBy(() -> service.generateContent("Test prompt"))
                .isInstanceOf(AiServiceUnavailableException.class);
        server.verify();
    }

    @Test
    void globalExceptionHandlerReturns503WithAiUnavailableCode() {
        GlobalExceptionHandler handler = new GlobalExceptionHandler();
        ResponseEntity<Map<String, String>> response = handler.handleAiServiceUnavailable(
                new AiServiceUnavailableException("All models busy")
        );

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getBody())
                .containsEntry("error", "All models busy")
                .containsEntry("code", "AI_UNAVAILABLE");
    }
}
