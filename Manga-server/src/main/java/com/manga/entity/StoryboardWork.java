package com.manga.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("manga_storyboard")
public class StoryboardWork {
    @TableId(type = IdType.INPUT)
    private Long chapterId;
    private Long projectId;
    private Long ownerId;
    private long version;
    private Long storyVersion;
    private Long sourceRevision;
    private Long editionId;
    private String sourceJson;
    private String planJson;
    private String scriptsJson;
    private int beatCount;
    private int scriptCount;
    private Long turnId;
    private String jobJson;
    private String planningLog;
    private String directingLog;
    private String currentBeatId;
    private int completed;
    private int total;
}
