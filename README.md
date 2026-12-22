# Chat with your PDFs, in Java

[![build](https://github.com/PrashantCh10/chat-with-pdfs-spring-ai/actions/workflows/build.yml/badge.svg)](https://github.com/PrashantCh10/chat-with-pdfs-spring-ai/actions/workflows/build.yml)
![Java 21+](https://img.shields.io/badge/Java-21%2B-blue) ![Spring AI 2.1](https://img.shields.io/badge/Spring%20AI-2.1-brightgreen) ![License](https://img.shields.io/badge/license-Apache--2.0-lightgrey)

▶ **Watch first:** [RAG Explained Visually (and Built in Java)](https://www.youtube.com/watch?v=T7VjubYYJGQ) · code: [rag-spring-ai-demo](https://github.com/PrashantCh10/rag-spring-ai-demo)

The demo app from video #2 on the **Brew & Bit** channel. Upload PDF files, ask questions about them,
and every answer tells you **which file and which page** it came from.

It builds on the app from video #1 (*RAG Explained Visually*). Everything still runs on your own laptop, for free,
and your documents never leave your machine.

## What you need
- **Java 21** or newer
- **Docker** (Docker Desktop on Windows/macOS, or Docker Engine on Linux)
- About **8 GB of free RAM** and **6 GB of disk** for the two AI models

## Run it
```bash
./mvnw spring-boot:run          # Windows: mvnw.cmd spring-boot:run
```
Spring Boot starts **PostgreSQL + pgvector** and **Ollama** for you from `compose.yaml`.
The first start downloads two models (about 5 GB), so it can take a few minutes.

Then open **http://localhost:8080**, upload a PDF and ask a question. Or use the terminal:
```bash
# Upload the sample PDFs (a fictional espresso machine manual and its care plan)
curl -F "file=@samples/barista-one-manual.pdf" http://localhost:8080/documents
curl -F "file=@samples/care-plan.pdf" http://localhost:8080/documents

# Ask - the answer comes with the page it was found on
curl -G http://localhost:8080/ask --data-urlencode "question=My machine shows E04. What should I do?"
# {"answer":"Run a descaling cycle now ...","sources":[{"file":"barista-one-manual.pdf","page":6}]}

# Ask about one file only
curl -G http://localhost:8080/ask --data-urlencode "question=What does the care plan include?" --data-urlencode "file=care-plan.pdf"
```
Check everything at once with `./smoke-test.sh` while the app is running.

## How it works
| Step | Where |
|---|---|
| Read a PDF page by page, keeping the page number and file name | `PagePdfDocumentReader` in `PdfIngestor.java` |
| Ignore the header and footer that repeat on every page | `withPageTopMargin` / `withPageBottomMargin` |
| Squeeze the long runs of spaces that PDF text comes with | `tidy()` in `PdfIngestor.java` |
| Split long pages, embed and store the chunks | `TokenTextSplitter` + `vectorStore.add()` |
| Upload the same file again without making duplicates | `remove()` before `add()` |
| Refuse scanned PDFs that have no text | `NoTextException` |
| Find the best chunks, answer, and show the best pages as sources | `QuestionAnswerAdvisor` in `ChatController.java` |
| Ask about one file only | the `file` parameter → `FILTER_EXPRESSION` |

## Endpoints
| Method | Path | What it does |
|---|---|---|
| `POST` | `/documents` | Upload a PDF (form field `file`). Uploading the same name again replaces it. |
| `GET` | `/documents` | List the uploaded files |
| `DELETE` | `/documents/{file}` | Remove a file |
| `GET` | `/ask?question=...&file=...` | Ask about all files, or only about `file` |

## Versions (tested 20 Dec 2026)
Spring Boot 4.2.0 · Spring AI 2.1.0 · `pgvector/pgvector:pg17` · Ollama 0.40.17 · `qwen2.5:7b` · `nomic-embed-text`

## Notes
- **Scanned PDFs** are only pictures of text, so there is nothing to read. Run OCR on them first
  (for example with `ocrmypdf`), then upload the result.
- The margins (45 points, about 1.6 cm) suit the sample PDFs. Check them for your own files: a margin that is too
  big cuts real text.
- The database password in `compose.yaml` is for this local demo only. Never reuse it, and don't put this app on the
  internet as it is: it has no login.
- Steamline Coffee Co. and its documents are fictional.

## Found a problem?
Open an [issue](https://github.com/PrashantCh10/chat-with-pdfs-spring-ai/issues). For security problems, see [SECURITY.md](SECURITY.md).

## License
[Apache-2.0](LICENSE). Steamline Coffee Co., its manual, care plan and receipt are fictional.
