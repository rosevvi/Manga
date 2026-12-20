package com.manga.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.manga.entity.AssetVisualReference;
import org.apache.ibatis.annotations.Param;

import java.util.Collection;
import java.util.List;

/** 图片项之间的有序参考关系数据访问契约，支持角色标记与批量替换。 */
public interface AssetVisualReferenceMapper extends BaseMapper<AssetVisualReference> {

    /** 批量按所属图片项主键有序查询参考关系及角色标记。 */
    List<AssetVisualReference> findByVisualIds(@Param("visualIds") Collection<Long> visualIds);

    /** 查询所有将指定图片项作为参考图的图片项主键。 */
    List<Long> findReferencingVisualIds(@Param("referenceVisualId") long referenceVisualId);

    /** 删除单个图片项的全部参考关系。 */
    int deleteByVisualId(@Param("visualId") long visualId);

    /** 删除涉及指定图片项的全部参考关系（无论作为主体还是被引用方）。 */
    int deleteInvolvingVisualId(@Param("visualId") long visualId);

    /** 批量写入带参考角色的有序参考关系。 */
    int insertBatch(@Param("items") List<AssetVisualReference> items);
}
