package com.manga.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.manga.common.enums.ProjectAssetKind;
import com.manga.entity.ProjectAsset;
import org.apache.ibatis.annotations.Param;

import java.util.Collection;
import java.util.List;

/** 项目级角色、场景或道具数据访问契约，所有单表定制查询与更新均落在对应 XML Mapper 中。 */
public interface ProjectAssetMapper extends BaseMapper<ProjectAsset> {

    /** 按项目与主键批量查询所属资产（用于跨资产参考归属校验与场景拓扑解析）。 */
    List<ProjectAsset> findByProjectAndIds(@Param("projectId") long projectId, @Param("ids") Collection<Long> ids);

    /** 按项目与资产类别查询资产清单（如拉取项目全部场景用于拓扑构建）。 */
    List<ProjectAsset> findByProjectAndKind(@Param("projectId") long projectId, @Param("assetKind") ProjectAssetKind assetKind);

    /** 更新单个场景资产的归属母场景与空间方位描述。 */
    int updateSceneTopology(
            @Param("projectId") long projectId,
            @Param("assetId") long assetId,
            @Param("parentAssetId") Long parentAssetId,
            @Param("spatialRelation") String spatialRelation,
            @Param("updatedBy") String updatedBy);

    /** 解除所有指向已删除/变更母场景的子场景归属关系。 */
    int clearParentAssetReferences(
            @Param("projectId") long projectId,
            @Param("parentAssetId") long parentAssetId,
            @Param("updatedBy") String updatedBy);

    /**
     * 更新场景资产的可站位槽位表 JSON。
     *
     * @param projectId 项目主键
     * @param assetId 资产主键
     * @param spatialSlotsJson 槽位列表 JSON
     * @param updatedBy 操作者标识
     * @return 受影响行数
     */
    int updateSpatialSlots(
            @Param("projectId") long projectId,
            @Param("assetId") long assetId,
            @Param("spatialSlotsJson") String spatialSlotsJson,
            @Param("updatedBy") String updatedBy);

    /**
     * 更新角色资产的固定音色档案 JSON（TTS 配置、音色 ID、语速、默认情感强度）。
     *
     * @param projectId 项目主键
     * @param assetId 资产主键
     * @param voiceProfileJson 角色音色档案 JSON
     * @param updatedBy 操作者标识
     * @return 受影响行数
     */
    int updateVoiceProfile(
            @Param("projectId") long projectId,
            @Param("assetId") long assetId,
            @Param("voiceProfileJson") String voiceProfileJson,
            @Param("updatedBy") String updatedBy);
}
