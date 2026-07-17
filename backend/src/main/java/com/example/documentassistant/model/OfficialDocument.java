package com.example.documentassistant.model;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import java.util.List;

public record OfficialDocument(
        String documentType,
        String title,
        String mainRecipient,
        @NotNull List<@Valid BodyBlock> body,
        String issuer,
        String signDate
) {
    public OfficialDocument(
            String title,
            String mainRecipient,
            List<BodyBlock> body,
            String issuer,
            String signDate
    ) {
        this(null, title, mainRecipient, body, issuer, signDate);
    }

    public static OfficialDocument empty() {
        return new OfficialDocument("", "", "", List.of(), "", "");
    }

    public OfficialDocument normalized() {
        return new OfficialDocument(
                OfficialDocumentTypes.normalize(documentType, title),
                value(title),
                value(mainRecipient),
                body == null ? List.of() : List.copyOf(body),
                value(issuer),
                value(signDate)
        );
    }

    private static String value(String text) {
        return text == null ? "" : text.strip();
    }
}
