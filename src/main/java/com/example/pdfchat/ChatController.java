package com.example.pdfchat;

import java.io.IOException;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.SimpleLoggerAdvisor;
import org.springframework.ai.chat.client.advisor.vectorstore.QuestionAnswerAdvisor;
import org.springframework.ai.document.Document;
import org.springframework.ai.reader.pdf.PagePdfDocumentReader;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * Upload PDFs, then ask questions about them. Every answer says which file and page it came from.
 */
@RestController
class ChatController {

    record Source(String file, int page) {}

    record Answer(String answer, List<Source> sources) {}

    private static final String DONT_KNOW = "I couldn't find that in your documents.";

    private final ChatClient chatClient;
    private final VectorStore vectorStore;
    private final PdfIngestor ingestor;
    private final SearchRequest search = SearchRequest.builder()
            .topK(4)                  // up to 4 chunks
            .similarityThreshold(0.5) // ignore weak matches
            .build();

    ChatController(ChatClient.Builder builder, VectorStore vectorStore, PdfIngestor ingestor) {
        this.vectorStore = vectorStore;
        this.ingestor = ingestor;
        this.chatClient = builder
                .defaultSystem("""
                        You answer questions about the user's documents.
                        Answer in two or three short sentences.
                        """)
                .defaultAdvisors(
                        QuestionAnswerAdvisor.builder(vectorStore).searchRequest(search).build(),
                        new SimpleLoggerAdvisor()) // logs the full prompt the model receives
                .build();
    }

    // ---------- documents ----------

    @PostMapping("/documents")
    PdfIngestor.Indexed upload(@RequestParam MultipartFile file) throws IOException {
        String name = Objects.requireNonNullElse(file.getOriginalFilename(), "upload.pdf");
        var pdf = new ByteArrayResource(file.getBytes()) {
            @Override
            public String getFilename() {
                return name;
            }
        };
        return ingestor.index(name, pdf);
    }

    @GetMapping("/documents")
    List<String> documents() {
        return ingestor.files();
    }

    @DeleteMapping("/documents/{file}")
    void delete(@PathVariable String file) {
        ingestor.remove(file);
    }

    // ---------- questions ----------

    /** Ask about all documents, or only about one file with ?file=care-plan.pdf */
    @GetMapping("/ask")
    Answer ask(@RequestParam String question, @RequestParam(required = false) String file) {
        String filter = file == null ? null : "file_name == '" + file.replace("'", "\\'") + "'";

        // If no part of the documents matches, don't let the model guess
        var check = SearchRequest.from(search).query(question);
        if (filter != null) {
            check.filterExpression(filter);
        }
        if (vectorStore.similaritySearch(check.build()).isEmpty()) {
            return new Answer(DONT_KNOW, List.of());
        }

        var response = chatClient.prompt()
                .user(question)
                .advisors(a -> {
                    if (filter != null) {
                        a.param(QuestionAnswerAdvisor.FILTER_EXPRESSION, filter);
                    }
                })
                .call()
                .chatClientResponse();
        String answer = Objects.requireNonNull(response.chatResponse()).getResult().getOutput().getText();

        @SuppressWarnings("unchecked")
        var retrieved = (List<Document>) response.context().getOrDefault(QuestionAnswerAdvisor.RETRIEVED_DOCUMENTS, List.of());
        // The model reads all retrieved chunks, but we show only the clearly best pages as sources:
        // the top match, plus any page that scored almost as well
        double best = retrieved.stream().mapToDouble(d -> d.getScore() == null ? 0 : d.getScore()).max().orElse(0);
        var sources = retrieved.stream()
                .filter(doc -> doc.getScore() == null || doc.getScore() >= best - 0.05)
                .map(doc -> new Source(
                        String.valueOf(doc.getMetadata().get(PagePdfDocumentReader.METADATA_FILE_NAME)),
                        ((Number) doc.getMetadata().get(PagePdfDocumentReader.METADATA_START_PAGE_NUMBER)).intValue()))
                .distinct()
                .sorted(Comparator.comparing(Source::file).thenComparingInt(Source::page))
                .toList();

        return new Answer(answer, sources);
    }

    @ExceptionHandler(PdfIngestor.NoTextException.class)
    ResponseEntity<String> noText(PdfIngestor.NoTextException e) {
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).body(e.getMessage());
    }
}
