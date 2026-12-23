package org.example.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.example.entity.*;
import org.example.repository.*;
import org.example.service.SystemConfigService;
import org.springframework.http.ResponseEntity;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/admin")
@CrossOrigin
@RequiredArgsConstructor
public class UserController {

    private final UserRepository userRepository;
    private final CourseRepository courseRepository;
    private final QuestionRepository questionRepository;
    private final PaperRepository paperRepository;
    private final ExamRepository examRepository;
    private final AnswerRecordRepository answerRecordRepository;
    private final ScoreRecordRepository scoreRecordRepository;
    private final BackupRecordRepository backupRecordRepository;
    private final AdminOperationLogRepository adminOperationLogRepository;
    private final SystemConfigService systemConfigService;
    private final BCryptPasswordEncoder passwordEncoder;
    private final ObjectMapper objectMapper;

    private User requireAdmin(Long adminId, String roleHeader) {
        if (adminId != null) {
            User u = userRepository.findById(adminId)
                    .orElseThrow(() -> new RuntimeException("操作账号不存在"));
            if (!"ADMIN".equalsIgnoreCase(u.getRole())) {
                throw new RuntimeException("无权限：仅管理员可执行该操作");
            }
            return u;
        }
        if ("ADMIN".equalsIgnoreCase(roleHeader)) {
            User u = new User();
            u.setRealName("ADMIN");
            u.setRole("ADMIN");
            return u;
        }
        throw new RuntimeException("请先以管理员身份登录后再操作");
    }

    private String normalizeRole(String role) {
        if (role == null || role.trim().isEmpty()) throw new RuntimeException("角色不能为空");
        String r = role.trim().toUpperCase();
        if (!List.of("STUDENT", "TEACHER", "ADMIN").contains(r)) {
            throw new RuntimeException("非法角色：" + role);
        }
        return r;
    }

    private String normalizeTeacherType(String tt) {
        if (tt == null || tt.trim().isEmpty()) return "EXAM_SETTER";
        String t = tt.trim().toUpperCase();
        if (!List.of("EXAM_SETTER", "GENERAL").contains(t)) {
            throw new RuntimeException("非法教师类型：" + tt);
        }
        return t;
    }

    private String trimToNull(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }

