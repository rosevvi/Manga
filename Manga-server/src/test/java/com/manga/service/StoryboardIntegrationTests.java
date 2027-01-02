package com.manga.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.application.ChapterAssetExtraction;
import com.manga.agent.capability.InMemoryCapabilitySchemaStore;
import com.manga.agent.changeset.ScriptChangeSet;
import com.manga.common.enums.AiProviderType;
import com.manga.common.enums.UserRole;
import com.manga.common.exception.BusinessException;
import com.manga.dto.*;
import com.manga.entity.AiProviderConfig;
import com.manga.entity.ProjectTurn;
import com.manga.mapper.StoryboardMapper;
import com.manga.repository.AiProviderConfigRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static com.manga.common.enums.ProjectTurnKind.*;
import static com.manga.common.enums.StoryStatus.*;
import static org.assertj.core.api.Assertions.*;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:boards;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(InMemoryCapabilitySchemaStore.class)
class StoryboardIntegrationTests {
    @Autowired StoryboardService boards;
    @Autowired StoryboardMapper mapper;
    @Autowired ProjectTimelineQuery timeline;
    @Autowired ProjectScriptService scripts;
    @Autowired ScreenplayService screenplays;
    @Autowired ChapterAssetExtraction extraction;
    @Autowired TokenService tokens;
    @Autowired JdbcTemplate db;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @MockitoBean ProjectModelClient models;
    @MockitoBean AiProviderConfigRepository configs;

    private final List<JsonNode> directions = new CopyOnWriteArrayList<>();
    private final CountDownLatch entered = new CountDownLatch(1);
    private final CountDownLatch release = new CountDownLatch(1);
    private long project;
    private long chapter;
    private String path;
    private String auth;
    private volatile boolean delay;
    private volatile boolean badPlan;
    private boolean crossScene;
    private int failAt;

