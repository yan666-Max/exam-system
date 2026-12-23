package org.example.controller;

import org.example.entity.Course;
import org.example.entity.Question;
import org.example.entity.User;
import org.example.repository.CourseRepository;
import org.example.repository.QuestionRepository;
import org.example.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/question")
@CrossOrigin
public class QuestionController {

    @Autowired
    private QuestionRepository questionRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private CourseRepository courseRepository;

    private void requireSetter(Long userId, String teacherTypeHeader, String roleHeader) {
        if (userId != null) {
            User u = userRepository.findById(userId).orElseThrow(() -> new RuntimeException("用户不存在"));
            if ("ADMIN".equalsIgnoreCase(u.getRole())) return;
            if (!"TEACHER".equalsIgnoreCase(u.getRole()) || !"EXAM_SETTER".equalsIgnoreCase(u.getTeacherType())) {
                throw new RuntimeException("无权限：仅【出题老师】可以录入题目和生成试卷");
            }
            return;
        }
        if ("ADMIN".equalsIgnoreCase(roleHeader) || "EXAM_SETTER".equalsIgnoreCase(teacherTypeHeader)) return;
        throw new RuntimeException("无权限：仅【出题老师】可以录入题目和生成试卷");
    }

    @PostMapping("/add")
    public ResponseEntity<?> addQuestion(@RequestBody Question question,
                                         @RequestHeader(value = "X-User-Id", required = false) Long userId,
                                         @RequestHeader(value = "X-Teacher-Type", required = false) String teacherType,
                                         @RequestHeader(value = "X-User-Role", required = false) String role) {
        try {
            requireSetter(userId, teacherType, role);

            // 按课程名称解析课程ID，不存在则自动创建课程
            if (question.getCourseName() != null && !question.getCourseName().trim().isEmpty()) {
                String cname = question.getCourseName().trim();
                Course course = courseRepository.findByCourseName(cname).orElseGet(() -> {
                    Course c = new Course();
                    c.setCourseName(cname);
                    // 【修复】自动创建课程时赋 teacherId，非空兜底 0L
                    c.setTeacherId(userId != null ? userId : 0L);
                    return courseRepository.save(c);
                });
                question.setCourseId(course.getId());
            } else if (question.getCourseId() == null) {
                throw new RuntimeException("请填写课程名称");
            }

            Question saved = questionRepository.save(question);
            courseRepository.findById(saved.getCourseId()).ifPresent(c ->
                    saved.setCourseName(c.getCourseName()));
            return ResponseEntity.ok(saved);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body("录入失败：" + e.getMessage());
        }
    }

    @GetMapping("/list")
    public List<Question> getAllQuestions() {
        try {
            List<Question> list = questionRepository.findAll();
            Map<Long, String> courseMap = courseRepository.findAll().stream()
                    .collect(Collectors.toMap(Course::getId,
                            c -> c.getCourseName() == null ? "" : c.getCourseName()));
            list.forEach(q -> q.setCourseName(courseMap.getOrDefault(q.getCourseId(), "")));
            return list;
        } catch (Exception e) {
            return Collections.emptyList();
        }
    }
}