package org.example.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "exam_seat", uniqueConstraints = {
        @UniqueConstraint(name = "uk_exam_student", columnNames = {"exam_id", "student_id"}),
        @UniqueConstraint(name = "uk_exam_ticket", columnNames = {"exam_id", "ticket_no"}),
        @UniqueConstraint(name = "uk_exam_seat_no", columnNames = {"exam_id", "seat_no"})
})
public class ExamSeat {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "exam_id", nullable = false)
    private Long examId;

    @Column(name = "student_id", nullable = false)
    private Long studentId;

    @Column(name = "ticket_no", nullable = false, length = 32)
    private String ticketNo; // 考号

    @Column(name = "seat_no", nullable = false)
    private Integer seatNo; // 座位号，如 20

    @Column(name = "building")
    private String building;

    @Column(name = "floor")
    private String floor;

    @Column(name = "room")
    private String room;

    @Column(name = "full_location", length = 255)
    private String fullLocation; // 如：功德楼第二层205班20号

    @Column(name = "create_time")
    private LocalDateTime createTime;
}