package com.manga.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.manga.entity.AssetVisual;
import org.apache.ibatis.annotations.Param;
import java.util.Collection;
import java.util.List;

/** 资产的一项图片及其当前产物。 */
public interface AssetVisualMapper extends BaseMapper<AssetVisual> {
    /** 串行化同一图片项的编辑和发起生成。 */
    AssetVisual lock(@Param("id") long id);

    /** 查出图片项上等待审批、执行或停止的运行，供列表与写入检查共用。 */
    List<Long> busyVisualIds(@Param("projectId") long projectId, @Param("ids") Collection<Long> ids);

    /**
     * 更新单个资产视觉项的多态衣橱/状态变体标签。
     *
     * @param visualId 资产视觉项主键
     * @param variantTag 状态标签（如 DEFAULT / MASKED / BATTLE_DAMAGED）
     * @param updatedBy 操作者标识
     * @return 受影响行数
     */
    int updateVariantTag(
            @Param("visualId") long visualId,
            @Param("variantTag") String variantTag,
            @Param("updatedBy") String updatedBy);
}
