package org.example.repository;

import org.example.entity.ExamSeat;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ExamSeatRepository extends JpaRepository<ExamSeat, Long> {
    Optional<ExamSeat> findByExamIdAndStudentId(Long examId, Long studentId);
    List<ExamSeat> findByExamId(Long examId);
    List<ExamSeat> findByStudentId(Long studentId);
    void deleteByExamId(Long examId);
}