    @BeforeEach
    void start() {
        when(configs.findForAgent(eq(1L), any())).thenReturn(Optional.of(AiProviderConfig.builder()
                .id(1L).enabled(true).providerType(AiProviderType.OPENAI_COMPATIBLE)
                .baseUrl("https://example.invalid/v1").defaultModel("test-board").build()));
        when(models.complete(any(), any(), anyDouble(), anyBoolean(), any(), any())).thenAnswer(call -> {
            JsonNode input = json.readTree(json.valueToTree(call.getArgument(1)).path(1).path("content").asText());
            java.util.function.Consumer<String> thought = call.getArgument(4);
            thought.accept("本次调用的分析");
            java.util.function.Consumer<String> output = call.getArgument(5);
            if (input.has("beatIds")) {
                directions.add(input);
                if (directions.size() == failAt) throw BusinessException.conflict("本段中断");
                String end = input.path("blocks").get(input.path("blocks").size() - 1).path("text").asText();
                var reply = json.createObjectNode().put("script", "镜头01｜0–" + input.path("durationSeconds") + "s｜河边\n" + end)
                        .put("endState", end);
                output.accept(reply.toString());
                return reply;
            }
            if (input.has("original")) {
                if (delay) {
                    entered.countDown();
                    if (!release.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("等待超时");
                }
                String reply = badPlan ? "{}" : crossScene ? """
                    {"chapterSummary":"止步，回望","scenes":[{"title":"渡口","realityMode":"PHYSICAL","beats":[
                     {"title":"止步","durationSeconds":12,"purpose":"发现异响","summary":"步伐一顿","blockIds":["1"]}]},
                     {"title":"梦中渡口","realityMode":"DREAM","beats":[
                     {"title":"回望","durationSeconds":11,"purpose":"询问来人","summary":"转身","joinPrevious":true,"blockIds":["2"]}]}]}
                    """ : """
                    {"chapterSummary":"止步，回望","scenes":[{"title":"渡口","realityMode":"PHYSICAL","beats":[
                     {"title":"止步","durationSeconds":12,"purpose":"发现异响","summary":"步伐一顿","blockIds":["1"]},
                     {"title":"回望","durationSeconds":11,"purpose":"询问来人","summary":"转身","blockIds":["2"]}]}]}
                    """;
                output.accept(reply);
                return json.readTree(reply);
            }
            if (input.has("catalog")) return json.readTree("{\"assets\":[]}");
            return json.readTree(input.has("backgroundResearch") ? """
                    {"overview":{"story":"渡口","world":"古代","plot":"止步","characters":"阿宁","clues":"铃"},
                     "summary":"渡口闻铃","ending":"回望"}
                    """ : """
                    {"synopsis":"渡口","scenes":[{"title":"渡口","realityMode":"PHYSICAL","content":[
                     {"type":"ACTION","text":"阿宁停步。"},{"type":"DIALOGUE","text":"谁？","speaker":"阿宁"}]}]}
                    """);
        });
        String name = UUID.randomUUID().toString();
        db.update("INSERT INTO manga_project(owner_user_id,name,created_by,updated_by) VALUES(1,?,'test','test')", name);
        project = db.queryForObject("SELECT id FROM manga_project WHERE name=?", Long.class, name);
        chapter = scripts.applyApproved(project, 1, "test", null,
                new ScriptChangeSet(null, "初遇", null, "风停。铃响！", List.of()));
        await().atMost(Duration.ofSeconds(15)).until(() -> extraction.latest(project, chapter, 1),
                attempt -> attempt != null && attempt.status().isTerminal());
        path = "/api/v1/projects/" + project + "/studio/storyboards/" + chapter;
        auth = "Bearer " + tokens.issue(1L, "admin", "Administrator", Set.of(UserRole.ADMIN), null, false).accessToken();
    }

    @Test
    void directsInOrderResumesOnlyMissingAndKeepsProjectTurns() throws Exception {
        mvc.perform(get(path).header("Authorization", auth)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(0)).andExpect(jsonPath("$.data.ready").value(true))
                .andExpect(jsonPath("$.data.scripts").isEmpty())
                .andExpect(jsonPath("$.data.source.scenes[0].content[1].text").value("谁？"));
        mvc.perform(post(path + "/plan").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expectedVersion\":0,\"feedback\":\"动作连贯\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.planning.status").value("PENDING"));
        var planned = planned();
        var summary = scripts.findProjectSummary(project).chapters().getFirst();
        assertThat(summary.analysisStatus()).isEqualTo(COMPLETED);
        assertThat(summary.writingStatus()).isEqualTo(COMPLETED);
        assertThat(summary.productionMode()).isEqualTo("OPTIMIZED");
        assertThat(planned.source().scenes().getFirst().content().getLast().speaker()).isEqualTo("阿宁");
        assertThat(planned.planning().model()).isEqualTo("test-board");
        assertThat(planned.scripts()).isEmpty();
        var groups = planned.plan().scenes().getFirst().beats().stream()
                .map(beat -> new DirectionGroup(List.of(beat.id()), List.of())).toList();
        assertThatThrownBy(() -> boards.direct(project, chapter, 1, new DirectionRequest(planned.version(),
                null, 10, null, groups))).hasMessageContaining("时长上限");
        assertThatThrownBy(() -> boards.direct(project, chapter, 1, new DirectionRequest(planned.version(),
                null, null, 0, List.of(new DirectionGroup(List.of(first(planned).id()), List.of(5L)))))).hasMessageContaining("参考图上限");
        failAt = 2;
        mvc.perform(post(path + "/direct").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new DirectionRequest(planned.version(), "黄昏", 15, 0, groups))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(2));
        var failed = directed();
        assertThat(failed.directing().status()).isEqualTo(FAILED);
        assertThat(failed.directing().error()).contains("本段中断");
        assertThat(failed.completed()).isOne();
        assertThat(mapper.progress(project)).isEqualTo(new BoardProgress(1, 2, 1, 0));
        assertThat(failed.scripts()).hasSize(1);
        boards.direct(project, chapter, 1, new DirectionRequest(failed.version(), null, null, null, List.of(groups.getLast())));
        var complete = directed();
        assertThat(complete.scripts()).hasSize(2);
        assertThat(mapper.progress(project)).isEqualTo(new BoardProgress(1, 2, 2, 0));
        assertThat(complete.directing().status()).isEqualTo(COMPLETED);
        assertThat(complete.total()).isOne();
        assertThat(directions).hasSize(3);
        assertThat(directions.getLast().path("previousEndState").asText()).isEqualTo("阿宁停步。");
        assertThat(directions.getLast().at("/blocks/0/text").asText()).isEqualTo("谁？");
        var turns = timeline.read(project, 1, null).items();
        assertThat(turns).extracting(ProjectTurn::getKind).containsExactly(CHAPTER, STORYBOARD, DIRECTION, DIRECTION);
        assertThat(turns.get(1).getContent()).contains("动作连贯");
        assertThat(turns.get(2).getContent()).contains("黄昏");
        assertThat(turns.get(2).getStatus()).isEqualTo("FAILED");
        assertThat(turns.getLast().getStages().getFirst().getAgent()).isEqualTo("演出导演");

