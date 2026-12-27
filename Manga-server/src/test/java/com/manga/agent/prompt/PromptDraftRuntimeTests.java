package com.manga.agent.prompt;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.harness.AgentRuntimeException;
import com.manga.agent.prompt.PromptDraftRequest.Field;
import com.manga.agent.prompt.PromptDraftRequest.ImageDraft;
import com.manga.common.enums.AssetReferenceRole;
import com.manga.common.enums.AssetVisualKind;
import com.manga.common.enums.ProjectAssetKind;
import com.manga.dto.ProjectAssetContracts;
import com.manga.dto.WorldBibleDraftPayload;
import com.manga.dto.WorldVisualBible;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 验证资产图片模板、角色设定和项目美术基调。
 */
class PromptDraftRuntimeTests {

    private final ChangeSetCodec codec = new ChangeSetCodec(
            new ObjectMapper().findAndRegisterModules(),
            Validation.buildDefaultValidatorFactory().getValidator());

    @ParameterizedTest
    @EnumSource(AssetVisualKind.class)
    void everyAssetVisualKindShouldHaveDedicatedChinesePositiveAndNegativeTemplates(AssetVisualKind kind) {
        VisualPromptTemplate template = VisualPromptTemplate.forKind(kind);
        assertThat(template.getPositivePromptRule()).contains("简体中文").doesNotContain("PURE ENGLISH");
        assertThat(template.getNegativePromptRule()).contains("简体中文").doesNotContain("PURE ENGLISH");

        if (kind == AssetVisualKind.CONTEXT || kind == AssetVisualKind.SCENE_DESIGN) {
            assertThat(template.isPureWhiteBackground()).isFalse();
        } else {
            assertThat(template.isPureWhiteBackground()).isTrue();
            assertThat(template.getPositivePromptRule()).contains(PromptDraftConstants.PURE_WHITE_HEX);
        }

        if (kind == AssetVisualKind.SCENE_DESIGN || kind == AssetVisualKind.PROP_DESIGN) {
            assertThat(template.getOptionalNonHumanSections()).isEmpty();
        } else {
            assertThat(template.getOptionalNonHumanSections()).isNotEmpty();
            assertThat(template.getPositivePromptRule())
                    .doesNotContain("EXACTLY these")
                    .contains("仅在明确的非人形要求下省略不适用的可选模块");
        }
    }

    @Test
    void sceneDesignEnforcesStrictlyEmptySceneAndPropDesignForbidsHumanHands() {
        assertThat(VisualPromptTemplate.forKind(AssetVisualKind.SCENE_DESIGN).getPositivePromptRule())
                .contains("严格空镜无人", "不凭空添加建筑、道路或家具");
        assertThat(VisualPromptTemplate.forKind(AssetVisualKind.PROP_DESIGN).getPositivePromptRule())
                .contains("禁止人手持物", PromptDraftConstants.PURE_WHITE_HEX);
    }

    @Test
    void imagePromptInstructionIncludesPresetArtStyleAnchorsAndUserInstruction() {
        PromptDraftContext context = PromptDraftContext.builder()
                .field(Field.IMAGE_PROMPT)
                .project(PromptProjectContext.builder()
                        .name("玄鉴仙族")
                        .description("家族修仙古风世界观")
                        .genre("仙侠")
                        .aspectRatio("16:9")
                        .artStyle("anime_cn")
                        .artStyleDescription("新国风动画风格")
                        .artStyleImagePrompt("Modern Chinese animation style, ink wash painting.")
                        .build())
                .asset(new PromptAssetContext(ProjectAssetKind.CHARACTER, new ProjectAssetContracts.Fields(
                        "李通崖", "李氏族长", "核心角色", "筑基修士", "青年", "瓜子脸，剑眉", "青灰棉麻道袍",
                        null, null, null, null)))
                .references(List.of())
                .anchorVisuals(List.of(new PromptReferenceContext(AssetVisualKind.FRONT, "正面主设定图",
                        "Tall young cultivator in muted slate-blue robe.", null)))
                .image(new ImageDraft(AssetVisualKind.SIDE, "", "", List.of(), null, 1024, 1536))

                .userInstruction("Keep the cracked bronze mirror hanging on his left waist")
                .build();
        String stored = codec.write(new PromptDraftSnapshot("fp-1", context));

        String instruction = PromptDraftRuntime.instruction(stored, codec);
        assertThat(instruction).contains(
                "简体中文",
                "90-degree side profile view",
                "#FFFFFF",
                "Modern Chinese animation style",
                "Tall young cultivator in muted slate-blue robe.",
                "Keep the cracked bronze mirror hanging on his left waist",
                "本次创作要求",
                "非人形应按实际形态描述主体身份、结构、纹饰和材质",
                "只允许省略以下不适用的模块：【侧面轮廓与神态】, 【发型与发饰】, 【服饰与配饰】",
                "其余模块保留原有顺序",
                "不要虚构人类外貌",
                "上限 12000 字");
    }

