package org.example.entity;

import jakarta.persistence.*;
import lombok.Data;

@Data
@Entity
@Table(name = "question")
public class Question {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long courseId;
    private String type; // SINGLE, MULTIPLE, JUDGE, BLANK, ESSAY

    @Column(columnDefinition = "TEXT")
    private String content;

    @Column(columnDefinition = "TEXT")
    private String options;

    @Column(columnDefinition = "TEXT")
    private String answer;

    private Integer score;
    private String tags;
    private Integer difficulty;

    @Transient
    private String courseName; // 非数据库字段，用于前端展示和按课程名录入
}