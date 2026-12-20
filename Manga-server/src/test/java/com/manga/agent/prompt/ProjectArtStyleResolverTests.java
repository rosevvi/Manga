package com.manga.agent.prompt;

import com.manga.config.ArtStylePresets;
import com.manga.entity.MangaProject;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** 验证项目统一画风预设、自定义覆盖与生图/生视频提交层的双语防漂移兜底锁定。 */
class ProjectArtStyleResolverTests {

    @Test
    void builtInChinese2DPresetEliminatesHybridDriftAndSeparates3DPreset() {
        var cn2d = ArtStylePresets.getByKey("anime_cn");
        var cn3d = ArtStylePresets.getByKey("anime_cn_3d");
        var ink = ArtStylePresets.getByKey("ink_wash");

        assertThat(cn2d).isNotNull();
        assertThat(cn2d.imagePrompt()).contains("pure 2D").doesNotContain("2D/3D hybrid");
        assertThat(cn2d.imagePromptZh()).contains("纯2D新国风厚涂");
        assertThat(cn2d.negativePrompt()).contains("3D CGI render", "photorealism");
        assertThat(cn2d.negativePromptZh()).contains("3D建模渲染", "3D写实背景混搭2D人物");

        assertThat(cn3d).isNotNull();
        assertThat(cn3d.imagePrompt()).contains("3D Chinese xianxia donghua");
        assertThat(cn3d.negativePrompt()).contains("flat 2D cel-shaded");

        assertThat(ink).isNotNull();
        assertThat(ink.imagePromptZh()).contains("水墨工笔");
    }

    @Test
    void applyToImagePromptInjectsSheetOrSceneStyleIdempotentlyWithNegativeGuard() {
        MangaProject project = MangaProject.builder().artStyle("anime_cn").build();
        var style = ProjectArtStyleResolver.resolve(project);
        assertThat(style).isNotNull();

        // 纯白底角色设定图：未写画风时注入白底安全版中文画风词并合并防漂移排斥词
        var sheetZh = ProjectArtStyleResolver.applyToImagePrompt(
                "全身正面视图，青衫少年，纯白背景。", "多余手指", style, true, true);
        assertThat(sheetZh.prompt()).startsWith("统一画风：纯2D新国风厚涂动画设定图画风");
        assertThat(sheetZh.negativePrompt()).contains("多余手指", "3D建模渲染");

        // 已经包含同一画风锚点时不重复拼接
        var deduped = ProjectArtStyleResolver.applyToImagePrompt(
                sheetZh.prompt(), sheetZh.negativePrompt(), style, true, true);
        assertThat(deduped.prompt()).isEqualTo(sheetZh.prompt());
        assertThat(deduped.negativePrompt()).isEqualTo(sheetZh.negativePrompt());

        // 实景场景图：英文模式使用完整影视画风词
        var sceneEn = ProjectArtStyleResolver.applyToImagePrompt(
                "Moonlit riverbed surrounded by ancient willow trees.", null, style, false, false);
        assertThat(sceneEn.prompt()).startsWith("Unified art style: Modern Chinese animation style, pure 2D");
        assertThat(sceneEn.negativePrompt()).contains("3D CGI render");
    }

    @Test
    void applyToVideoPromptDetectsLanguageLocksStyleAndSupportsCustomProjectOverride() {
        MangaProject presetProject = MangaProject.builder().artStyle("anime_cn").build();
        var presetStyle = ProjectArtStyleResolver.resolve(presetProject);

        String zhVideo = ProjectArtStyleResolver.applyToVideoPrompt(
                "河底古镜泛起涟漪，<Picture 1>青衫神魂现身开口。", presetStyle);
        assertThat(zhVideo)
                .startsWith("统一画风：纯2D新国风厚涂仙侠动画画风")
                .contains("全片严格统一上述画风，严禁出现：3D建模渲染");

        // 幂等校验：再次调用不重复拼接
        assertThat(ProjectArtStyleResolver.applyToVideoPrompt(zhVideo, presetStyle)).isEqualTo(zhVideo);

        String enVideo = ProjectArtStyleResolver.applyToVideoPrompt(
                "Moonlight gathers above the ancient bronze mirror as <Picture 1> awakens.", presetStyle);
        assertThat(enVideo)
                .startsWith("Unified art style: Modern Chinese animation style, pure 2D")
                .contains("strictly avoid: 3D CGI render");

        // 预设叠加项目级自定义专属画风词时，优先使用自定义词并保留预设防漂移排斥词
        MangaProject customized = MangaProject.builder()
                .artStyle("anime_cn")
                .artStyleImagePrompt("暗黑水墨厚涂2D修仙番剧画风，冷青与墨黑主导，细腻手绘肌理")
                .build();
        var customStyle = ProjectArtStyleResolver.resolve(customized);
        String customVideo = ProjectArtStyleResolver.applyToVideoPrompt("古镜浮现微光。", customStyle);
        assertThat(customVideo)
                .startsWith("统一画风：暗黑水墨厚涂2D修仙番剧画风")
                .contains("3D建模渲染");
    }
}
