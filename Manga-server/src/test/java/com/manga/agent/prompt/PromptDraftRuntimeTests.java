package com.manga.agent.prompt;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.harness.AgentRuntimeException;
import com.manga.agent.prompt.PromptDraftRequest.Field;
import com.manga.agent.prompt.PromptDraftRequest.ImageDraft;
import com.manga.agent.prompt.PromptDraftRequest.ShotDraft;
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
                "6000 characters");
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
}