    @Test
    void sceneAndPropTemplatesDoNotAllowOmittingSectionsWhenUserInstructionIsProvided() {
        PromptProjectContext project = PromptProjectContext.builder()
                .name("玄鉴仙族")
                .description("古风修仙")
                .genre("仙侠")
                .aspectRatio("16:9")
                .artStyle("anime_cn")
                .artStyleDescription("国漫")
                .artStyleImagePrompt("Modern Chinese animation")
                .build();

        PromptDraftContext propContext = PromptDraftContext.builder()
                .field(Field.IMAGE_PROMPT)
                .project(project)
                .asset(new PromptAssetContext(ProjectAssetKind.PROP, new ProjectAssetContracts.Fields(
                        "玄鉴古镜", "家族灵宝", null, null, null, null, null, null, null, null, "氧化青铜")))
                .references(List.of())
                .anchorVisuals(List.of())
                .image(new ImageDraft(AssetVisualKind.PROP_DESIGN, "", "", List.of(), null, 1024, 1024))

                .userInstruction("镜面左侧带一道细裂纹")
                .build();
        String propInstruction = PromptDraftRuntime.instruction(
                codec.write(new PromptDraftSnapshot("fp-prop", propContext)), codec);
        assertThat(propInstruction)
                .contains("镜面左侧带一道细裂纹",
                        "严格保留模板中所有【中文模块名】及其顺序")
                .doesNotContain("只允许省略", "PURE ENGLISH");
    }

