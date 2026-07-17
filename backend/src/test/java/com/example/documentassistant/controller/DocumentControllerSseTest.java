package com.example.documentassistant.controller;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.io.BufferedWriter;
import java.io.ByteArrayOutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DocumentControllerSseTest {

    @Test
    void statusDeclaresTheSseProtocol() {
        var assistant = mock(com.example.documentassistant.service.AiDocumentAssistant.class);
        when(assistant.activeModel()).thenReturn("test-model");
        when(assistant.isModelConfigured()).thenReturn(true);
        var controller = new DocumentController(assistant, null, new ObjectMapper());

        assertThat(controller.status())
                .containsEntry("model", "test-model")
                .containsEntry("streamProtocol", "sse-v1")
                .containsEntry("assistantMode", "model");
    }

    @Test
    void writesACompleteSseFrameAndFlushesIt() throws Exception {
        var output = new ByteArrayOutputStream();
        var writer = new BufferedWriter(new OutputStreamWriter(output, StandardCharsets.UTF_8));
        var controller = new DocumentController(null, null, new ObjectMapper());

        controller.writeEvent(writer, "content", Map.of("delta", "第一段\n第二段"));

        assertThat(output.toString(StandardCharsets.UTF_8).replace("\r\n", "\n"))
                .isEqualTo("event: content\n"
                        + "data: {\"delta\":\"第一段\\n第二段\"}\n\n");
    }
}
