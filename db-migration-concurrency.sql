-- =============================================================
-- 防并发数据库迁移脚本（针对已存在的数据库 exam_system）
-- 作用：清理历史重复数据 + 为答题/成绩表补充唯一约束，
--       从数据库层杜绝并发保存/重复交卷产生脏数据。
-- 本脚本可重复执行（唯一约束已存在时会自动跳过）。
-- 执行方式：mysql -u root -p < db-migration-concurrency.sql
--          或使用 Navicat / MySQL Workbench 直接执行。
-- =============================================================

USE exam_system;

-- 1) 清理 answer_record 中重复的 (exam_id, student_id, question_id)，保留 id 最小的一条
DELETE a FROM answer_record a
JOIN answer_record b
  ON a.exam_id = b.exam_id
 AND a.student_id = b.student_id
 AND a.question_id = b.question_id
 AND a.id > b.id;

-- 2) 清理 score_record 中重复的 (exam_id, student_id)，保留 id 最小的一条
DELETE a FROM score_record a
JOIN score_record b
  ON a.exam_id = b.exam_id
 AND a.student_id = b.student_id
 AND a.id > b.id;

-- 3) 为 answer_record 增加唯一约束（已存在则跳过）
SET @idx = (SELECT COUNT(1) FROM information_schema.STATISTICS
            WHERE table_schema = DATABASE()
              AND table_name = 'answer_record'
              AND index_name = 'uk_answer_exam_student_question');
SET @ddl = IF(@idx = 0,
    'ALTER TABLE answer_record ADD UNIQUE KEY uk_answer_exam_student_question (exam_id, student_id, question_id)',
    'DO 0');
PREPARE s FROM @ddl;
EXECUTE s;
DEALLOCATE PREPARE s;

-- 4) 为 score_record 增加唯一约束（已存在则跳过）
SET @idx = (SELECT COUNT(1) FROM information_schema.STATISTICS
            WHERE table_schema = DATABASE()
              AND table_name = 'score_record'
              AND index_name = 'uk_score_exam_student');
SET @ddl = IF(@idx = 0,
    'ALTER TABLE score_record ADD UNIQUE KEY uk_score_exam_student (exam_id, student_id)',
    'DO 0');
PREPARE s FROM @ddl;
EXECUTE s;
DEALLOCATE PREPARE s;

SELECT '迁移完成：重复数据已清理，唯一约束已就绪。' AS result;
