package com.manga.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.capability.InMemoryCapabilitySchemaStore;
import com.manga.agent.changeset.ScriptChangeSet;
import com.manga.agent.profile.AgentProfileKey;
import com.manga.common.exception.BusinessException;
import com.manga.dto.ProductionScript;
import com.manga.dto.ScreenplayEdit;
import com.manga.dto.StoryFacts;
import com.manga.dto.StoryOverviewEdit;
import com.manga.mapper.StudioMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

import static com.manga.common.enums.StoryStatus.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:story_production;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE")
@Transactional
@ActiveProfiles("test")
@Import(InMemoryCapabilitySchemaStore.class)
class StoryProductionTests {
    @Autowired ProjectScriptService scripts;
    @Autowired ProjectRevisionService revisions;
    @Autowired StoryProduction production;
    @Autowired StoryOverviewService overview;
    @Autowired ScreenplayService screenplays;
    @Autowired StudioMapper studio;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;
    @MockitoBean StoryAgentClient models;
    private final List<JsonNode> calls = new ArrayList<>();
    private long project;
    private final StoryAgentRequest analyst = mock(StoryAgentRequest.class);
    private final StoryAgentRequest writer = mock(StoryAgentRequest.class);

    @BeforeEach
    void prepare() throws Exception {
        db.update("INSERT INTO manga_project(owner_user_id,name,created_by,updated_by) VALUES (1,'湖畔','test','test')");
        project = db.queryForObject("SELECT id FROM manga_project WHERE name='湖畔'", Long.class);
        when(models.prepare(AgentProfileKey.STORY_ANALYST, 1)).thenReturn(analyst);
        when(models.prepare(AgentProfileKey.SCREENWRITER, 1)).thenReturn(writer);
        when(analyst.model()).thenReturn("A");
        when(writer.model()).thenReturn("B");
        when(models.complete(any(), anyString())).thenAnswer(invocation -> {
            var data = json.readTree(invocation.getArgument(1, String.class));
            calls.add(data);
            if (invocation.getArgument(0) == analyst) {
                return json.readTree("""
                        {"overview":{"story":"湖畔","world":"古代","plot":"%s","characters":"神秘女子","clues":"鉴子"},
                         "summary":"湖面微动","ending":"女子仍留在岸边"}
                        """.formatted(data.get("chapterTitle").asText()));
            }
            return json.readTree("""
                    {"synopsis":"试探","scenes":[{"title":"湖畔","time":"夜","location":"岸边","realityMode":"PHYSICAL",
                     "content":[{"type":"ACTION","text":"水面泛起涟漪。"},{"type":"DIALOGUE","text":"谁？","speaker":"女子"}]}]}
                    """);
        });
    }

    private long add(int number, String title) {
        return scripts.createTaskChapter(project, title, null, "女子问：谁？", "TXT", number, 1, "test").getId();
    }

    @Test
    void aggregatesInOrderAndNeverSendsALaterRevelationBackwards() {
        long first = add(1, "问话");
        add(2, "身份揭晓");
        production.process(project);
        assertThat(calls).hasSize(4);
        assertThat(calls.get(1).toString()).doesNotContain("身份揭晓");
        assertThat(calls.get(2).path("previousOverview").path("plot").asText()).isEqualTo("问话");
        assertThat(calls.get(3).path("previousEnding").asText()).isEqualTo("女子仍留在岸边");
        var current = overview.read(project, 1);
        assertThat(current.completedChapters()).isEqualTo(2);
        var patch = new StoryFacts("真名揭晓", "古代", "身份揭晓", "神秘女子", "鉴子");
        var edit = new StoryOverviewEdit(patch, current.revision());
        assertThat(overview.save(project, 1, edit).editedFields()).containsExactly("story");
        assertThatThrownBy(() -> overview.save(project, 1, edit)).isInstanceOf(BusinessException.class);
        add(3, "风止");
        production.process(project);
        assertThat(overview.read(project, 1).overview().story()).isEqualTo("真名揭晓");
        assertThat(overview.read(project, 1).overview().plot()).isEqualTo("风止");
        assertThat(calls.get(4).path("previousOverview").path("story").asText()).isEqualTo("真名揭晓");
        var script = screenplays.read(project, first, 1);
        screenplays.render(project, first, 1, new ScreenplayEdit(script.version(), "补充停顿", null));
        production.process(project);
        assertThat(calls.getLast().toString()).contains("补充停顿", "existingScript").doesNotContain("真名揭晓", "身份揭晓");
        assertThat(calls).hasSize(7);
    }

