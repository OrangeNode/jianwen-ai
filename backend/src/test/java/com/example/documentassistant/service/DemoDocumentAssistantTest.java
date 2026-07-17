package com.example.documentassistant.service;

import com.example.documentassistant.model.BodyBlock;
import com.example.documentassistant.model.OfficialDocument;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DemoDocumentAssistantTest {

    private final DemoDocumentAssistant assistant = new DemoDocumentAssistant();

    @Test
    void updatesExistingScheduleFromConversation() {
        OfficialDocument current = new OfficialDocument(
                "关于开展安全生产检查工作的通知",
                "各部门",
                List.of(
                        new BodyBlock("heading_1", "一、检查时间"),
                        new BodyBlock("paragraph", "原定时间。")
                ),
                "某某集团有限公司",
                "2026年7月17日"
        );

        var response = assistant.reply("检查时间是8月10日至8月12日", current);

        assertThat(response.document().body())
                .extracting(BodyBlock::text)
                .contains("本次工作时间为8月10日至8月12日，请各部门结合实际统筹安排。");
    }

    @Test
    void createsAGovernmentHolidayNoticeWithoutInventingDates() {
        var response = assistant.reply("帮我写一个南宁市五一放假通知", null);

        assertThat(response.document().title()).isEqualTo("关于劳动节放假安排的通知");
        assertThat(response.document().issuer()).isBlank();
        assertThat(response.document().body())
                .extracting(BodyBlock::text)
                .contains("一、放假安排", "具体放假日期和调休上班安排待确认。");
        assertThat(response.questions())
                .contains("请确认发文单位的正式名称。", "请确认放假起止日期及调休上班安排。");
    }

    @Test
    void correctsAnExistingDraftFromAShortHolidayInstruction() {
        var first = assistant.reply("帮我写一个通知", null);

        var response = assistant.reply("南宁市政府，五一放假通知", first.document());

        assertThat(response.document().title()).isEqualTo("关于劳动节放假安排的通知");
        assertThat(response.document().issuer()).isEqualTo("南宁市人民政府");
        assertThat(response.document().body())
                .extracting(BodyBlock::text)
                .contains("一、放假安排");
    }

    @Test
    void supportsEveryConfiguredDocumentType() {
        for (String type : com.example.documentassistant.model.OfficialDocumentTypes.SUPPORTED) {
            var response = assistant.reply("请起草有关事项的" + type, null, type);

            assertThat(response.document().documentType()).isEqualTo(type);
            assertThat(response.document().title()).endsWith(type);
            assertThat(response.document().body()).isNotEmpty();
        }
    }

    @Test
    void usesReportSpecificStructures() {
        var investigation = assistant.reply("起草安全生产调查报告", null);
        var summary = assistant.reply("起草年度总结报告", null);
        var minutes = assistant.reply("整理专题会议纪要", null);

        assertThat(investigation.document().body()).extracting(BodyBlock::text)
                .contains("一、调查概况", "四、对策建议");
        assertThat(summary.document().body()).extracting(BodyBlock::text)
                .contains("二、主要成效和经验", "四、下一步计划");
        assertThat(minutes.document().body()).extracting(BodyBlock::text)
                .contains("二、议定事项", "三、责任分工");
        assertThat(minutes.document().mainRecipient()).isBlank();
    }

    @Test
    void automaticallySelectsTheStructureFromANaturalDescription() {
        var summary = assistant.reply("帮我写一份年度工作总结", null);
        var request = assistant.reply("向上级申请批准专项经费", null);

        assertThat(summary.document().documentType()).isEqualTo("总结报告");
        assertThat(summary.document().body()).extracting(BodyBlock::text)
                .contains("二、主要成效和经验", "四、下一步计划");
        assertThat(request.document().documentType()).isEqualTo("请示");
        assertThat(request.document().body()).extracting(BodyBlock::text)
                .contains("一、请示缘由", "二、请示事项");
    }
}
