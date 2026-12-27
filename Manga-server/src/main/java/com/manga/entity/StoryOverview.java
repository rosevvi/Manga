package com.manga.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("manga_story_overview")
public class StoryOverview {
    @TableId(type = IdType.INPUT)
    private Long projectId;
    private Long revision;
    private Long throughChapterId;
    private String overridesJson;
}
