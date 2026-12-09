package com.manga.agent.prompt;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.generation.VideoGenerationMode;
import com.manga.agent.harness.AgentRuntimeException;
import com.manga.agent.prompt.PromptDraftRequest.Field;
import com.manga.agent.prompt.PromptDraftRequest.ImageDraft;
import com.manga.agent.prompt.PromptDraftRequest.ShotDraft;
import com.manga.agent.prompt.PromptDraftRequest.VideoReferenceHint;
import com.manga.common.enums.AssetVisualKind;
import com.manga.common.enums.ProjectAssetKind;
import com.manga.dto.ProjectAssetContracts;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 验证全部 9 类资产视觉模板、纯白底约束、分镜静态生图、视频纯英文模板与中英互译协议。
 */
class PromptDraftRuntimeTests {

    private final ChangeSetCodec codec = new ChangeSetCodec(
            new ObjectMapper().findAndRegisterModules(),
            Validation.buildDefaultValidatorFactory().getValidator());

    @ParameterizedTest
    @EnumSource(AssetVisualKind.class)
    void everyAssetVisualKindShouldHaveDedicatedEnglishPositiveAndNegativeTemplates(AssetVisualKind kind) {
        VisualPromptTemplate template = VisualPromptTemplate.forKind(kind);
        assertThat(template.getPositivePromptRule()).contains("PURE ENGLISH");
        assertThat(template.getNegativePromptRule()).contains("PURE ENGLISH");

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
                    .contains("omit a section ONLY when explicitly permitted by the non-human form override rule");
        }
    }

    @Test
    void sceneDesignEnforcesStrictlyEmptySceneAndPropDesignForbidsHumanHands() {
        assertThat(VisualPromptTemplate.forKind(AssetVisualKind.SCENE_DESIGN).getPositivePromptRule())
                .contains("strictly empty scene with zero people");
        assertThat(VisualPromptTemplate.forKind(AssetVisualKind.PROP_DESIGN).getPositivePromptRule())
                .contains("NO human hands holding the prop", PromptDraftConstants.PURE_WHITE_HEX);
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
                .image(new ImageDraft(AssetVisualKind.SIDE, "", "", List.of(), 1024, 1536))
                .shotAssets(List.of())
                .userInstruction("Keep the cracked bronze mirror hanging on his left waist")
                .build();
        String stored = codec.write(PromptDraftSnapshot.generate("fp-1", context));

        String instruction = PromptDraftRuntime.instruction(stored, codec);
        assertThat(instruction).contains(
                "PURE ENGLISH",
                "90-degree side profile view",
                "#FFFFFF",
                "Modern Chinese animation style",
                "Tall young cultivator in muted slate-blue robe.",
                "Keep the cracked bronze mirror hanging on his left waist",
                "HIGHEST CREATIVE PRIORITY",
                "alternate/true form, non-human manifestation",
                "ONLY omit inapplicable sections from this template's allowed list: [Face & Profile] (【侧面轮廓与神态】), [Hair & Headwear] (【发型与发饰】), [Costume & Accessories] (【服饰与配饰】)",
                "Both \"value\" and \"zh\" MUST contain the exact same retained sections in the exact same order",
                "Keep all non-conflicting requirements from the target template above",
                "6000 characters");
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
                .image(new ImageDraft(AssetVisualKind.PROP_DESIGN, "", "", List.of(), 1024, 1024))
                .shotAssets(List.of())
                .userInstruction("镜面左侧带一道细裂纹")
                .build();
        String propInstruction = PromptDraftRuntime.instruction(
                codec.write(PromptDraftSnapshot.generate("fp-prop", propContext)), codec);
        assertThat(propInstruction)
                .contains("镜面左侧带一道细裂纹",
                        "Keep all modular sections defined by the target template in their exact order",
                        "matching [English Section] and 【中文模块名】 tags in the exact same order")
                .doesNotContain("ONLY omit inapplicable sections");
    }

    @Test
    void sceneContextShotAndVideoUserInstructionNeverInjectWhiteBackgroundRule() {
        PromptProjectContext project = PromptProjectContext.builder()
                .name("玄鉴仙族")
                .description("古风修仙")
                .genre("仙侠")
                .aspectRatio("16:9")
                .artStyle("anime_cn")
                .artStyleDescription("国漫")
                .artStyleImagePrompt("Modern Chinese animation")
                .build();

        PromptDraftContext contextVisual = PromptDraftContext.builder()
                .field(Field.IMAGE_PROMPT)
                .project(project)
                .asset(new PromptAssetContext(ProjectAssetKind.CHARACTER, new ProjectAssetContracts.Fields(
                        "李通崖", "族长", "角色", "修士", "青年", "剑眉", "青灰道袍", null, null, null, null)))
                .references(List.of())
                .anchorVisuals(List.of())
                .image(new ImageDraft(AssetVisualKind.CONTEXT, "", "", List.of(), 1536, 1024))
                .shotAssets(List.of())
                .userInstruction("雨夜街巷中立于檐下")
                .build();
        String contextInstruction = PromptDraftRuntime.instruction(
                codec.write(PromptDraftSnapshot.generate("fp-ctx", contextVisual)), codec);
        assertThat(contextInstruction)
                .contains("雨夜街巷中立于檐下", "Keep all non-conflicting requirements from the target template above")
                .doesNotContain("Preserve pure white background", "#FFFFFF");

        PromptDraftContext videoContext = PromptDraftContext.builder()
                .field(Field.VIDEO_PROMPT)
                .project(project)
                .references(List.of())
                .anchorVisuals(List.of())
                .shot(new ShotDraft("雨夜街巷", "青石小巷", "中景", "推镜", 5, "细雨敲打青石板", "", "雨声", "", 5, "16:9"))
                .shotAssets(List.of())
                .userInstruction("慢推近景")
                .build();
        String videoInstruction = PromptDraftRuntime.instruction(
                codec.write(PromptDraftSnapshot.generate("fp-video", videoContext)), codec);
        assertThat(videoInstruction)
                .contains("慢推近景", "Keep all non-conflicting requirements from the target template above")
                .doesNotContain("Preserve pure white background", "pure white background", "#FFFFFF");
    }

    @Test
    void nonVisualFieldUserInstructionKeepsCreativePriorityWithoutVisualOverrideNoise() {
        PromptDraftContext context = PromptDraftContext.builder()
                .field(Field.SHOT_DIALOGUE)
                .project(PromptProjectContext.builder()
                        .name("玄鉴仙族")
                        .description("古风修仙")
                        .genre("仙侠")
                        .aspectRatio("16:9")
                        .artStyle("anime_cn")
                        .artStyleDescription("国漫")
                        .artStyleImagePrompt("Modern Chinese animation")
                        .build())
                .references(List.of())
                .anchorVisuals(List.of())
                .shot(new ShotDraft("铜镜显灵", "静室", "特写", "静止", 4, "古铜镜面浮现微光", "", "", "", 5, "16:9"))
                .shotAssets(List.of())
                .userInstruction("语气低沉克制，点明铜镜才是真身")
                .build();
        String stored = codec.write(PromptDraftSnapshot.generate("fp-dialogue", context));

        String instruction = PromptDraftRuntime.instruction(stored, codec);
        assertThat(instruction)
                .contains("HIGHEST CREATIVE PRIORITY", "语气低沉克制，点明铜镜才是真身")
                .doesNotContain("alternate/true form, non-human manifestation");
    }

    @Test
    void shotImagePromptAcceptsUpTo6000CharsAndRejectsOverflow() {
        PromptDraftContext context = PromptDraftContext.builder()
                .field(Field.SHOT_IMAGE_PROMPT)
                .project(PromptProjectContext.builder()
                        .name("玄鉴仙族")
                        .description("古风修仙")
                        .genre("仙侠")
                        .aspectRatio("16:9")
                        .artStyle("anime_cn")
                        .artStyleDescription("国漫")
                        .artStyleImagePrompt("Modern Chinese animation")
                        .build())
                .references(List.of())
                .anchorVisuals(List.of())
                .shot(new ShotDraft("月夜渡河", "眉尺河畔", "远景", "缓推", 5, "李通崖立于舟首", "", "水声", "", 5, "16:9"))
                .shotAssets(List.of(PromptShotAssetContext.builder()
                        .kind(ProjectAssetKind.CHARACTER)
                        .name("李通崖")
                        .appearance("剑眉星目")
                        .costume("青灰道袍")
                        .primaryVisualPrompt("Official character front sheet in slate-blue robe.")
                        .build()))
                .build();
        String stored = codec.write(PromptDraftSnapshot.generate("fp-shot", context));

        String instruction = PromptDraftRuntime.instruction(stored, codec);
        assertThat(instruction).contains("Cinematic Storyboard Keyframe Image Prompt", "PURE ENGLISH",
                "Official character front sheet in slate-blue robe.");

        String validLongPrompt = "A".repeat(6000);
        assertThat(PromptDraftRuntime.parseOutput(stored, "```json\n{\"value\":\"" + validLongPrompt + "\"}\n```",
                codec, "step-shot").value()).isEqualTo(validLongPrompt);

        PromptDraftOutput bilingualOutput = PromptDraftRuntime.parseOutput(
                stored,
                "{\"value\":\"Wide establishing shot over misty river.\",\"zh\":\"迷雾江面上的宏大远景镜头。\"}",
                codec, "step-shot");
        assertThat(bilingualOutput.value()).isEqualTo("Wide establishing shot over misty river.");
        assertThat(bilingualOutput.valueZh()).isEqualTo("迷雾江面上的宏大远景镜头。");

        String overflowPrompt = "A".repeat(6001);
        assertThatThrownBy(() -> PromptDraftRuntime.parseOutput(stored, "{\"value\":\"" + overflowPrompt + "\"}", codec, "step-shot"))
                .isInstanceOf(AgentRuntimeException.class);
        assertThatThrownBy(() -> PromptDraftRuntime.parseOutput(
                stored, "{\"value\":\"ok\",\"zh\":\"好\",\"extra\":\"nope\"}", codec, "step-shot"))
                .isInstanceOf(AgentRuntimeException.class);
    }

    @Test
    void translationModeBuildsBidirectionalInstructionsAndValidatesOutput() {
        PromptTranslationContext enToZh = PromptTranslationContext.builder()
                .field(Field.IMAGE_PROMPT)
                .sourceText("Official anime character sheet, pure solid white background (#FFFFFF).")
                .sourceLanguage(PromptLanguage.EN)
                .targetLanguage(PromptLanguage.ZH)
                .visualKind(AssetVisualKind.FRONT)
                .build();
        String stored = codec.write(PromptDraftSnapshot.translate("fp-tr-1", enToZh));

        String instruction = PromptDraftRuntime.instruction(stored, codec);
        assertThat(instruction).contains("Simplified Chinese", "pureWhiteBackground=true");
        assertThat(PromptDraftRuntime.parseOutput(stored, "{\"value\":\"官方动画角色设定图，纯白无影底（#FFFFFF）。\"}",
                codec, "step-translate").value()).isEqualTo("官方动画角色设定图，纯白无影底（#FFFFFF）。");

        PromptTranslationContext zhToEn = PromptTranslationContext.builder()
                .field(Field.IMAGE_NEGATIVE_PROMPT)
                .sourceText("复杂背景，文字水印，多余手指")
                .sourceLanguage(PromptLanguage.ZH)
                .targetLanguage(PromptLanguage.EN)
                .visualKind(AssetVisualKind.FRONT)
                .build();
        String storedReverse = codec.write(PromptDraftSnapshot.translate("fp-tr-2", zhToEn));
        assertThat(PromptDraftRuntime.instruction(storedReverse, codec))
                .contains("PURE ENGLISH", "1000 characters");
        assertThatThrownBy(() -> PromptDraftRuntime.parseOutput(storedReverse, "{\"value\":\"\"}", codec, "step-translate"))
                .isInstanceOf(AgentRuntimeException.class);
    }

    @Test
    void videoPromptInstructionIncludesNineModulesReferenceModesVerbatimDialogueAndAdvisor() {
        PromptProjectContext project = PromptProjectContext.builder()
                .name("玄鉴仙族")
                .description("家族修仙古风世界观")
                .genre("仙侠")
                .aspectRatio("16:9")
                .artStyle("anime_cn")
                .artStyleDescription("新国风2D厚涂")
                .artStyleImagePrompt("Modern 2D Chinese xianxia anime.")
                .build();

        ShotDraft refShot = new ShotDraft(
                "梦魇白光", "黑暗空间", "特写", "固定", 4,
                "无边黑暗中，一道白光刺破黑暗，金色咒文迸发，玻璃碎裂。",
                "「将《太阴吐纳练气诀》与《月华纪要秘旨》交出，我等可以只废去你修为。」",
                "玻璃破碎声、咒文嗡鸣",
                "",
                8,
                "16:9",
                "强调镜面裂痕与冷峻压迫感",
                VideoGenerationMode.REFERENCE,
                List.of(
                        new VideoReferenceHint("@Picture1", "IMAGE", "陆江仙 · 正面"),
                        new VideoReferenceHint("@Audio1", "AUDIO", "冷峻女声.mp3")));

        PromptDraftContext refContext = PromptDraftContext.builder()
                .field(Field.VIDEO_PROMPT)
                .project(project)
                .references(List.of())
                .anchorVisuals(List.of())
                .shot(refShot)
                .shotAssets(List.of())
                .previousShot(PromptShotNeighborContext.builder()
                        .shotNumber("SHOT-000").title("前情入梦").content("少年陷入昏迷").build())
                .nextShot(PromptShotNeighborContext.builder()
                        .shotNumber("SHOT-002").title("惊醒").content("白光散去，露出古镜").build())
                .recommendedSeconds(8)
                .build();

        String refInstruction = PromptDraftRuntime.instruction(
                codec.write(PromptDraftSnapshot.generate("fp-video-ref", refContext)), codec);
        assertThat(refInstruction).contains(
                "[Visual Style & Tone]",
                "[Camera & Cinematography]",
                "[Scene & Environment]",
                "[Subject & Appearance]",
                "[Action & Choreography]",
                "[Expression & Gaze]",
                "[Lighting & VFX]",
                "[Audio & SFX]",
                "[Dialogue & Voice]",
                "NEVER translate Chinese spoken lines into English",
                "【画风与质感】【镜头与运镜】【场景与空间】【主体与外观】【秒级动作编排】【神态与微表情】【光影与特效】【环境音与音效】【对白与声线】",
                "[ACTIVE VIDEO MODE: MULTIMODAL REFERENCES]",
                "@Picture1 (IMAGE: 陆江仙 · 正面)",
                "@Audio1 (AUDIO: 冷峻女声.mp3)",
                "强调镜面裂痕与冷峻压迫感",
                "前情入梦",
                "惊醒");

        ShotDraft keyframeShot = new ShotDraft(
                "镜光流转", "静室", "中景", "慢推", 6, "铜镜泛起涟漪", "", "低频嗡鸣", "", 6, "16:9",
                null, VideoGenerationMode.KEYFRAME,
                List.of(
                        new VideoReferenceHint("@FirstFrame", "FIRST_FRAME", "静室首帧"),
                        new VideoReferenceHint("@LastFrame", "LAST_FRAME", "铜镜尾帧")));
        PromptDraftContext kfContext = PromptDraftContext.builder()
                .field(Field.VIDEO_PROMPT)
                .project(project)
                .references(List.of())
                .anchorVisuals(List.of())
                .shot(keyframeShot)
                .shotAssets(List.of())
                .build();
        String kfInstruction = PromptDraftRuntime.instruction(
                codec.write(PromptDraftSnapshot.generate("fp-video-kf", kfContext)), codec);
        assertThat(kfInstruction).contains(
                "[ACTIVE VIDEO MODE: KEYFRAME TRANSITION]",
                "@FirstFrame",
                "@LastFrame",
                "@首帧",
                "@尾帧");

        // 验证时长推荐算法与中英文对白边界
        assertThat(VideoDurationAdvisor.recommendSeconds(null, 4, "简单静景")).isEqualTo(4);
        assertThat(VideoDurationAdvisor.recommendSeconds(
                "「将《太阴吐纳练气诀》与《月华纪要秘旨》交出，我等可以只废去你修为。」", 4, "黑暗中白光闪现"))
                .isEqualTo(8);
        assertThat(VideoDurationAdvisor.recommendSeconds("一".repeat(60), 4, "")).isEqualTo(12);
    }
}
