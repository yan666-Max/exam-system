CREATE DATABASE IF NOT EXISTS exam_system DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
USE exam_system;

CREATE TABLE IF NOT EXISTS sys_user (
                                        id BIGINT NOT NULL AUTO_INCREMENT,
                                        username VARCHAR(64) NOT NULL,
    password VARCHAR(255) NOT NULL,
    real_name VARCHAR(64),
    role VARCHAR(32) NOT NULL,
    teacher_type VARCHAR(32),
    class_name VARCHAR(64),
    fail_count INT DEFAULT 0,
    lock_time DATETIME,
    PRIMARY KEY (id),
    UNIQUE KEY uk_username (username)
    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS course (
                                      id BIGINT NOT NULL AUTO_INCREMENT,
                                      course_name VARCHAR(128),
    teacher_id BIGINT,
    PRIMARY KEY (id)
    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS question (
                                        id BIGINT NOT NULL AUTO_INCREMENT,
                                        course_id BIGINT,
                                        type VARCHAR(16),
    content TEXT,
    options TEXT,
    answer TEXT,
    score INT,
    tags VARCHAR(255),
    difficulty INT,
    PRIMARY KEY (id)
    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS paper (
                                     id BIGINT NOT NULL AUTO_INCREMENT,
                                     course_id BIGINT,
                                     title VARCHAR(255),
    total_score INT,
    question_ids TEXT,
    PRIMARY KEY (id)
    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS exam (
                                    id BIGINT NOT NULL AUTO_INCREMENT,
                                    course_id BIGINT,
                                    paper_id BIGINT,
                                    exam_name VARCHAR(255),
    start_time DATETIME,
    end_time DATETIME,
    class_name VARCHAR(64),
    exam_code VARCHAR(32),
    status VARCHAR(32),
    exam_building VARCHAR(64),
    exam_floor VARCHAR(64),
    exam_room VARCHAR(64),
    PRIMARY KEY (id)
    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS answer_record (
                                             id BIGINT NOT NULL AUTO_INCREMENT,
                                             exam_id BIGINT,
                                             student_id BIGINT,
                                             question_id BIGINT,
                                             student_answer TEXT,
                                             score INT DEFAULT 0,
                                             PRIMARY KEY (id),
    KEY idx_exam_student (exam_id, student_id),
    KEY idx_exam_question (exam_id, question_id),
    UNIQUE KEY uk_answer_exam_student_question (exam_id, student_id, question_id)
    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS score_record (
                                            id BIGINT NOT NULL AUTO_INCREMENT,
                                            exam_id BIGINT,
                                            student_id BIGINT,
                                            objective_score INT DEFAULT 0,
                                            subjective_score INT DEFAULT 0,
                                            total_score INT DEFAULT 0,
                                            is_published TINYINT(1) DEFAULT 0,
    submitted TINYINT(1) DEFAULT 0,
    adjust_reason TEXT,
    PRIMARY KEY (id),
    KEY idx_exam (exam_id),
    KEY idx_student (student_id),
    UNIQUE KEY uk_score_exam_student (exam_id, student_id)
    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS exam_session (
                                            id BIGINT NOT NULL AUTO_INCREMENT,
                                            student_id BIGINT NOT NULL,
                                            exam_id BIGINT NOT NULL,
                                            last_active_time DATETIME,
                                            expire_time DATETIME,
                                            PRIMARY KEY (id),
    UNIQUE KEY uk_student (student_id)
    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS exam_seat (
                                         id BIGINT NOT NULL AUTO_INCREMENT,
                                         exam_id BIGINT NOT NULL,
                                         student_id BIGINT NOT NULL,
                                         ticket_no VARCHAR(32) NOT NULL,
    seat_no INT NOT NULL,
    building VARCHAR(64),
    floor VARCHAR(64),
    room VARCHAR(64),
    full_location VARCHAR(255),
    create_time DATETIME,
    PRIMARY KEY (id),
    UNIQUE KEY uk_exam_student (exam_id, student_id),
    UNIQUE KEY uk_exam_ticket (exam_id, ticket_no),
    UNIQUE KEY uk_exam_seat_no (exam_id, seat_no)
    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS system_config (
                                             id BIGINT NOT NULL AUTO_INCREMENT,
                                             config_key VARCHAR(128) NOT NULL,
    config_value TEXT,
    description VARCHAR(255),
    group_name VARCHAR(64),
    updated_time DATETIME,
    updated_by VARCHAR(64),
    PRIMARY KEY (id),
    UNIQUE KEY uk_config_key (config_key)
    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS backup_record (
                                             id BIGINT NOT NULL AUTO_INCREMENT,
                                             file_name VARCHAR(255),
    backup_type VARCHAR(16),
    total_records INT,
    operator_name VARCHAR(64),
    create_time DATETIME,
    summary TEXT,
    PRIMARY KEY (id)
    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS admin_operation_log (
                                                   id BIGINT NOT NULL AUTO_INCREMENT,
                                                   operator_name VARCHAR(64),
    operation VARCHAR(64),
    target VARCHAR(128),
    detail TEXT,
    create_time DATETIME,
    PRIMARY KEY (id)
    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;