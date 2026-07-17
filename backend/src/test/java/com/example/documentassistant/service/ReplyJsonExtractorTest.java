package com.example.documentassistant.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ReplyJsonExtractorTest {

    @Test
    void extractsOnlyNewReplyTextFromPartialJson() {
        var extractor = new AiDocumentAssistant.ReplyJsonExtractor();

        assertThat(extractor.accept("{\"reply\":\"正在生")).isEqualTo("正在生");
        assertThat(extractor.accept("{\"reply\":\"正在生成\\n通知\",\"document\":"))
                .isEqualTo("成\n通知");
        assertThat(extractor.accept("{\"reply\":\"正在生成\\n通知\",\"document\":{}")).isEmpty();
    }
}
