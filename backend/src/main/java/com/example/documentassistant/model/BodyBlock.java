package com.example.documentassistant.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record BodyBlock(
        @Pattern(regexp = "paragraph|heading_1") String type,
        @NotBlank String text,
        String html
) {
    public BodyBlock(String type, String text) {
        this(type, text, null);
    }
}