        String history = "/api/v1/projects/" + project + "/assistant/timeline";
        mvc.perform(get(history).header("Authorization", auth))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.items[1].stages[0].stageKey").value("storyboard_planner"))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("本次调用的分析"))));
        mvc.perform(get(history + "/" + turns.get(2).getId() + "/thoughts").header("Authorization", auth))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].label").value("止步"))
                .andExpect(jsonPath("$.data[1].label").value("回望"))
                .andExpect(jsonPath("$.data[1].text").value("本次调用的分析"));

        var saved = complete.scripts().getFirst();
        boards.direct(project, chapter, 1, new DirectionRequest(complete.version(), "只改机位", null, null, List.of(groups.getFirst())));
        var partial = directed();
        assertThat(partial.scripts()).isEqualTo(complete.scripts());
        assertThat(directions).hasSize(4);
        assertThat(directions.getLast().path("feedback").asText()).isEqualTo("只改机位");
        var changed = new DirectorScript(saved.beatIds(), 12, List.of(), saved.script(), "她背对岸边。");
        mvc.perform(put(path + "/script").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(new DirectorScriptEdit(partial.version(), changed))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.scripts.length()").value(1));
        assertThatThrownBy(() -> boards.editScript(project, chapter, 1, new DirectorScriptEdit(complete.version(), saved)))
                .hasMessageContaining("分镜已更新");
    }

    @Test
    void preservesPlanOnFailureAndRequiresFreshSourceAfterChange() throws Exception {
        boards.plan(project, chapter, 1, new BoardPlanEdit(0, null, null));
        var first = planned();
        badPlan = true;
        boards.plan(project, chapter, 1, new BoardPlanEdit(first.version(), null, null));
        var retained = planned();
        assertThat(retained.planning().status()).isEqualTo(FAILED);
        assertThat(retained.plan()).isEqualTo(first.plan());
        long turn = mapper.selectById(chapter).getTurnId();
        mvc.perform(get("/api/v1/projects/" + project + "/assistant/timeline/" + turn + "/outputs")
                        .header("Authorization", auth))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data[0].content").value("{}"));
        assertThat(timeline.outputs(project, 1, turn).getFirst().label()).isEqualTo("剧本分镜");
        original();
        var stale = boards.read(project, chapter, 1);
        assertThat(stale.stale()).isTrue();
        assertThat(mapper.progress(project)).isEqualTo(new BoardProgress(0, 0, 0, 0));
        assertThat(stale.source()).isEqualTo(first.source());
        assertThatThrownBy(() -> boards.direct(project, chapter, 1,
                new DirectionRequest(stale.version(), null, null, null, List.of()))).hasMessageContaining("制作稿已变更");
        badPlan = false;
        boards.plan(project, chapter, 1, new BoardPlanEdit(stale.version(), null, null));
        var raw = planned();
        assertThat(raw.stale()).isFalse();
        assertThat(first(raw).blockIds()).containsExactly("0-3");
        assertThat(raw.source().scenes().getFirst().content()).extracting(ScriptBlock::text).containsExactly("风停。", "铃响！");
        var changed = json.valueToTree(raw.plan());
        ((com.fasterxml.jackson.databind.node.ObjectNode) changed.at("/scenes/0/beats/0")).put("durationSeconds", 9);
        mvc.perform(put(path + "/plan").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("expectedVersion", raw.version(), "plan", changed))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.plan.scenes[0].beats[0].durationSeconds").value(9));
        assertThatThrownBy(() -> boards.read(project + 1, chapter, 1)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> boards.plan(project, chapter, 2, new BoardPlanEdit(0, null, null)))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void changedSourceRejectsLateReply() throws Exception {
        delay = true;
        boards.plan(project, chapter, 1, new BoardPlanEdit(0, null, null));
        try {
            assertThat(entered.await(10, TimeUnit.SECONDS)).isTrue();
            original();
        } finally {
            release.countDown();
        }
        var result = planned();
        assertThat(result.plan()).isNull();
        assertThat(result.planning().status()).isEqualTo(FAILED);
        assertThat(result.planning().error()).contains("制作稿已变更");
    }

    @Test
    void directsAcrossScenesInOneCallAndPublishesOneSharedScript() {
        crossScene = true;
        boards.plan(project, chapter, 1, new BoardPlanEdit(0, null, null));
        var board = planned();
        var ids = board.plan().scenes().stream().flatMap(scene -> scene.beats().stream()).map(BoardBeat::id).toList();
        var groups = List.of(new DirectionGroup(ids, List.of()));
        assertThatThrownBy(() -> boards.direct(project, chapter, 1,
                new DirectionRequest(board.version(), null, 20, 0, groups))).hasMessageContaining("时长上限");
        boards.direct(project, chapter, 1, new DirectionRequest(board.version(), "连续演出", 23, 0, groups));
        var done = directed();
        assertThat(directions).hasSize(1);
        assertThat(directions.getFirst().path("blocks").size()).isEqualTo(2);
        assertThat(directions.getFirst().at("/scenes/0/title").asText()).isEqualTo("渡口");
        assertThat(directions.getFirst().at("/scenes/1/title").asText()).isEqualTo("梦中渡口");
        assertThat(timeline.outputs(project, 1, mapper.selectById(chapter).getTurnId()).getFirst().content()).contains("谁？");
        assertThat(directions.getFirst().path("beatIds").size()).isEqualTo(2);
        assertThat(done.scripts()).hasSize(1);
        var script = done.scripts().getFirst();
        assertThat(script.beatIds()).isEqualTo(ids);
        assertThat(script.durationSeconds()).isEqualTo(23);
        assertThat(done.completed()).isOne();
        assertThat(mapper.progress(project)).isEqualTo(new BoardProgress(1, 2, 2, 0));
        var edited = boards.editScript(project, chapter, 1, new DirectorScriptEdit(done.version(),
                new DirectorScript(ids, 23, List.of(), script.script() + " 镜头停住。", script.endState())));
        assertThat(edited.scripts().getFirst().script()).endsWith("镜头停住。");
        boards.direct(project, chapter, 1, new DirectionRequest(edited.version(), null, null, null,
                List.of(new DirectionGroup(List.of(ids.getLast()), List.of()))));
        var single = directed();
        assertThat(single.scripts()).hasSize(1);
        assertThat(single.scripts().getFirst().beatIds()).containsExactly(ids.getLast());
        assertThat(directions.getLast().has("previousEndState")).isFalse();
    }

    private void original() {
        var current = screenplays.read(project, chapter, 1);
        screenplays.original(project, chapter, 1, new ScreenplayEdit(current.version(), null, null));
    }

    private BoardBeat first(BoardView board) {
        return board.plan().scenes().getFirst().beats().getFirst();
    }

    private BoardView planned() {
        return await().atMost(Duration.ofSeconds(12)).until(() -> boards.read(project, chapter, 1),
                board -> board.planning().finishedAt() != null);
    }

    private BoardView directed() {
        return await().atMost(Duration.ofSeconds(12)).until(() -> boards.read(project, chapter, 1),
                board -> board.directing().finishedAt() != null);
    }
}
