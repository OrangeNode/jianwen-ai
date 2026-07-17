package com.example.documentassistant.controller;

import com.example.documentassistant.model.ChatRequest;
import com.example.documentassistant.model.ChatResponse;
import com.example.documentassistant.model.OfficialDocument;
import com.example.documentassistant.service.AiDocumentAssistant;
import com.example.documentassistant.service.DocxGenerator;
import jakarta.validation.Valid;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.io.BufferedWriter;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import tools.jackson.databind.ObjectMapper;

@RestController
@RequestMapping("/api")
@CrossOrigin(origins = {"http://localhost:5173", "http://127.0.0.1:5173"})
public class DocumentController {

    private static final MediaType DOCX_MEDIA_TYPE = MediaType.parseMediaType(
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    );
    private static final MediaType SSE_MEDIA_TYPE =
            MediaType.parseMediaType("text/event-stream;charset=UTF-8");

    private final AiDocumentAssistant assistant;
    private final DocxGenerator docxGenerator;
    private final ObjectMapper objectMapper;

    public DocumentController(AiDocumentAssistant assistant, DocxGenerator docxGenerator, ObjectMapper objectMapper) {
        this.assistant = assistant;
        this.docxGenerator = docxGenerator;
        this.objectMapper = objectMapper;
    }

    @GetMapping("/status")
    public Map<String, String> status() {
        return Map.of(
                "model", assistant.activeModel(),
                "streamProtocol", "sse-v1",
                "assistantMode", assistant.isModelConfigured() ? "model" : "fallback"
        );
    }

    @PostMapping("/chat")
    public ChatResponse chat(@Valid @RequestBody ChatRequest request) {
        return assistant.reply(request.message(), request.currentDocument(), request.requestedDocumentType());
    }

    @PostMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<StreamingResponseBody> chatStream(@Valid @RequestBody ChatRequest request) {
        StreamingResponseBody stream = outputStream -> {
            BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(outputStream, StandardCharsets.UTF_8));
            writer.write(": connected\n\n");
            writer.flush();
            assistant.streamReply(
                    request.message(),
                    request.currentDocument(),
                    request.requestedDocumentType(),
                    new AiDocumentAssistant.StreamListener() {
                @Override
                public void onReasoning(String delta) throws java.io.IOException {
                    writeEvent(writer, "reasoning", Map.of("delta", delta));
                }

                @Override
                public void onContent(String delta) throws java.io.IOException {
                    writeEvent(writer, "content", Map.of("delta", delta));
                }

                @Override
                public void onDocument(OfficialDocument document) throws java.io.IOException {
                    writeEvent(writer, "document", Map.of("document", document));
                }

                @Override
                public void onComplete(ChatResponse response) throws java.io.IOException {
                    writeEvent(writer, "complete", Map.of("response", response));
                }

                @Override
                public void onError(String message) throws java.io.IOException {
                    writeEvent(writer, "error", Map.of("message", message));
                }
                    });
        };
        return ResponseEntity.ok()
                .contentType(SSE_MEDIA_TYPE)
                .header(HttpHeaders.CACHE_CONTROL, "no-cache")
                .header("X-Accel-Buffering", "no")
                .body(stream);
    }

    @PostMapping("/documents/download")
    public ResponseEntity<byte[]> download(@Valid @RequestBody OfficialDocument document) {
        byte[] content = docxGenerator.generate(document);
        ContentDisposition disposition = ContentDisposition.attachment()
                .filename(safeFilename(document.title()) + ".docx", StandardCharsets.UTF_8)
                .build();

        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .contentType(DOCX_MEDIA_TYPE)
                .contentLength(content.length)
                .body(content);
    }

    private String safeFilename(String title) {
        String value = title == null || title.isBlank() ? "公文" : title;
        return value.replaceAll("[\\\\/:*?\"<>|]", "_");
    }

    void writeEvent(BufferedWriter writer, String event, Object data) throws java.io.IOException {
        writer.write("event: ");
        writer.write(event);
        writer.newLine();
        writer.write("data: ");
        writer.write(objectMapper.writeValueAsString(data));
        writer.newLine();
        writer.newLine();
        writer.flush();
    }
}
