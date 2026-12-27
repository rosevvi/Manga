package com.manga.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("manga_script_edition")
public class ScriptEdition {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long chapterId;
    private Long sourceRevision;
    private Long parentId;
    private Integer editionNumber;
    private Long restoredFrom;
    private LocalDateTime createdAt;
    private String rawContent;
    private String scriptJson;
    private Boolean edited;
    private Long profileVersion;
    private String model;
}
