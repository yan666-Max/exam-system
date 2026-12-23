package org.example.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class AiAnalysisService {

    private final ObjectMapper objectMapper;

    @Value("${ai.api-key:}")
    private String apiKey;

    @Value("${ai.api-url:https://api.deepseek.com/chat/completions}")
    private String apiUrl;

    @Value("${ai.model:deepseek-chat}")
    private String model;

    private static final Map<String, String> TYPE_LABEL = Map.of(
            "SINGLE", "单选题",
            "MULTIPLE", "多选题",
            "JUDGE", "判断题",
            "BLANK", "填空题",
            "ESSAY", "简答题"
    );

    // 复用同一个 HttpClient，避免每次分析都重建连接池
    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    // ================= 学生个人考试 AI 分析 =================
    public Map<String, Object> analyzeExam(Map<String, Object> examDetail) {
        String prompt = buildPrompt(examDetail);

        if (apiKey != null && !apiKey.trim().isEmpty()) {
            try {
                String aiText = callLlm(prompt);
                if (aiText != null && !aiText.trim().isEmpty()) {
                    Map<String, Object> res = new LinkedHashMap<>();
                    res.put("analysis", aiText.trim());
                    res.put("source", "AI");
                    return res;
                }
            } catch (Exception e) {
                System.err.println("[AiAnalysisService] 学生分析 LLM调用失败，降级为本地分析: " + e.getMessage());
            }
        }

        String localText = buildLocalAnalysis(examDetail);
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("analysis", localText);
        res.put("source", "LOCAL");
        return res;
    }

    // ================= 班级考试统计 AI 教学分析 =================
    public Map<String, Object> analyzeClassStatistics(Map<String, Object> stats) {
        String prompt = buildClassPrompt(stats);

        if (apiKey != null && !apiKey.trim().isEmpty()) {
            try {
                String aiText = callLlmForTeacher(prompt);
                if (aiText != null && !aiText.trim().isEmpty()) {
                    Map<String, Object> res = new LinkedHashMap<>();
                    res.put("analysis", aiText.trim());
                    res.put("source", "AI");
                    return res;
                }
            } catch (Exception e) {
                System.err.println("[AiAnalysisService] 班级分析 LLM调用失败，降级为本地分析: " + e.getMessage());
            }
        }

        String localText = buildLocalClassAnalysis(stats);
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("analysis", localText);
        res.put("source", "LOCAL");
        return res;
    }

    private String callLlm(String userPrompt) throws Exception {
        return callLlmInternal(
                "你是一位经验丰富的课程辅导老师，擅长根据考试答题明细诊断学生薄弱点，整理知识点并给出可执行的学习建议。请使用清晰的 Markdown 格式输出，结构包含：一、总体评价；二、薄弱知识点诊断；三、知识点整理；四、学习建议。语言要鼓励性、具体化。",
                userPrompt
        );
    }

    private String callLlmForTeacher(String userPrompt) throws Exception {
        return callLlmInternal(
                "你是一位资深课程负责人和教学专家，擅长根据班级考试统计数据诊断班级薄弱环节，定位得分率最低的题目并分析原因，为任课教师提供下一阶段精准的教学改进建议。请使用清晰的 Markdown 格式输出，必须包含：一、班级整体学情；二、得分率最低题目及原因分析（明确指出题号、题干与得分率）；三、本班薄弱知识点汇总；四、下阶段教学方向与具体建议。",
                userPrompt
        );
    }

    private String callLlmInternal(String systemContent, String userContent) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("temperature", 0.4);

        List<Map<String, String>> messages = new ArrayList<>();
        Map<String, String> sys = new HashMap<>();
        sys.put("role", "system");
        sys.put("content", systemContent);
        messages.add(sys);

        Map<String, String> usr = new HashMap<>();
        usr.put("role", "user");
        usr.put("content", userContent);
        messages.add(usr);

        body.put("messages", messages);
        String json = objectMapper.writeValueAsString(body);

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(apiUrl))
                .timeout(Duration.ofSeconds(60))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + apiKey.trim())
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build();

        HttpResponse<String> response = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new RuntimeException("HTTP " + response.statusCode() + ": " + response.body());
        }

        JsonNode root = objectMapper.readTree(response.body());
        JsonNode choices = root.path("choices");
        if (choices.isArray() && choices.size() > 0) {
            return choices.get(0).path("message").path("content").asText("");
        }
        return null;
    }

    // ================= 构造学生个人分析提示词 =================
    @SuppressWarnings("unchecked")
    private String buildPrompt(Map<String, Object> detail) {
        String examName = String.valueOf(detail.getOrDefault("examName", "考试"));
        Object totalScore = detail.getOrDefault("totalScore", 0);
        Object objScore = detail.getOrDefault("objectiveScore", 0);
        Object subScore = detail.getOrDefault("subjectiveScore", 0);
        Object possibleScore = detail.getOrDefault("totalPossibleScore", 0);

        StringBuilder sb = new StringBuilder();
        sb.append("请根据以下学生考试数据进行分析：\n");
        sb.append("考试名称：").append(examName).append("\n");
        sb.append("满分：").append(possibleScore).append("，学生总分：").append(totalScore)
                .append("（客观题 ").append(objScore).append("，主观题 ").append(subScore).append("）\n\n");
        sb.append("逐题明细：\n");

        List<Map<String, Object>> questions = (List<Map<String, Object>>) detail.get("questions");
        if (questions != null) {
            for (Map<String, Object> q : questions) {
                int index = toInt(q.get("index"));
                String type = TYPE_LABEL.getOrDefault(String.valueOf(q.get("type")), String.valueOf(q.get("type")));
                String content = abbreviate(String.valueOf(q.getOrDefault("content", "")), 60);
                String tags = String.valueOf(q.getOrDefault("tags", ""));
                if (tags == null || tags.isBlank() || "null".equals(tags)) tags = "未标注知识点";
                int score = toInt(q.get("score"));
                int maxScore = toInt(q.get("maxScore"));
                boolean objective = Boolean.TRUE.equals(q.get("objective"));
                String stuAns = abbreviate(String.valueOf(q.getOrDefault("studentAnswer", "")), 40);
                String stdAns = abbreviate(String.valueOf(q.getOrDefault("standardAnswer", "")), 40);

                sb.append(index).append(". [").append(type).append("] ")
                        .append(content)
                        .append(" | 标签:").append(tags)
                        .append(" | 得分:").append(score).append("/").append(maxScore);
                if (objective) {
                    sb.append(" | 学生答案:").append(stuAns.isEmpty() ? "未作答" : stuAns)
                            .append(" | 标准答案:").append(stdAns.isEmpty() ? "无" : stdAns);
                } else {
                    sb.append(" | 学生作答:").append(stuAns.isEmpty() ? "未作答" : stuAns);
                }
                sb.append("\n");
            }
        }
        sb.append("\n请输出：1. 总体评价；2. 薄弱知识点诊断；3. 知识点整理；4. 具体学习建议。");
        return sb.toString();
    }

    // ================= 构造班级统计提示词 =================
    @SuppressWarnings("unchecked")
    private String buildClassPrompt(Map<String, Object> stats) {
        String examName = String.valueOf(stats.getOrDefault("examName", "考试"));
        String className = String.valueOf(stats.getOrDefault("className", "未知班级"));
        int count = toInt(stats.get("count"));
        double avg = toDouble(stats.get("avg"));
        int max = toInt(stats.get("max"));
        int min = toInt(stats.get("min"));
        String passRate = String.valueOf(stats.getOrDefault("passRate", "0%"));
        int totalPossible = toInt(stats.get("totalPossibleScore"));

        StringBuilder sb = new StringBuilder();
        sb.append("请对以下班级考试统计数据进行教学诊断：\n");
        sb.append("考试名称：").append(examName).append("\n");
        sb.append("班级：").append(className).append("\n");
        sb.append("参考人数：").append(count).append(" 人，试卷总分：").append(totalPossible).append(" 分\n");
        sb.append(String.format("平均分：%.1f，最高分：%d，最低分：%d，及格率：%s\n\n",
                avg, max, min, passRate));

        List<Map<String, Object>> questions = (List<Map<String, Object>>) stats.get("questionStats");
        sb.append("逐题统计：\n");
        if (questions != null) {
            for (Map<String, Object> q : questions) {
                int index = toInt(q.get("index"));
                String type = TYPE_LABEL.getOrDefault(String.valueOf(q.get("type")), String.valueOf(q.get("type")));
                String content = abbreviate(String.valueOf(q.getOrDefault("content", "")), 80);
                String tags = String.valueOf(q.getOrDefault("tags", ""));
                if (tags == null || tags.isBlank() || "null".equals(tags)) tags = "未标注知识点";
                int maxScore = toInt(q.get("maxScore"));
                boolean objective = Boolean.TRUE.equals(q.get("objective"));

                if (objective) {
                    double rateVal = toDouble(q.get("correctRateValue"));
                    String rateStr = String.valueOf(q.getOrDefault("correctRate", "0%"));
                    int correctCount = toInt(q.get("correctCount"));
                    sb.append(index).append(". [").append(type).append("] ").append(content)
                            .append(" | 分值:").append(maxScore)
                            .append(" | 正确率:").append(rateStr)
                            .append(" (").append(correctCount).append("/").append(count).append("人答对)")
                            .append(" | 标签:").append(tags)
                            .append(" | 综合得分率:").append(String.format("%.1f%%", rateVal))
                            .append("\n");
                } else {
                    double rateVal = toDouble(q.get("scoreRateValue"));
                    String rateStr = String.valueOf(q.getOrDefault("scoreRate", "0%"));
                    double avgScore = toDouble(q.get("avgScore"));
                    int answeredCount = toInt(q.get("answeredCount"));
                    sb.append(index).append(". [").append(type).append("] ").append(content)
                            .append(" | 分值:").append(maxScore)
                            .append(" | 已答:").append(answeredCount).append("/").append(count)
                            .append(" | 平均得分:").append(avgScore)
                            .append(" | 得分率:").append(rateStr)
                            .append(" | 标签:").append(tags)
                            .append(" | 综合得分率:").append(String.format("%.1f%%", rateVal))
                            .append("\n");
                }
            }
        }

        sb.append("\n请重点完成：\n");
        sb.append("1. 明确指出本场考试得分率最低的是哪一道题（题号、题干、得分率），并从知识点掌握、审题、多选漏选/错选、主观题答题规范等角度分析可能原因。\n");
        sb.append("2. 汇总本班薄弱知识点。\n");
        sb.append("3. 给老师提出下一阶段可落地的教学方向与改进建议（课堂讲评、专项练习、作业布置等）。\n");
        return sb.toString();
    }

    // ================= 学生本地降级分析 =================
    @SuppressWarnings("unchecked")
    private String buildLocalAnalysis(Map<String, Object> detail) {
        String examName = String.valueOf(detail.getOrDefault("examName", "考试"));
        int total = toInt(detail.get("totalScore"));
        int possible = toInt(detail.get("totalPossibleScore"));
        int obj = toInt(detail.get("objectiveScore"));
        int sub = toInt(detail.get("subjectiveScore"));
        double rate = possible > 0 ? total * 100.0 / possible : 0;

        List<Map<String, Object>> questions = (List<Map<String, Object>>) detail.get("questions");
        if (questions == null) questions = Collections.emptyList();

        Map<String, int[]> tagStats = new LinkedHashMap<>();
        List<String> weakTags = new ArrayList<>();

        for (Map<String, Object> q : questions) {
            int sc = toInt(q.get("score"));
            int mx = toInt(q.get("maxScore"));
            String tagsStr = String.valueOf(q.getOrDefault("tags", ""));
            if (tagsStr == null || tagsStr.isBlank() || "null".equals(tagsStr)) {
                tagsStr = "综合/" + TYPE_LABEL.getOrDefault(String.valueOf(q.get("type")), "题目");
            }
            String[] tags = tagsStr.split("[,，、;；\\s]+");
            for (String tag : tags) {
                String t = tag.trim();
                if (t.isEmpty()) continue;
                int[] stat = tagStats.computeIfAbsent(t, k -> new int[4]);
                stat[0] += sc;
                stat[1] += mx;
                stat[3] += 1;
                if (mx > 0 && sc * 1.0 / mx < 0.6) {
                    stat[2] += 1;
                }
            }
        }

        List<Map.Entry<String, int[]>> sortedTags = new ArrayList<>(tagStats.entrySet());
        sortedTags.sort(Comparator.comparingDouble(e -> {
            int[] s = e.getValue();
            return s[1] == 0 ? 0 : s[0] * 1.0 / s[1];
        }));

        for (Map.Entry<String, int[]> e : sortedTags) {
            int[] s = e.getValue();
            double r = s[1] == 0 ? 0 : s[0] * 1.0 / s[1];
            if (r < 0.6) weakTags.add(e.getKey());
        }

        StringBuilder sb = new StringBuilder();
        sb.append("### 一、总体评价\n");
        sb.append("本次《").append(examName).append("》满分 ").append(possible)
                .append(" 分，你的总分是 **").append(total).append(" 分**（得分率 ")
                .append(String.format("%.1f%%", rate)).append("），其中客观题 ").append(obj)
                .append(" 分、主观题 ").append(sub).append(" 分。\n");
        if (rate >= 85) sb.append("整体掌握非常扎实，继续保持！\n\n");
        else if (rate >= 60) sb.append("整体达到及格水平，但仍有提升空间，建议重点巩固失分题目对应的知识点。\n\n");
        else sb.append("本次成绩偏低，建议先回归基础概念，结合错题逐题订正，再通过同类练习巩固。\n\n");

        sb.append("### 二、薄弱知识点诊断\n");
        if (weakTags.isEmpty()) sb.append("各知识点得分率均较为均衡，未发现明显薄弱项。\n\n");
        else {
            sb.append("以下知识点得分率低于 60%，建议优先复习：\n");
            for (String t : weakTags) {
                int[] s = tagStats.get(t);
                double r = s[1] == 0 ? 0 : s[0] * 100.0 / s[1];
                sb.append("- **").append(t).append("**：得分 ").append(s[0]).append("/").append(s[1])
                        .append("（").append(String.format("%.1f%%", r)).append("）\n");
            }
            sb.append("\n");
        }

        sb.append("### 三、知识点掌握情况整理\n");
        if (tagStats.isEmpty()) sb.append("试卷未标注知识点标签。\n\n");
        else {
            for (Map.Entry<String, int[]> e : sortedTags) {
                int[] s = e.getValue();
                double r = s[1] == 0 ? 0 : s[0] * 100.0 / s[1];
                String level = r >= 80 ? "掌握良好" : (r >= 60 ? "基本掌握" : "需加强");
                sb.append("- ").append(e.getKey()).append("：").append(s[0]).append("/").append(s[1])
                        .append(" 分（").append(String.format("%.1f%%", r)).append("，").append(level).append("）\n");
            }
            sb.append("\n");
        }

        sb.append("### 四、学习建议\n");
        if (!weakTags.isEmpty()) {
            sb.append("1. **错题订正**：把失分题目重新做一遍，对照标准答案写出错误原因。\n");
            sb.append("2. **专项突破**：针对 ").append(weakTags.stream().map(t -> "「" + t + "」").collect(Collectors.joining("、"))).append(" 各找 3~5 道同类题练习。\n");
        } else {
            sb.append("1. **保持手感**：定期回顾易错题，避免遗忘。\n");
        }
        sb.append("2. **主观题规范**：主观题作答时先写核心概念/结论，再分点展开，便于踩点得分。\n");
        sb.append("3. **复习节奏**：先看薄弱知识点笔记，再做整套模拟，最后对照解析查漏补缺。\n");
        return sb.toString();
    }

    // ================= 班级统计本地降级分析 =================
    @SuppressWarnings("unchecked")
    private String buildLocalClassAnalysis(Map<String, Object> stats) {
        String examName = String.valueOf(stats.getOrDefault("examName", "考试"));
        String className = String.valueOf(stats.getOrDefault("className", "班级"));
        int count = toInt(stats.get("count"));
        double avg = toDouble(stats.get("avg"));
        int max = toInt(stats.get("max"));
        int min = toInt(stats.get("min"));
        String passRate = String.valueOf(stats.getOrDefault("passRate", "0%"));
        int totalPossible = toInt(stats.get("totalPossibleScore"));

        List<Map<String, Object>> questions = (List<Map<String, Object>>) stats.get("questionStats");
        if (questions == null) questions = Collections.emptyList();

        double lowestRate = Double.MAX_VALUE;
        Map<String, Object> lowestQ = null;
        List<Map<String, Object>> weakQuestions = new ArrayList<>();
        Map<String, List<Double>> tagRates = new LinkedHashMap<>();

        for (Map<String, Object> q : questions) {
            boolean objective = Boolean.TRUE.equals(q.get("objective"));
            double rateVal = objective ? toDouble(q.get("correctRateValue")) : toDouble(q.get("scoreRateValue"));
            q.put("_rateVal", rateVal);

            if (rateVal < lowestRate) {
                lowestRate = rateVal;
                lowestQ = q;
            }
            if (rateVal < 60.0) {
                weakQuestions.add(q);
            }

            String tagsStr = String.valueOf(q.getOrDefault("tags", ""));
            if (tagsStr == null || tagsStr.isBlank() || "null".equals(tagsStr)) {
                tagsStr = "综合/" + TYPE_LABEL.getOrDefault(String.valueOf(q.get("type")), "题目");
            }
            for (String tag : tagsStr.split("[,，、;；\\s]+")) {
                String t = tag.trim();
                if (t.isEmpty()) continue;
                tagRates.computeIfAbsent(t, k -> new ArrayList<>()).add(rateVal);
            }
        }

        List<Map.Entry<String, Double>> sortedTags = new ArrayList<>();
        for (Map.Entry<String, List<Double>> e : tagRates.entrySet()) {
            double avgRate = e.getValue().stream().mapToDouble(Double::doubleValue).average().orElse(0);
            sortedTags.add(new AbstractMap.SimpleEntry<>(e.getKey(), avgRate));
        }
        sortedTags.sort(Comparator.comparingDouble(Map.Entry::getValue));

        StringBuilder sb = new StringBuilder();
        sb.append("### 一、班级整体学情分析\n");
        sb.append("本次《").append(examName).append("》（").append(className).append("）共 ")
                .append(count).append(" 人参考，试卷总分 ").append(totalPossible)
                .append(" 分，平均分 **").append(String.format("%.1f", avg)).append(" 分**，最高分 ")
                .append(max).append(" 分，最低分 ").append(min).append(" 分，及格率 **")
                .append(passRate).append("**。\n");
        if (avg / Math.max(totalPossible, 1) >= 0.8) {
            sb.append("班级整体掌握情况良好，可适当增加综合应用题拓展。\n\n");
        } else if (avg / Math.max(totalPossible, 1) >= 0.6) {
            sb.append("班级整体处于中等水平，部分知识点存在共性失分，需针对性巩固。\n\n");
        } else {
            sb.append("班级整体得分偏低，建议下阶段放慢节奏，优先夯实基础概念与核心题型。\n\n");
        }

        sb.append("### 二、得分率最低题目及原因分析\n");
        if (lowestQ == null) {
            sb.append("暂无题目统计数据。\n\n");
        } else {
            int idx = toInt(lowestQ.get("index"));
            String type = TYPE_LABEL.getOrDefault(String.valueOf(lowestQ.get("type")), String.valueOf(lowestQ.get("type")));
            String content = String.valueOf(lowestQ.getOrDefault("content", ""));
            int maxScore = toInt(lowestQ.get("maxScore"));
            boolean objective = Boolean.TRUE.equals(lowestQ.get("objective"));
            String tags = String.valueOf(lowestQ.getOrDefault("tags", "未标注"));

            sb.append("本场考试得分率最低的是 **第 ").append(idx).append(" 题（").append(type)
                    .append("，").append(maxScore).append(" 分）**：\n");
            sb.append("- 题干：").append(abbreviate(content, 100)).append("\n");
            sb.append("- 知识点标签：").append(tags).append("\n");
            if (objective) {
                sb.append("- 正确率：**").append(lowestQ.getOrDefault("correctRate", String.format("%.1f%%", lowestRate)))
                        .append("**（").append(toInt(lowestQ.get("correctCount"))).append("/").append(count).append(" 人答对）\n");
            } else {
                sb.append("- 平均得分：").append(lowestQ.getOrDefault("avgScore", 0))
                        .append(" / ").append(maxScore).append(" 分，得分率：**")
                        .append(lowestQ.getOrDefault("scoreRate", String.format("%.1f%%", lowestRate))).append("**\n");
            }
            sb.append("- 可能原因分析：");
            if ("MULTIPLE".equals(String.valueOf(lowestQ.get("type")))) {
                sb.append("多选题漏选、多选或概念边界不清导致失分；学生对相关知识点辨析不够准确，或审题时忽略了“以下哪些”等限定词。\n");
            } else if ("SINGLE".equals(String.valueOf(lowestQ.get("type")))) {
                sb.append("核心概念理解不深或存在混淆；对相近选项辨析不足，可能受题干干扰项影响。\n");
            } else if ("JUDGE".equals(String.valueOf(lowestQ.get("type")))) {
                sb.append("对知识点的前提条件或绝对化表述判断失误，基础概念掌握不牢。\n");
            } else {
                sb.append("主观题作答要点不完整、缺少关键术语或展开不足；答题规范与踩点意识较弱，部分学生可能未充分作答。\n");
            }
            sb.append("\n\n");
        }

        sb.append("### 三、本班薄弱知识点汇总\n");
        if (sortedTags.isEmpty()) {
            sb.append("题目未标注知识点标签。\n\n");
        } else {
            int shown = 0;
            for (Map.Entry<String, Double> e : sortedTags) {
                if (e.getValue() < 70.0 || shown < 3) {
                    String level = e.getValue() >= 80 ? "良好" : (e.getValue() >= 60 ? "一般" : "薄弱");
                    sb.append("- **").append(e.getKey()).append("**：平均得分率 ")
                            .append(String.format("%.1f%%", e.getValue())).append("（").append(level).append("）\n");
                    shown++;
                }
                if (shown >= 6) break;
            }
            sb.append("\n");
        }

        if (!weakQuestions.isEmpty()) {
            sb.append("得分率低于 60% 的题目：");
            sb.append(weakQuestions.stream()
                    .map(q -> "第" + q.get("index") + "题(" + String.format("%.1f%%", (Double) q.get("_rateVal")) + ")")
                    .collect(Collectors.joining("、")));
            sb.append("。\n\n");
        }

        sb.append("### 四、下阶段教学方向与改进建议\n");
        if (lowestQ != null) {
            int idx = toInt(lowestQ.get("index"));
            sb.append("1. **重点讲评最低分题目**：下节课优先讲评第 ").append(idx)
                    .append(" 题，先复习对应知识点，再对比错误选项/学生答案说明失分原因。\n");
        }
        sb.append("2. **薄弱知识点专项训练**：针对上述薄弱标签安排 1~2 次课堂小测或课后专项练习，错题要求订正并写出理由。\n");
        sb.append("3. **题型方法指导**：多选题强调“逐项判断、宁缺毋滥”，主观题训练“先写核心结论、再分点展开”的答题模板。\n");
        sb.append("4. **分层辅导**：对低分学生进行个别答疑，对高分学生增加综合拓展题，整体提升班级及格率与优秀率。\n");
        return sb.toString();
    }

    private int toInt(Object o) {
        if (o == null) return 0;
        if (o instanceof Number) return ((Number) o).intValue();
        try {
            return Integer.parseInt(o.toString());
        } catch (Exception e) {
            return 0;
        }
    }

    private double toDouble(Object o) {
        if (o == null) return 0.0;
        if (o instanceof Number) return ((Number) o).doubleValue();
        try {
            return Double.parseDouble(o.toString());
        } catch (Exception e) {
            return 0.0;
        }
    }

    private String abbreviate(String s, int maxLen) {
        if (s == null || "null".equals(s)) return "";
        s = s.replace("\n", " ").trim();
        return s.length() <= maxLen ? s : s.substring(0, maxLen) + "...";
    }
}