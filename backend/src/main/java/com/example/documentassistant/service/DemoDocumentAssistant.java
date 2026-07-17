package com.example.documentassistant.service;

import com.example.documentassistant.model.BodyBlock;
import com.example.documentassistant.model.ChatResponse;
import com.example.documentassistant.model.OfficialDocument;
import com.example.documentassistant.model.OfficialDocumentTypes;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class DemoDocumentAssistant {

    private static final Pattern ISSUER_PATTERN =
            Pattern.compile("(?:发文单位|单位)(?:是|为|：|:)?\\s*([\\u4e00-\\u9fa5A-Za-z0-9（）()·-]{2,40})");
    private static final Pattern DATE_RANGE_PATTERN =
            Pattern.compile("(\\d{1,2}月\\d{1,2}日(?:至|到|—|-)(?:\\d{1,2}月)?\\d{1,2}日)");
    private static final Pattern GOVERNMENT_ISSUER_PATTERN =
            Pattern.compile("([\\u4e00-\\u9fa5]{2,20}?(?:市|县|区)政府)");

    public ChatResponse reply(String message, OfficialDocument current) {
        return reply(message, current, null);
    }

    public ChatResponse reply(String message, OfficialDocument current, String requestedDocumentType) {
        OfficialDocument base = current == null ? OfficialDocument.empty() : current.normalized();
        String documentType = OfficialDocumentTypes.normalize(requestedDocumentType, message, base.documentType());
        if (!"通知".equals(documentType)) {
            return replyByType(message, base, documentType);
        }
        String title = base.title();
        String recipient = base.mainRecipient();
        String issuer = normalizeGovernmentName(firstNonBlank(
                extract(ISSUER_PATTERN, message),
                firstNonBlank(extract(GOVERNMENT_ISSUER_PATTERN, message), base.issuer())
        ));
        String signDate = firstNonBlank(base.signDate(), formatDate(LocalDate.now()));
        String dateRange = extract(DATE_RANGE_PATTERN, message);
        boolean holidayNotice = isHolidayNotice(message);

        if (title.isBlank() || startsNewNotice(message) || holidayNotice) {
            title = buildTitle(message);
        }
        if (recipient.isBlank()) {
            recipient = issuer.endsWith("人民政府")
                    ? "各县（市、区）人民政府，市政府各部门"
                    : message.contains("所属单位") ? "各部门、各所属单位" : "各部门";
        }

        List<BodyBlock> body = holidayNotice
                ? buildHolidayBody(dateRange)
                : new ArrayList<>(base.body());
        if (body.isEmpty()) {
            body.add(new BodyBlock("paragraph",
                    "为进一步加强企业规范化管理，切实落实相关工作要求，现就有关事项通知如下。"));
            body.add(new BodyBlock("heading_1", "一、工作目标"));
            body.add(new BodyBlock("paragraph",
                    "坚持目标导向和问题导向，压实工作责任，确保各项任务有序推进、取得实效。"));
            body.add(new BodyBlock("heading_1", "二、工作安排"));
            body.add(new BodyBlock("paragraph",
                    dateRange.isBlank()
                            ? "请各部门结合实际，统筹安排本次工作，按要求完成相关任务。"
                            : "本次工作时间为" + dateRange + "，请各部门结合实际统筹安排。"));
            body.add(new BodyBlock("heading_1", "三、工作要求"));
            body.add(new BodyBlock("paragraph",
                    "各部门要高度重视，明确责任分工，加强协同配合，并及时报送工作进展。"));
        } else if (!dateRange.isBlank()) {
            body = updateSchedule(body, dateRange);
        }

        List<String> questions = new ArrayList<>();
        if (issuer.isBlank()) {
            questions.add("请确认发文单位的正式名称。");
        }
        if (dateRange.isBlank() && (base.body().isEmpty() || holidayNotice)) {
            questions.add(holidayNotice
                    ? "请确认放假起止日期及调休上班安排。"
                    : "请确认本项工作的开始和结束时间。");
        }

        String reply = questions.isEmpty()
                ? "已经根据你的要求更新通知，右侧可实时查看并下载标准 DOCX。"
                : "我先生成了通知初稿。为避免编造关键信息，还需要你确认：" + String.join("；", questions);

        return new ChatResponse(
                reply,
                new OfficialDocument(documentType, title, recipient, body, issuer, signDate),
                questions
        );
    }

    private ChatResponse replyByType(String message, OfficialDocument base, String documentType) {
        String issuer = normalizeGovernmentName(firstNonBlank(
                extract(ISSUER_PATTERN, message),
                firstNonBlank(extract(GOVERNMENT_ISSUER_PATTERN, message), base.issuer())
        ));
        String signDate = firstNonBlank(base.signDate(), formatDate(LocalDate.now()));
        String recipient = noMainRecipient(documentType)
                ? ""
                : firstNonBlank(base.mainRecipient(), issuer.endsWith("人民政府")
                        ? "各县（市、区）人民政府，市政府各部门"
                        : "有关单位");
        boolean keepCurrent = documentType.equals(base.documentType()) && !base.body().isEmpty();
        String title = keepCurrent && !base.title().isBlank()
                ? base.title()
                : buildGenericTitle(message, documentType);
        List<BodyBlock> body = keepCurrent
                ? new ArrayList<>(base.body())
                : buildBody(documentType);

        List<String> questions = new ArrayList<>();
        if (issuer.isBlank()) {
            questions.add("请确认发文单位的正式名称。");
        }
        questions.add(missingDetailQuestion(documentType));
        String reply = "我先按“" + documentType + "”的结构生成了初稿。为避免编造关键信息，还需要你确认："
                + String.join("；", questions);
        return new ChatResponse(
                reply,
                new OfficialDocument(documentType, title, recipient, body, issuer, signDate),
                questions
        );
    }

    private static List<BodyBlock> buildBody(String type) {
        return switch (type) {
            case "条例", "规定", "办法" -> blocks(
                    "paragraph", "为规范有关工作，根据适用依据，结合实际，制定本" + type + "。",
                    "heading_1", "第一章  总则",
                    "paragraph", "适用范围、制定依据和基本原则待确认。",
                    "heading_1", "第二章  具体规范",
                    "paragraph", "管理事项、办理程序、权利义务和责任分工待确认。",
                    "heading_1", "第三章  附则",
                    "paragraph", "解释部门、施行日期和衔接安排待确认。"
            );
            case "决定" -> blocks(
                    "paragraph", "根据有关工作需要，经研究，作出如下决定：",
                    "heading_1", "一、决定事项",
                    "paragraph", "具体决定内容和适用范围待确认。",
                    "heading_1", "二、执行要求",
                    "paragraph", "责任单位、完成时限和监督要求待确认。"
            );
            case "命令", "指示" -> blocks(
                    "paragraph", "依据有关规定和工作需要，现就有关事项作出如下" + type + "：",
                    "heading_1", "一、工作任务",
                    "paragraph", "具体任务、执行范围和目标待确认。",
                    "heading_1", "二、执行要求",
                    "paragraph", "责任主体、完成时限和报告机制待确认。"
            );
            case "批复" -> blocks(
                    "paragraph", "你单位有关请示收悉。经研究，现批复如下：",
                    "heading_1", "一、批复意见",
                    "paragraph", "是否同意及具体批复内容待确认。",
                    "heading_1", "二、落实要求",
                    "paragraph", "办理程序、条件和监督要求待确认。"
            );
            case "通报" -> blocks(
                    "heading_1", "一、基本情况",
                    "paragraph", "有关事实、过程和结果待核实确认。",
                    "heading_1", "二、评价与处理",
                    "paragraph", "评价结论、表扬或处理意见待确认。",
                    "heading_1", "三、工作要求",
                    "paragraph", "整改措施和后续要求待确认。"
            );
            case "公告", "通告" -> blocks(
                    "paragraph", "现将有关事项" + type + "如下：",
                    "heading_1", "一、告知事项",
                    "paragraph", "具体事项、适用对象和范围待确认。",
                    "heading_1", "二、时间与要求",
                    "paragraph", "起止时间、办理方式和注意事项待确认。"
            );
            case "议案" -> blocks(
                    "paragraph", "现就有关事项提出议案如下：",
                    "heading_1", "一、案由及依据",
                    "paragraph", "提出议案的背景、必要性和依据待确认。",
                    "heading_1", "二、议案内容",
                    "paragraph", "具体方案及可行性说明待确认。",
                    "paragraph", "以上议案，请予审议。"
            );
            case "请示" -> blocks(
                    "paragraph", "因工作需要，现就有关事项请示如下：",
                    "heading_1", "一、请示缘由",
                    "paragraph", "事项背景、必要性和依据待确认。",
                    "heading_1", "二、请示事项",
                    "paragraph", "拟请上级批准或明确的单一事项待确认。",
                    "paragraph", "妥否，请批示。"
            );
            case "报告" -> blocks(
                    "heading_1", "一、工作情况",
                    "paragraph", "工作开展过程和完成情况待确认。",
                    "heading_1", "二、存在问题",
                    "paragraph", "主要问题及原因待确认。",
                    "heading_1", "三、下一步安排",
                    "paragraph", "后续目标、措施和责任分工待确认。"
            );
            case "调查报告" -> blocks(
                    "heading_1", "一、调查概况",
                    "paragraph", "调查对象、范围、时间和方法待确认。",
                    "heading_1", "二、事实情况",
                    "paragraph", "调查取得的事实和数据待核实。",
                    "heading_1", "三、分析与结论",
                    "paragraph", "问题成因、影响和调查结论待确认。",
                    "heading_1", "四、对策建议",
                    "paragraph", "针对性建议及责任主体待确认。"
            );
            case "总结报告" -> blocks(
                    "heading_1", "一、基本情况",
                    "paragraph", "总结周期、主要任务和总体完成情况待确认。",
                    "heading_1", "二、主要成效和经验",
                    "paragraph", "代表性成果、数据和经验做法待确认。",
                    "heading_1", "三、问题与不足",
                    "paragraph", "存在问题及原因待确认。",
                    "heading_1", "四、下一步计划",
                    "paragraph", "改进措施、目标和时间安排待确认。"
            );
            case "函" -> blocks(
                    "paragraph", "为推进有关工作，现就有关事项函告如下：",
                    "heading_1", "一、有关情况",
                    "paragraph", "来函背景及商洽、询问或答复事项待确认。",
                    "heading_1", "二、具体意见",
                    "paragraph", "办理意见、协作要求和反馈方式待确认。",
                    "paragraph", "请予函复。"
            );
            case "会议纪要" -> blocks(
                    "paragraph", "会议听取了有关情况汇报，研究了相关事项，现纪要如下：",
                    "heading_1", "一、会议基本情况",
                    "paragraph", "会议时间、地点、主持人和参会范围待确认。",
                    "heading_1", "二、议定事项",
                    "paragraph", "会议形成的决定和意见待确认。",
                    "heading_1", "三、责任分工",
                    "paragraph", "牵头单位、配合单位和完成时限待确认。"
            );
            default -> List.of();
        };
    }

    private static List<BodyBlock> blocks(String... values) {
        List<BodyBlock> blocks = new ArrayList<>(values.length / 2);
        for (int index = 0; index < values.length; index += 2) {
            blocks.add(new BodyBlock(values[index], values[index + 1]));
        }
        return blocks;
    }

    private static String buildGenericTitle(String message, String type) {
        String subject = message.contains("安全") ? "安全生产工作"
                : message.contains("培训") ? "专题培训工作"
                : message.contains("年度") ? "年度工作"
                : message.contains("项目") ? "项目工作"
                : "有关事项";
        return switch (type) {
            case "条例", "规定", "办法" -> subject + type;
            case "命令" -> "关于" + subject + "的命令";
            case "会议纪要" -> subject + "会议纪要";
            default -> "关于" + subject + "的" + type;
        };
    }

    private static boolean noMainRecipient(String type) {
        return "公告".equals(type) || "通告".equals(type) || "会议纪要".equals(type);
    }

    private static String missingDetailQuestion(String type) {
        return switch (type) {
            case "条例", "规定", "办法" -> "请确认制定依据、适用范围、核心条款和施行日期。";
            case "批复" -> "请提供原请示标题、文号及明确的批复意见。";
            case "议案" -> "请确认提请审议机关、议案依据和具体方案。";
            case "请示" -> "请确认受文机关、请示缘由和需要批准的单一事项。";
            case "调查报告" -> "请提供调查范围、方法、事实数据、结论和建议。";
            case "总结报告" -> "请提供总结周期、成果数据、问题和下一步计划。";
            case "会议纪要" -> "请提供会议时间、地点、主持人、议定事项和责任分工。";
            default -> "请确认具体事项、适用范围、时间和责任主体。";
        };
    }

    private static List<BodyBlock> updateSchedule(List<BodyBlock> blocks, String dateRange) {
        List<BodyBlock> updated = new ArrayList<>(blocks.size());
        boolean scheduleHeadingSeen = false;
        for (BodyBlock block : blocks) {
            if ("heading_1".equals(block.type())
                    && (block.text().contains("工作安排") || block.text().contains("时间"))) {
                scheduleHeadingSeen = true;
                updated.add(block);
            } else if (scheduleHeadingSeen && "paragraph".equals(block.type())) {
                updated.add(new BodyBlock("paragraph",
                        "本次工作时间为" + dateRange + "，请各部门结合实际统筹安排。"));
                scheduleHeadingSeen = false;
            } else {
                updated.add(block);
            }
        }
        return updated;
    }

    private static String buildTitle(String message) {
        String holiday = holidayName(message);
        if (!holiday.isBlank()) {
            return "关于" + holiday + "放假安排的通知";
        }
        if (message.contains("安全")) {
            return "关于开展安全生产检查工作的通知";
        }
        if (message.contains("培训")) {
            return "关于组织开展专题培训的通知";
        }
        if (message.contains("会议")) {
            return "关于召开专题工作会议的通知";
        }
        return "关于开展有关工作的通知";
    }

    private static List<BodyBlock> buildHolidayBody(String dateRange) {
        List<BodyBlock> body = new ArrayList<>();
        body.add(new BodyBlock("paragraph", "现将节日期间放假安排及有关工作要求通知如下。"));
        body.add(new BodyBlock("heading_1", "一、放假安排"));
        body.add(new BodyBlock("paragraph", dateRange.isBlank()
                ? "具体放假日期和调休上班安排待确认。"
                : "放假时间为" + dateRange + "，具体调休上班安排按确认后的方案执行。"));
        body.add(new BodyBlock("heading_1", "二、工作要求"));
        body.add(new BodyBlock("paragraph",
                "各单位要妥善安排值班值守和安全管理工作，遇有突发情况及时报告并妥善处置。"));
        return body;
    }

    private static boolean isHolidayNotice(String message) {
        return !holidayName(message).isBlank() && message.contains("放假");
    }

    private static String holidayName(String message) {
        if (message.contains("五一") || message.contains("劳动节")) return "劳动节";
        if (message.contains("中秋")) return "中秋节";
        if (message.contains("国庆")) return "国庆节";
        if (message.contains("春节")) return "春节";
        if (message.contains("元旦")) return "元旦";
        if (message.contains("清明")) return "清明节";
        if (message.contains("端午")) return "端午节";
        return "";
    }

    private static String normalizeGovernmentName(String value) {
        if (value != null && (value.endsWith("市政府")
                || value.endsWith("县政府")
                || value.endsWith("区政府"))) {
            return value.substring(0, value.length() - 2) + "人民政府";
        }
        return value == null ? "" : value;
    }

    private static boolean startsNewNotice(String message) {
        return message.contains("通知")
                && (message.contains("生成") || message.contains("起草") || message.contains("写一份"));
    }

    private static String extract(Pattern pattern, String input) {
        Matcher matcher = pattern.matcher(input);
        return matcher.find() ? matcher.group(1).strip() : "";
    }

    private static String firstNonBlank(String first, String second) {
        return first == null || first.isBlank() ? second : first;
    }

    private static String formatDate(LocalDate date) {
        return date.format(DateTimeFormatter.ofPattern("yyyy年M月d日"));
    }
}
