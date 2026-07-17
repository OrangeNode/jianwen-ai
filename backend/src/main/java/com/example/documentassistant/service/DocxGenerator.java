package com.example.documentassistant.service;

import com.example.documentassistant.model.BodyBlock;
import com.example.documentassistant.model.OfficialDocument;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

@Service
public class DocxGenerator {

    private static final Pattern HTML_TOKEN = Pattern.compile("<[^>]+>|[^<]+");
    private static final Pattern TEXT_ALIGN = Pattern.compile(
            "text-align\\s*:\\s*(left|center|right|justify)",
            Pattern.CASE_INSENSITIVE
    );

    public byte[] generate(OfficialDocument input) {
        OfficialDocument document = input.normalized();
        Map<String, String> parts = new LinkedHashMap<>();
        parts.put("[Content_Types].xml", contentTypes());
        parts.put("_rels/.rels", packageRelationships());
        parts.put("docProps/core.xml", coreProperties());
        parts.put("docProps/app.xml", appProperties());
        parts.put("word/document.xml", documentXml(document));
        parts.put("word/styles.xml", stylesXml());
        parts.put("word/settings.xml", settingsXml());
        parts.put("word/fontTable.xml", fontTableXml());
        parts.put("word/footer1.xml", footerXml("right"));
        parts.put("word/footer2.xml", footerXml("left"));
        parts.put("word/_rels/document.xml.rels", documentRelationships());

        try (ByteArrayOutputStream output = new ByteArrayOutputStream();
             ZipOutputStream zip = new ZipOutputStream(output, StandardCharsets.UTF_8)) {
            for (Map.Entry<String, String> part : parts.entrySet()) {
                zip.putNextEntry(new ZipEntry(part.getKey()));
                zip.write(part.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
            zip.finish();
            return output.toByteArray();
        } catch (IOException exception) {
            throw new IllegalStateException("生成 DOCX 失败", exception);
        }
    }

    private String documentXml(OfficialDocument document) {
        StringBuilder body = new StringBuilder();
        body.append(paragraph(document.title(), "OfficialTitle", "center"));
        if (!document.mainRecipient().isBlank()) {
            body.append(paragraph(document.mainRecipient() + "：", "OfficialRecipient", "left"));
        }
        for (BodyBlock block : document.body()) {
            String style = "heading_1".equals(block.type()) ? "OfficialHeading1" : "OfficialBody";
            body.append(paragraph(block, style));
        }
        body.append(paragraph(document.issuer(), "OfficialIssuer", "right"));
        body.append(paragraph(document.signDate(), "OfficialDate", "right"));

        return xmlHeader() + """
                <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"
                            xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                  <w:body>
                """ + body + """
                    <w:sectPr>
                      <w:footerReference w:type="default" r:id="rId4"/>
                      <w:footerReference w:type="even" r:id="rId5"/>
                      <w:pgSz w:w="11906" w:h="16838"/>
                      <w:pgMar w:top="2098" w:right="1474" w:bottom="1984" w:left="1587"
                               w:header="851" w:footer="397" w:gutter="0"/>
                      <w:docGrid w:type="lines" w:linePitch="560"/>
                    </w:sectPr>
                  </w:body>
                </w:document>
                """;
    }

    private String paragraph(String text, String style, String alignment) {
        if (text == null || text.isBlank()) {
            return "";
        }
        return """
                <w:p>
                  <w:pPr>
                    <w:pStyle w:val="%s"/>
                    <w:jc w:val="%s"/>
                  </w:pPr>
                  <w:r><w:t xml:space="preserve">%s</w:t></w:r>
                </w:p>
                """.formatted(style, alignment, escapeXml(text));
    }

    private String paragraph(BodyBlock block, String style) {
        if (block.html() == null || block.html().isBlank()) {
            return paragraph(block.text(), style, "left");
        }

        String html = block.html();
        int contentStart = html.indexOf('>');
        int contentEnd = html.lastIndexOf("</");
        if (contentStart < 0 || contentEnd <= contentStart) {
            return paragraph(block.text(), style, "left");
        }

        Matcher alignmentMatcher = TEXT_ALIGN.matcher(html.substring(0, contentStart + 1));
        String alignment = alignmentMatcher.find() ? alignmentMatcher.group(1).toLowerCase() : "left";
        String runs = richTextRuns(html.substring(contentStart + 1, contentEnd));
        if (runs.isBlank()) {
            runs = run(block.text(), false, false, false);
        }

        return """
                <w:p>
                  <w:pPr>
                    <w:pStyle w:val="%s"/>
                    <w:jc w:val="%s"/>
                  </w:pPr>
                  %s
                </w:p>
                """.formatted(style, alignment, runs);
    }

    private String richTextRuns(String html) {
        StringBuilder runs = new StringBuilder();
        int bold = 0;
        int italic = 0;
        int underline = 0;
        Matcher matcher = HTML_TOKEN.matcher(html);
        while (matcher.find()) {
            String token = matcher.group();
            if (token.startsWith("<")) {
                String tag = token.toLowerCase();
                if (tag.matches("<(strong|b)(\\s[^>]*)?>")) bold++;
                else if (tag.matches("</(strong|b)>")) bold = Math.max(0, bold - 1);
                else if (tag.matches("<(em|i)(\\s[^>]*)?>")) italic++;
                else if (tag.matches("</(em|i)>")) italic = Math.max(0, italic - 1);
                else if (tag.matches("<u(\\s[^>]*)?>")) underline++;
                else if (tag.equals("</u>")) underline = Math.max(0, underline - 1);
                else if (tag.matches("<br\\s*/?>")) runs.append("<w:r><w:br/></w:r>");
                continue;
            }

            String text = decodeHtml(token);
            if (!text.isEmpty()) {
                runs.append(run(text, bold > 0, italic > 0, underline > 0));
            }
        }
        return runs.toString();
    }

    private String run(String text, boolean bold, boolean italic, boolean underline) {
        StringBuilder properties = new StringBuilder();
        if (bold) properties.append("<w:b/>");
        if (italic) properties.append("<w:i/>");
        if (underline) properties.append("<w:u w:val=\"single\"/>");
        String runProperties = properties.isEmpty() ? "" : "<w:rPr>" + properties + "</w:rPr>";
        return "<w:r>" + runProperties + "<w:t xml:space=\"preserve\">"
                + escapeXml(text) + "</w:t></w:r>";
    }

    private String decodeHtml(String text) {
        return text
                .replace("&nbsp;", "\u00a0")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&amp;", "&");
    }

    private String stylesXml() {
        return xmlHeader() + """
                <w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                  <w:docDefaults>
                    <w:rPrDefault><w:rPr>
                      <w:rFonts w:ascii="SimSun" w:hAnsi="SimSun" w:eastAsia="仿宋_GB2312"/>
                      <w:sz w:val="32"/><w:szCs w:val="32"/>
                      <w:lang w:val="zh-CN" w:eastAsia="zh-CN"/>
                    </w:rPr></w:rPrDefault>
                  </w:docDefaults>
                  <w:style w:type="paragraph" w:default="1" w:styleId="Normal">
                    <w:name w:val="Normal"/>
                    <w:pPr><w:spacing w:line="560" w:lineRule="exact"/></w:pPr>
                  </w:style>
                  <w:style w:type="paragraph" w:styleId="OfficialTitle">
                    <w:name w:val="公文标题"/>
                    <w:basedOn w:val="Normal"/>
                    <w:pPr>
                      <w:spacing w:before="0" w:after="560" w:line="660" w:lineRule="exact"/>
                      <w:keepNext/>
                    </w:pPr>
                    <w:rPr>
                      <w:rFonts w:ascii="SimSun" w:hAnsi="SimSun" w:eastAsia="方正小标宋简体"/>
                      <w:sz w:val="44"/><w:szCs w:val="44"/>
                    </w:rPr>
                  </w:style>
                  <w:style w:type="paragraph" w:styleId="OfficialRecipient">
                    <w:name w:val="主送机关"/>
                    <w:basedOn w:val="Normal"/>
                    <w:pPr><w:spacing w:line="560" w:lineRule="exact"/></w:pPr>
                  </w:style>
                  <w:style w:type="paragraph" w:styleId="OfficialBody">
                    <w:name w:val="公文正文"/>
                    <w:basedOn w:val="Normal"/>
                    <w:pPr>
                      <w:ind w:firstLine="640"/>
                      <w:spacing w:line="560" w:lineRule="exact"/>
                    </w:pPr>
                  </w:style>
                  <w:style w:type="paragraph" w:styleId="OfficialHeading1">
                    <w:name w:val="一级标题"/>
                    <w:basedOn w:val="Normal"/>
                    <w:pPr><w:spacing w:line="560" w:lineRule="exact"/><w:keepNext/></w:pPr>
                    <w:rPr>
                      <w:rFonts w:ascii="SimHei" w:hAnsi="SimHei" w:eastAsia="黑体"/>
                      <w:sz w:val="32"/><w:szCs w:val="32"/>
                    </w:rPr>
                  </w:style>
                  <w:style w:type="paragraph" w:styleId="OfficialIssuer">
                    <w:name w:val="发文机关署名"/>
                    <w:basedOn w:val="Normal"/>
                    <w:pPr><w:spacing w:before="560" w:line="560" w:lineRule="exact"/></w:pPr>
                  </w:style>
                  <w:style w:type="paragraph" w:styleId="OfficialDate">
                    <w:name w:val="成文日期"/>
                    <w:basedOn w:val="Normal"/>
                    <w:pPr><w:spacing w:line="560" w:lineRule="exact"/></w:pPr>
                  </w:style>
                </w:styles>
                """;
    }

    private String settingsXml() {
        return xmlHeader() + """
                <w:settings xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                  <w:evenAndOddHeaders/>
                  <w:defaultTabStop w:val="640"/>
                  <w:characterSpacingControl w:val="compressPunctuation"/>
                  <w:compat/>
                </w:settings>
                """;
    }

    private String footerXml(String alignment) {
        return xmlHeader() + """
                <w:ftr xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                  <w:p>
                    <w:pPr><w:jc w:val="%s"/></w:pPr>
                    <w:r>
                      <w:rPr>
                        <w:rFonts w:ascii="SimSun" w:hAnsi="SimSun" w:eastAsia="宋体"/>
                        <w:sz w:val="28"/><w:szCs w:val="28"/>
                      </w:rPr>
                      <w:t>— </w:t>
                    </w:r>
                    <w:fldSimple w:instr=" PAGE ">
                      <w:r><w:rPr><w:sz w:val="28"/></w:rPr><w:t>1</w:t></w:r>
                    </w:fldSimple>
                    <w:r><w:rPr><w:sz w:val="28"/></w:rPr><w:t> —</w:t></w:r>
                  </w:p>
                </w:ftr>
                """.formatted(alignment);
    }

    private String contentTypes() {
        return xmlHeader() + """
                <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                  <Default Extension="xml" ContentType="application/xml"/>
                  <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
                  <Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/>
                  <Override PartName="/word/settings.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.settings+xml"/>
                  <Override PartName="/word/fontTable.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.fontTable+xml"/>
                  <Override PartName="/word/footer1.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.footer+xml"/>
                  <Override PartName="/word/footer2.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.footer+xml"/>
                  <Override PartName="/docProps/core.xml" ContentType="application/vnd.openxmlformats-package.core-properties+xml"/>
                  <Override PartName="/docProps/app.xml" ContentType="application/vnd.openxmlformats-officedocument.extended-properties+xml"/>
                </Types>
                """;
    }

    private String packageRelationships() {
        return xmlHeader() + """
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
                  <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties" Target="docProps/core.xml"/>
                  <Relationship Id="rId3" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/extended-properties" Target="docProps/app.xml"/>
                </Relationships>
                """;
    }

    private String documentRelationships() {
        return xmlHeader() + """
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
                  <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/settings" Target="settings.xml"/>
                  <Relationship Id="rId3" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/fontTable" Target="fontTable.xml"/>
                  <Relationship Id="rId4" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/footer" Target="footer1.xml"/>
                  <Relationship Id="rId5" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/footer" Target="footer2.xml"/>
                </Relationships>
                """;
    }

    private String fontTableXml() {
        return xmlHeader() + """
                <w:fonts xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                  <w:font w:name="仿宋_GB2312"><w:family w:val="roman"/></w:font>
                  <w:font w:name="方正小标宋简体"><w:family w:val="roman"/></w:font>
                  <w:font w:name="黑体"><w:family w:val="swiss"/></w:font>
                  <w:font w:name="宋体"><w:family w:val="roman"/></w:font>
                </w:fonts>
                """;
    }

    private String coreProperties() {
        return xmlHeader() + """
                <cp:coreProperties
                    xmlns:cp="http://schemas.openxmlformats.org/package/2006/metadata/core-properties"
                    xmlns:dc="http://purl.org/dc/elements/1.1/"
                    xmlns:dcterms="http://purl.org/dc/terms/"
                    xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance">
                  <dc:title>智能公文助手生成文件</dc:title>
                  <dc:creator>智能公文助手</dc:creator>
                </cp:coreProperties>
                """;
    }

    private String appProperties() {
        return xmlHeader() + """
                <Properties xmlns="http://schemas.openxmlformats.org/officeDocument/2006/extended-properties"
                            xmlns:vt="http://schemas.openxmlformats.org/officeDocument/2006/docPropsVTypes">
                  <Application>智能公文助手</Application>
                </Properties>
                """;
    }

    private String xmlHeader() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>";
    }

    private String escapeXml(String text) {
        return text
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&apos;");
    }
}
