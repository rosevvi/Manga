package com.manga.common.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 定义资产图片参考关系的作用角色，用于明确区分主体一致、纯画风介质锚定与同世界空间场景联动。
 */
@Getter
@RequiredArgsConstructor
public enum AssetReferenceRole {

    /** 主体一致参考：锁定同一角色、场景或道具的身份、轮廓、服饰与结构细节。 */
    SUBJECT(
            "主体一致",
            "Lock exact subject identity, face, hair, costume, silhouette, and structural details from this reference image.",
            "严格锁定该参考图的主体身份、五官发型、服饰结构与核心轮廓细节。"
    ),

    /** 画风锚点参考：仅继承渲染介质、线条笔触、上色质感与色调体系，严禁照搬原构图或主体。 */
    STYLE_ANCHOR(
            "画风锚点",
            "Inherit ONLY the rendering medium, lineweight, brushwork, shading texture, and color palette from this reference image; do NOT copy its subject, architecture, or camera composition.",
            "仅继承该参考图的渲染介质、线条笔触、上色质感与色彩体系，严禁照搬其主体或构图布局。"
    ),

    /** 场景联动参考：继承母场景或邻接场景的建筑制式、材质色盘、植被地形与统一画风，按新机位和局部焦点重新构图。 */
    WORLD_ENV(
            "场景联动",
            "Inherit the shared architectural grammar, surface materials, vegetation style, terrain language, color palette, and rendering medium from this parent/sibling location reference while composing the target location from its own distinct camera vantage.",
            "延续该母场景或关联场景的建筑制式、材质色盘、植被地貌与统一画风介质，从本场景的独立机位重新构图。"
    );

    /** 前端展示用中文角色名称。 */
    private final String displayName;

    /** 发送给下游提示词/图像模型的英文角色约束说明。 */
    private final String promptInstructionEn;

    /** 发送给下游提示词/图像模型的中文角色约束说明。 */
    private final String promptInstructionZh;

    /**
     * 当请求未显式指定角色时，按引用来源与目标资产类别推导默认参考角色。
     *
     * @param explicit 显式传入的参考角色（可为空）
     * @param sameAsset 是否引用同一资产下的图片
     * @param targetKind 当前待生成资产类别
     * @param referenceKind 被引用参考图所属资产类别
     * @param isProjectStyleAnchor 被引用图是否为当前项目的画风锚点图
     * @return 解析后的有效参考角色
     */
    public static AssetReferenceRole resolveDefault(
            AssetReferenceRole explicit,
            boolean sameAsset,
            ProjectAssetKind targetKind,
            ProjectAssetKind referenceKind,
            boolean isProjectStyleAnchor) {
        if (explicit != null) {
            return explicit;
        }
        if (sameAsset) {
            return SUBJECT;
        }
        if (isProjectStyleAnchor && referenceKind != ProjectAssetKind.SCENE) {
            return STYLE_ANCHOR;
        }
        if (referenceKind == ProjectAssetKind.SCENE
                && (targetKind == ProjectAssetKind.SCENE || targetKind == ProjectAssetKind.CHARACTER)) {
            return isProjectStyleAnchor ? STYLE_ANCHOR : WORLD_ENV;
        }
        return STYLE_ANCHOR;
    }
}
