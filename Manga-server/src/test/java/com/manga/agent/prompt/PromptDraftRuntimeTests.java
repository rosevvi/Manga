package com.manga.agent.prompt;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.generation.VideoGenerationMode;
import com.manga.agent.harness.AgentRuntimeException;
import com.manga.agent.prompt.PromptDraftRequest.Field;
import com.manga.agent.prompt.PromptDraftRequest.ImageDraft;
import com.manga.agent.prompt.PromptDraftRequest.ShotDraft;
import com.manga.agent.prompt.PromptDraftRequest.VideoReferenceHint;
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
                "12000 characters");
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
    void shotImagePromptAcceptsUpTo12000CharsAndRejectsOverflow() {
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

        String validLongPrompt = "A".repeat(12000);
        assertThat(PromptDraftRuntime.parseOutput(stored, "```json\n{\"value\":\"" + validLongPrompt + "\"}\n```",
                codec, "step-shot").value()).isEqualTo(validLongPrompt);

        PromptDraftOutput bilingualOutput = PromptDraftRuntime.parseOutput(
                stored,
                "{\"value\":\"Wide establishing shot over misty river.\",\"zh\":\"迷雾江面上的宏大远景镜头。\"}",
                codec, "step-shot");
        assertThat(bilingualOutput.value()).isEqualTo("Wide establishing shot over misty river.");
        assertThat(bilingualOutput.valueZh()).isEqualTo("迷雾江面上的宏大远景镜头。");

        String overflowPrompt = "A".repeat(12001);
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

    @Test
    void shotStagingAndVideoPromptEnforceStagingBlueprintAndTargetClipDuration() {
        PromptProjectContext project = PromptProjectContext.builder()
                .name("玄鉴仙族")
                .description("古风修仙世界观")
                .genre("仙侠")
                .aspectRatio("16:9")
                .artStyle("anime_cn")
                .artStyleName("国漫2D厚涂")
                .artStyleDescription("国风水墨结合动漫")
                .artStyleImagePrompt("Pure 2D Chinese ink xianxia anime.")
                .artStyleImagePromptZh("纯2D新国风厚涂仙侠动画画风")
                .artStyleNegativePrompt("3D CGI render, live-action photography")
                .artStyleNegativePromptZh("3D建模渲染、写实摄影")
                .build();
        PromptShotAssetContext hero = PromptShotAssetContext.builder()
                .kind(ProjectAssetKind.CHARACTER)
                .name("陆江仙")
                .roleLabel("主角 / 器灵")
                .overview("现代青年转生寄宿于灰青色古铜镜中的器灵")
                .identity("本体为灰青色圆镜，神魂为青衫青年")
                .appearance("剑眉星目，清瘦青年")
                .costume("青衫长袍")
                .availableVisuals(List.of("正面（已生图）", "古铜镜（状态图·已生图）"))
                .primaryVisualPrompt("Young Chinese cultivator in pale green robe.")
                .build();

        ShotDraft stagingShot = new ShotDraft(
                "月晕初现", "河底", "近景", "缓慢推近", 5,
                "月光在镜身上方汇聚成淡白色月晕。",
                "「这算什么，吞吐日月精华么？那我成了什么，器灵么？」",
                "清冷月色音效",
                "",
                11,
                "16:9",
                "",
                VideoGenerationMode.REFERENCE,
                List.of(new VideoReferenceHint("@Picture1", "IMAGE", "小河 · 场景设定图")));

        PromptDraftContext stagingContext = PromptDraftContext.builder()
                .field(Field.SHOT_STAGING)
                .project(project)
                .references(List.of())
                .anchorVisuals(List.of())
                .shot(stagingShot)
                .shotAssets(List.of(hero))
                .recommendedSeconds(11)
                .userInstruction("穿镜进入镜内识海空间，由陆江仙青衫神魂现身开口")
                .build();
        String stagingStored = codec.write(PromptDraftSnapshot.generate("fp-staging", stagingContext));
        String stagingInstruction = PromptDraftRuntime.instruction(stagingStored, codec);
        assertThat(stagingInstruction).contains(
                "【项目统一画风强制锁定】",
                "纯2D新国风厚涂仙侠动画画风",
                "【演出构思】",
                "【出场主体与表演】",
                "【层次景致与氛围】",
                "【分秒镜内节拍】",
                "【建议参考素材】",
                "目标视频时长：11 秒",
                "正面（已生图）",
                "穿镜进入镜内识海空间");

        String validStaging = "【演出构思】穿镜入识海空间。\n【出场主体与表演】陆江仙神魂低头看手开口。\n【层次景致与氛围】河底卵石与镜内悬浮流光。\n【分秒镜内节拍】0-3秒入镜；3-8秒神魂开口；8-11秒月华汇聚。\n【建议参考素材】陆江仙正面、古铜镜、小河夜景。";
        PromptDraftOutput parsedStaging = PromptDraftRuntime.parseOutput(
                stagingStored, "{\"value\":\"" + validStaging.replace("\n", "\\n") + "\"}", codec, "step-staging");
        assertThat(parsedStaging.value()).isEqualTo(validStaging);
        assertThat(parsedStaging.valueZh()).isNull();

        // 验证下游 VIDEO_PROMPT 严格锁定 11 秒时长与导演演出方案优先级
        ShotDraft videoShot = new ShotDraft(
                "月晕初现", "河底", "近景", "缓慢推近", 5,
                "月光在镜身上方汇聚成淡白色月晕。",
                "「这算什么，吞吐日月精华么？那我成了什么，器灵么？」",
                "清冷月色音效",
                "",
                11,
                "16:9",
                validStaging,
                VideoGenerationMode.REFERENCE,
                List.of(new VideoReferenceHint("@Picture1", "IMAGE", "陆江仙 · 正面")));
        PromptDraftContext videoContext = PromptDraftContext.builder()
                .field(Field.VIDEO_PROMPT)
                .project(project)
                .references(List.of())
                .anchorVisuals(List.of())
                .shot(videoShot)
                .shotAssets(List.of(hero))
                .recommendedSeconds(11)
                .build();
        String videoInstruction = PromptDraftRuntime.instruction(
                codec.write(PromptDraftSnapshot.generate("fp-video-staged", videoContext)), codec);
        assertThat(videoInstruction).contains(
                "[LOCKED PROJECT ART STYLE — MANDATORY ACROSS ENTIRE PROJECT]",
                "Pure 2D Chinese ink xianxia anime.",
                "3D CGI render, live-action photography",
                "DIRECTOR STAGING BLUEPRINT PRIORITY",
                "LENGTH & HIGH-SIGNAL BUDGET",
                "2,500–5,500 characters",
                "15000 characters",
                "[TARGET CLIP DURATION: 11 SECONDS]",
                "穿镜入识海空间");

        // 7800 字符的细致视频提示词可正常通过，仅超出 15000 字符上限时拒绝并给出明确字数提示
        String richVideoPrompt = "V".repeat(7800);
        assertThat(PromptDraftRuntime.parseOutput(
                codec.write(PromptDraftSnapshot.generate("fp-video-staged", videoContext)),
                "{\"value\":\"" + richVideoPrompt + "\"}",
                codec,
                "step-video-rich").value()).hasSize(7800);

        assertThatThrownBy(() -> PromptDraftRuntime.parseOutput(
                codec.write(PromptDraftSnapshot.generate("fp-video-staged", videoContext)),
                "{\"value\":\"" + "V".repeat(15005) + "\"}",
                codec,
                "step-video-overflow"))
                .isInstanceOf(AgentRuntimeException.class)
                .hasMessageContaining("15005", "15000");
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
                .shotAssets(List.of())
                .userInstruction("强调双形态：神魂为清瘦灰青长衫青年，本体是带云雷纹裂痕的灰青古铜圆镜")
                .build();

        String stored = codec.write(PromptDraftSnapshot.generate("fp-asset-concept", characterContext));
        String instruction = PromptDraftRuntime.instruction(stored, codec);
        assertThat(instruction).contains(
                "【目标产物：角色（CHARACTER）工业级美术概念档案 JSON】",
                "【防撞脸要求】",
                "【项目统一画风强制锁定】",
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
        assertThat(output.valueZh()).isNull();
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
                .shotAssets(List.of())
                .build();
        String propStored = codec.write(PromptDraftSnapshot.generate("fp-prop-concept", propContext));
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
                "禁止写实摄影照片、禁止3D建模渲染");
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
                .shotAssets(List.of())
                .build();
        String bibleStored = codec.write(PromptDraftSnapshot.generate("fp-wb-draft", bibleContext));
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
                .image(new PromptDraftRequest.ImageDraft(AssetVisualKind.SCENE_DESIGN, "", "", List.of(201L), 1248, 832))
                .shotAssets(List.of())
                .build();
        String sceneStored = codec.write(PromptDraftSnapshot.generate("fp-scene-linked", sceneImageContext));
        String sceneInstruction = PromptDraftRuntime.instruction(sceneStored, codec);
        assertThat(sceneInstruction).contains(
                "[PROJECT WORLD VISUAL BIBLE — SHARED WORLDVIEW CONTINUITY]",
                "[ATTACHED REFERENCE IMAGES & ROLE DIRECTIVES]",
                "WORLD_ENV",
                "[RELATED WORLD SCENES & SPATIAL CONTINUITY]",
                "村落与稻田");
    }
}
