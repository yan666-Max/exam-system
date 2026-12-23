package org.example.dto;

import com.alibaba.excel.annotation.ExcelProperty;
import lombok.Data;

@Data
public class ScoreExportDTO {
    @ExcelProperty("学号/工号")
    private String username;

    @ExcelProperty("学生姓名")
    private String realName;

    @ExcelProperty("客观题得分")
    private Integer objectiveScore;

    @ExcelProperty("主观题得分")
    private Integer subjectiveScore;

    @ExcelProperty("总分")
    private Integer totalScore;
}