    @Test
    void manualEditsKeepIdsAndRestoreCreatesANewEditionWithoutReplacingOriginal() throws Exception {
        long chapter = add(1, "湖边");
        long other = add(2, "次日");
        production.process(project);
        var original = screenplays.read(project, chapter, 1);
        var fields = json.valueToTree(original.script());
        ((com.fasterxml.jackson.databind.node.ObjectNode) fields.at("/scenes/0/content/1")).put("text", "你是谁？");
        var edit = new ScreenplayEdit(original.version(), null, json.treeToValue(fields, ProductionScript.class));
        var saved = screenplays.save(project, chapter, 1, edit);
        assertThat(saved.edited()).isTrue();
        assertThat(saved.editionNumber()).isEqualTo(2);
        var block = saved.script().scenes().getFirst().content().getLast();
        assertThat(block.origin()).isEqualTo("USER");
        assertThat(block.id()).isEqualTo(original.script().scenes().getFirst().content().getLast().id());
        assertThatThrownBy(() -> screenplays.save(project, chapter, 1, edit)).isInstanceOf(BusinessException.class);
        var history = screenplays.history(project, chapter, 1);
        assertThat(history).hasSize(2);
        long id = history.getLast().id();
        assertThat(screenplays.preview(project, chapter, 1, id)).isEqualTo(original.script());
        assertThatThrownBy(() -> screenplays.preview(project, other, 1, id)).isInstanceOf(BusinessException.class);
        var restored = screenplays.restore(project, chapter, 1, id, new ScreenplayEdit(saved.version(), null, null));
        assertThat(restored.editionNumber()).isEqualTo(3);
        assertThat(restored.script()).isEqualTo(original.script());
        assertThat(revisions.chapter(project, chapter).getRawContent()).isEqualTo("女子问：谁？");
        var summary = scripts.findForUser(project, 1).chapters().getFirst();
        assertThat(summary.sceneCount()).isEqualTo(1);
        assertThat(summary.synopsis()).isEqualTo("试探");
        scripts.applyApproved(project, 1, "test", new ScriptChangeSet(chapter, "改稿", null, "山中无人。", List.of()));
        var changed = screenplays.read(project, chapter, 1);
        assertThat(changed.scriptCurrent()).isFalse();
        assertThat(changed.analysis().status()).isEqualTo(STALE);
        assertThat(screenplays.read(project, other, 1).writing().status()).isEqualTo(STALE);
        assertThatThrownBy(() -> revisions.creationChapter(project, chapter)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> screenplays.restore(project, chapter, 1, id, new ScreenplayEdit(changed.version(), null, null)))
                .isInstanceOf(BusinessException.class);
        assertThat(screenplays.preview(project, chapter, 1, id)).isEqualTo(original.script());
    }

