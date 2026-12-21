package com.manga.service;

import com.manga.common.enums.ProjectAssetKind;
import com.manga.common.exception.BusinessException;
import com.manga.dto.SceneTopologyItemResponse;
import com.manga.dto.WorldBibleSceneTopologyPatch;
import com.manga.entity.AssetVisual;
import com.manga.entity.CreativeArtifact;
import com.manga.entity.ProjectAsset;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 独立验证 SceneTopologySupport 的环路检测、母场景校验、AI 拓扑补丁规划与视图装配逻辑。 */
class SceneTopologySupportTests {

    /** 验证母场景校验允许有效父子关系，并拦截自引用、跨项目缺失父场景与父子环路。 */
    @Test
    void validatesParentSceneAndRejectsSelfReferenceAndCycles() {
        ProjectAsset village = scene(1L, "黎泾村", null, null);
        ProjectAsset river = scene(2L, "小河", 1L, "村南");
        ProjectAsset tree = scene(3L, "老槐树", 2L, "河畔");
        List<ProjectAsset> scenes = List.of(village, river, tree);

        assertThat(SceneTopologySupport.validateParentScene(9L, 3L, 1L, scenes)).isEqualTo(1L);
        assertThat(SceneTopologySupport.validateParentScene(9L, 3L, null, scenes)).isNull();

        assertThatThrownBy(() -> SceneTopologySupport.validateParentScene(9L, 1L, 1L, scenes))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> SceneTopologySupport.validateParentScene(9L, 1L, 3L, scenes))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> SceneTopologySupport.validateParentScene(9L, 2L, 999L, scenes))
                .isInstanceOf(BusinessException.class);
    }

    /** 验证拓扑补丁规划保留用户已设定的母场景，按 NFKC 名称匹配并实时阻止同批次内引入的双向环路。 */
    @Test
    void plansTopologyPatchesWithoutOverwritingManualParentOrIntroducingCycles() {
        ProjectAsset village = scene(1L, "黎泾村", null, null);
        ProjectAsset river = scene(2L, "小河", null, null);
        ProjectAsset lockedHouse = scene(3L, "祠堂", 1L, "手工方位");
        List<ProjectAsset> scenes = List.of(village, river, lockedHouse);

        List<WorldBibleSceneTopologyPatch> patches = List.of(
                new WorldBibleSceneTopologyPatch("小河", "黎泾村", "位于村南"),
                // 若接着把黎泾村挂到小河下，会与刚规划的小河->黎泾村构成环路，应自动忽略 parent 但允许保留纯方位
                new WorldBibleSceneTopologyPatch("黎泾村", "小河", "全村全景"),
                // 已手工维护母场景和方位的祠堂不应被覆盖
                new WorldBibleSceneTopologyPatch("祠堂", "小河", "AI 猜测方位"),
                // 不存在的场景名应忽略
                new WorldBibleSceneTopologyPatch("不存在地点", "黎泾村", "无效"));

        List<SceneTopologyUpdate> updates = SceneTopologySupport.planTopologyPatches(scenes, patches);

        assertThat(updates).containsExactly(
                new SceneTopologyUpdate(2L, 1L, "位于村南"),
                new SceneTopologyUpdate(1L, null, "全村全景"));
    }

    /** 验证场景拓扑视图优先取基准图产物生成预览地址。 */
    @Test
    void buildsTopologyViewsPreferringPrimaryVisualArtifact() {
        ProjectAsset village = scene(1L, "黎泾村", null, "主村落");
        village.setPrimaryVisualId(102L);
        AssetVisual secondary = visual(101L, 1L, 201L);
        AssetVisual primary = visual(102L, 1L, 202L);
        Map<Long, CreativeArtifact> artifacts = Map.of(
                201L, CreativeArtifact.builder().id(201L).url("/uploads/generated/secondary.png").build(),
                202L, CreativeArtifact.builder().id(202L).url("/uploads/generated/primary.png").build());

        List<SceneTopologyItemResponse> views = SceneTopologySupport.buildTopologyViews(
                List.of(village), List.of(secondary, primary), artifacts, url -> "signed:" + url);

        assertThat(views).hasSize(1);
        assertThat(views.getFirst().hasGeneratedVisual()).isTrue();
        assertThat(views.getFirst().previewUrl()).isEqualTo("signed:/uploads/generated/primary.png");
    }

    /** 构造场景资产测试对象。 */
    private static ProjectAsset scene(long id, String name, Long parentId, String relation) {
        ProjectAsset asset = new ProjectAsset();
        asset.setId(id);
        asset.setProjectId(9L);
        asset.setAssetKind(ProjectAssetKind.SCENE);
        asset.setDisplayName(name);
        asset.setParentAssetId(parentId);
        asset.setSpatialRelation(relation);
        return asset;
    }

    /** 构造资产视觉项测试对象。 */
    private static AssetVisual visual(long id, long assetId, Long artifactId) {
        AssetVisual visual = new AssetVisual();
        visual.setId(id);
        visual.setProjectAssetId(assetId);
        visual.setCurrentArtifactId(artifactId);
        return visual;
    }
}
