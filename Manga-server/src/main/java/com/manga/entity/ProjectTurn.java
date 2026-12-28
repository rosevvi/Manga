package com.manga.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.manga.common.enums.ProjectTurnKind;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
@TableName("manga_project_turn")
public class ProjectTurn {
    @TableId(type = IdType.AUTO)
    private Long id;
    @JsonIgnore
    private Long projectId;
    @JsonIgnore
    private Long userId;
    @JsonIgnore
    private Long taskId;
    private ProjectTurnKind kind;
    private String content;
    private String runId;
    private LocalDateTime createdAt;

    @TableField(exist = false)
    private String status;
    @TableField(exist = false)
    private String errorMessage;
    @TableField(exist = false)
    private String answer;
    @TableField(exist = false)
    @JsonInclude(JsonInclude.Include.ALWAYS)
    private List<ProjectTurnStage> stages = new ArrayList<>();
}
