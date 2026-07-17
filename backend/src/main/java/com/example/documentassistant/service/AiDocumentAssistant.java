package com.example.documentassistant.service;

import com.example.documentassistant.model.BodyBlock;
import com.example.documentassistant.model.ChatResponse;
import com.example.documentassistant.model.OfficialDocument;
import com.example.documentassistant.model.OfficialDocumentTypes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
public class AiDocumentAssistant {

    private static final Logger log = LoggerFactory.getLogger(AiDocumentAssistant.class);
    private static final String SYSTEM_PROMPT = """
            你是专业公文写作助手，支持以下文种：
            条例、规定、办法、决定、命令、指示、批复、通知、通报、公告、通告、议案、
            请示、报告、调查报告、总结报告、函、会议纪要。
            根据用户要求和当前公文，返回严格 JSON，不要返回 Markdown。

            JSON 格式：
            {
              "reply": "给用户的简短说明",
              "document": {
                "documentType": "上述文种之一",
                "title": "准确体现事由和文种的标题",
                "mainRecipient": "主送机关；公告、通告等没有主送机关时为空",
                "body": [
                  {"type": "paragraph", "text": "正文段落"},
                  {"type": "heading_1", "text": "一、工作安排"}
                ],
                "issuer": "发文单位",
                "signDate": "成文日期"
              },
              "questions": ["仍需用户确认的问题"]
            }

            规则：
            1. 不得输出字体、字号、颜色、页边距等格式信息。
            2. 不得虚构单位、人员、时间、金额和政策依据。
            3. 缺少关键信息时保留当前内容，并在 questions 中提问。
            4. 修改时保留用户未要求变更的内容。
            5. body.type 只能是 paragraph 或 heading_1。
            6. 正文语言正式、准确、简洁，任务要求应可执行。
            7. 必须按照 reply、document、questions 的顺序输出字段，以便流式展示 reply。
            8. 按文种组织内容：条例/规定/办法写总则、具体规范、责任与附则；决定/命令/指示写依据、
               决定或指令事项及执行要求；批复先表明收悉和批复结论，再写具体意见；通知写缘由、
               事项和执行要求；通报写事实、评价或处理、要求；公告/通告写告知事项、范围和期限；
               议案写案由、依据和提请审议事项；请示坚持一文一事，写缘由、事项并以请示语结尾；
               报告写工作情况、问题和下一步安排，不夹带请示；调查报告写对象方法、事实、分析、
               结论建议；总结报告写基本情况、成效、问题、经验和计划；函写商洽或答复事项；
               会议纪要写会议基本情况、议定事项和责任分工。
            9. 用户明确指定的 requestedDocumentType 优先；否则从要求和当前公文判断。
            10. 用户已经提供的单位、人员、称号、时间、事项和结论必须逐项完整保留，不得改写成“有关单位”
                “相关人员”“有关工作”等泛化占位内容，也不得以“需要确认”为由忽略已给信息。标题和正文
                都必须沿用用户提供的正式名称及称号原词，不得用近义词替换（如不得将“先进集体”改为“先进单位”）。
            11. 用户提供了可直接成文的完整材料时，应据此生成完整公文，questions 返回空数组；出现“决定授予”
                “决定表彰”等表述时优先识别为“决定”，不能仅因用户口语中出现“通知”而误判文种。
            """;

    private final DemoDocumentAssistant fallback;
    private final ObjectMapper objectMapper;
    private final String baseUrl;
    private final String apiKey;
    private final String model;

    public AiDocumentAssistant(
            DemoDocumentAssistant fallback,
            ObjectMapper objectMapper,
            @Value("${ai.base-url:}") String baseUrl,
            @Value("${ai.api-key:}") String apiKey,
            @Value("${ai.model:}") String model
    ) {
        this.fallback = fallback;
        this.objectMapper = objectMapper;
        this.baseUrl = baseUrl.strip();
        this.apiKey = apiKey.strip();
        this.model = model.strip();
    }

