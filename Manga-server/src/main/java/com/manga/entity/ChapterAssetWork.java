package com.manga.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("manga_chapter_asset_work")
public class ChapterAssetWork {
    @TableId(type = IdType.INPUT)
    private Long chapterId;
    private String runId;
    private long storyVersion;
    private String recognitionModel;
    private String designModel;
    private LocalDateTime startedAt;
    private LocalDateTime identifiedAt;
    private LocalDateTime designStartedAt;
    private LocalDateTime finishedAt;
    private int assetCount;
    private int designTotal;
    private int designDone;
    private String targetLabel;
}
