package com.manga.agent.prompt;

import com.manga.agent.capability.InMemoryCapabilitySchemaStore;

import com.manga.agent.blueprint.AgentBlueprint;
import com.manga.agent.domain.CreativeRunStatus;
import com.manga.agent.harness.MangaAgentInvoker;
import com.manga.agent.profile.AgentProfileKey;
import com.manga.common.enums.AiProviderType;
import com.manga.common.enums.AssetVisualKind;
import com.manga.common.enums.ProjectAssetKind;
import com.manga.common.exception.BusinessException;
import com.manga.entity.AiProviderConfig;
import com.manga.entity.AssetVisual;
import com.manga.entity.ProjectAsset;
import com.manga.entity.StoryboardShot;
import com.manga.repository.AiProviderConfigRepository;
import com.manga.repository.ProjectAssetRepository;
import com.manga.repository.StoryboardShotRepository;
import io.agentscope.core.event.AgentEvent;
import io.agentscope.core.event.TextBlockDeltaEvent;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/** 覆盖表单草稿经过真实受理、调度和结果读取的链路。 */
@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:prompt_draft;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE")
@ActiveProfiles("test")
@Import(InMemoryCapabilitySchemaStore.class)
class PromptDraftIntegrationTests {
    private static final long USER = 1;
    private static final String ACTOR = "test:prompt-draft";
    @Autowired private PromptDraftService drafts;
    @Autowired private ProjectAssetRepository assets;
    @Autowired private StoryboardShotRepository shots;
    @Autowired private JdbcTemplate db;
    @MockitoBean private MangaAgentInvoker model;
    @MockitoBean private AiProviderConfigRepository configs;

    @Test
    void videoDraftUsesUnsavedFieldsAndActualVideoSettingsWithoutWritingToShot() {
        long project = project();
        long shot = shots.create(StoryboardShot.builder().projectId(project).shotNumber("1").sortOrder(1)
                .title("已保存的镜头").content("早晨海岸").videoPrompt("旧提示词").createdBy(ACTOR).updatedBy(ACTOR).build()).getId();
        configureModel();
        var instruction = new AtomicReference<String>();
        String candidate = "夜雨里阿宁跨上渡船。阿宁低声说「快走」，木桨入水。竖幅，8秒。";
        when(model.invoke(any(), any(), any())).thenAnswer(call -> {
            AgentBlueprint blueprint = call.getArgument(0);
            assertThat(blueprint.profileKey()).isEqualTo(AgentProfileKey.PROMPT_DESIGNER);
            assertThat(blueprint.capabilities()).isEmpty();
            instruction.set(call.getArgument(2));
            return Flux.just((AgentEvent) new TextBlockDeltaEvent("reply", "block", "{\"value\":\"" + candidate + "\"}"));
        });
        var form = new PromptDraftRequest.ShotDraft("渡口", "石阶", "中景", "缓推", 12,
                "夜雨里阿宁跨上渡船", "阿宁：快走", "木桨入水", "", 8, "9:16");
        var request = new PromptDraftRequest(UUID.randomUUID().toString(), PromptDraftRequest.Field.VIDEO_PROMPT,
                null, null, null, shot, null, form);
        var started = drafts.start(project, USER, request);
        var result = complete(project, started);
        assertThat(result.status()).as(result.errorMessage()).isEqualTo(CreativeRunStatus.COMPLETED);
        assertThat(result.value()).isEqualTo(candidate);
        assertThat(instruction.get()).contains("The downstream video model ONLY sees your compiled prompt", "夜雨里阿宁跨上渡船", "阿宁：快走", "木桨入水",
                "\"seconds\":8", "\"aspectRatio\":\"9:16\"").doesNotContain("早晨海岸", "旧提示词");
        assertThat(shots.findByProjectAndId(project, shot).orElseThrow().getVideoPrompt()).isEqualTo("旧提示词");
        assertThat(drafts.start(project, USER, request)).isEqualTo(result);
        long otherProject = project();
        assertThatThrownBy(() -> drafts.find(otherProject, USER, result.runId())).isInstanceOf(BusinessException.class);
    }

