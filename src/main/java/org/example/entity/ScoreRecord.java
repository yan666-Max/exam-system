package org.example.entity;

import jakarta.persistence.*;
import lombok.Data;

@Data
@Entity
@Table(name = "score_record", uniqueConstraints = {
        @UniqueConstraint(name = "uk_score_exam_student", columnNames = {"exam_id", "student_id"})
})
public class ScoreRecord {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long examId;
    private Long studentId;
    private Integer objectiveScore;
    private Integer subjectiveScore;
    private Integer totalScore;

    @Column(name = "is_published")
    private Boolean isPublished;

    @Column(name = "submitted")
    private Boolean submitted;

    @Column(name = "adjust_reason", columnDefinition = "TEXT")
    private String adjustReason;
}