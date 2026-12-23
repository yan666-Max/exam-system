package org.example.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "sys_user")
public class User {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(unique = true, nullable = false)
    private String username;

    private String password;

    @Column(name = "real_name")
    private String realName;

    private String role; // STUDENT, TEACHER, ADMIN

    @Column(name = "teacher_type")
    private String teacherType; // 仅 TEACHER 使用：EXAM_SETTER(出题老师), GENERAL(一般老师)

    @Column(name = "class_name")
    private String className;

    @Column(name = "fail_count")
    private Integer failCount = 0;

    @Column(name = "lock_time")
    private LocalDateTime lockTime;
}