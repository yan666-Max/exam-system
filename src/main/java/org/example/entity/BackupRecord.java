package org.example.entity;

import jakarta.persistence.*;
import lombok.Data;
import java.time.LocalDateTime;

@Data
@Entity
@Table(name = "backup_record")
public class BackupRecord {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String fileName;
    private String backupType;   // JSON / SQL
    private Integer totalRecords;
    private String operatorName;

    private LocalDateTime createTime;

    @Column(columnDefinition = "TEXT")
    private String summary;
}