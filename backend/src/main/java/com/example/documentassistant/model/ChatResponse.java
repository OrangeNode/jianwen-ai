package com.example.documentassistant.model;

import java.util.List;

public record ChatResponse(
        String reply,
        OfficialDocument document,
        List<String> questions
) {
}