    private Map<String, Object> toSafeUserMap(User u) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", u.getId());
        m.put("username", u.getUsername());
        m.put("realName", u.getRealName());
        m.put("role", u.getRole());
        m.put("teacherType", u.getTeacherType());
        m.put("className", u.getClassName());
        m.put("failCount", u.getFailCount() == null ? 0 : u.getFailCount());
        m.put("lockTime", u.getLockTime());
        m.put("locked", u.getLockTime() != null && u.getLockTime().isAfter(LocalDateTime.now()));
        return m;
    }

    private void log(User operator, String operation, String target, String detail) {
        try {
            AdminOperationLog l = new AdminOperationLog();
            String name = operator == null ? "ADMIN" :
                    (operator.getRealName() != null && !operator.getRealName().isBlank()
                            ? operator.getRealName() : operator.getUsername());
            l.setOperatorName(name == null ? "ADMIN" : name);
            l.setOperation(operation);
            l.setTarget(target);
            l.setDetail(detail);
            l.setCreateTime(LocalDateTime.now());
            adminOperationLogRepository.save(l);
        } catch (Exception ignored) {}
    }

    @GetMapping("/users")
    public ResponseEntity<?> listUsers(@RequestParam(required = false) String role,
                                       @RequestParam(required = false) String keyword,
                                       @RequestHeader(value = "X-User-Id", required = false) Long adminId,
                                       @RequestHeader(value = "X-User-Role", required = false) String adminRole) {
        try {
            requireAdmin(adminId, adminRole);
            List<User> list = userRepository.findAll().stream()
                    .filter(u -> role == null || role.isBlank() || "ALL".equalsIgnoreCase(role)
                            || role.equalsIgnoreCase(u.getRole()))
                    .filter(u -> {
                        if (keyword == null || keyword.isBlank()) return true;
                        String kw = keyword.trim().toLowerCase();
                        return (u.getUsername() != null && u.getUsername().toLowerCase().contains(kw))
                                || (u.getRealName() != null && u.getRealName().toLowerCase().contains(kw));
                    })
                    .sorted(Comparator.comparing(User::getId))
                    .collect(Collectors.toList());
            return ResponseEntity.ok(list.stream().map(this::toSafeUserMap).collect(Collectors.toList()));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @PostMapping("/user")
    public ResponseEntity<?> createUser(@RequestBody User user,
                                        @RequestHeader(value = "X-User-Id", required = false) Long adminId,
                                        @RequestHeader(value = "X-User-Role", required = false) String adminRole) {
        try {
            User admin = requireAdmin(adminId, adminRole);
            if (user.getUsername() == null || user.getUsername().trim().isEmpty()) {
                throw new RuntimeException("账号不能为空");
            }
            if (user.getPassword() == null || user.getPassword().trim().isEmpty()) {
                throw new RuntimeException("密码不能为空");
            }
            String username = user.getUsername().trim();
            if (userRepository.findByUsername(username).isPresent()) {
                throw new RuntimeException("账号已存在：" + username);
            }
            String role = normalizeRole(user.getRole());

            User entity = new User();
            entity.setUsername(username);
            entity.setPassword(passwordEncoder.encode(user.getPassword().trim()));
            entity.setRealName(user.getRealName() == null ? "" : user.getRealName().trim());
            entity.setRole(role);
            entity.setTeacherType("TEACHER".equals(role) ? normalizeTeacherType(user.getTeacherType()) : null);
            entity.setClassName("STUDENT".equals(role) ? trimToNull(user.getClassName()) : null);
            entity.setFailCount(0);
            entity.setLockTime(null);

            User saved = userRepository.save(entity);
            log(admin, "创建账号", saved.getUsername(), "角色=" + role + ", 教师类型=" + saved.getTeacherType());
            return ResponseEntity.ok(toSafeUserMap(saved));
        } catch (DataIntegrityViolationException e) {
            return ResponseEntity.badRequest().body("账号已存在，请勿重复提交");
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @PutMapping("/user/{id}")
    public ResponseEntity<?> updateUser(@PathVariable Long id,
                                        @RequestBody Map<String, Object> body,
                                        @RequestHeader(value = "X-User-Id", required = false) Long adminId,
                                        @RequestHeader(value = "X-User-Role", required = false) String adminRole) {
        try {
            User admin = requireAdmin(adminId, adminRole);
            User target = userRepository.findById(id)
                    .orElseThrow(() -> new RuntimeException("账号不存在"));
            String oldRole = target.getRole();

            if (body.containsKey("username") && body.get("username") != null) {
                String newUsername = body.get("username").toString().trim();
                if (newUsername.isEmpty()) throw new RuntimeException("账号不能为空");
                if (!newUsername.equals(target.getUsername())
                        && userRepository.findByUsername(newUsername).isPresent()) {
                    throw new RuntimeException("账号已存在：" + newUsername);
                }
                target.setUsername(newUsername);
            }
            if (body.containsKey("realName")) {
                target.setRealName(body.get("realName") == null ? "" : body.get("realName").toString().trim());
            }
            String newRole = oldRole;
            if (body.containsKey("role") && body.get("role") != null) {
                newRole = normalizeRole(body.get("role").toString());
            }
            if (admin.getId() != null && admin.getId().equals(target.getId()) && !"ADMIN".equals(newRole)) {
                throw new RuntimeException("不能取消当前登录管理员的管理员权限");
            }
            if ("ADMIN".equalsIgnoreCase(oldRole) && !"ADMIN".equalsIgnoreCase(newRole)) {
                long adminCount = userRepository.findAll().stream()
                        .filter(u -> "ADMIN".equalsIgnoreCase(u.getRole())).count();
                if (adminCount <= 1) throw new RuntimeException("系统至少需要保留一个管理员账号");
            }
            target.setRole(newRole);

            if (body.containsKey("className")) {
                target.setClassName("STUDENT".equals(newRole)
                        ? trimToNull(body.get("className") == null ? null : body.get("className").toString())
                        : null);
            } else if (!"STUDENT".equals(newRole)) {
                target.setClassName(null);
            }

            if ("TEACHER".equals(newRole)) {
                if (body.containsKey("teacherType") && body.get("teacherType") != null) {
                    target.setTeacherType(normalizeTeacherType(body.get("teacherType").toString()));
                } else if (target.getTeacherType() == null || target.getTeacherType().isBlank()) {
                    target.setTeacherType("EXAM_SETTER");
                }
            } else {
                target.setTeacherType(null);
            }

            if (body.get("password") != null && !body.get("password").toString().trim().isEmpty()) {
                target.setPassword(passwordEncoder.encode(body.get("password").toString().trim()));
                target.setFailCount(0);
                target.setLockTime(null);
            }

            User saved = userRepository.save(target);
            log(admin, "修改账号", saved.getUsername(), "角色:" + oldRole + "->" + newRole);
            return ResponseEntity.ok(toSafeUserMap(saved));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @PostMapping("/user/{id}/reset-password")
    public ResponseEntity<?> resetPassword(@PathVariable Long id,
                                           @RequestParam(required = false, defaultValue = "123456") String newPassword,
                                           @RequestHeader(value = "X-User-Id", required = false) Long adminId,
                                           @RequestHeader(value = "X-User-Role", required = false) String adminRole) {
        try {
            User admin = requireAdmin(adminId, adminRole);
            if (newPassword == null || newPassword.trim().isEmpty()) {
                throw new RuntimeException("新密码不能为空");
            }
            User target = userRepository.findById(id)
                    .orElseThrow(() -> new RuntimeException("账号不存在"));
            target.setPassword(passwordEncoder.encode(newPassword.trim()));
            target.setFailCount(0);
            target.setLockTime(null);
            userRepository.save(target);
            log(admin, "重置密码", target.getUsername(), "密码已重置");
            return ResponseEntity.ok(Map.of("message", "密码重置成功"));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @PostMapping("/user/{id}/unlock")
    public ResponseEntity<?> unlockUser(@PathVariable Long id,
                                        @RequestHeader(value = "X-User-Id", required = false) Long adminId,
                                        @RequestHeader(value = "X-User-Role", required = false) String adminRole) {
        try {
            User admin = requireAdmin(adminId, adminRole);
            User target = userRepository.findById(id)
                    .orElseThrow(() -> new RuntimeException("账号不存在"));
            target.setFailCount(0);
            target.setLockTime(null);
            userRepository.save(target);
            log(admin, "解锁账号", target.getUsername(), "已清除锁定与失败次数");
            return ResponseEntity.ok(Map.of("message", "账号已解锁"));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @DeleteMapping("/user/{id}")
    public ResponseEntity<?> deleteUser(@PathVariable Long id,
                                        @RequestHeader(value = "X-User-Id", required = false) Long adminId,
                                        @RequestHeader(value = "X-User-Role", required = false) String adminRole) {
        try {
            User admin = requireAdmin(adminId, adminRole);
            User target = userRepository.findById(id)
                    .orElseThrow(() -> new RuntimeException("账号不存在"));
            if (admin.getId() != null && admin.getId().equals(id)) {
                throw new RuntimeException("不能删除当前登录的账号");
            }
            if ("ADMIN".equalsIgnoreCase(target.getRole())) {
                long adminCount = userRepository.findAll().stream()
                        .filter(u -> "ADMIN".equalsIgnoreCase(u.getRole())).count();
                if (adminCount <= 1) throw new RuntimeException("系统至少需要保留一个管理员账号");
            }
            userRepository.delete(target);
            log(admin, "删除账号", target.getUsername(), "角色=" + target.getRole());
            return ResponseEntity.ok(Map.of("message", "账号已删除"));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @GetMapping("/stats")
    public ResponseEntity<?> stats(@RequestHeader(value = "X-User-Id", required = false) Long adminId,
                                   @RequestHeader(value = "X-User-Role", required = false) String adminRole) {
        try {
            requireAdmin(adminId, adminRole);
            List<User> users = userRepository.findAll();
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("totalUsers", users.size());
            map.put("studentCount", users.stream().filter(u -> "STUDENT".equalsIgnoreCase(u.getRole())).count());
            map.put("teacherCount", users.stream().filter(u -> "TEACHER".equalsIgnoreCase(u.getRole())).count());
            map.put("adminCount", users.stream().filter(u -> "ADMIN".equalsIgnoreCase(u.getRole())).count());
            map.put("courseCount", courseRepository.count());
            map.put("questionCount", questionRepository.count());
            map.put("paperCount", paperRepository.count());
            map.put("examCount", examRepository.count());
            map.put("answerCount", answerRecordRepository.count());
            map.put("scoreCount", scoreRecordRepository.count());
            map.put("configCount", systemConfigService.getAll().size());
            map.put("backupCount", backupRecordRepository.count());
            map.put("logCount", adminOperationLogRepository.count());
            return ResponseEntity.ok(map);
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @GetMapping("/configs")
    public ResponseEntity<?> getConfigs(@RequestHeader(value = "X-User-Id", required = false) Long adminId,
                                        @RequestHeader(value = "X-User-Role", required = false) String adminRole) {
        try {
            requireAdmin(adminId, adminRole);
            return ResponseEntity.ok(systemConfigService.getAll());
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @PutMapping("/configs")
    public ResponseEntity<?> updateConfigs(@RequestBody Map<String, String> values,
                                           @RequestHeader(value = "X-User-Id", required = false) Long adminId,
                                           @RequestHeader(value = "X-User-Role", required = false) String adminRole) {
        try {
            User admin = requireAdmin(adminId, adminRole);
            systemConfigService.batchUpdate(values,
                    admin.getRealName() == null || admin.getRealName().isBlank()
                            ? admin.getUsername() : admin.getRealName());
            log(admin, "修改系统参数", "system_config", "更新 " + (values == null ? 0 : values.size()) + " 项参数");
            return ResponseEntity.ok(Map.of("message", "系统参数保存成功"));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @GetMapping("/backup/export")
    public void exportBackup(@RequestParam(defaultValue = "json") String type,
                             @RequestHeader(value = "X-User-Id", required = false) Long adminId,
                             @RequestHeader(value = "X-User-Role", required = false) String adminRole,
                             HttpServletResponse response) throws IOException {
        try {
            User admin = requireAdmin(adminId, adminRole);
            String t = type == null ? "json" : type.trim().toLowerCase();
            if (!"json".equals(t) && !"sql".equals(t)) {
                throw new RuntimeException("不支持的备份格式：" + type);
            }
            List<User> users = userRepository.findAll();
            List<Course> courses = courseRepository.findAll();
            List<Question> questions = questionRepository.findAll();
            List<Paper> papers = paperRepository.findAll();
            List<Exam> exams = examRepository.findAll();
            List<AnswerRecord> answers = answerRecordRepository.findAll();
            List<ScoreRecord> scores = scoreRecordRepository.findAll();
            List<SystemConfig> configs = systemConfigService.getAll();
            int totalRecords = users.size() + courses.size() + questions.size() + papers.size()
                    + exams.size() + answers.size() + scores.size() + configs.size();

            String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"));
            String fileName = "exam_backup_" + timestamp + "." + t;
            byte[] data;
            if ("json".equals(t)) {
                Map<String, Object> root = new LinkedHashMap<>();
                root.put("exportTime", LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
                root.put("systemName", systemConfigService.getString("system.name", "在线考试系统"));
                root.put("version", "1.0");
                Map<String, Object> tables = new LinkedHashMap<>();
                tables.put("sys_user", users);
                tables.put("course", courses);
                tables.put("question", questions);
                tables.put("paper", papers);
                tables.put("exam", exams);
                tables.put("answer_record", answers);
                tables.put("score_record", scores);
                tables.put("system_config", configs);
                root.put("tables", tables);
                data = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsBytes(root);
                response.setContentType("application/json;charset=UTF-8");
            } else {
                String sql = buildSqlBackup(users, courses, questions, papers, exams, answers, scores, configs);
                data = sql.getBytes(StandardCharsets.UTF_8);
                response.setContentType("text/plain;charset=UTF-8");
            }
            String summary = String.format("用户:%d, 课程:%d, 题目:%d, 试卷:%d, 考试:%d, 答题:%d, 成绩:%d, 参数:%d",
                    users.size(), courses.size(), questions.size(), papers.size(), exams.size(),
                    answers.size(), scores.size(), configs.size());
            BackupRecord record = new BackupRecord();
            record.setFileName(fileName);
            record.setBackupType(t.toUpperCase());
            record.setTotalRecords(totalRecords);
            record.setSummary(summary);
            record.setOperatorName(admin.getRealName() == null || admin.getRealName().isBlank()
                    ? admin.getUsername() : admin.getRealName());
            record.setCreateTime(LocalDateTime.now());
            backupRecordRepository.save(record);

            response.setCharacterEncoding("UTF-8");
            String encoded = URLEncoder.encode(fileName, StandardCharsets.UTF_8).replace("+", "%20");
            response.setHeader("Content-Disposition", "attachment;filename*=utf-8''" + encoded);
            response.setContentLength(data.length);
            response.getOutputStream().write(data);
            response.getOutputStream().flush();
            log(admin, "数据备份", fileName, t.toUpperCase() + " 格式，共 " + totalRecords + " 条记录");
        } catch (Exception e) {
            if (!response.isCommitted()) {
                response.reset();
                response.setStatus(400);
                response.setCharacterEncoding("UTF-8");
                response.setContentType("text/plain;charset=UTF-8");
                response.getWriter().write(e.getMessage() == null ? "备份失败" : e.getMessage());
            }
        }
    }

    @GetMapping("/backups")
    public ResponseEntity<?> listBackups(@RequestHeader(value = "X-User-Id", required = false) Long adminId,
                                         @RequestHeader(value = "X-User-Role", required = false) String adminRole) {
        try {
            requireAdmin(adminId, adminRole);
            return ResponseEntity.ok(backupRecordRepository.findTop50ByOrderByCreateTimeDesc());
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    @GetMapping("/logs")
    public ResponseEntity<?> listLogs(@RequestHeader(value = "X-User-Id", required = false) Long adminId,
                                      @RequestHeader(value = "X-User-Role", required = false) String adminRole) {
        try {
            requireAdmin(adminId, adminRole);
            return ResponseEntity.ok(adminOperationLogRepository.findTop100ByOrderByCreateTimeDesc());
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(e.getMessage());
        }
    }

    private String buildSqlBackup(List<User> users, List<Course> courses, List<Question> questions,
                                  List<Paper> papers, List<Exam> exams, List<AnswerRecord> answers,
                                  List<ScoreRecord> scores, List<SystemConfig> configs) {
        StringBuilder sb = new StringBuilder();
        sb.append("-- 在线考试系统数据备份\n-- 生成时间: ")
                .append(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")))
                .append("\nSET NAMES utf8mb4;\n\n");
        sb.append("-- sys_user\n");
        for (User u : users) {
            sb.append("INSERT INTO sys_user (id, username, password, real_name, role, teacher_type, class_name, fail_count, lock_time) VALUES (")
                    .append(sqlNum(u.getId())).append(", ")
                    .append(sqlStr(u.getUsername())).append(", ")
                    .append(sqlStr(u.getPassword())).append(", ")
                    .append(sqlStr(u.getRealName())).append(", ")
                    .append(sqlStr(u.getRole())).append(", ")
                    .append(sqlStr(u.getTeacherType())).append(", ")
                    .append(sqlStr(u.getClassName())).append(", ")
                    .append(sqlNum(u.getFailCount())).append(", ")
                    .append(sqlTime(u.getLockTime())).append(");\n");
        }
        sb.append("\n-- course\n");
        for (Course c : courses) {
            sb.append("INSERT INTO course (id, course_name, teacher_id) VALUES (")
                    .append(sqlNum(c.getId())).append(", ")
                    .append(sqlStr(c.getCourseName())).append(", ")
                    .append(sqlNum(c.getTeacherId())).append(");\n");
        }
        sb.append("\n-- question\n");
        for (Question q : questions) {
            sb.append("INSERT INTO question (id, course_id, type, content, options, answer, score, tags, difficulty) VALUES (")
                    .append(sqlNum(q.getId())).append(", ")
                    .append(sqlNum(q.getCourseId())).append(", ")
                    .append(sqlStr(q.getType())).append(", ")
                    .append(sqlStr(q.getContent())).append(", ")
                    .append(sqlStr(q.getOptions())).append(", ")
                    .append(sqlStr(q.getAnswer())).append(", ")
                    .append(sqlNum(q.getScore())).append(", ")
                    .append(sqlStr(q.getTags())).append(", ")
                    .append(sqlNum(q.getDifficulty())).append(");\n");
        }
        sb.append("\n-- paper\n");
        for (Paper p : papers) {
            sb.append("INSERT INTO paper (id, course_id, title, total_score, question_ids) VALUES (")
                    .append(sqlNum(p.getId())).append(", ")
                    .append(sqlNum(p.getCourseId())).append(", ")
                    .append(sqlStr(p.getTitle())).append(", ")
                    .append(sqlNum(p.getTotalScore())).append(", ")
                    .append(sqlStr(p.getQuestionIds())).append(");\n");
        }
        sb.append("\n-- exam\n");
        for (Exam e : exams) {
            sb.append("INSERT INTO exam (id, course_id, paper_id, exam_name, start_time, end_time, class_name, exam_code, status, exam_building, exam_floor, exam_room) VALUES (")
                    .append(sqlNum(e.getId())).append(", ")
                    .append(sqlNum(e.getCourseId())).append(", ")
                    .append(sqlNum(e.getPaperId())).append(", ")
                    .append(sqlStr(e.getExamName())).append(", ")
                    .append(sqlTime(e.getStartTime())).append(", ")
                    .append(sqlTime(e.getEndTime())).append(", ")
                    .append(sqlStr(e.getClassName())).append(", ")
                    .append(sqlStr(e.getExamCode())).append(", ")
                    .append(sqlStr(e.getStatus())).append(", ")
                    .append(sqlStr(e.getBuilding())).append(", ")
                    .append(sqlStr(e.getFloor())).append(", ")
                    .append(sqlStr(e.getRoom())).append(");\n");
        }
        sb.append("\n-- answer_record\n");
        for (AnswerRecord a : answers) {
            sb.append("INSERT INTO answer_record (id, exam_id, student_id, question_id, student_answer, score) VALUES (")
                    .append(sqlNum(a.getId())).append(", ")
                    .append(sqlNum(a.getExamId())).append(", ")
                    .append(sqlNum(a.getStudentId())).append(", ")
                    .append(sqlNum(a.getQuestionId())).append(", ")
                    .append(sqlStr(a.getStudentAnswer())).append(", ")
                    .append(sqlNum(a.getScore())).append(");\n");
        }
        sb.append("\n-- score_record\n");
        for (ScoreRecord s : scores) {
            sb.append("INSERT INTO score_record (id, exam_id, student_id, objective_score, subjective_score, total_score, is_published, submitted, adjust_reason) VALUES (")
                    .append(sqlNum(s.getId())).append(", ")
                    .append(sqlNum(s.getExamId())).append(", ")
                    .append(sqlNum(s.getStudentId())).append(", ")
                    .append(sqlNum(s.getObjectiveScore())).append(", ")
                    .append(sqlNum(s.getSubjectiveScore())).append(", ")
                    .append(sqlNum(s.getTotalScore())).append(", ")
                    .append(sqlBool(s.getIsPublished())).append(", ")
                    .append(sqlBool(s.getSubmitted())).append(", ")
                    .append(sqlStr(s.getAdjustReason())).append(");\n");
        }
        sb.append("\n-- system_config\n");
        for (SystemConfig c : configs) {
            sb.append("INSERT INTO system_config (id, config_key, config_value, description, group_name, updated_time, updated_by) VALUES (")
                    .append(sqlNum(c.getId())).append(", ")
                    .append(sqlStr(c.getConfigKey())).append(", ")
                    .append(sqlStr(c.getConfigValue())).append(", ")
                    .append(sqlStr(c.getDescription())).append(", ")
                    .append(sqlStr(c.getGroupName())).append(", ")
                    .append(sqlTime(c.getUpdatedTime())).append(", ")
                    .append(sqlStr(c.getUpdatedBy())).append(");\n");
        }
        return sb.toString();
    }

    private String sqlNum(Number n) { return n == null ? "NULL" : n.toString(); }
    private String sqlBool(Boolean b) { return b == null ? "NULL" : (b ? "1" : "0"); }
    private String sqlTime(LocalDateTime t) {
        if (t == null) return "NULL";
        return "'" + t.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")) + "'";
    }
    private String sqlStr(String s) {
        if (s == null) return "NULL";
        return "'" + s.replace("\\", "\\\\").replace("'", "''") + "'";
    }
}