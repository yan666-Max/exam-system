package org.example.repository;

import org.example.entity.AnswerRecord;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface AnswerRecordRepository extends JpaRepository<AnswerRecord, Long> {
    Optional<AnswerRecord> findByExamIdAndStudentIdAndQuestionId(Long examId, Long studentId, Long questionId);
    List<AnswerRecord> findByExamIdAndStudentId(Long examId, Long studentId);
    List<AnswerRecord> findByExamIdAndQuestionId(Long examId, Long questionId);
    List<AnswerRecord> findByExamId(Long examId);
    List<AnswerRecord> findByExamIdAndStudentIdAndQuestionIdIn(Long examId, Long studentId, Collection<Long> questionIds);
}