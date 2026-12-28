package com.manga.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("manga_project_turn_stage")
public class ProjectTurnStage {
    @TableId(type = IdType.AUTO)
    private Long id;
    @JsonIgnore
    private Long turnId;
    private String stageKey;
    private String runId;
    private Long chapterId;
    private String chapterTitle;
    private String agent;
    private String status;
    private String model;
    private String summary;
    private String errorMessage;
    private LocalDateTime startedAt;
    private LocalDateTime finishedAt;
}