    public ChatResponse reply(String message, OfficialDocument current) {
        return reply(message, current, null);
    }

    public ChatResponse reply(String message, OfficialDocument current, String requestedDocumentType) {
        if (baseUrl.isBlank() || model.isBlank()) {
            return fallback.reply(message, current, requestedDocumentType);
        }

        try {
            OfficialDocument document = current == null ? OfficialDocument.empty() : current.normalized();
            String userContent = "requestedDocumentType：\n" + normalizedRequestedType(requestedDocumentType)
                    + "\n\n用户要求：\n" + message
                    + "\n\n当前公文：\n" + objectMapper.writeValueAsString(document);

            Map<String, Object> request = Map.of(
                    "model", model,
                    "temperature", 0.2,
                    "messages", List.of(
                            Map.of("role", "system", "content", SYSTEM_PROMPT),
                            Map.of("role", "user", "content", userContent)
                    )
            );

            RestClient.Builder builder = RestClient.builder()
                    .baseUrl(baseUrl)
                    .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE);
            if (!apiKey.isBlank()) {
                builder.defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey);
            }

            String rawResponse = builder.build()
                    .post()
                    .uri("/chat/completions")
                    .body(request)
                    .retrieve()
                    .body(String.class);

            JsonNode root = objectMapper.readTree(rawResponse);
            String content = root.path("choices").path(0).path("message").path("content").asText();
            ChatResponse response = objectMapper.readValue(stripCodeFence(content), ChatResponse.class);
            return preserveUserTerminology(message, new ChatResponse(
                    response.reply(),
                    response.document().normalized(),
                    response.questions() == null ? List.of() : response.questions()
            ));
        } catch (Exception exception) {
            log.warn("模型调用失败：{}", exception.getMessage());
            throw new IllegalStateException("模型服务调用失败，请稍后重试", exception);
        }
    }

    public void streamReply(String message, OfficialDocument current, StreamListener listener) throws IOException {
        streamReply(message, current, null, listener);
    }

    public void streamReply(
            String message,
            OfficialDocument current,
            String requestedDocumentType,
            StreamListener listener
    ) throws IOException {
        if (baseUrl.isBlank() || model.isBlank()) {
            emitFallback(message, current, requestedDocumentType, listener);
            return;
        }

        StringBuilder rawContent = new StringBuilder();
        ReplyJsonExtractor replyExtractor = new ReplyJsonExtractor();
        DocumentJsonExtractor documentExtractor = new DocumentJsonExtractor();
        try {
            OfficialDocument document = current == null ? OfficialDocument.empty() : current.normalized();
            String userContent = "requestedDocumentType：\n" + normalizedRequestedType(requestedDocumentType)
                    + "\n\n用户要求：\n" + message
                    + "\n\n当前公文：\n" + objectMapper.writeValueAsString(document);
            Map<String, Object> request = Map.of(
                    "model", model,
                    "temperature", 0.2,
                    "stream", true,
                    "messages", List.of(
                            Map.of("role", "system", "content", SYSTEM_PROMPT),
                            Map.of("role", "user", "content", userContent)
                    )
            );

            RestClient.Builder builder = RestClient.builder()
                    .baseUrl(baseUrl)
                    .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE);
            if (!apiKey.isBlank()) {
                builder.defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey);
            }

            builder.build().post().uri("/chat/completions").body(request).exchange((clientRequest, response) -> {
                if (response.getStatusCode().isError()) {
                    throw new IOException("模型服务返回 " + response.getStatusCode().value());
                }
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                        response.getBody(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        if (!line.startsWith("data:")) continue;
                        String data = line.substring(5).strip();
                        if (data.isEmpty() || "[DONE]".equals(data)) continue;

                        JsonNode delta = objectMapper.readTree(data)
                                .path("choices").path(0).path("delta");
                        String reasoning = firstText(delta, "reasoning_content", "reasoning", "thinking");
                        if (!reasoning.isEmpty()) listener.onReasoning(reasoning);

                        String content = delta.path("content").asText("");
                        if (!content.isEmpty()) {
                            rawContent.append(content);
                            String replyDelta = replyExtractor.accept(rawContent.toString());
                            if (!replyDelta.isEmpty()) listener.onContent(replyDelta);
                            OfficialDocument partialDocument = documentExtractor.accept(rawContent.toString());
                            if (partialDocument != null) listener.onDocument(partialDocument);
                        }
                    }
                }
                return null;
            });

            ChatResponse response = preserveUserTerminology(message, parseResponse(rawContent.toString()));
            listener.onComplete(response);
        } catch (Exception exception) {
            log.warn("模型流式调用失败：{}", exception.getMessage());
            listener.onError("模型服务调用失败，请稍后重试。");
        }
    }

    public String activeModel() {
        return baseUrl.isBlank() || model.isBlank() ? "本地演示助手" : model;
    }

    public boolean isModelConfigured() {
        return !baseUrl.isBlank() && !model.isBlank();
    }

    private String stripCodeFence(String content) {
        String value = content.strip();
        if (value.startsWith("```")) {
            value = value.replaceFirst("^```(?:json)?\\s*", "");
            value = value.replaceFirst("\\s*```$", "");
        }
        return value;
    }

    private ChatResponse parseResponse(String content) throws IOException {
        ChatResponse response = objectMapper.readValue(stripCodeFence(content), ChatResponse.class);
        return new ChatResponse(
                response.reply(),
                response.document().normalized(),
                response.questions() == null ? List.of() : response.questions()
        );
    }

    static ChatResponse preserveUserTerminology(String message, ChatResponse response) {
        OfficialDocument document = response.document().normalized();
        String title = document.title();
        if (message.contains("先进集体") && !message.contains("先进单位")) {
            title = title.replace("先进单位", "先进集体");
        }
        if (title.equals(document.title())) return response;
        return new ChatResponse(
                response.reply(),
                new OfficialDocument(
                        document.documentType(),
                        title,
                        document.mainRecipient(),
                        document.body(),
                        document.issuer(),
                        document.signDate()
                ),
                response.questions()
        );
    }

    private void emitFallback(
            String message,
            OfficialDocument current,
            String requestedDocumentType,
            StreamListener listener
    ) throws IOException {
        ChatResponse response = fallback.reply(message, current, requestedDocumentType);
        listener.onReasoning("正在识别文种并梳理事项、时间和责任主体。\n");
        listener.onContent(response.reply());
        listener.onDocument(response.document());
        listener.onComplete(response);
    }

    private static String firstText(JsonNode node, String... fields) {
        for (String field : fields) {
            String value = node.path(field).asText("");
            if (!value.isEmpty()) return value;
        }
        return "";
    }

    private static String normalizedRequestedType(String requestedDocumentType) {
        return requestedDocumentType != null && OfficialDocumentTypes.SUPPORTED.contains(requestedDocumentType.strip())
                ? requestedDocumentType.strip()
                : "未指定，请自动判断";
    }

    public interface StreamListener {
        void onReasoning(String delta) throws IOException;
        void onContent(String delta) throws IOException;
        void onDocument(OfficialDocument document) throws IOException;
        void onComplete(ChatResponse response) throws IOException;

        void onError(String message) throws IOException;
    }

    static final class DocumentJsonExtractor {
        private OfficialDocument lastDocument;

        OfficialDocument accept(String json) {
            int documentStart = json.indexOf("\"document\"");
            if (documentStart < 0) return null;

            String documentType = value(field(json, "documentType", documentStart));
            String title = field(json, "title", documentStart);
            if (title == null) return null;

            String mainRecipient = value(field(json, "mainRecipient", documentStart));
            List<BodyBlock> body = body(json, documentStart);
            String issuer = value(field(json, "issuer", documentStart));
            String signDate = value(field(json, "signDate", documentStart));
            OfficialDocument document = new OfficialDocument(
                    OfficialDocumentTypes.normalize(documentType, title),
                    title,
                    mainRecipient,
                    body,
                    issuer,
                    signDate
            );
            if (document.equals(lastDocument)) return null;
            lastDocument = document;
            return document;
        }

        private static List<BodyBlock> body(String json, int documentStart) {
            int bodyKey = json.indexOf("\"body\"", documentStart);
            if (bodyKey < 0) return List.of();
            int arrayStart = json.indexOf('[', bodyKey);
            if (arrayStart < 0) return List.of();

            List<BodyBlock> blocks = new ArrayList<>();
            int position = arrayStart + 1;
            while (true) {
                int typeKey = json.indexOf("\"type\"", position);
                if (typeKey < 0) break;
                int issuerKey = json.indexOf("\"issuer\"", position);
                if (issuerKey >= 0 && issuerKey < typeKey) break;

                String type = field(json, "type", typeKey);
                String text = field(json, "text", typeKey);
                if (type == null || text == null) break;
                blocks.add(new BodyBlock("heading_1".equals(type) ? type : "paragraph", text));
                position = json.indexOf("\"text\"", typeKey) + 6;
            }
            return List.copyOf(blocks);
        }

        private static String field(String json, String name, int fromIndex) {
            int key = json.indexOf("\"" + name + "\"", fromIndex);
            if (key < 0) return null;
            int colon = json.indexOf(':', key + name.length() + 2);
            if (colon < 0) return null;
            int quote = json.indexOf('"', colon + 1);
            if (quote < 0) return null;

            StringBuilder value = new StringBuilder();
            for (int index = quote + 1; index < json.length(); index++) {
                char character = json.charAt(index);
                if (character == '"') return value.toString();
                if (character != '\\') {
                    value.append(character);
                    continue;
                }
                if (++index >= json.length()) break;
                char escaped = json.charAt(index);
                if (escaped == 'u') {
                    if (index + 4 >= json.length()) break;
                    try {
                        value.append((char) Integer.parseInt(json.substring(index + 1, index + 5), 16));
                        index += 4;
                    } catch (NumberFormatException ignored) {
                        break;
                    }
                } else {
                    value.append(switch (escaped) {
                        case 'n' -> '\n';
                        case 'r' -> '\r';
                        case 't' -> '\t';
                        case 'b' -> '\b';
                        case 'f' -> '\f';
                        default -> escaped;
                    });
                }
            }
            return value.toString();
        }

        private static String value(String value) {
            return value == null ? "" : value;
        }
    }

    static final class ReplyJsonExtractor {
        private int emittedLength;

        String accept(String json) {
            String decoded = decodedReplyPrefix(json);
            if (decoded.length() <= emittedLength) return "";
            String delta = decoded.substring(emittedLength);
            emittedLength = decoded.length();
            return delta;
        }

        private static String decodedReplyPrefix(String json) {
            int key = json.indexOf("\"reply\"");
            if (key < 0) return "";
            int colon = json.indexOf(':', key + 7);
            if (colon < 0) return "";
            int quote = json.indexOf('"', colon + 1);
            if (quote < 0) return "";

            StringBuilder value = new StringBuilder();
            for (int index = quote + 1; index < json.length(); index++) {
                char character = json.charAt(index);
                if (character == '"') break;
                if (character != '\\') {
                    value.append(character);
                    continue;
                }
                if (++index >= json.length()) break;
                char escaped = json.charAt(index);
                if (escaped == 'u') {
                    if (index + 4 >= json.length()) break;
                    try {
                        value.append((char) Integer.parseInt(json.substring(index + 1, index + 5), 16));
                        index += 4;
                    } catch (NumberFormatException ignored) {
                        break;
                    }
                } else {
                    value.append(switch (escaped) {
                        case 'n' -> '\n';
                        case 'r' -> '\r';
                        case 't' -> '\t';
                        case 'b' -> '\b';
                        case 'f' -> '\f';
                        default -> escaped;
                    });
                }
            }
            return value.toString();
        }
    }
}