    @Test
    void buildsAndParsesAssetConceptProfileWithStyleLockAntiLookalikeAndSafeClamping() {
        PromptProjectContext project = PromptProjectContext.builder()
                .name("玄鉴仙族")
                .genre("古典仙侠")
                .artStyle("anime_cn")
                .artStyleName("国漫厚涂")
                .artStyleImagePrompt("Pure 2D Chinese xianxia anime.")
                .artStyleImagePromptZh("纯2D新国风厚涂仙侠动画画风")
                .artStyleNegativePrompt("3D CGI render")
                .artStyleNegativePromptZh("3D建模渲染、写实摄影")
                .build();
        PromptAssetContext targetHero = new PromptAssetContext(
                ProjectAssetKind.CHARACTER,
                new ProjectAssetContracts.Fields(
                        "陆江仙", "现代青年转生为古铜镜器灵", "主角", "器灵", "青年",
                        "本体是一面灰青色古铜镜", "", "", "", "", ""));
        PromptAssetContext sibling = new PromptAssetContext(
                ProjectAssetKind.CHARACTER,
                new ProjectAssetContracts.Fields(
                        "李江群", "李家少年", "配角", "修仙世家子弟", "少年",
                        "玄黑束发，浓眉大眼", "月白镶边宗门短袍", "", "", "", ""));
        PromptDraftContext characterContext = PromptDraftContext.builder()
                .field(Field.ASSET_PROFILE)
                .project(project)
                .asset(targetHero)
                .siblingAssets(List.of(sibling))
                .references(List.of())
                .anchorVisuals(List.of())

                .userInstruction("强调双形态：神魂为清瘦灰青长衫青年，本体是带云雷纹裂痕的灰青古铜圆镜")
                .build();

        String stored = codec.write(new PromptDraftSnapshot("fp-asset-concept", characterContext));
        String instruction = PromptDraftRuntime.instruction(stored, codec);
        assertThat(instruction).contains(
                "【目标产物：角色（CHARACTER）工业级美术概念档案 JSON】",
                "【防撞脸要求】",
                "【画面媒介与题材】",
                "纯2D新国风厚涂仙侠动画画风",
                "【用户 / 导演特别引导",
                "李江群");

        String longAppearance = "【人形/神魂形象】清瘦青年，剑眉微蹙，瞳色冷灰，发丝束以古铜簪。"
                + "【本体/特殊形态】灰青色古铜圆镜，镜缘刻云雷纹并带细微裂痕。" + "细".repeat(900);
        String modelJson = """
                {
                  "overview": "现代青年魂穿而成的古铜镜器灵，兼具清冷青年神魂与沧桑古镜本体双形态。",
                  "roleLabel": "主角 / 镜灵",
                  "identityDescription": "原为现代青年，魂穿寄宿于灰青古铜镜之中成为器灵，蛰伏河底吞吐月华。",
                  "ageGroup": "青年（约22岁）",
                  "appearanceDescription": "%s",
                  "costumeDescription": "【人形/神魂形象】灰青色交领素布长衫，内衬月白中衣，玄色织纹束腰；【本体/特殊形态】镜背铸云雷古纹，无外饰。",
                  "locationDescription": "应被过滤掉的场景字段"
                }
                """.formatted(longAppearance);

        PromptDraftOutput output = PromptDraftRuntime.parseOutput(stored, modelJson, codec, "step-asset-concept");
        ProjectAssetContracts.Fields parsed = codec.read(output.value(), ProjectAssetContracts.Fields.class);
        assertThat(parsed.displayName()).isEqualTo("陆江仙");
        assertThat(parsed.roleLabel()).isEqualTo("主角 / 镜灵");
        assertThat(parsed.appearanceDescription()).hasSizeLessThanOrEqualTo(800);
        assertThat(parsed.appearanceDescription()).startsWith("【人形/神魂形象】");
        assertThat(parsed.costumeDescription()).contains("灰青色交领素布长衫");
        assertThat(parsed.locationDescription()).isEmpty();
        assertThat(parsed.materialDescription()).isEmpty();

        // 验证道具类别同样支持扁平 JSON 深化并过滤无关字段
        PromptDraftContext propContext = PromptDraftContext.builder()
                .field(Field.ASSET_PROFILE)
                .project(project)
                .asset(new PromptAssetContext(
                        ProjectAssetKind.PROP,
                        new ProjectAssetContracts.Fields("古铜镜", "河底古镜", "", "", "", "", "", "", "", "", "铜")))
                .references(List.of())
                .anchorVisuals(List.of())

                .build();
        String propStored = codec.write(new PromptDraftSnapshot("fp-prop-concept", propContext));
        PromptDraftOutput propOut = PromptDraftRuntime.parseOutput(
                propStored,
                "{\"overview\":\"河底沉寂多年的灵异古镜\",\"materialDescription\":\"掌心大小灰青古铜圆镜，镜缘蚀刻云雷铭文与氧化铜绿包浆，镜面微凸呈幽暗水银冷光。\"}",
                codec,
                "step-prop-concept");
        ProjectAssetContracts.Fields propFields = codec.read(propOut.value(), ProjectAssetContracts.Fields.class);
        assertThat(propFields.displayName()).isEqualTo("古铜镜");
        assertThat(propFields.materialDescription()).contains("氧化铜绿包浆");

        // 拒绝毫无相关键的非法 JSON
        assertThatThrownBy(() -> PromptDraftRuntime.parseOutput(propStored, "{\"unrelated\":\"bad\"}", codec, "step-bad"))
                .isInstanceOf(AgentRuntimeException.class);

        // 容错提取模型前后附带说明、内嵌围栏与字符串内未转义换行
        String noisyResponse = "好的，以下是深化后的道具档案：\n```json\n{\n  \"overview\": \"第一行概述\n第二行补充\",\n  \"materialDescription\": \"掌心古铜圆镜，带暗金云雷纹\"\n}\n```\n说明：已贴合国漫厚涂画风。";
        PromptDraftOutput recovered = PromptDraftRuntime.parseOutput(propStored, noisyResponse, codec, "step-prop-noisy");
        ProjectAssetContracts.Fields recoveredFields = codec.read(recovered.value(), ProjectAssetContracts.Fields.class);
        assertThat(recoveredFields.displayName()).isEqualTo("古铜镜");
        assertThat(recoveredFields.overview()).contains("第一行概述", "第二行补充");
        assertThat(recoveredFields.materialDescription()).contains("暗金云雷纹");

        // 截断 JSON 与多对象拼贴仍必须严格拒绝
        assertThatThrownBy(() -> PromptDraftRuntime.parseOutput(propStored, "{\"overview\":\"截断未闭合", codec, "step-eof"))
                .isInstanceOf(AgentRuntimeException.class);
        assertThatThrownBy(() -> PromptDraftRuntime.parseOutput(
                propStored, "{\"overview\":\"a\"} {\"overview\":\"b\"}", codec, "step-multi"))
                .isInstanceOf(AgentRuntimeException.class);
    }

