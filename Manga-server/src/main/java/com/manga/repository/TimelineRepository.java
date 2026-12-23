package com.manga.repository;

import com.manga.common.enums.TimelineExportStatus;
import com.manga.entity.Timeline;
import com.manga.entity.TimelineClip;
import com.manga.entity.TimelineTrack;
import com.manga.mapper.TimelineClipMapper;
import com.manga.mapper.TimelineMapper;
import com.manga.mapper.TimelineTrackMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * 多轨时间线、轨道与片段统一仓储，所有查询采用单表索引读取与批量内存装配，避免多表大联查。
 */
@Repository
@RequiredArgsConstructor
public class TimelineRepository {

    private final TimelineMapper timelineMapper;
    private final TimelineTrackMapper trackMapper;
    private final TimelineClipMapper clipMapper;

    /** 查询项目（及可选场次）下的全部时间线。 */
    public List<Timeline> findTimelines(long projectId, Long sceneId) {
        return timelineMapper.findByProject(projectId, sceneId);
    }

    /** 按主键查询单条时间线。 */
    public Optional<Timeline> findTimeline(long projectId, long timelineId) {
        return Optional.ofNullable(timelineMapper.findByProjectAndId(projectId, timelineId));
    }

    /** 插入时间线主记录。 */
    public Timeline insertTimeline(Timeline timeline) {
        timelineMapper.insert(timeline);
        return timeline;
    }

    /** 更新时间线元信息与混音配置。 */
    public boolean updateTimelineMeta(Timeline timeline, long projectId) {
        return timelineMapper.updateMetaInProject(timeline, projectId) > 0;
    }

    /** 回写时间线导出结果与 FFmpeg 脚本。 */
    public boolean updateExportResult(long projectId, long timelineId, TimelineExportStatus status,
            Long artifactId, String mediaUrl, String script, String error, String actor) {
        return timelineMapper.updateExportResult(projectId, timelineId, status, artifactId, mediaUrl, script, error, actor) > 0;
    }

    /** 删除时间线及其下轨道和片段。 */
    public boolean deleteTimeline(long projectId, long timelineId) {
        clipMapper.deleteByTimelineId(projectId, timelineId);
        trackMapper.deleteByTimelineId(projectId, timelineId);
        return timelineMapper.deleteInProject(projectId, timelineId) > 0;
    }

    /** 查询单条时间线的全部轨道。 */
    public List<TimelineTrack> findTracks(long projectId, long timelineId) {
        return trackMapper.findByTimelineId(projectId, timelineId);
    }

    /** 批量查询多条时间线的轨道。 */
    public List<TimelineTrack> findTracksByTimelines(long projectId, List<Long> timelineIds) {
        if (timelineIds == null || timelineIds.isEmpty()) {
            return List.of();
        }
        return trackMapper.findByTimelineIds(projectId, timelineIds);
    }

    /** 查询单条时间线的全部片段。 */
    public List<TimelineClip> findClips(long projectId, long timelineId) {
        return clipMapper.findByTimelineId(projectId, timelineId);
    }

    /** 批量查询多条时间线的片段。 */
    public List<TimelineClip> findClipsByTimelines(long projectId, List<Long> timelineIds) {
        if (timelineIds == null || timelineIds.isEmpty()) {
            return List.of();
        }
        return clipMapper.findByTimelineIds(projectId, timelineIds);
    }

    /** 插入单条轨道。 */
    public TimelineTrack insertTrack(TimelineTrack track) {
        trackMapper.insert(track);
        return track;
    }

    /** 插入单个片段。 */
    public TimelineClip insertClip(TimelineClip clip) {
        clipMapper.insert(clip);
        return clip;
    }

    /** 清空单条时间线的旧轨道与旧片段，供保存或重新装配时间线使用。 */
    public void clearTracksAndClips(long projectId, long timelineId) {
        clipMapper.deleteByTimelineId(projectId, timelineId);
        trackMapper.deleteByTimelineId(projectId, timelineId);
    }
}
