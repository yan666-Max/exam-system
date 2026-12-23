package org.example.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "exam")
public class Exam {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long courseId;
    private Long paperId;
    private String examName;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    private String className;
    private String examCode;
    private String status;

    @Column(name = "exam_building")
    private String building; // 如：功德楼

    @Column(name = "exam_floor")
    private String floor;    // 如：第二层

    @Column(name = "exam_room")
    private String room;     // 如：205班
}