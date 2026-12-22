package com.manga.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.manga.entity.StoryboardScene;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 分镜导演场次数据访问契约，所有自定义查询与更新统一定义在 XML 中。
 */
public interface StoryboardSceneMapper extends BaseMapper<StoryboardScene> {

    /**
     * 按项目及可选章节顺序查询导演场次列表。
     *
     * @param projectId 项目主键
     * @param chapterId 章节主键（可为空）
     * @return 按 sort_order 升序排列的场次列表
     */
    List<StoryboardScene> findByProject(@Param("projectId") long projectId, @Param("chapterId") Long chapterId);

    /**
     * 按项目与场次主键精确查询单个导演场次。
     *
     * @param projectId 项目主键
     * @param sceneId 导演场次主键
     * @return 导演场次实体，不存在返回 null
     */
    StoryboardScene findByProjectAndId(@Param("projectId") long projectId, @Param("sceneId") long sceneId);

    /**
     * 查询项目（或章节）内下一个可用排序序号。
     *
     * @param projectId 项目主键
     * @param chapterId 章节主键（可为空）
     * @return 下一个正整数排序号
     */
    int findNextSortOrder(@Param("projectId") long projectId, @Param("chapterId") Long chapterId);

    /**
     * 按项目归属更新导演场次全部可编辑字段及语义版本。
     *
     * @param scene 更新后的场次实体
     * @param projectId 项目主键
     * @return 受影响行数
     */
    int updateInProject(@Param("scene") StoryboardScene scene, @Param("projectId") long projectId);

    /**
     * 按项目与主键删除导演场次。
     *
     * @param projectId 项目主键
     * @param sceneId 导演场次主键
     * @return 受影响行数
     */
    int deleteInProject(@Param("projectId") long projectId, @Param("sceneId") long sceneId);
}
