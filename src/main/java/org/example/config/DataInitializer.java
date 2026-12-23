package org.example.config;

import lombok.RequiredArgsConstructor;
import org.example.entity.Course;
import org.example.entity.Question;
import org.example.entity.User;
import org.example.repository.CourseRepository;
import org.example.repository.QuestionRepository;
import org.example.repository.UserRepository;
import org.example.service.SystemConfigService;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
@RequiredArgsConstructor
public class DataInitializer implements CommandLineRunner {

    private final UserRepository userRepository;
    private final CourseRepository courseRepository;
    private final QuestionRepository questionRepository;
    private final SystemConfigService systemConfigService;
    private final BCryptPasswordEncoder passwordEncoder;

    @Override
    public void run(String... args) {
        systemConfigService.ensureDefaults();
        initUsers();
        initCourseAndQuestions();
    }

    private void initUsers() {
        createIfAbsent("admin",    "123456", "系统管理员", "ADMIN",   null,       null);
        createIfAbsent("teacher",  "123456", "张老师",     "TEACHER", null,       "EXAM_SETTER");
        createIfAbsent("teacher2", "123456", "王老师",     "TEACHER", null,       "GENERAL");
        createIfAbsent("student1", "123456", "李小明",     "STUDENT", "软件1班",   null);
        createIfAbsent("student2", "123456", "王小红",     "STUDENT", "软件1班",   null);
        createIfAbsent("student3", "123456", "赵小刚",     "STUDENT", "软件2班",   null);
    }

    private void createIfAbsent(String username, String rawPassword, String realName,
                                String role, String className, String teacherType) {
        Optional<User> optional = userRepository.findByUsername(username);
        if (optional.isPresent()) {
            User u = optional.get();
            if ("TEACHER".equalsIgnoreCase(u.getRole())
                    && (u.getTeacherType() == null || u.getTeacherType().isBlank())
                    && teacherType != null) {
                u.setTeacherType(teacherType);
                userRepository.save(u);
            }
            return;
        }
        User u = new User();
        u.setUsername(username);
        u.setPassword(passwordEncoder.encode(rawPassword));
        u.setRealName(realName);
        u.setRole(role);
        u.setClassName(className);
        u.setTeacherType("TEACHER".equalsIgnoreCase(role) ? teacherType : null);
        u.setFailCount(0);
        userRepository.save(u);
    }

    private void initCourseAndQuestions() {
        Long defaultTeacherId = userRepository.findByUsername("teacher")
                .map(User::getId)
                .orElse(0L);

        Course course;
        if (courseRepository.count() == 0) {
            course = new Course();
            course.setCourseName("Java程序设计");
            // 【修复】初始化默认课程时设置 teacherId
            course.setTeacherId(defaultTeacherId);
            course = courseRepository.save(course);
        } else {
            course = courseRepository.findAll().get(0);
            // 兼容已有脏数据：如果已有课程 teacherId 为空，补一个默认值
            if (course.getTeacherId() == null) {
                course.setTeacherId(defaultTeacherId);
                course = courseRepository.save(course);
            }
        }

        if (questionRepository.count() > 0) return;

        Long cid = course.getId();
        questionRepository.save(build(cid, "SINGLE", "Java 中 int 类型占几个字节？",
                "A.1,B.2,C.4,D.8", "C", 5, "Java基础", 1));
        questionRepository.save(build(cid, "SINGLE", "下列哪个不是 Java 的关键字？",
                "A.class,B.interface,C.String,D.void", "C", 5, "Java基础", 1));
        questionRepository.save(build(cid, "MULTIPLE", "以下哪些属于 Java 的基本数据类型？",
                "A.int,B.String,C.boolean,D.Integer", "A,C", 10, "Java基础", 2));
        questionRepository.save(build(cid, "MULTIPLE", "以下哪些是面向对象的特征？",
                "A.封装,B.继承,C.多态,D.编译", "A,B,C", 10, "面向对象", 2));
        questionRepository.save(build(cid, "JUDGE", "Java 是一种面向对象的编程语言。",
                "A.正确,B.错误", "A", 5, "Java基础", 1));
        questionRepository.save(build(cid, "ESSAY", "请简述 Java 中接口与抽象类的区别。",
                null,
                "接口只能包含抽象方法（Java 8 后可有默认方法），抽象类可以有构造方法和成员变量；一个类可实现多个接口但只能继承一个抽象类。",
                20, "面向对象", 3));
    }

    private Question build(Long courseId, String type, String content, String options,
                           String answer, int score, String tags, int difficulty) {
        Question q = new Question();
        q.setCourseId(courseId);
        q.setType(type);
        q.setContent(content);
        q.setOptions(options);
        q.setAnswer(answer);
        q.setScore(score);
        q.setTags(tags);
        q.setDifficulty(difficulty);
        return q;
    }
}