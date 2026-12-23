package org.example.entity;

import jakarta.persistence.*;
import lombok.Data;

@Data
@Entity
@Table(name = "course")
public class Course {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String courseName;

    // 默认值 0L，避免任何情况下 teacherId 为 null 导致数据库 NOT NULL 报错
    @Column(name = "teacher_id", nullable = false)
    private Long teacherId = 0L;
}