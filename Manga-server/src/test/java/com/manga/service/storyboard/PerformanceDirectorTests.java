package com.manga.service.storyboard;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.prompt.ProjectArtStyleResolver;
import com.manga.agent.prompt.ResolvedArtStyle;
import com.manga.common.enums.ProjectAssetKind;
import com.manga.common.exception.BusinessException;
import com.manga.dto.*;
import com.manga.dto.ProjectAssetContracts.Asset;
import com.manga.dto.ProjectAssetContracts.Fields;
import com.manga.dto.ProjectAssetContracts.Visual;
import com.manga.entity.MangaProject;
import com.manga.service.*;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class PerformanceDirectorTests {
    private final ObjectMapper json = new ObjectMapper();
    private final ChangeSetCodec codec = new ChangeSetCodec(json, null);
    private final StoryAgentClient agents = mock(StoryAgentClient.class);
    private final StoryAgentRequest request = mock(StoryAgentRequest.class);
    private final ProjectService projects = mock(ProjectService.class);
    private final ProjectAssetService assets = mock(ProjectAssetService.class);
    private final ProjectArtStyleResolver styles = mock(ProjectArtStyleResolver.class);
    private final PerformanceDirector director = new PerformanceDirector(agents, projects, assets, styles,
            new WorldVisualBibleCodec(codec), codec);

    private final BoardAsset mirror = new BoardAsset(41, 51L, "陆江仙", "镜身", "CHARACTER");
    private final BoardBeat opening = new BoardBeat("a", "入水", 8, "交代位置", "铜镜落水", null, false,
            List.of("first"), List.of());
    private final BoardBeat beat = new BoardBeat("b", "苏醒", 12, "意识复苏", "听见水声", "承接入水", true,
            List.of("second"), List.of(mirror));
    private final BoardScene scene = new BoardScene("河床", "PHYSICAL", "夜", "困境", "惊醒",
            List.of("凭空出现人身"), List.of(opening, beat));
    private final BoardSource source = new BoardSource(1, 2, 3, "镜湖", "初醒", null,
            new ProductionScript("落水", List.of(new ScriptScene("s", "河床", "河底", "夜", "PHYSICAL",
                    null, null, List.of(new ScriptBlock("first", "ACTION", "黑影沉入水中", null, null, "AI"),
                    new ScriptBlock("second", "INNER_MONOLOGUE", "我在哪？", "陆江仙", "迟疑", "SOURCE"))))), false);

    @Test
    void onlySelectedImagesAreNumberedInSubmissionOrderAndCurrentFormIsUsed() {
        prepare();
        var images = director.images(1, 2, 3, new StoryboardPlan("河底", List.of(scene)));
        assertThat(images).extracting(BoardImage::artifactId).containsExactly(81L, 82L, 83L);
        var previous = new DirectorScript(List.of("a"), 8, List.of(42L), "前段画面 @图片1", "铜镜停在画面左下角");
        String script = "镜头01｜0.0–3.5s｜落定\n@图片1铜镜\n镜头 02 | 3.50 秒 - 12 秒 | 苏醒\n@图片2铜镜\n【对白】陆江仙（内心）“我在哪?”";
        when(agents.complete(eq(request), anyString())).thenReturn(json.createObjectNode()
                .put("script", script).put("endState", "镜面朝上"));
        var response = director.direct(request, source, List.of(scene), List.of(beat), previous, List.of(82L, 81L), "克制表演");
        assertThat(response).isEqualTo(new DirectorScript(List.of("b"), 12, List.of(82L, 81L), script, "镜面朝上"));
        var sent = ArgumentCaptor.forClass(String.class);
        verify(agents).complete(eq(request), sent.capture());
        assertThat(sent.getValue()).doesNotContain("前段画面", "签名地址", "生图原文", "人身描述", "黑影沉入水中", "未选图");
        var input = codec.tree(sent.getValue());
        assertThat(input.at("/pictures/@图片1").asText()).contains("背面");
        assertThat(input.at("/pictures/@图片2").asText()).contains("正面");
        assertThat(input.at("/assets/0/variant/description").asText()).isEqualTo("灰绿色镜面");
        assertThat(input.at("/blocks/0/text").asText()).isEqualTo("我在哪？");
        assertThat(input.path("feedback").asText()).isEqualTo("克制表演");
        assertThat(input.path("aspectRatio").asText()).isEqualTo("16:9");
        assertThat(input.path("artDirection").asText()).isEqualTo("水墨晕染");
        assertThat(input.at("/world/colorScript").asText()).isEqualTo("青灰");
        assertThat(input.at("/world/guides/CHARACTER/instruction").asText()).isEqualTo("淡墨描边");
        assertThat(input.at("/world/guides/CHARACTER/visualId").asLong()).isZero();
        assertThat(input.path("previousEndState").asText()).isEqualTo(previous.endState());
        assertThat(input.path("continuesScene").asBoolean()).isTrue();
    }

    @Test
    void noSelectionUsesTextEvenWhenImagesExistAndDoesNotCarryOverAnotherScene() {
        prepare();
        var previous = new DirectorScript(List.of("elsewhere"), 6, List.of(), "前段", "云层聚拢");
        when(agents.complete(eq(request), anyString())).thenReturn(json.createObjectNode()
                .put("script", "镜头 1：0s—12s｜水下\n水波平静。内心独白“我在哪？”").put("endState", "水下静止"));
        director.direct(request, source, List.of(scene), List.of(beat), previous, List.of(), null);
        var sent = ArgumentCaptor.forClass(String.class);
        verify(agents).complete(eq(request), sent.capture());
        assertThat(sent.getValue()).contains("灰绿色镜面").doesNotContain("@图片", "签名地址", "生图原文");
        assertThat(codec.tree(sent.getValue()).path("continuesScene").asBoolean()).isFalse();
    }

    @Test
    void missingInnerDialogueIsNotSilentlyPublished() {
        prepare();
        when(agents.complete(eq(request), anyString())).thenReturn(json.createObjectNode()
                .put("script", "镜头01｜0–12s｜水下\n【对白】无。").put("endState", "夜色"));
        assertThatThrownBy(() -> director.direct(request, source, List.of(scene), List.of(beat), null, List.of(), null))
                .hasMessageContaining("台词");
    }

    @Test
    void unavailableUnrelatedOrRepeatedImagesFailBeforeTheModelCall() {
        prepare();
        for (var ids : List.of(List.of(84L), List.of(15L), List.of(11L), List.of(81L, 81L))) {
            assertThatThrownBy(() -> director.direct(request, source, List.of(scene), List.of(beat), null, ids, null))
                    .isInstanceOf(BusinessException.class).hasMessageContaining("参考图");
        }
        verifyNoInteractions(agents);
    }

    @Test
    void rejectsGapsOverlapsAndMissingOrInventedReferencesOnEdit() {
        for (var text : List.of("镜头1｜0–5s｜落水\n镜头2｜6–12s｜苏醒", "镜头1｜0–5s｜落水\n镜头2｜4–12s｜苏醒",
                "镜头1｜0–10s｜落水", "镜头1｜0–12s｜@图片1", "镜头1｜0–12s｜@图片0")) {
            assertThatThrownBy(() -> director.validate(new DirectorScript(List.of("b"), 12, List.of(), text, "镜面朝上")))
                    .isInstanceOf(BusinessException.class);
        }
        assertThatThrownBy(() -> director.validate(new DirectorScript(List.of("b"), 12, List.of(11L), "镜头1｜0–12s｜苏醒", "镜面朝上")))
                .hasMessageContaining("@图片1");
    }

    private void prepare() {
        var project = MangaProject.builder().aspectRatio("16:9").visualTheme("仙侠")
                .worldVisualBibleJson("""
                        {"colorScript":"青灰","guides":{"CHARACTER":{"instruction":"淡墨描边","visualId":99}}}
                        """).build();
        when(projects.requireOwnedProject(1, 3)).thenReturn(project);
        when(styles.resolve(project)).thenReturn(new ResolvedArtStyle("水墨", null, "水墨晕染", null, null, "仙侠"));
        var fields = new Fields("陆江仙", "镜灵", null, null, null, null, null, null, null, null, null);
        var states = List.of(new AssetVariantView(51, "镜身", null, null, null, "灰绿色镜面", List.of(), true, 3),
                new AssetVariantView(52, "人身", null, null, null, "人身描述", List.of(), false, 1));
        var visuals = List.of(visual(11, 51L, "正面", 81L), visual(12, 51L, "背面", 82L),
                visual(13, null, "未选图", 83L), visual(14, 52L, "人身", 84L), visual(15, 51L, "尚未出图", null));
        when(assets.chapter(1, 2, 3)).thenReturn(List.of(new Asset(41, ProjectAssetKind.CHARACTER, fields, 13L,
                visuals, List.of(), null, null, List.of(), states, List.of())));
    }

    private Visual visual(long id, Long state, String name, Long artifact) {
        return new Visual(id, null, name, "生图原文", null, null, null, null, null, null, List.of(), List.of(),
                artifact, "签名地址", null, false, null, state, null);
    }
}
