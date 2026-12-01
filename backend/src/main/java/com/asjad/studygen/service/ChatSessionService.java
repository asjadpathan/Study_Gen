package com.asjad.studygen.service;

import com.asjad.studygen.config.PromptRegistry;
import com.asjad.studygen.dto.chat.*;
import com.asjad.studygen.entity.*;
import com.asjad.studygen.entity.Module;
import com.asjad.studygen.repository.*;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class ChatSessionService {

    private final ChatSessionRepository sessionRepository;
    private final StudyChatMessageRepository messageRepository;
    private final RoadmapRepository roadmapRepository;
    private final ModuleRepository moduleRepository;
    private final UploadedDocumentRepository documentRepository;
    private final DocumentProcessingService documentService;
    private final UserActivityService userActivityService;
    private final GeminiClientService geminiClientService;
    private final PromptRegistry promptRegistry;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Transactional
    public List<ChatSessionResponse> getUserSessions(User user) {
        List<ChatSession> sessions = sessionRepository.findByUserIdOrderByLastActivityAtDesc(user.getId());
        if (sessions.isEmpty()) {
            ChatSession defaultSession = new ChatSession(user, "General Study Consultation", "GENERAL");
            ChatSession saved = sessionRepository.save(defaultSession);

            StudyChatMessage welcome = new StudyChatMessage(
                    user,
                    saved,
                    null,
                    "ASSISTANT",
                    "Hello! I am your StudyGen AI Assistant. I can help synthesize concepts across your roadmaps, explain programming and system design topics, and cite uploaded documentation. What would you like to explore today?",
                    "[]"
            );
            messageRepository.save(welcome);

            return List.of(mapToResponse(saved));
        }

        return sessions.stream().map(this::mapToResponse).collect(Collectors.toList());
    }

    @Transactional
    public ChatSessionResponse createSession(User user, CreateChatSessionRequest request) {
        String title = request.title() != null && !request.title().isBlank()
                ? request.title().trim()
                : "New Study Session";

        String contextTag = request.contextTag() != null && !request.contextTag().isBlank()
                ? request.contextTag().toUpperCase()
                : "GENERAL";

        ChatSession session = new ChatSession(user, title, contextTag);

        if (request.moduleId() != null) {
            moduleRepository.findById(request.moduleId()).ifPresent(m -> {
                session.setModule(m);
                session.setRoadmap(m.getRoadmap());
                if (title.equals("New Study Session")) {
                    session.setTitle("Module: " + m.getTitle());
                }
            });
        } else if (request.roadmapId() != null) {
            roadmapRepository.findById(request.roadmapId()).ifPresent(r -> {
                session.setRoadmap(r);
                if (title.equals("New Study Session")) {
                    session.setTitle("Roadmap: " + r.getTitle());
                }
            });
        }

        ChatSession saved = sessionRepository.save(session);

        String greeting = "Hello! I am ready to assist you"
                + (saved.getModule() != null ? " with **" + saved.getModule().getTitle() + "**." : " with your study goals.")
                + " Ask me any question, request code examples, or ask for analogies!";

        StudyChatMessage welcome = new StudyChatMessage(
                user,
                saved,
                saved.getModule() != null ? saved.getModule().getId() : null,
                "ASSISTANT",
                greeting,
                "[]"
        );
        messageRepository.save(welcome);

        return mapToResponse(saved);
    }

    @Transactional(readOnly = true)
    public ChatSessionDetailResponse getSessionDetail(User user, Long sessionId) {
        ChatSession session = sessionRepository.findById(sessionId)
                .filter(s -> s.getUser().getId().equals(user.getId()))
                .orElseThrow(() -> new IllegalArgumentException("Session not found or unauthorized"));

        List<StudyChatMessage> messages = messageRepository.findBySessionIdOrderByCreatedAtAsc(sessionId);

        List<ChatMessageItemDTO> messageDTOs = messages.stream().map(m -> {
            List<ChatCitationDTO> citations = Collections.emptyList();
            if (m.getCitationsJson() != null && !m.getCitationsJson().isBlank()) {
                try {
                    citations = objectMapper.readValue(m.getCitationsJson(), new TypeReference<List<ChatCitationDTO>>() {});
                } catch (Exception ignored) {}
            }
            return new ChatMessageItemDTO(
                    m.getId(),
                    m.getSender(),
                    m.getMessageText(),
                    citations,
                    m.getCreatedAt().toString()
            );
        }).collect(Collectors.toList());

        return new ChatSessionDetailResponse(
                session.getId(),
                session.getTitle(),
                session.getContextTag(),
                session.getLastActivityAt().toString(),
                session.getModule() != null ? session.getModule().getId() : null,
                session.getModule() != null ? session.getModule().getTitle() : null,
                messageDTOs
        );
    }

    @Transactional
    public void deleteSession(User user, Long sessionId) {
        ChatSession session = sessionRepository.findById(sessionId)
                .filter(s -> s.getUser().getId().equals(user.getId()))
                .orElseThrow(() -> new IllegalArgumentException("Session not found or unauthorized"));

        messageRepository.deleteBySessionId(sessionId);
        sessionRepository.delete(session);
    }

    public SseEmitter streamSessionMessage(User user, Long sessionId, ChatSessionMessageRequest request) {
        return streamChatReply(user, sessionId, request);
    }

    public SseEmitter streamChatReply(User user, Long sessionId, ChatSessionMessageRequest request) {
        SseEmitter emitter = new SseEmitter(180_000L);

        ChatSession session = sessionRepository.findById(sessionId)
                .filter(s -> s.getUser().getId().equals(user.getId()))
                .orElseThrow(() -> new IllegalArgumentException("Session not found or unauthorized"));

        CompletableFuture.runAsync(() -> {
            try {
                // 1. Save User Message
                StudyChatMessage userMsg = new StudyChatMessage(
                        user,
                        session,
                        request.moduleId(),
                        "USER",
                        request.message().trim(),
                        "[]"
                );
                messageRepository.save(userMsg);

                session.setLastActivityAt(LocalDateTime.now());
                if (session.getTitle() != null && session.getTitle().startsWith("New Study")) {
                    String cleanSnippet = request.message().trim();
                    if (cleanSnippet.length() > 30) {
                        cleanSnippet = cleanSnippet.substring(0, 27) + "...";
                    }
                    session.setTitle(cleanSnippet);
                }
                sessionRepository.save(session);

                // 2. Generate Citations
                String query = request.message().trim();
                List<ChatCitationDTO> citations = generateCitations(user, session, request);

                // 3. Generate AI Answer
                String fullAnswer = callAiForResponse(user, session, request, query);

                // 4. Stream tokens smoothly
                String[] tokens = fullAnswer.split("(?<=\\s)|(?<=\\n)");
                for (String token : tokens) {
                    Map<String, String> data = Map.of("token", token);
                    emitter.send(SseEmitter.event().data(data));
                    try {
                        Thread.sleep(14); // smooth streaming cadence
                    } catch (InterruptedException ignored) {}
                }

                // 5. Send Citations event
                emitter.send(SseEmitter.event().name("citations").data(citations));

                // 6. Send [DONE] event
                emitter.send(SseEmitter.event().data("[DONE]"));
                emitter.complete();

                // 7. Persist Assistant Message
                String citJson = "[]";
                try {
                    citJson = objectMapper.writeValueAsString(citations);
                } catch (Exception ignored) {}

                StudyChatMessage assistantMsg = new StudyChatMessage(
                        user,
                        session,
                        request.moduleId(),
                        "ASSISTANT",
                        fullAnswer,
                        citJson
                );
                messageRepository.save(assistantMsg);

                userActivityService.logActivity(user, "AI_CHAT_MESSAGE", 2);

            } catch (Exception e) {
                log.warn("Error during SSE streaming: {}", e.getMessage());
                try {
                    emitter.send(SseEmitter.event().data(Map.of("token", "I encountered an interruption. Please try asking again.")));
                    emitter.send(SseEmitter.event().data("[DONE]"));
                    emitter.complete();
                } catch (Exception ignored) {}
            }
        });

        return emitter;
    }

    private String callAiForResponse(User user, ChatSession session, ChatSessionMessageRequest request, String query) {
        StringBuilder context = new StringBuilder();
        if (request.moduleId() != null) {
            moduleRepository.findById(request.moduleId()).ifPresent(m -> {
                context.append("Current Module: ").append(m.getTitle()).append("\n");
                if (m.getDescription() != null) {
                    context.append("Module Description: ").append(m.getDescription()).append("\n");
                }
            });
        } else if (session.getModule() != null) {
            context.append("Current Module: ").append(session.getModule().getTitle()).append("\n");
        }

        try {
            List<String> docChunks = documentService.searchRelevantChunks(user.getId(), query, 2);
            if (!docChunks.isEmpty()) {
                context.append("Uploaded Knowledge Context:\n");
                for (String chunk : docChunks) {
                    context.append("- ").append(chunk).append("\n");
                }
            }
        } catch (Exception ignored) {}

        String prompt = promptRegistry.chatSessionTutorReply(context.toString(), query);
        return geminiClientService.generateContent(prompt);
    }

    @Transactional(readOnly = true)
    public ChatContextMetaResponse getContextMeta(User user) {
        List<Roadmap> roadmaps = roadmapRepository.findByUserId(user.getId());
        int roadmapCount = roadmaps.size();
        int moduleCount = 0;
        for (Roadmap r : roadmaps) {
            moduleCount += moduleRepository.findByRoadmapIdOrderBySequenceOrderAsc(r.getId()).size();
        }

        int docCount = documentRepository.findByUserIdOrderByUploadedAtDesc(user.getId()).size();

        return new ChatContextMetaResponse(
                roadmapCount,
                moduleCount,
                docCount,
                null
        );
    }

    private List<ChatCitationDTO> generateCitations(User user, ChatSession session, ChatSessionMessageRequest request) {
        List<ChatCitationDTO> citations = new ArrayList<>();

        if (session.getModule() != null) {
            citations.add(new ChatCitationDTO(
                    session.getModule().getId(),
                    session.getModule().getTitle(),
                    "Roadmap Module",
                    "Core definitions, sequence mechanics, and checkpoints for " + session.getModule().getTitle(),
                    "/modules/" + session.getModule().getId()
            ));
        }

        List<UploadedDocument> docs = documentRepository.findByUserIdOrderByUploadedAtDesc(user.getId());
        if (!docs.isEmpty()) {
            UploadedDocument topDoc = docs.get(0);
            citations.add(new ChatCitationDTO(
                    topDoc.getId(),
                    topDoc.getFilename(),
                    "Knowledge Base Document",
                    "Foundational excerpts and synthesized takeaways from " + topDoc.getFilename(),
                    "/documents/" + topDoc.getId()
            ));
        }

        return citations;
    }

    private ChatSessionResponse mapToResponse(ChatSession s) {
        return new ChatSessionResponse(
                s.getId(),
                s.getTitle(),
                s.getContextTag(),
                s.getLastActivityAt().toString(),
                s.getModule() != null ? s.getModule().getId() : null,
                s.getModule() != null ? s.getModule().getTitle() : null,
                s.getRoadmap() != null ? s.getRoadmap().getId() : null,
                s.getRoadmap() != null ? s.getRoadmap().getTitle() : null
        );
    }
}