    @Test
    void imageDraftUsesUnsavedVisualSettingsAndOnlySameAssetReferences() {
        long project = project();
        var character = character(project, "阿宁");
        var front = front(character, "深蓝斗篷，银色衣扣");
        var otherFront = front(character(project, "旅人"), "浅色外衣");
        configureModel();
        var instruction = new AtomicReference<String>();
        when(model.invoke(any(), any(), any())).thenAnswer(call -> {
            instruction.set(call.getArgument(2));
            return Flux.just((AgentEvent) new TextBlockDeltaEvent("reply", "block", "{\"value\":\"阿宁的三视图\"}"));
        });
        var draft = new PromptDraftRequest.ImageDraft(AssetVisualKind.TURNAROUND, "三视图同一比例", null,
                List.of(front), 1536, 1024);
        var result = complete(project, drafts.start(project, USER, imageRequest(character, draft)));
        assertThat(result.status()).as(result.errorMessage()).isEqualTo(CreativeRunStatus.COMPLETED);
        assertThat(result.value()).isEqualTo("阿宁的三视图");
        assertThat(instruction.get()).contains("三视图同一比例", "深蓝斗篷，银色衣扣", "\"width\":1536").doesNotContain("浅色外衣");
        assertThat(assets.findVisuals(List.of(character))).hasSize(1);
        var foreignFront = front(character(project(), "异域旅人"), "异界披风");
        var wrongReference = new PromptDraftRequest.ImageDraft(AssetVisualKind.TURNAROUND, "", null,
                List.of(foreignFront), 1536, 1024);
        assertThatThrownBy(() -> drafts.start(project, USER, imageRequest(character, wrongReference)))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void frontImageDraftResolvesArtStylePresetEnforcesWhiteBackgroundAndSupportsLongEnglishPrompts() {
        long project = projectWithPresetStyle("玄鉴仙族", "家族修仙群像古风世界观", "anime_cn", "16:9");
        long character = character(project, "李通崖");
        configureModel();
        var instruction = new AtomicReference<String>();
        String longEnglishPrompt = "Official anime character design reference sheet, full-body front view, "
                + "pure solid seamless white background (#FFFFFF). " + "Detailed layered robe texture. ".repeat(35);
        when(model.invoke(any(), any(), any())).thenAnswer(call -> {
            instruction.set(call.getArgument(2));
            return Flux.just((AgentEvent) new TextBlockDeltaEvent("reply", "block",
                    "{\"value\":\"" + longEnglishPrompt + "\"}"));
        });

        var draft = new PromptDraftRequest.ImageDraft(AssetVisualKind.FRONT, "", "", List.of(), 1024, 1536);
        var request = new PromptDraftRequest(UUID.randomUUID().toString(), PromptDraftRequest.Field.IMAGE_PROMPT,
                null, character, null, null, draft, null, "Add a subtle scar above his left eyebrow");
        var result = complete(project, drafts.start(project, USER, request));

        assertThat(result.status()).as(result.errorMessage()).isEqualTo(CreativeRunStatus.COMPLETED);
        assertThat(result.value()).hasSizeGreaterThan(500).isEqualTo(longEnglishPrompt.strip());
        assertThat(instruction.get())
                .contains("PURE ENGLISH", "#FFFFFF", "Modern Chinese animation style",
                        "家族修仙群像古风世界观", "Add a subtle scar above his left eyebrow");
    }

    @Test
    void sideImageDraftAutoFallsBackToPrimaryAnchorVisualWhenNoManualReferenceSelected() {
        long project = project();
        long character = character(project, "李项平");
        long primaryFront = front(character, "Tall young cultivator in muted indigo linen robe with bronze belt");
        db.update("UPDATE manga_project_asset SET primary_visual_id=? WHERE id=?", primaryFront, character);
        configureModel();
        var instruction = new AtomicReference<String>();
        when(model.invoke(any(), any(), any())).thenAnswer(call -> {
            instruction.set(call.getArgument(2));
            return Flux.just((AgentEvent) new TextBlockDeltaEvent("reply", "block",
                    "{\"value\":\"Official character design reference sheet, full-body 90-degree side profile view.\"}"));
        });

        var sideDraft = new PromptDraftRequest.ImageDraft(AssetVisualKind.SIDE, "", "", List.of(), 1024, 1536);
        var result = complete(project, drafts.start(project, USER, imageRequest(character, sideDraft)));

        assertThat(result.status()).as(result.errorMessage()).isEqualTo(CreativeRunStatus.COMPLETED);
        assertThat(instruction.get())
                .contains("90-degree side profile view", "Tall young cultivator in muted indigo linen robe with bronze belt");
    }

    @Test
    void translatesEnglishPromptToChineseAndBackToEnglish() {
        long project = project();
        configureModel();
        var instruction = new AtomicReference<String>();
        when(model.invoke(any(), any(), any())).thenAnswer(call -> {
            instruction.set(call.getArgument(2));
            return Flux.just((AgentEvent) new TextBlockDeltaEvent("reply", "block",
                    "{\"value\":\"官方动画角色正面全身设定图，纯白无影底（#FFFFFF）。\"}"));
        });

        var translateRequest = new PromptTranslateRequest(
                UUID.randomUUID().toString(),
                PromptDraftRequest.Field.IMAGE_PROMPT,
                "Official anime character design reference sheet, pure solid white background (#FFFFFF).",
                PromptLanguage.EN,
                PromptLanguage.ZH,
                AssetVisualKind.FRONT);
        var result = complete(project, drafts.startTranslation(project, USER, translateRequest));

        assertThat(result.status()).as(result.errorMessage()).isEqualTo(CreativeRunStatus.COMPLETED);
        assertThat(result.value()).contains("纯白无影底");
        assertThat(instruction.get()).contains("Simplified Chinese", "pureWhiteBackground=true");
    }

    private long projectWithPresetStyle(String title, String description, String artStyle, String aspectRatio) {
        String name = title + "-" + UUID.randomUUID();
        db.update(
                "INSERT INTO manga_project(owner_user_id,name,description,art_style,aspect_ratio,created_by,updated_by) VALUES(?,?,?,?,?,?,?)",
                USER, name, description, artStyle, aspectRatio, ACTOR, ACTOR);
        return db.queryForObject("SELECT id FROM manga_project WHERE name=?", Long.class, name);
    }

    private void configureModel() {
        when(configs.findDefaultOwnedBy(USER)).thenReturn(Optional.of(AiProviderConfig.builder()
                .id(1L).enabled(true).providerType(AiProviderType.OPENAI_COMPATIBLE)
                .baseUrl("https://example.invalid/v1").defaultModel("test-model").build()));
    }

    private PromptDraftService.Result complete(long project, PromptDraftService.Result start) {
        return await().atMost(Duration.ofSeconds(15)).until(() -> drafts.find(project, USER, start.runId()),
                result -> result.status().isTerminal());
    }

    private static PromptDraftRequest imageRequest(long asset, PromptDraftRequest.ImageDraft image) {
        return new PromptDraftRequest(UUID.randomUUID().toString(), PromptDraftRequest.Field.IMAGE_PROMPT,
                null, asset, null, null, image, null);
    }

    private long character(long project, String name) {
        var character = new ProjectAsset();
        character.setProjectId(project);
        character.setAssetKind(ProjectAssetKind.CHARACTER);
        character.setDisplayName(name);
        character.setCreatedBy(ACTOR);
        character.setUpdatedBy(ACTOR);
        assets.insertAsset(character);
        return character.getId();
    }

    private long front(long asset, String prompt) {
        var front = new AssetVisual();
        front.setProjectAssetId(asset);
        front.setVisualKind(AssetVisualKind.FRONT);
        front.setDisplayName("正面");
        front.setPrompt(prompt);
        front.setCreatedBy(ACTOR);
        front.setUpdatedBy(ACTOR);
        assets.insertVisual(front);
        return front.getId();
    }

    private long project() {
        String name = "draft-" + UUID.randomUUID();
        db.update("INSERT INTO manga_project(owner_user_id,name,created_by,updated_by) VALUES(?,?,?,?)", USER, name, ACTOR, ACTOR);
        return db.queryForObject("SELECT id FROM manga_project WHERE name=?", Long.class, name);
    }
}
