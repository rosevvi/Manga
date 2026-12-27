package com.manga.common.constant;

/**
 * 集中维护世界美术圣经、场景空间拓扑与跨资产参考联动相关的长度限制、数量预算及常量键名。
 */
public final class WorldVisualBibleConstants {

    /** 圣经单个维度的最大字符数。 */
    public static final int SECTION_MAX_LENGTH = 1_000;

    /** 场景空间方位描述字段的最大字符数（与数据库列长度一致）。 */
    public static final int SPATIAL_RELATION_MAX_LENGTH = 300;

    /** 场景父子拓扑链路校验允许的最大层级深度，防止非法数据引发死循环。 */
    public static final int MAX_TOPOLOGY_DEPTH = 16;

    /** 场景父子拓扑校验失败提示：自引用或环路。 */
    public static final String INVALID_PARENT_SCENE_MESSAGE = "母场景设置无效：必须为同项目内的其他场景且不能形成循环归属";

    /** 禁止实例化常量类。 */
    private WorldVisualBibleConstants() {
    }
}
