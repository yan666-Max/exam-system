package org.example.controller;

import org.example.common.Result;
import org.example.entity.*;
import org.example.repository.ExamRepository;
import org.example.repository.UserRepository;
import org.example.service.AiAnalysisService;
import org.example.service.ExamService;
import org.example.repository.AnswerRecordRepository;
import org.example.repository.QuestionRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/grade")
@CrossOrigin
public class GradeController {
    @Autowired private ExamService examService;
    @Autowired private AnswerRecordRepository answerRecordRepository;
    @Autowired private QuestionRepository questionRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private ExamRepository examRepository;
    @Autowired private AiAnalysisService aiAnalysisService;

    private void requireGeneral(Long userId, String teacherTypeHeader, String roleHeader) {
        if (userId != null) {
            User u = userRepository.findById(userId).orElseThrow(() -> new RuntimeException("用户不存在"));
            if ("ADMIN".equalsIgnoreCase(u.getRole())) return;
            if (!"TEACHER".equalsIgnoreCase(u.getRole()) || !"GENERAL".equalsIgnoreCase(u.getTeacherType())) {
                throw new RuntimeException("无权限：仅【一般老师】可以批改试卷和成绩管理");
            }
            return;
        }
        if ("ADMIN".equalsIgnoreCase(roleHeader) || "GENERAL".equalsIgnoreCase(teacherTypeHeader)) return;
        throw new RuntimeException("无权限：仅【一般老师】可以批改试卷和成绩管理");
    }

    private Long resolveExamId(Long examId, String examName) {
        if (examName != null && !examName.trim().isEmpty()) {
            return examRepository.findFirstByExamName(examName.trim())
                    .orElseThrow(() -> new RuntimeException("考试不存在：" + examName))
                    .getId();
        }
        if (examId != null) return examId;
        throw new RuntimeException("请选择或提供考试名称");
    }

    @GetMapping("/subjective-questions")
    public Result<List<Question>> getSubjectiveQuestions(
            @RequestParam(required = false) Long examId,
            @RequestParam(required = false) String examName,
            @RequestHeader(value = "X-User-Id", required = false) Long userId,
            @RequestHeader(value = "X-Teacher-Type", required = false) String teacherType,
            @RequestHeader(value = "X-User-Role", required = false) String role) {
        try {
            requireGeneral(userId, teacherType, role);
            Long resolved = resolveExamId(examId, examName);
            return Result.success(examService.getSubjectiveQuestions(resolved));
        } catch (Exception e) {
            return Result.error(e.getMessage());
        }
    }

    @GetMapping("/pending")
    public Result<List<AnswerRecord>> getPendingRecords(
            @RequestParam(required = false) Long examId,
            @RequestParam(required = false) String examName,
            @RequestParam Long questionId,
            @RequestHeader(value = "X-User-Id", required = false) Long userId,
            @RequestHeader(value = "X-Teacher-Type", required = false) String teacherType,
            @RequestHeader(value = "X-User-Role", required = false) String role) {
        try {
            requireGeneral(userId, teacherType, role);
            Long resolved = resolveExamId(examId, examName);
            Question q = questionRepository.findById(questionId)
                    .orElseThrow(() -> new RuntimeException("题目不存在"));
            if (List.of("SINGLE", "MULTIPLE", "JUDGE").contains(q.getType())) {
                return Result.error("该题为客观题，系统已自动判分，无需人工批改！");
            }
            return Result.success(answerRecordRepository.findByExamIdAndQuestionId(resolved, questionId));
        } catch (Exception e) {
            return Result.error(e.getMessage());
        }
    }

    @PostMapping("/submit-score")
    public Result<?> submitScore(@RequestParam(required = false) Long examId,
                                 @RequestParam(required = false) String examName,
                                 @RequestParam Long studentId,
                                 @RequestParam Long questionId,
                                 @RequestParam Integer score,
                                 @RequestHeader(value = "X-User-Id", required = false) Long userId,
                                 @RequestHeader(value = "X-Teacher-Type", required = false) String teacherType,
                                 @RequestHeader(value = "X-User-Role", required = false) String role) {
        try {
            requireGeneral(userId, teacherType, role);
            Long resolved = resolveExamId(examId, examName);
            examService.gradeSubjective(resolved, studentId, questionId, score);
            return Result.success("打分成功");
        } catch (Exception e) { return Result.error(e.getMessage()); }
    }

    @PostMapping("/adjust-score")
    public Result<?> adjustScore(@RequestParam(required = false) Long examId,
                                 @RequestParam(required = false) String examName,
                                 @RequestParam Long studentId,
                                 @RequestParam Integer newTotalScore,
                                 @RequestParam String reason,
                                 @RequestHeader(value = "X-User-Id", required = false) Long userId,
                                 @RequestHeader(value = "X-Teacher-Type", required = false) String teacherType,
                                 @RequestHeader(value = "X-User-Role", required = false) String role) {
        try {
            requireGeneral(userId, teacherType, role);
            Long resolved = resolveExamId(examId, examName);
            examService.adjustScore(resolved, studentId, newTotalScore, reason);
            return Result.success("复核调整成功");
        } catch (Exception e) { return Result.error(e.getMessage()); }
    }

