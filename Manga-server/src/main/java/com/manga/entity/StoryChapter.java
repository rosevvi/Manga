package com.manga.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.manga.common.enums.StoryStatus;
import lombok.Data;

@Data
@TableName("manga_story_chapter")
public class StoryChapter {
    @TableId(type = IdType.INPUT)
    private Long chapterId;
    private Long turnId;
    private Long projectId;
    private Long ownerId;
    private Long version;
    private Long sourceRevision;
    private StoryStatus analysisStatus;
    private StoryStatus writingStatus;
    private String analysisLog;
    private String writingLog;
    private String analysisJson;
    private String feedback;
    private Long editionId;
    private Integer sceneCount;
    private String currentSynopsis;
    private String productionMode;
}