    @Test
    void worldVisualBibleAndCrossAssetSceneContinuityInjectedCleanlyWithoutStyleBias() {
        // 1. 验证模板中立去偏置：不含硬编码的 anime/illustration 或 environment concept art
        assertThat(VisualPromptTemplate.FRONT.getPositivePromptRule()).doesNotContain("Official anime/illustration");
        assertThat(VisualPromptTemplate.SCENE_DESIGN.getPositivePromptRule())
                .doesNotContain("Production-grade environment concept art")
                .doesNotContain("filmic depth");

        WorldVisualBible bible = new WorldVisualBible(
                "统一 2D 墨线与手绘赛璐璐质感，人物与背景严格同介质",
                "低饱和灰黄土调与青灰冷影 60/30/10",
                "灰黄夯土墙 + 旧枯稻草硬山顶 + 河卵石基座",
                "低矮青灰远山、鹅卵石浅溪、老槐树",
                "禁止写实摄影照片、禁止3D建模渲染", java.util.Map.of(ProjectAssetKind.SCENE,
                        new com.manga.dto.AssetArtGuide("湖面以重彩泼墨留白", 201L)));
        PromptProjectContext project = PromptProjectContext.builder()
                .name("玄鉴仙族")
                .artStyle("anime_cn")
                .artStyleName("国漫2D厚涂")
                .artStyleImagePrompt("Modern Chinese animation style, pure 2D hand-painted anime")
                .artStyleImagePromptZh("纯2D新国风厚涂动画画风")
                .artStyleNegativePrompt("3D CGI render, photorealism")
                .artStyleNegativePromptZh("3D建模渲染、写实摄影")
                .worldVisualBible(bible)
                .build();

        // 2. 验证 WORLD_VISUAL_BIBLE 指令生成与结构化 JSON 解析
        PromptDraftContext bibleContext = PromptDraftContext.builder()
                .field(Field.WORLD_VISUAL_BIBLE)
                .project(project)
                .autoApply(Boolean.TRUE)
                .references(List.of())
                .anchorVisuals(List.of())

                .build();
        String bibleStored = codec.write(new PromptDraftSnapshot("fp-wb-draft", bibleContext));
        String bibleInstruction = PromptDraftRuntime.instruction(bibleStored, codec);
        assertThat(bibleInstruction).contains("【目标产物：项目级《世界美术圣经》与场景空间拓扑 JSON】", "【增量更新要求】");

        String bibleModelJson = """
                {
                  "renderingMedium": "全项目统一 2D 墨线与手绘赛璐璐质感",
                  "colorScript": "土黄暖调与玉青冷影平衡",
                  "architectureMaterials": "统一灰黄夯土墙与枯茅草屋顶",
                  "natureLandscape": "青灰远山与清浅溪流",
                  "avoidRules": "严禁3D写实照片",
                  "sceneTopology": [
                    {"sceneName": "村口大槐树", "parentSceneName": "村落与稻田", "spatialRelation": "村南入口土路旁，北望可见同款村舍"}
                  ]
                }
                """;
        PromptDraftOutput bibleOut = PromptDraftRuntime.parseOutput(bibleStored, bibleModelJson, codec, "step-wb");
        WorldBibleDraftPayload parsedBible = codec.read(bibleOut.value(), WorldBibleDraftPayload.class);
        assertThat(parsedBible.renderingMedium()).contains("2D 墨线");
        assertThat(parsedBible.sceneTopology()).hasSize(1);
        assertThat(parsedBible.sceneTopology().getFirst().parentSceneName()).isEqualTo("村落与稻田");

        // 3. 验证场景生图提示词同时注入世界美术圣经、跨资产参考图角色指令与关联母场景上下文
        PromptDraftContext sceneImageContext = PromptDraftContext.builder()
                .field(Field.IMAGE_PROMPT)
                .project(project)
                .asset(new PromptAssetContext(
                        ProjectAssetKind.SCENE,
                        new ProjectAssetContracts.Fields(
                                "村口大槐树", "村南入口古槐", "", "", "", "", "", "村南口", "古槐与黄土路", "午后阳光", "",
                                101L, "位于黎泾村南入口，北望可见稻田与茅草屋群")))
                .relatedScenes(List.of(new PromptRelatedSceneContext(
                        "PARENT_MASTER", "村落与稻田", null, "河谷村落", "灰黄夯土茅草屋群", "白昼", "Village establishing view", true)))
                .references(List.of(new PromptReferenceContext(
                        AssetVisualKind.SCENE_DESIGN, "村落全景", "Village panorama", null,
                        ProjectAssetKind.SCENE, "村落与稻田", AssetReferenceRole.WORLD_ENV)))
                .anchorVisuals(List.of())
                .image(new PromptDraftRequest.ImageDraft(AssetVisualKind.SCENE_DESIGN, "", "", List.of(201L), null, 1248, 832))

                .build();
        String sceneStored = codec.write(new PromptDraftSnapshot("fp-scene-linked", sceneImageContext));
        String sceneInstruction = PromptDraftRuntime.instruction(sceneStored, codec);
        assertThat(sceneInstruction).contains("【分类指导】湖面以重彩泼墨留白",
                "[PROJECT WORLD VISUAL BIBLE — SHARED WORLDVIEW CONTINUITY]",
                "[ATTACHED REFERENCE IMAGES & ROLE DIRECTIVES]",
                "WORLD_ENV",
                "[RELATED WORLD SCENES & SPATIAL CONTINUITY]",
                "村落与稻田");
    }

