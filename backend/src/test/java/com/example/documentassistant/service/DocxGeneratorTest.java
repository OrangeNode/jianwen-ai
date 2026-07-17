package com.example.documentassistant.service;

import com.example.documentassistant.model.BodyBlock;
import com.example.documentassistant.model.OfficialDocument;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;

class DocxGeneratorTest {

    private final DocxGenerator generator = new DocxGenerator();

    @Test
    void generatesAValidDocxPackageWithOfficialStyles() throws Exception {
        OfficialDocument document = new OfficialDocument(
                "关于开展安全生产检查工作的通知",
                "各部门",
                List.of(
                        new BodyBlock("paragraph", "现就有关事项通知如下。"),
                        new BodyBlock("heading_1", "一、检查时间")
                ),
                "某某集团有限公司",
                "2026年7月17日"
        );

        byte[] content = generator.generate(document);

        assertThat(content).startsWith((byte) 'P', (byte) 'K');
        String documentXml = zipEntry(content, "word/document.xml");
        String stylesXml = zipEntry(content, "word/styles.xml");

        assertThat(documentXml)
                .contains("关于开展安全生产检查工作的通知")
                .contains("w:top=\"2098\"")
                .contains("w:left=\"1587\"");
        assertThat(stylesXml)
                .contains("OfficialTitle")
                .contains("方正小标宋简体")
                .contains("OfficialBody")
                .contains("仿宋_GB2312");
    }

    @Test
    void omitsRecipientLineForDocumentsWithoutMainRecipient() throws Exception {
        OfficialDocument document = new OfficialDocument(
                "公告",
                "关于有关事项的公告",
                "",
                List.of(new BodyBlock("paragraph", "现将有关事项公告如下。")),
                "某某单位",
                "2026年7月17日"
        );

        String documentXml = zipEntry(generator.generate(document), "word/document.xml");

        assertThat(documentXml).doesNotContain("<w:t xml:space=\"preserve\">：</w:t>");
    }

    @Test
    void preservesSupportedRichTextFormattingInDocumentBody() throws Exception {
        OfficialDocument document = new OfficialDocument(
                "通知",
                "各部门",
                List.of(new BodyBlock(
                        "paragraph",
                        "请认真落实工作要求。",
                        "<p style=\"text-align: center\"><strong>请认真落实</strong><em><u>工作要求</u></em>。</p>"
                )),
                "某某单位",
                "2026年7月17日"
        );

        String documentXml = zipEntry(generator.generate(document), "word/document.xml");

        assertThat(documentXml)
                .contains("<w:jc w:val=\"center\"/>")
                .contains("<w:b/>")
                .contains("<w:i/>")
                .contains("<w:u w:val=\"single\"/>")
                .contains("请认真落实")
                .contains("工作要求");
    }

    private String zipEntry(byte[] content, String name) throws Exception {
        try (ZipInputStream input = new ZipInputStream(new ByteArrayInputStream(content))) {
            ZipEntry entry;
            while ((entry = input.getNextEntry()) != null) {
                if (name.equals(entry.getName())) {
                    return new String(input.readAllBytes(), StandardCharsets.UTF_8);
                }
            }
        }
        throw new AssertionError("Missing ZIP entry: " + name);
    }
}
