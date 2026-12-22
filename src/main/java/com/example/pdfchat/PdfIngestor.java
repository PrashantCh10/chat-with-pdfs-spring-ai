package com.example.pdfchat;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.reader.pdf.PagePdfDocumentReader;
import org.springframework.ai.reader.pdf.config.PdfDocumentReaderConfig;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.core.io.Resource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Phase 1 - indexing a PDF: read it page by page, split long pages, embed and store the chunks.
 * Every chunk keeps the file name and the page number, so answers can say where they came from.
 */
@Service
class PdfIngestor {

    private static final Logger log = LoggerFactory.getLogger(PdfIngestor.class);

    record Indexed(String file, int pages, int chunks) {}

    static class NoTextException extends RuntimeException {
        NoTextException(String file) {
            super(file + " has no text we can read. It is probably a scanned PDF (only pictures). Run OCR on it first.");
        }
    }

    private final VectorStore vectorStore;
    private final JdbcTemplate jdbc;

    // Every page of a PDF often repeats the same header and footer. Repeated lines add noise to every chunk,
    // so we ignore the top and bottom margin of each page (in PDF points: 72 points = 1 inch).
    private final PdfDocumentReaderConfig config = PdfDocumentReaderConfig.builder()
            .withPageTopMargin(45)                           // "Steamline Barista One · User manual"
            .withPageBottomMargin(45)                        // "Page 6 of 8 ..."
            .withPagesPerDocument(1)                         // one document per page -> we keep the page number
            .build();

    private final TokenTextSplitter splitter = TokenTextSplitter.builder()
            .withChunkSize(350)                              // about one section of a manual
            .build();

    PdfIngestor(VectorStore vectorStore, JdbcTemplate jdbc) {
        this.vectorStore = vectorStore;
        this.jdbc = jdbc;
    }

    Indexed index(String fileName, Resource pdf) {
        List<Document> pages = new PagePdfDocumentReader(pdf, config).get().stream()
                .filter(p -> p.getText() != null && !p.getText().isBlank())
                .map(p -> new Document(tidy(p.getText()), p.getMetadata()))
                .toList();
        if (pages.isEmpty()) {
            throw new NoTextException(fileName);
        }
        pages.forEach(p -> p.getMetadata().put(PagePdfDocumentReader.METADATA_FILE_NAME, fileName));

        List<Document> chunks = splitter.apply(pages);      // the page number is copied into every chunk

        // Uploading the same file again replaces its old chunks instead of adding duplicates
        remove(fileName);
        vectorStore.add(chunks);

        log.info("Indexed {}: {} pages, {} chunks", fileName, pages.size(), chunks.size());
        return new Indexed(fileName, pages.size(), chunks.size());
    }

    /** PDF text keeps the page layout as long runs of spaces. They cost tokens and add nothing, so squeeze them. */
    private static String tidy(String text) {
        return text.replaceAll("[ \\t]+", " ").replaceAll("( ?\\n ?)+", "\n").strip();
    }

    void remove(String fileName) {
        vectorStore.delete("file_name == '" + fileName.replace("'", "\\'") + "'");
    }

    List<String> files() {
        return jdbc.queryForList(
                "select distinct metadata->>'file_name' from vector_store order by 1", String.class);
    }
}
