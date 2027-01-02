package com.manga.service.storyboard;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.common.exception.BusinessException;
import com.manga.dto.*;
import com.manga.dto.ProjectAssetContracts.Asset;
import com.manga.dto.ProjectAssetContracts.Fields;
import com.manga.service.ProjectAssetService;
import com.manga.service.StoryAgentClient;
import com.manga.service.StoryAgentRequest;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static com.manga.common.enums.ProjectAssetKind.CHARACTER;
import static com.manga.common.enums.ProjectAssetKind.SCENE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class StoryboardPlannerTests {
    private final ChangeSetCodec codec = new ChangeSetCodec(new ObjectMapper(), null);
    private final StoryAgentClient agents = mock(StoryAgentClient.class);
    private final StoryAgentRequest request = mock(StoryAgentRequest.class);
    private final ProjectAssetService assets = mock(ProjectAssetService.class);
    private final StoryboardPlanner planner = new StoryboardPlanner(agents, assets, codec);
    private final ScriptBlock action = new ScriptBlock("a", "ACTION", "铜镜轻颤。", null, null, "SOURCE");
    private final ScriptBlock line = new ScriptBlock("b", "INNER_MONOLOGUE", "我在哪？", "陆江仙", "困惑", "SOURCE");

    @Test
    void restoresOriginalDialogueAndVariantIdsAndIssuesNewBeatId() {
        var source = source(false);
        when(assets.chapter(1, 2, 3)).thenReturn(List.of(character()));
        when(agents.complete(eq(request), anyString())).thenReturn(codec.tree("""
                {"chapterSummary":"苏醒","scenes":[{"title":"河底","realityMode":"PHYSICAL","beats":[
                  {"id":"模型自编号","title":"惊醒","durationSeconds":10,"purpose":"发现自身变化","summary":"铜镜突然有了意识",
                   "blockIds":["1","2"],"assets":[{"assetId":7,"variantId":12,"name":"普通道具","kind":"PROP"}]}]}]}
                """));
        var plan = planner.plan(request, source, "保持悬念");
        var input = ArgumentCaptor.forClass(String.class);
        verify(agents).complete(eq(request), input.capture());
        var context = codec.tree(input.getValue());
        assertThat(context.path("feedback").asText()).isEqualTo("保持悬念");
        assertThat(context.at("/script/scenes/0/content/1/id").asText()).isEqualTo("2");
        assertThat(context.at("/script/scenes/0/content/1/speaker").asText()).isEqualTo("陆江仙");
        assertThat(context.at("/catalog/0/variants/1/blockIds/0").asText()).isEqualTo("1");
        assertThat(context.at("/catalog/0/variants/1/actions").asText()).isEqualTo("不能拿起本体");
        var beat = plan.scenes().getFirst().beats().getFirst();
        assertThat(beat.id()).isNotBlank().isNotEqualTo("模型自编号");
        assertThat(beat.blockIds()).containsExactly("a", "b");
        assertThat(beat.assets()).containsExactly(new BoardAsset(7, 12L, "陆江仙", "镜身", "CHARACTER"));
        assertThat(planner.validate(source, plan)).isEqualTo(plan);
    }

    @Test
    void acceptsShortGeneratedBeats() {
        when(agents.complete(eq(request), anyString())).thenReturn(codec.tree("""
                {"chapterSummary":"苏醒","scenes":[{"title":"河底","realityMode":"PHYSICAL","beats":[
                  {"title":"惊醒","durationSeconds":3,"purpose":"自省","summary":"醒来","blockIds":["1","2"]}]}]}
                """));
        assertThat(planner.plan(request, source(false), null).scenes().getFirst().beats().getFirst().durationSeconds()).isEqualTo(3);
    }

    @Test
    void bothSourcesCanBeSplitIntoDifferentSpacesWithoutImagesOrAssets() {
        var plan = plan(scene("PHYSICAL", beat("开场", List.of("a"))),
                scene("DREAM", beat("入梦", List.of("b"))));
        assertThat(planner.validate(source(true), plan)).isEqualTo(plan);
        assertThat(planner.validate(source(false), plan)).isEqualTo(plan);
    }

    @Test
    void requiresEveryBlockExactlyOnceEvenWhenCombiningScriptScenes() {
        for (var ids : List.of(List.of("a"), List.of("a", "a"), List.of("b", "a"), List.of("a", "b", "b"))) {
            var incomplete = plan(scene("PHYSICAL", beat("初醒", ids)));
            assertThatThrownBy(() -> planner.validate(source(false), incomplete)).isInstanceOf(BusinessException.class);
        }
        var split = source(false, scriptScene("河底", action), scriptScene("岸边", line));
        var merged = plan(scene("PHYSICAL", beat("初醒", List.of("a", "b"))));
        assertThat(planner.validate(split, merged)).isEqualTo(merged);
    }

    @Test
    void acceptsContinuousDiveAcrossSeveralLocationsAndNarrativeSpaces() {
        when(assets.chapter(1, 2, 3)).thenReturn(List.of(location(151, "生死边界幻境", "FLASHBACK"),
                location(152, "清河浅水河床", "PHYSICAL"), location(153, "原始森林与弯月小湖", "PHYSICAL")));
        when(agents.complete(eq(request), anyString())).thenReturn(codec.tree("""
                {"chapterSummary":"异化觉醒","scenes":[{"title":"异化觉醒·坠入清河","realityMode":"PHYSICAL","beats":[
                  {"title":"梦醒","durationSeconds":3,"purpose":"回到现实","summary":"黑暗碎裂","blockIds":["1"],
                   "assets":[{"assetId":151}]},
                  {"title":"坠入清河","durationSeconds":6,"purpose":"落水","summary":"掠过森林，冲破水面",
                   "joinPrevious":true,"blockIds":["2"],"assets":[{"assetId":153},{"assetId":152}]}]}]}
                """));
        var plan = planner.plan(request, source(false), null);
        var dive = plan.scenes().getFirst().beats().getLast();
        assertThat(dive.joinPrevious()).isTrue();
        assertThat(dive.assets()).extracting(BoardAsset::name).containsExactly("原始森林与弯月小湖", "清河浅水河床");
        assertThat(planner.validate(source(false), plan)).isEqualTo(plan);
    }

    private Asset location(long id, String name, String mode) {
        var fields = new Fields(name, null, null, null, null, null, null, null, null, null, null);
        return new Asset(id, SCENE, fields, null, List.of(), List.of(), mode, null, List.of(), List.of(), List.of());
    }

    @Test
    void rejectsAssetsOutsideTheChapterAndVariantsBelongingToAnotherCharacter() {
        when(assets.chapter(1, 2, 3)).thenReturn(List.of(character()));
        for (var ref : List.of(new BoardAsset(9, 12L, null, null, null),
                new BoardAsset(7, 99L, null, null, null), new BoardAsset(7, null, null, null, null))) {
            var invalid = plan(scene("PHYSICAL", beat("初醒", List.of("a", "b"), ref)));
            assertThatThrownBy(() -> planner.validate(source(false), invalid)).isInstanceOf(BusinessException.class);
        }
    }

    private BoardSource source(boolean original, ScriptScene... scenes) {
        var script = new ProductionScript("苏醒", scenes.length == 0 ? List.of(scriptScene("河底", action, line)) : List.of(scenes));
        return new BoardSource(1, 2, 3, "镜中人", "初醒", null, script, original);
    }

    private ScriptScene scriptScene(String title, ScriptBlock... blocks) {
        return new ScriptScene(title, title, title, "夜", "PHYSICAL", null, null, List.of(blocks));
    }

    private StoryboardPlan plan(BoardScene... scenes) {
        return new StoryboardPlan("苏醒", List.of(scenes));
    }

    private BoardScene scene(String mode, BoardBeat beat) {
        return new BoardScene("河底", mode, "夜", "被困", "惊醒", List.of(), List.of(beat));
    }

    private BoardBeat beat(String id, List<String> ids, BoardAsset... references) {
        return new BoardBeat(id, id, 12, "发现变化", "镜身初醒", "承接上场", false, ids, List.of(references));
    }

    private Asset character() {
        var fields = new Fields("陆江仙", null, null, null, null, null, null, null, null, null, null);
        var base = new AssetVariantView(11, "常态", null, null, null, "", List.of(), false, 1);
        var mirror = new AssetVariantView(12, "镜身", "", "本体", "不能拿起本体", "", List.of(), false, 1);
        var point = new AssetOccurrence(12, "河底", "a", "铜镜", "SOURCE", 1, 1L, null, null);
        return new Asset(7, CHARACTER, fields, null, List.of(), List.of(), null, "PRIMARY",
                List.of(), List.of(base, mirror), List.of(point));
    }
}
