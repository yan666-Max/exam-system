package org.example.controller;

import org.example.entity.Course;
import org.example.entity.Exam;
import org.example.entity.Question;
import org.example.entity.ScoreRecord;
import org.example.entity.User;
import org.example.repository.CourseRepository;
import org.example.repository.UserRepository;
import org.example.service.ExamService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/exam")
@CrossOrigin
@RequiredArgsConstructor
public class ExamController {

    private final ExamService examService;
    private final UserRepository userRepository;
    private final CourseRepository courseRepository;

    private void requireTeacherType(Long userId, String teacherTypeHeader, String roleHeader, String required) {
        if (userId != null) {
            User u = userRepository.findById(userId).orElseThrow(() -> new RuntimeException("用户不存在"));
            if ("ADMIN".equalsIgnoreCase(u.getRole())) return;
            if (!"TEACHER".equalsIgnoreCase(u.getRole())) {
                throw new RuntimeException("无权限：仅教师可操作");
            }
            if (!required.equalsIgnoreCase(u.getTeacherType())) {
                throw new RuntimeException("EXAM_SETTER".equals(required)
                        ? "无权限：仅【出题老师】可以录入题目和生成试卷"
                        : "无权限：仅【一般老师】可以批改试卷和成绩管理");
            }
            return;
        }
        if ("ADMIN".equalsIgnoreCase(roleHeader)) return;
        if (required.equalsIgnoreCase(teacherTypeHeader)) return;
        throw new RuntimeException("EXAM_SETTER".equals(required)
                ? "无权限：仅【出题老师】可以录入题目和生成试卷"
                : "无权限：仅【一般老师】可以批改试卷和成绩管理");
    }

    private Long resolveCourseId(Long courseId, String courseName, Long userId) {
        if (courseName != null && !courseName.trim().isEmpty()) {
            String name = courseName.trim();
            Course course = courseRepository.findByCourseName(name).orElseGet(() -> {
                Course c = new Course();
                c.setCourseName(name);
                c.setTeacherId(userId != null ? userId : 0L);
                return courseRepository.save(c);
            });
            return course.getId();
        }
        if (courseId != null) return courseId;
        throw new RuntimeException("请填写课程名称");
    }

    @GetMapping("/list")
    public ResponseEntity<?> getAllExams(@RequestParam(required = false) Long studentId) {
        try {
            if (studentId != null) {
                return ResponseEntity.ok(examService.getExamListForStudent(studentId));
            }
            return ResponseEntity.ok(examService.getAllExams(null));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body("获取考试列表失败：" + e.getMessage());
        }
    }

    // 【新增】获取试卷打印详情
    @GetMapping("/paper-detail")
    public ResponseEntity<?> getPaperDetail(@RequestParam Long examId) {
        try {
            return ResponseEntity.ok(examService.getPaperDetail(examId));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body("获取试卷详情失败：" + e.getMessage());
        }
    }

    @GetMapping("/questions")
    public ResponseEntity<?> getExamQuestions(@RequestParam Long examId,
                                              @RequestParam(required = false) Long studentId) {
        try {
            if (studentId != null) {
                examService.checkExamAccess(examId, studentId);
            }
            List<Question> questions = examService.getExamQuestions(examId);
            // 安全修复：学生端取题时不得返回标准答案，避免答案泄露
            questions.forEach(q -> q.setAnswer(null));
            return ResponseEntity.ok(questions);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body("获取题目失败：" + e.getMessage());
        }
    }

