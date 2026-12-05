package com.manga.service;

import com.manga.common.enums.StoryboardShotStatus;
import com.manga.entity.StoryboardShot;
import lombok.AccessLevel;
import lombok.Getter;
import org.springframework.util.StringUtils;

/** 在一次概览查询内累加分镜数量、时长和生成状态。 */
@Getter(AccessLevel.PACKAGE)
final class ProjectOverviewShotProgress {

    /** 已计入汇总的镜头数。 */
    private int count;
    /** 镜头累计时长，单位为秒。 */
    private int durationSeconds;
    /** 已设置画面图片的镜头数。 */
    private int imageCount;
    /** 状态为 READY 或 COMPLETED 的镜头数。 */
    private int readyCount;
    /** 状态为 COMPLETED 的镜头数。 */
    private int completedCount;
    /** 当前用户已有成功发布视频的镜头数。 */
    private int videoCount;

    /** 以相同的计算规则汇总项目和章节的分镜。 */
    void add(StoryboardShot shot, boolean hasVideo) {
        count++;
        Integer duration = shot.getDurationSeconds();
        durationSeconds += duration == null ? 0 : Math.max(0, duration);
        if (StringUtils.hasText(shot.getImageUrl())) {
            imageCount++;
        }
        if (hasVideo) {
            videoCount++;
        }
        if (shot.getStatus() == StoryboardShotStatus.COMPLETED) {
            completedCount++;
            readyCount++;
        } else if (shot.getStatus() == StoryboardShotStatus.READY) {
            readyCount++;
        }
    }
}
