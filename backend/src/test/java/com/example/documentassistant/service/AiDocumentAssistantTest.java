package com.example.documentassistant.service;

import com.example.documentassistant.model.ChatResponse;
import com.example.documentassistant.model.OfficialDocument;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

class AiDocumentAssistantTest {

    private final AiDocumentAssistant.DocumentJsonExtractor extractor =
            new AiDocumentAssistant.DocumentJsonExtractor();

    @Test
    void extractsDocumentWhileJsonIsStillStreaming() {
        var title = extractor.accept("""
                {"reply":"好的","document":{"title":"关于开展安全检""");

        assertThat(title).isNotNull();
        assertThat(title.title()).isEqualTo("关于开展安全检");
        assertThat(title.body()).isEmpty();

        var body = extractor.accept("""
                {"reply":"好的","document":{"title":"关于开展安全检查的通知","mainRecipient":"各部门",
                "body":[{"type":"heading_1","text":"一、检查时间"},{"type":"paragraph","text":"请各部门认真组""");

        assertThat(body).isNotNull();
        assertThat(body.title()).isEqualTo("关于开展安全检查的通知");
        assertThat(body.mainRecipient()).isEqualTo("各部门");
        assertThat(body.body()).extracting("type", "text")
                .containsExactly(
                        tuple("heading_1", "一、检查时间"),
                        tuple("paragraph", "请各部门认真组")
                );
        assertThat(body.issuer()).isEmpty();
    }

    @Test
    void emitsOnlyWhenThePartialDocumentChanges() {
        String partial = """
                {"document":{"title":"通知""";

        assertThat(extractor.accept(partial)).isNotNull();
        assertThat(extractor.accept(partial)).isNull();
    }

    @Test
    void extractsDocumentTypeWhileJsonIsStreaming() {
        var document = extractor.accept("""
                {"document":{"documentType":"调查报告","title":"安全生产事故调查报告\"""");

        assertThat(document).isNotNull();
        assertThat(document.documentType()).isEqualTo("调查报告");
    }

    @Test
    void preservesAdvancedCollectiveTerminologyFromUserSourceInTitle() {
        var response = new ChatResponse(
                "已生成",
                new OfficialDocument("决定", "关于表彰先进单位和先进个人的决定", "", List.of(), "", ""),
                List.of()
        );

        var corrected = AiDocumentAssistant.preserveUserTerminology(
                "授予有关单位“数字政府建设先进集体”称号",
                response
        );

        assertThat(corrected.document().title()).isEqualTo("关于表彰先进集体和先进个人的决定");
    }
}
