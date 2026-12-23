package org.example.repository;

import org.example.entity.AdminOperationLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface AdminOperationLogRepository extends JpaRepository<AdminOperationLog, Long> {
    List<AdminOperationLog> findTop100ByOrderByCreateTimeDesc();
}