    @GetMapping("/statistics")
    public Result<?> getStatistics(@RequestParam(required = false) Long examId,
                                   @RequestParam(required = false) String examName,
                                   @RequestHeader(value = "X-User-Id", required = false) Long userId,
                                   @RequestHeader(value = "X-Teacher-Type", required = false) String teacherType,
                                   @RequestHeader(value = "X-User-Role", required = false) String role) {
        try {
            requireGeneral(userId, teacherType, role);
            Long resolved = resolveExamId(examId, examName);
            return Result.success(examService.getExamStatistics(resolved));
        } catch (Exception e) {
            return Result.error(e.getMessage());
        }
    }

    // 【新增】班级统计 AI 教学分析
    @GetMapping("/statistics-ai")
    public Result<Map<String, Object>> getStatisticsAiAnalysis(
            @RequestParam(required = false) Long examId,
            @RequestParam(required = false) String examName,
            @RequestHeader(value = "X-User-Id", required = false) Long userId,
            @RequestHeader(value = "X-Teacher-Type", required = false) String teacherType,
            @RequestHeader(value = "X-User-Role", required = false) String role) {
        try {
            requireGeneral(userId, teacherType, role);
            Long resolved = resolveExamId(examId, examName);
            Map<String, Object> stats = examService.getExamStatistics(resolved);
            if (stats == null || stats.get("count") == null || ((Number) stats.get("count")).intValue() == 0) {
                return Result.error("暂无统计数据，无法生成 AI 教学分析");
            }
            Map<String, Object> analysis = aiAnalysisService.analyzeClassStatistics(stats);
            return Result.success(analysis);
        } catch (Exception e) {
            return Result.error(e.getMessage());
        }
    }

    @PostMapping("/publish-score")
    public Result<?> publishScores(@RequestParam(required = false) Long examId,
                                   @RequestParam(required = false) String examName,
                                   @RequestHeader(value = "X-User-Id", required = false) Long userId,
                                   @RequestHeader(value = "X-Teacher-Type", required = false) String teacherType,
                                   @RequestHeader(value = "X-User-Role", required = false) String role) {
        try {
            requireGeneral(userId, teacherType, role);
            Long resolved = resolveExamId(examId, examName);
            examService.publishScores(resolved);
            return Result.success("成绩发布成功");
        } catch (Exception e) {
            return Result.error(e.getMessage());
        }
    }

    @GetMapping("/export")
    public void exportExcel(@RequestParam(required = false) Long examId,
                            @RequestParam(required = false) String examName,
                            @RequestHeader(value = "X-User-Id", required = false) Long userId,
                            @RequestHeader(value = "X-Teacher-Type", required = false) String teacherType,
                            @RequestHeader(value = "X-User-Role", required = false) String role,
                            HttpServletResponse response) throws IOException {
        try {
            requireGeneral(userId, teacherType, role);
            Long resolved = resolveExamId(examId, examName);
            examService.exportScoresToExcel(resolved, response);
        } catch (Exception e) {
            if (!response.isCommitted()) {
                response.setStatus(400);
                response.setContentType("text/plain;charset=UTF-8");
                response.getWriter().write(e.getMessage());
            }
        }
    }

    @GetMapping("/class")
    public Result<List<Map<String, Object>>> getClassScores(
            @RequestParam(required = false) Long examId,
            @RequestParam(required = false) String examName,
            @RequestHeader(value = "X-User-Id", required = false) Long userId,
            @RequestHeader(value = "X-Teacher-Type", required = false) String teacherType,
            @RequestHeader(value = "X-User-Role", required = false) String role) {
        try {
            requireGeneral(userId, teacherType, role);
            Long resolved = resolveExamId(examId, examName);
            return Result.success(examService.getClassScores(resolved));
        } catch (Exception e) {
            return Result.error(e.getMessage());
        }
    }

    @GetMapping("/student-all")
    public Result<List<Map<String, Object>>> getAllMyScores(@RequestParam Long studentId) {
        try {
            return Result.success(examService.getStudentAllScores(studentId));
        } catch (Exception e) {
            return Result.error(e.getMessage());
        }
    }

    @GetMapping("/student-exam-detail")
    public Result<Map<String, Object>> getStudentExamDetail(@RequestParam Long examId,
                                                            @RequestParam Long studentId) {
        try {
            return Result.success(examService.getStudentExamDetail(examId, studentId));
        } catch (Exception e) {
            return Result.error(e.getMessage());
        }
    }

    @GetMapping("/student-ai-analysis")
    public Result<Map<String, Object>> getStudentAiAnalysis(@RequestParam Long examId,
                                                            @RequestParam Long studentId) {
        try {
            Map<String, Object> detail = examService.getStudentExamDetail(examId, studentId);
            Map<String, Object> analysis = aiAnalysisService.analyzeExam(detail);
            return Result.success(analysis);
        } catch (Exception e) {
            return Result.error(e.getMessage());
        }
    }
}