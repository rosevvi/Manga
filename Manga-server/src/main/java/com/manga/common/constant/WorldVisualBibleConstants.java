package com.manga.common.constant;

import java.time.Duration;

/**
 * 集中维护世界美术圣经、场景空间拓扑与跨资产参考联动相关的长度限制、数量预算及常量键名。
 */
public final class WorldVisualBibleConstants {

    /** 圣经单个维度的最大字符数。 */
    public static final int SECTION_MAX_LENGTH = 1_000;

    /** 场景空间方位描述字段的最大字符数（与数据库列长度一致）。 */
    public static final int SPATIAL_RELATION_MAX_LENGTH = 300;

    /** 单次 AI 生成世界美术圣经结构化 JSON 的最大字符数。 */
    public static final int WORLD_BIBLE_MAX_LENGTH = 10_000;

    /** 场景提示词上下文最多附带的关联场景（母场景/子场景/同区域邻接场景）数量。 */
    public static final int MAX_RELATED_SCENES = 6;

    /** 生成世界美术圣经时最多读取的章节摘要/摘录数量。 */
    public static final int MAX_BIBLE_CHAPTERS = 6;

    /** 生成世界美术圣经时单章附带的原文摘录上限字符数。 */
    public static final int MAX_BIBLE_CHAPTER_EXCERPT_CHARS = 700;

    /** 生成世界美术圣经时最多附带的项目资产摘要数量。 */
    public static final int MAX_BIBLE_ASSETS = 40;

    /** 关联场景上下文中单个场景附带的已有提示词视觉摘要上限字符数。 */
    public static final int MAX_RELATED_SCENE_VISUAL_CHARS = 320;

    /** 跨资产参考图提示词上下文中单张参考图附带的提示词摘要上限字符数。 */
    public static final int MAX_REFERENCE_PROMPT_SUMMARY_CHARS = 520;

    /** 章节资产提取后自动同步等待世界美术圣经更新的最长时长。 */
    public static final Duration AUTO_WORLD_BIBLE_SYNC_WAIT_TIMEOUT = Duration.ofSeconds(90);

    /** 自动更新世界美术圣经时预留给外层章节提取步骤的截止安全余量。 */
    public static final Duration AUTO_WORLD_BIBLE_DEADLINE_MARGIN = Duration.ofSeconds(6);

    /** 世界美术圣经任务默认展示目标名称。 */
    public static final String TARGET_LABEL_WORLD_BIBLE = "世界美术圣经";

    /** 关联场景关系标识：归属母场景。 */
    public static final String RELATION_PARENT_MASTER = "PARENT_MASTER";

    /** 关联场景关系标识：同母场景下的同区域兄弟场景。 */
    public static final String RELATION_SIBLING_SAME_AREA = "SIBLING_SAME_AREA";

    /** 关联场景关系标识：归属于当前母场景的子场景。 */
    public static final String RELATION_CHILD_LOCATION = "CHILD_LOCATION";

    /** 关联场景关系标识：同项目其他主要场景。 */
    public static final String RELATION_PROJECT_SCENE = "PROJECT_SCENE";

    /** 场景父子拓扑链路校验允许的最大层级深度，防止非法数据引发死循环。 */
    public static final int MAX_TOPOLOGY_DEPTH = 16;

    /** JSON 键：渲染介质与技法铁律。 */
    public static final String KEY_RENDERING_MEDIUM = "renderingMedium";

    /** JSON 键：全局色彩脚本与光影基调。 */
    public static final String KEY_COLOR_SCRIPT = "colorScript";

    /** JSON 键：建筑与人造物材质辞典。 */
    public static final String KEY_ARCHITECTURE_MATERIALS = "architectureMaterials";

    /** JSON 键：自然地貌与植被规范。 */
    public static final String KEY_NATURE_LANDSCAPE = "natureLandscape";

    /** JSON 键：全局美术排斥项。 */
    public static final String KEY_AVOID_RULES = "avoidRules";

    /** JSON 键：场景空间拓扑建议列表。 */
    public static final String KEY_SCENE_TOPOLOGY = "sceneTopology";

    /** 场景父子拓扑校验失败提示：自引用或环路。 */
    public static final String INVALID_PARENT_SCENE_MESSAGE = "母场景设置无效：必须为同项目内的其他场景且不能形成循环归属";

    /** 禁止实例化常量类。 */
    private WorldVisualBibleConstants() {
    }
}
