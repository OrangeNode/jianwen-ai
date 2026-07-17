package com.example.documentassistant.model;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class OfficialDocumentTypesTest {

    @Test
    void recognizesNaturalDescriptionsWithoutAnExplicitDocumentType() {
        assertThat(OfficialDocumentTypes.detect("帮我写一份年度工作总结")).isEqualTo("总结报告");
        assertThat(OfficialDocumentTypes.detect("根据事故调查情况形成材料")).isEqualTo("调查报告");
        assertThat(OfficialDocumentTypes.detect("整理昨天的会议记录")).isEqualTo("会议纪要");
        assertThat(OfficialDocumentTypes.detect("向上级申请批准专项经费")).isEqualTo("请示");
        assertThat(OfficialDocumentTypes.detect("对下级单位的请示作出答复")).isEqualTo("批复");
        assertThat(OfficialDocumentTypes.detect("就合作事项与兄弟单位商洽")).isEqualTo("函");
    }

    @Test
    void explicitDocumentTypeTakesPriorityOverIntentKeywords() {
        assertThat(OfficialDocumentTypes.detect("起草关于申请事项的报告")).isEqualTo("报告");
        assertThat(OfficialDocumentTypes.detect("起草会议记录归档办法")).isEqualTo("办法");
    }
}
