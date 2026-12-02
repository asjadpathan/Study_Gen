package com.asjad.studygen.service;

import com.asjad.studygen.dto.document.DocumentDetailResponse;
import com.asjad.studygen.entity.UploadedDocument;
import com.asjad.studygen.entity.User;
import com.asjad.studygen.repository.ModuleRepository;
import com.asjad.studygen.repository.RoadmapRepository;
import com.asjad.studygen.repository.UploadedDocumentRepository;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DocumentProcessingServiceTest {

    private UploadedDocumentRepository documentRepository;
    private UserActivityService userActivityService;
    private DocumentProcessingService service;
    private User testUser;

    @BeforeEach
    void setUp() {
        documentRepository = mock(UploadedDocumentRepository.class);
        RoadmapRepository roadmapRepository = mock(RoadmapRepository.class);
        ModuleRepository moduleRepository = mock(ModuleRepository.class);
        userActivityService = mock(UserActivityService.class);
        service = new DocumentProcessingService(
                documentRepository,
                roadmapRepository,
                moduleRepository,
                userActivityService
        );

        testUser = new User();
        testUser.setId(1L);
        testUser.setEmail("student@example.com");

        when(documentRepository.save(any(UploadedDocument.class))).thenAnswer(invocation -> {
            UploadedDocument doc = invocation.getArgument(0);
            doc.setId(42L);
            return doc;
        });
    }

    @Test
    void extractsReadableTextFromPdfWithoutNullBytes() throws Exception {
        byte[] pdfBytes;
        try (PDDocument pdf = new PDDocument(); ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            PDPage page = new PDPage();
            pdf.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(pdf, page)) {
                cs.beginText();
                cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                cs.newLineAtOffset(50, 700);
                cs.showText("Unit 1 Introduction to Machine Learning");
                cs.endText();
            }
            pdf.save(baos);
            pdfBytes = baos.toByteArray();
        }

        MockMultipartFile file = new MockMultipartFile(
                "file",
                "Unit_1__Introduction_to_Machine_learning___(1)[1].pdf",
                "application/pdf",
                pdfBytes
        );

        DocumentDetailResponse response = service.processAndStoreDocument(testUser, file, null);

        ArgumentCaptor<UploadedDocument> captor = ArgumentCaptor.forClass(UploadedDocument.class);
        verify(documentRepository).save(captor.capture());

        UploadedDocument saved = captor.getValue();
        assertThat(response.id()).isEqualTo(42L);
        assertThat(saved.getChunks()).isNotEmpty();
        assertThat(saved.getChunks().get(0).getContentText())
                .contains("Unit 1 Introduction to Machine Learning")
                .doesNotContain("\u0000");
    }

    @Test
    void stripsNullBytesAndControlCharactersFromTextAndBrokenPdf() {
        byte[] rawWithNulls = "%PDF-1.5\u0000\u0001\u0002binary\u0000stream".getBytes(StandardCharsets.UTF_8);
        MockMultipartFile brokenPdf = new MockMultipartFile(
                "file",
                "broken\u0000.pdf",
                "application/pdf",
                rawWithNulls
        );

        service.processAndStoreDocument(testUser, brokenPdf, null);

        ArgumentCaptor<UploadedDocument> captor = ArgumentCaptor.forClass(UploadedDocument.class);
        verify(documentRepository).save(captor.capture());

        UploadedDocument saved = captor.getValue();
        assertThat(saved.getFilename()).isEqualTo("broken.pdf");
        assertThat(saved.getChunks()).isNotEmpty();
        saved.getChunks().forEach(chunk ->
                assertThat(chunk.getContentText()).doesNotContain("\u0000")
        );
    }

    @Test
    void extractsParagraphsFromDocxArchive() throws Exception {
        byte[] docxBytes;
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream();
             ZipOutputStream zos = new ZipOutputStream(baos)) {
            zos.putNextEntry(new ZipEntry("word/document.xml"));
            String xml = """
                    <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                    <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                      <w:body>
                        <w:p><w:r><w:t>Supervised Learning Overview</w:t></w:r></w:p>
                        <w:p><w:r><w:t>Linear Regression and Gradient Descent</w:t></w:r></w:p>
                      </w:body>
                    </w:document>
                    """;
            zos.write(xml.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
            zos.finish();
            docxBytes = baos.toByteArray();
        }

        MockMultipartFile docxFile = new MockMultipartFile(
                "file",
                "notes.docx",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                docxBytes
        );

        service.processAndStoreDocument(testUser, docxFile, null);

        ArgumentCaptor<UploadedDocument> captor = ArgumentCaptor.forClass(UploadedDocument.class);
        verify(documentRepository).save(captor.capture());

        UploadedDocument saved = captor.getValue();
        assertThat(saved.getChunks()).hasSize(1);
        assertThat(saved.getChunks().get(0).getContentText())
                .contains("Supervised Learning Overview")
                .contains("Linear Regression and Gradient Descent")
                .doesNotContain("\u0000");
    }
}