    @ParameterizedTest
    @EnumSource(AssetVisualKind.class)
    void locksTheSameProjectStyleAcrossAssetKinds(AssetVisualKind kind) {
        var project = PromptProjectContext.builder().artStyleImagePromptZh("灰褐细线，\n水彩薄涂")
                .artStyleNegativePromptZh("写实摄影").artStyleSheetPromptZh("仅白底使用均匀平光").build();
        var context = PromptDraftContext.builder().field(Field.IMAGE_PROMPT).project(project)
                .image(new ImageDraft(kind, "", "", List.of(), null, 1024, 1536))
                .references(List.of()).anchorVisuals(List.of()).build();
        String snapshot = codec.write(new PromptDraftSnapshot("art", context));
        String rule = PromptDraftRuntime.instruction(snapshot, codec);
        assertThat(rule).contains("【分类表现】", "系统将插入完整的统一画风段");
        assertThat(rule.contains("白底设定图补充：")).isEqualTo(VisualPromptTemplate.forKind(kind).isPureWhiteBackground());
        var result = PromptDraftRuntime.parseOutput(snapshot,
                "{\"value\":\"【画风与渲染】电影照片\\n【分类表现】边缘淡化。\"}", codec, "style");
        assertThat(result.value()).isEqualTo("【统一画风】灰褐细线， 水彩薄涂。避免：写实摄影\n【分类表现】边缘淡化。");
    }
}
