package com.manga.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.manga.entity.StoryboardShot;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/** 定义项目分镜镜头及其顺序的数据访问契约。 */
public interface StoryboardShotMapper extends BaseMapper<StoryboardShot> {

    /** 查询项目分镜镜头列表。 */
    List<StoryboardShot> findAllByProjectId(@Param("projectId") long projectId, @Param("chapterId") Long chapterId);

    /** 按导演场次批量查询分镜镜头列表。 */
    List<StoryboardShot> findByProjectAndSceneIds(@Param("projectId") long projectId, @Param("sceneIds") List<Long> sceneIds);

    /** 查询项目内指定分镜镜头。 */
    StoryboardShot findByProjectAndId(@Param("projectId") long projectId, @Param("shotId") long shotId);

    /** 锁定镜头并读取视频提示词的中英字段供回填校验。 */
    StoryboardShot lockVideoPrompt(@Param("projectId") long projectId, @Param("shotId") long shotId);

    /** 查询项目下一个分镜顺序值。 */
    int findNextSortOrder(@Param("projectId") long projectId);

    /** 更新项目内的分镜镜头。 */
    int updateInProject(@Param("shot") StoryboardShot shot, @Param("projectId") long projectId);

    /** 更新单镜 V2 导演规格、跨镜人物状态及语义版本。 */
    int updateDirectingInProject(@Param("shot") StoryboardShot shot, @Param("projectId") long projectId);

    /** 更新当前采用的首帧记录指针，并同步预览图片地址。 */
    int adoptFirstFrame(@Param("projectId") long projectId, @Param("shotId") long shotId,
            @Param("frameId") Long frameId, @Param("artifactId") Long artifactId,
            @Param("imageUrl") String imageUrl, @Param("actor") String actor);

    /** 更新当前采用的尾帧记录指针。 */
    int adoptLastFrame(@Param("projectId") long projectId, @Param("shotId") long shotId,
            @Param("frameId") Long frameId, @Param("actor") String actor);

    /** 更新当前采用的候选视频指针。 */
    int adoptTake(@Param("projectId") long projectId, @Param("shotId") long shotId,
            @Param("takeId") Long takeId, @Param("actor") String actor);

    /** 删除导演场次时解除该场次下镜头的场次引用，不误删镜头。 */
    int clearSceneReference(@Param("projectId") long projectId, @Param("sceneId") long sceneId, @Param("actor") String actor);

    /** 采用产物时只替换图片及其来源，不覆盖正文、对白或人工备注。 */
    int adoptImage(@Param("projectId") long projectId, @Param("shotId") long shotId,
            @Param("artifactId") long artifactId, @Param("url") String url, @Param("actor") String actor);

    /** 批量更新分镜镜头顺序。 */
    int updateOrder(
            @Param("projectId") long projectId,
            @Param("shotIds") List<Long> shotIds,
            @Param("actor") String actor);
}