    @Test
    void failedAnalysisPausesLaterChaptersAndRetryContinuesInOrder() {
        long first = add(1, "初遇");
        long second = add(2, "离别");
        doThrow(BusinessException.conflict("暂不可用")).when(models).prepare(AgentProfileKey.STORY_ANALYST, 1);
        production.process(project);
        var failed = screenplays.read(project, first, 1);
        assertThat(failed.analysis().status()).isEqualTo(FAILED);
        assertThat(screenplays.read(project, second, 1).analysis().status()).isEqualTo(BLOCKED);
        assertThatThrownBy(() -> revisions.creationChapter(project, first)).isInstanceOf(BusinessException.class);
        assertThat(calls).isEmpty();
        doReturn(analyst).when(models).prepare(AgentProfileKey.STORY_ANALYST, 1);
        screenplays.render(project, first, 1, new ScreenplayEdit(failed.version(), null, null));
        production.process(project);
        assertThat(calls).hasSize(4);
        assertThat(screenplays.read(project, second, 1).ready()).isTrue();
    }

    @Test
    void researchNeedsBothSwitchesAndOnlyAppliesToAnalysis() throws Exception {
        when(analyst.allowsResearch()).thenReturn(true);
        var result = json.readTree("""
                {"overview":{"story":"湖畔","world":"古代","plot":"问话","characters":"女子","clues":"鉴子"},
                 "summary":"湖面微动","ending":"岸边","researchedTitle":"湖畔"}
                """);
        when(models.complete(eq(analyst), anyString(), eq(true))).thenReturn(result);
        add(1, "初遇");
        production.process(project);
        verify(models, never()).complete(any(), anyString(), anyBoolean());
        studio.saveDraft(project, "adaptation", "{\"backgroundResearch\":true}");
        add(2, "再访");
        production.process(project);
        verify(models, times(1)).complete(eq(analyst), contains("\"backgroundResearch\":true"), eq(true));
        verify(models, never()).complete(eq(writer), anyString(), anyBoolean());
        assertThat(overview.read(project, 1).coverage()).contains("背景考据《湖畔》");
        when(analyst.allowsResearch()).thenReturn(false);
        add(3, "离别");
        production.process(project);
        verify(models, times(1)).complete(any(), anyString(), anyBoolean());
    }

    @Test
    void editingTheSourceDuringGenerationRejectsTheLateReply() throws Exception {
        long chapter = add(1, "湖畔");
        doAnswer(invocation -> {
            scripts.applyApproved(project, 1, "test", new ScriptChangeSet(chapter, "改稿", null, "林中无人。", List.of()));
            return json.readTree("""
                    {"synopsis":"旧的故事","scenes":[{"title":"湖畔","realityMode":"PHYSICAL",
                    "content":[{"type":"ACTION","text":"旧的动作"}]}]}
                    """);
        }).when(models).complete(eq(writer), anyString());
        production.process(project);
        var state = screenplays.read(project, chapter, 1);
        assertThat(state.writing().status()).isEqualTo(STALE);
        assertThat(state.ready()).isFalse();
        assertThat(state.script()).isNull();
        assertThat(revisions.chapter(project, chapter).getRawContent()).isEqualTo("林中无人。");
    }

    @Test
    void faithfulModeRejectsAddedDialogueAndRetriesOnlyWriting() {
        studio.saveDraft(project, "adaptation", "{\"mode\":\"FAITHFUL\"}");
        long chapter = add(1, "湖畔");
        scripts.applyApproved(project, 1, "test", new ScriptChangeSet(chapter, "湖畔", null, "水面一片平静。", List.of()));
        screenplays.render(project, chapter, 1, new ScreenplayEdit(screenplays.read(project, chapter, 1).version(), null, null));
        production.process(project);
        var failed = screenplays.read(project, chapter, 1);
        assertThat(failed.writing().error()).contains("忠实");
        assertThat(failed.script()).isNull();
        studio.saveDraft(project, "adaptation", "{\"mode\":\"CINEMATIC\",\"instruction\":\"减慢节奏\"}");
        screenplays.render(project, chapter, 1, new ScreenplayEdit(failed.version(), "加强对话", null));
        production.process(project);
        assertThat(calls).hasSize(3);
        assertThat(calls.getLast().toString()).contains("CINEMATIC", "减慢节奏", "加强对话");
        assertThat(screenplays.read(project, chapter, 1).ready()).isTrue();
    }
}
