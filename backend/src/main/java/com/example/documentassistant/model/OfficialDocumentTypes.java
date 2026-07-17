package com.example.documentassistant.model;

import java.util.List;

public final class OfficialDocumentTypes {

    public static final List<String> SUPPORTED = List.of(
            "条例", "规定", "办法", "决定", "命令", "指示", "批复", "通知", "通报",
            "公告", "通告", "议案", "请示", "报告", "调查报告", "总结报告", "函", "会议纪要"
    );

    private OfficialDocumentTypes() {
    }

    public static String normalize(String type, String... texts) {
        if (type != null && SUPPORTED.contains(type.strip())) {
            return type.strip();
        }
        for (String text : texts) {
            String detected = detect(text);
            if (!detected.isBlank()) {
                return detected;
            }
        }
        return "通知";
    }

    public static String detect(String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        // Longer names must be checked before their suffixes.
        for (String type : List.of(
                "调查报告", "总结报告", "会议纪要", "条例", "规定", "办法", "决定", "命令",
                "指示", "批复", "通知", "通报", "公告", "通告", "议案", "请示", "报告", "函"
        )) {
            if (text.contains(type)) {
                if ("请示".equals(type)
                        && containsAny(text, "答复", "回复", "同意所请", "不同意所请")) {
                    return "批复";
                }
                return type;
            }
        }
        if (containsAny(text, "事故调查", "专题调查", "调查分析", "调研成果", "调研情况")) {
            return "调查报告";
        }
        if (containsAny(text, "工作总结", "年度总结", "年终总结", "阶段性总结", "总结材料")) {
            return "总结报告";
        }
        if (containsAny(text, "会议记录", "会议议定事项", "会议决议事项", "整理会议内容")) {
            return "会议纪要";
        }
        if (containsAny(text, "申请批准", "申请审批", "报请批准", "报请审批", "请予批准", "请求批准")) {
            return "请示";
        }
        if (containsAny(text, "同意所请", "不同意所请")) {
            return "批复";
        }
        if (containsAny(text, "来函", "去函", "函询", "函复", "商洽")) {
            return "函";
        }
        return "";
    }

    private static boolean containsAny(String text, String... keywords) {
        for (String keyword : keywords) {
            if (text.contains(keyword)) {
                return true;
            }
        }
        return false;
    }
}
