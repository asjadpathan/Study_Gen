package com.asjad.studygen.service;

import com.asjad.studygen.config.PromptRegistry;
import com.asjad.studygen.entity.JobPosting;
import com.asjad.studygen.entity.Module;
import com.asjad.studygen.entity.Roadmap;
import com.asjad.studygen.entity.User;
import com.asjad.studygen.entity.UserJobMatch;
import com.asjad.studygen.exception.AiServiceUnavailableException;
import com.asjad.studygen.repository.JobPostingRepository;
import com.asjad.studygen.repository.ModuleRepository;
import com.asjad.studygen.repository.UserJobMatchRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CareerMatchingServiceTest {

    private ModuleRepository moduleRepository;
    private GeminiClientService geminiClientService;
    private PromptRegistry promptRegistry;
    private CareerMatchingService service;
    private User testUser;

    @BeforeEach
    void setUp() {
        JobPostingRepository jobPostingRepository = mock(JobPostingRepository.class);
        UserJobMatchRepository userJobMatchRepository = mock(UserJobMatchRepository.class);
        moduleRepository = mock(ModuleRepository.class);
        geminiClientService = mock(GeminiClientService.class);
        promptRegistry = mock(PromptRegistry.class);

        service = new CareerMatchingService(
                jobPostingRepository,
                userJobMatchRepository,
                moduleRepository,
                geminiClientService,
                promptRegistry
        );

        testUser = new User();
        testUser.setId(7L);
        testUser.setEmail("dev@example.com");

        when(jobPostingRepository.save(any(JobPosting.class))).thenAnswer(inv -> {
            JobPosting jp = inv.getArgument(0);
            jp.setId(10L);
            return jp;
        });
        when(userJobMatchRepository.save(any(UserJobMatch.class))).thenAnswer(inv -> {
            UserJobMatch ujm = inv.getArgument(0);
            ujm.setId(20L);
            return ujm;
        });
        when(promptRegistry.careerExtractSkills(anyString(), anyString())).thenReturn("prompt");
    }

    @Test
    void extractsSkillsFromGeminiResponseAndMatchesWordBoundaries() {
        Roadmap roadmap = new Roadmap();
        roadmap.setTitle("Backend Systems");

        Module m1 = new Module();
        m1.setId(1L);
        m1.setRoadmap(roadmap);
        m1.setTitle("Architecture & Core Algorithms");
        m1.setDescription("Design scalable services with RESTful APIs and PostgreSQL.");
        m1.setCompleted(true);

        when(moduleRepository.findByRoadmapUserId(7L)).thenReturn(List.of(m1));
        when(geminiClientService.generateContent("prompt"))
                .thenReturn("```json\n[\"REST APIs\", \"PostgreSQL\", \"Go\", \"R\"]\n```");

        CareerMatchingService.JobMatchRequest req = new CareerMatchingService.JobMatchRequest(
                "Backend Engineer",
                "Acme",
                "Looking for REST APIs, PostgreSQL, Go, and R skills.",
                null,
                null
        );

        CareerMatchingService.JobMatchResponse response = service.matchJob(testUser, req);

        assertThat(response.matchPercentage()).isEqualTo(50);
        assertThat(response.matchedSkills()).containsExactly("REST APIs", "PostgreSQL");
        assertThat(response.missingSkills()).containsExactly("Go", "R");
    }

    @Test
    void fallsBackToHeuristicsWhenGeminiIsUnavailable() {
        when(moduleRepository.findByRoadmapUserId(7L)).thenReturn(List.of());
        when(geminiClientService.generateContent("prompt"))
                .thenThrow(new AiServiceUnavailableException("503"));

        CareerMatchingService.JobMatchRequest req = new CareerMatchingService.JobMatchRequest(
                "ML Engineer",
                "AI Labs",
                "We use Python, PyTorch, Machine Learning, and Docker in production.",
                null,
                null
        );

        CareerMatchingService.JobMatchResponse response = service.matchJob(testUser, req);

        assertThat(response.missingSkills())
                .contains("Python", "PyTorch", "Machine Learning", "Docker");
        assertThat(response.matchPercentage()).isZero();
    }
}
