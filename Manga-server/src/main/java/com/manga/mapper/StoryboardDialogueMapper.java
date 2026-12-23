package com.manga.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.manga.common.enums.TtsSynthesisStatus;
import com.manga.entity.StoryboardDialogue;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 导演场次独立对白时间线数据访问契约，所有 SQL 统一维护在 XML 中。
 */
public interface StoryboardDialogueMapper extends BaseMapper<StoryboardDialogue> {

    /**
     * 按单个场次顺序查询对白列表。
     *
     * @param projectId 项目主键
     * @param sceneId 导演场次主键
     * @return 按 sort_order 升序排列的对白列表
     */
    List<StoryboardDialogue> findBySceneId(@Param("projectId") long projectId, @Param("sceneId") long sceneId);

    /**
     * 批量按场次主键集合查询全部对白，避免 N+1 查询与多表联查。
     *
     * @param projectId 项目主键
     * @param sceneIds 场次主键列表（非空）
     * @return 按 scene_id、sort_order 排列的对白列表
     */
    List<StoryboardDialogue> findBySceneIds(@Param("projectId") long projectId, @Param("sceneIds") List<Long> sceneIds);

    /**
     * 按项目与主键查询单条场次对白。
     *
     * @param projectId 项目主键
     * @param dialogueId 对白主键
     * @return 对白实体，不存在返回 null
     */
    StoryboardDialogue findByProjectAndId(@Param("projectId") long projectId, @Param("dialogueId") long dialogueId);

    /**
     * 更新单条场次对白内容与时间偏移。
     *
     * @param dialogue 更新后的对白实体
     * @param projectId 项目主键
     * @return 受影响行数
     */
    int updateInProject(@Param("dialogue") StoryboardDialogue dialogue, @Param("projectId") long projectId);

    /**
     * 回写单条对白的 TTS 干声地址、实测精确时长、结束时间偏移及合成状态。
     *
     * @param projectId 项目主键
     * @param dialogueId 对白主键
     * @param audioArtifactId 可选产物主键
     * @param audioUrl 音频站内路径或播放地址
     * @param actualDurationMs 实测音频时长（毫秒）
     * @param endOffsetMs 同步更新后的结束时间偏移（毫秒，可为空）
     * @param ttsStatus 合成状态
     * @param actor 操作者标识
     * @return 受影响行数
     */
    int updateTtsResult(
            @Param("projectId") long projectId,
            @Param("dialogueId") long dialogueId,
            @Param("audioArtifactId") Long audioArtifactId,
            @Param("audioUrl") String audioUrl,
            @Param("actualDurationMs") Integer actualDurationMs,
            @Param("endOffsetMs") Integer endOffsetMs,
            @Param("ttsStatus") TtsSynthesisStatus ttsStatus,
            @Param("actor") String actor);

    /**
     * 删除指定场次下不在保留列表中的对白条目。
     *
     * @param projectId 项目主键
     * @param sceneId 导演场次主键
     * @param keepIds 需要保留的对白主键列表（为空时清空全场对白）
     * @return 受影响行数
     */
    int deleteMissingInScene(
            @Param("projectId") long projectId,
            @Param("sceneId") long sceneId,
            @Param("keepIds") List<Long> keepIds);
}
