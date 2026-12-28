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
    void rejectsShortGeneratedBeats() {
        when(agents.complete(eq(request), anyString())).thenReturn(codec.tree("""
                {"chapterSummary":"苏醒","scenes":[{"title":"河底","realityMode":"PHYSICAL","beats":[
                  {"title":"惊醒","durationSeconds":9,"purpose":"自省","summary":"醒来","blockIds":["1","2"]}]}]}
                """));
        assertThatThrownBy(() -> planner.plan(request, source(false), null)).hasMessageContaining("不足 10 秒");
    }

    @Test
    void originalCanBeSplitIntoDifferentSpacesWithoutImagesOrAssets() {
        var plan = plan(scene("PHYSICAL", beat("开场", List.of("a"))),
                scene("DREAM", beat("入梦", List.of("b"))));
        assertThat(planner.validate(source(true), plan)).isEqualTo(plan);
        assertThatThrownBy(() -> planner.validate(source(false), plan)).isInstanceOf(BusinessException.class)
                .hasMessageContaining("叙事空间");
    }

    @Test
    void requiresEveryBlockExactlyOnceAndPreventsMergingConsecutiveScriptScenes() {
        for (var ids : List.of(List.of("a"), List.of("a", "a"), List.of("b", "a"), List.of("a", "b", "b"))) {
            var incomplete = plan(scene("PHYSICAL", beat("初醒", ids)));
            assertThatThrownBy(() -> planner.validate(source(false), incomplete)).isInstanceOf(BusinessException.class);
        }
        var split = source(false, scriptScene("河底", action), scriptScene("岸边", line));
        var merged = plan(scene("PHYSICAL", beat("初醒", List.of("a", "b"))));
        assertThatThrownBy(() -> planner.validate(split, merged)).hasMessageContaining("跨越剧本场次");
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
        return new BoardBeat(id, id, 12, "发现变化", "镜身初醒", "承接上场", ids, List.of(references));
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
