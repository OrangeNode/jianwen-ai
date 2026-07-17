package com.example.documentassistant.model;

import jakarta.validation.constraints.NotBlank;

public record ChatRequest(
        @NotBlank String message,
        OfficialDocument currentDocument,
        String requestedDocumentType
) {
}