    @GetMapping("/my-answers")
    public ResponseEntity<?> getMyAnswers(@RequestParam Long examId, @RequestParam Long studentId) {
        try {
            return ResponseEntity.ok(examService.getMyAnswers(examId, studentId));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @GetMapping("/admission-ticket")
    public ResponseEntity<?> getAdmissionTicket(@RequestParam Long examId, @RequestParam Long studentId) {
        try {
            return ResponseEntity.ok(examService.getAdmissionTicket(examId, studentId));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @PostMapping("/terminate")
    public ResponseEntity<?> terminate(@RequestParam Long examId,
                                       @RequestParam Long studentId,
                                       @RequestParam(required = false, defaultValue = "考试中断/违规终止") String reason) {
        try {
            examService.terminateExamByInterrupt(examId, studentId, reason);
            return ResponseEntity.ok("考试已终止");
        } catch (Exception e) {
            return ResponseEntity.badRequest().body("终止失败：" + e.getMessage());
        }
    }

    @PostMapping("/release")
    public ResponseEntity<?> release(@RequestParam Long studentId,
                                     @RequestParam(required = false) Long examId) {
        try {
            examService.releaseSession(studentId, examId);
            return ResponseEntity.ok("已释放考试会话");
        } catch (Exception e) {
            return ResponseEntity.badRequest().body("释放失败：" + e.getMessage());
        }
    }

    @PostMapping("/publish")
    public ResponseEntity<?> publishExam(@RequestParam(required = false) Long courseId,
                                         @RequestParam(required = false) String courseName,
                                         @RequestParam String examName,
                                         @RequestParam String start, @RequestParam String end,
                                         @RequestParam String className,
                                         @RequestParam List<Long> questionIds,
                                         @RequestParam(required = false, defaultValue = "功德楼") String building,
                                         @RequestParam(required = false, defaultValue = "第二层") String floor,
                                         @RequestParam(required = false, defaultValue = "205班") String room,
                                         @RequestHeader(value = "X-User-Id", required = false) Long userId,
                                         @RequestHeader(value = "X-Teacher-Type", required = false) String teacherType,
                                         @RequestHeader(value = "X-User-Role", required = false) String roleHeader) {
        try {
            requireTeacherType(userId, teacherType, roleHeader, "EXAM_SETTER");
            Long resolvedCourseId = resolveCourseId(courseId, courseName, userId);
            LocalDateTime startTime = LocalDateTime.parse(start);
            LocalDateTime endTime = LocalDateTime.parse(end);
            Exam exam = examService.createAndPublishExam(resolvedCourseId, examName, startTime, endTime,
                    className, questionIds, building, floor, room);
            return ResponseEntity.ok(exam);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body("发布失败：" + e.getMessage());
        }
    }

    @PostMapping("/publish-random")
    public ResponseEntity<?> publishRandomExam(@RequestParam(required = false) Long courseId,
                                               @RequestParam(required = false) String courseName,
                                               @RequestParam String examName,
                                               @RequestParam String start, @RequestParam String end,
                                               @RequestParam String className,
                                               @RequestParam int single, @RequestParam int multi, @RequestParam int essay,
                                               @RequestParam(required = false, defaultValue = "功德楼") String building,
                                               @RequestParam(required = false, defaultValue = "第二层") String floor,
                                               @RequestParam(required = false, defaultValue = "205班") String room,
                                               @RequestHeader(value = "X-User-Id", required = false) Long userId,
                                               @RequestHeader(value = "X-Teacher-Type", required = false) String teacherType,
                                               @RequestHeader(value = "X-User-Role", required = false) String roleHeader) {
        try {
            requireTeacherType(userId, teacherType, roleHeader, "EXAM_SETTER");
            Long resolvedCourseId = resolveCourseId(courseId, courseName, userId);
            LocalDateTime startTime = LocalDateTime.parse(start);
            LocalDateTime endTime = LocalDateTime.parse(end);
            Exam exam = examService.createRandomExam(resolvedCourseId, examName, startTime, endTime,
                    className, single, multi, essay, building, floor, room);
            return ResponseEntity.ok(exam);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body("随机组卷发布失败：" + e.getMessage());
        }
    }

    @PostMapping("/assign-seats")
    public ResponseEntity<?> assignSeats(@RequestParam Long examId,
                                         @RequestParam(required = false) String building,
                                         @RequestParam(required = false) String floor,
                                         @RequestParam(required = false) String room,
                                         @RequestHeader(value = "X-User-Id", required = false) Long userId,
                                         @RequestHeader(value = "X-Teacher-Type", required = false) String teacherType,
                                         @RequestHeader(value = "X-User-Role", required = false) String roleHeader) {
        try {
            requireTeacherType(userId, teacherType, roleHeader, "EXAM_SETTER");
            int count = examService.assignSeats(examId, building, floor, room);
            return ResponseEntity.ok(Map.of("message", "座位与考号分配成功", "count", count));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body("分配失败：" + e.getMessage());
        }
    }

    @PostMapping("/save")
    public ResponseEntity<?> autoSave(@RequestParam Long examId, @RequestParam Long studentId,
                                      @RequestParam Long questionId,
                                      @RequestParam(required = false) String answer) {
        try {
            examService.saveAnswer(examId, studentId, questionId, answer != null ? answer : "");
            return ResponseEntity.ok("保存成功");
        } catch (Exception e) {
            return ResponseEntity.badRequest().body("保存失败：" + e.getMessage());
        }
    }

    // 批量保存：一次请求提交整份答题进度，减少网络往返与数据库压力
    @PostMapping("/save-batch")
    public ResponseEntity<?> autoSaveBatch(@RequestParam Long examId,
                                           @RequestParam Long studentId,
                                           @RequestBody List<Map<String, Object>> answers) {
        try {
            examService.saveAnswers(examId, studentId, answers);
            return ResponseEntity.ok("保存成功");
        } catch (Exception e) {
            return ResponseEntity.badRequest().body("保存失败：" + e.getMessage());
        }
    }

    @PostMapping("/submit")
    public ResponseEntity<?> submit(@RequestParam Long examId,
                                    @RequestParam Long studentId,
                                    @RequestParam(required = false, defaultValue = "false") boolean force) {
        try {
            ScoreRecord scoreRecord = examService.submitExam(examId, studentId, force);
            return ResponseEntity.ok(scoreRecord);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body("交卷失败：" + e.getMessage());
        }
    }
}