package org.example.entity;

import jakarta.persistence.*;
import lombok.Data;

@Data
@Entity
@Table(name = "answer_record", uniqueConstraints = {
        @UniqueConstraint(name = "uk_answer_exam_student_question", columnNames = {"exam_id", "student_id", "question_id"})
})
public class AnswerRecord {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long examId;
    private Long studentId;
    private Long questionId;

    @Column(columnDefinition = "TEXT")
    private String studentAnswer;

    private Integer score;
}