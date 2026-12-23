package org.example.repository;

import org.example.entity.ScoreRecord;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface ScoreRecordRepository extends JpaRepository<ScoreRecord, Long> {
    Optional<ScoreRecord> findByExamIdAndStudentId(Long examId, Long studentId);
    List<ScoreRecord> findByExamId(Long examId);
    List<ScoreRecord> findByStudentId(Long studentId);
}