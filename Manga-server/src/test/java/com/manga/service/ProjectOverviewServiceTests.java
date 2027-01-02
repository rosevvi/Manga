package com.manga.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.domain.CreativeOperationType;
import com.manga.agent.domain.CreativeRunStatus;
import com.manga.common.enums.AssetVisualKind;
import com.manga.common.enums.CommonResponseCode;
import com.manga.common.enums.ProjectAssetKind;
import com.manga.common.enums.ProjectStatus;
import com.manga.common.enums.ProjectVisibilityScope;
import com.manga.common.enums.ProjectWorkflowStage;
import com.manga.common.enums.ScriptChapterParseStatus;
import com.manga.common.enums.StoryStatus;
import com.manga.common.enums.TaskStatus;
import com.manga.common.enums.TaskType;
import com.manga.common.exception.BusinessException;
import com.manga.common.security.AuthenticatedUser;
import com.manga.dto.ProjectOverviewAssetResponse;
import com.manga.dto.ProjectOverviewResponse;
import com.manga.dto.ProjectOverviewRunCounts;
import com.manga.dto.ProjectResponse;
import com.manga.dto.ProjectScriptChapterSummaryResponse;
import com.manga.dto.ProjectScriptResponse;
import com.manga.dto.TaskResponse;
import com.manga.entity.ArtStylePreset;
import com.manga.entity.AssetVisual;
import com.manga.entity.CreativeArtifact;
import com.manga.entity.CreativeRun;
import com.manga.entity.ProjectAsset;
import com.manga.entity.ScriptChapterAssetRef;
import com.manga.mapper.StoryboardMapper;
import com.manga.repository.CreativeChangeSetRepository;
import com.manga.repository.CreativeRunRepository;
import com.manga.repository.ProjectAssetRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 验证项目概览聚合逻辑：画风解析、资产基准图、章节进度、待办审批、作品画廊与权限边界。 */
class ProjectOverviewServiceTests {

    private static final long PROJECT_ID = 10L;
    private static final long USER_ID = 42L;
    private static final String ACTOR = "creator";

    private final ProjectService projectService = mock(ProjectService.class);
    private final ProjectScriptService scriptService = mock(ProjectScriptService.class);
    private final ProjectAssetRepository assetRepository = mock(ProjectAssetRepository.class);
    private final CreativeRunRepository creativeRunRepository = mock(CreativeRunRepository.class);
    private final CreativeChangeSetRepository changeSetRepository = mock(CreativeChangeSetRepository.class);
    private final ScriptTaskService scriptTaskService = mock(ScriptTaskService.class);
    private final MediaStorageService mediaStorageService = mock(MediaStorageService.class);

    private final ArtStylePresetService presets = mock(ArtStylePresetService.class);
    private final ProjectOverviewService service = new ProjectOverviewService(
            projectService,
            scriptService,
            assetRepository,
            creativeRunRepository,
            changeSetRepository,
            scriptTaskService,
            mediaStorageService, presets, mock(StoryboardMapper.class)
    );

    /** 使用项目概览真实依赖的当前用户上下文。 */
    @BeforeEach
    void authenticateOwner() {
        var preset = new ArtStylePreset();
        preset.setStyleKey("anime_cn");
        preset.setName("2D 手绘");
        when(presets.find("anime_cn")).thenReturn(preset);
        when(presets.preview(preset)).thenReturn("/assets/art-styles/anime_cn.jpg");
        var principal = new AuthenticatedUser(USER_ID, ACTOR, ACTOR, false, List.of());
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of()));
    }

    @AfterEach
    void clearIdentity() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void shouldAggregateProjectAssetsChaptersAndAttention() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 5, 15, 30);
        ProjectResponse project = new ProjectResponse(
                PROJECT_ID, "玄鉴仙族", "家族修仙群像", "/covers/xj.png", "漫剧", "仙侠", "16:9",
                ProjectVisibilityScope.PRIVATE, ProjectStatus.IN_PROGRESS, ProjectWorkflowStage.ASSETS,
                "anime_cn", "国漫", null, null, null, now.minusDays(2), now,
                "https://cdn/covers/xj.png", null, null);
        when(projectService.findById(PROJECT_ID)).thenReturn(project);

        var ch1 = new ProjectScriptChapterSummaryResponse(
                101L, 1, "第1章 初入", "青灰铜镜降临李家", ScriptChapterParseStatus.COMPLETED, 1768, 2,
                StoryStatus.COMPLETED, StoryStatus.COMPLETED, "OPTIMIZED", 1, now);
        var ch2 = new ProjectScriptChapterSummaryResponse(
                102L, 2, "第2章 问道", "宗门试炼开启", ScriptChapterParseStatus.PENDING, 2100, 1,
                StoryStatus.PENDING, StoryStatus.PENDING, null, 2, now);
        when(scriptService.findProjectSummary(PROJECT_ID)).thenReturn(new ProjectScriptResponse(
                501L, PROJECT_ID, "玄鉴仙族", "家族修仙史", "MANUAL", "COMPLETED", 1, 2, List.of(ch1, ch2), null, now, now));

        ProjectAsset hero = new ProjectAsset();
        hero.setId(201L);
        hero.setProjectId(PROJECT_ID);
        hero.setAssetKind(ProjectAssetKind.CHARACTER);
        hero.setDisplayName("李通崖");
        hero.setRoleLabel("核心族长");
        hero.setOverview("沉稳持重的李家支柱");
        hero.setPrimaryVisualId(301L);

        ProjectAsset scene = new ProjectAsset();
        scene.setId(202L);
        scene.setProjectId(PROJECT_ID);
        scene.setAssetKind(ProjectAssetKind.SCENE);
        scene.setDisplayName("李氏祠堂");
        scene.setLocationDescription("大黎山脚");

        ProjectAsset prop = new ProjectAsset();
        prop.setId(203L);
        prop.setProjectId(PROJECT_ID);
        prop.setAssetKind(ProjectAssetKind.PROP);
        prop.setDisplayName("青灰铜镜");

        when(assetRepository.findProject(PROJECT_ID)).thenReturn(List.of(prop, scene, hero));

        AssetVisual heroFront = new AssetVisual();
        heroFront.setId(301L);
        heroFront.setProjectAssetId(201L);
        heroFront.setVisualKind(AssetVisualKind.FRONT);
        heroFront.setDisplayName("正面定妆");
        heroFront.setCurrentArtifactId(401L);

        AssetVisual sceneDesign = new AssetVisual();
        sceneDesign.setId(302L);
        sceneDesign.setProjectAssetId(202L);
        sceneDesign.setVisualKind(AssetVisualKind.SCENE_DESIGN);
        sceneDesign.setDisplayName("夜雨全景");
        sceneDesign.setCurrentArtifactId(402L);

        AssetVisual propDesign = new AssetVisual();
        propDesign.setId(303L);
        propDesign.setProjectAssetId(203L);
        propDesign.setVisualKind(AssetVisualKind.PROP_DESIGN);
        propDesign.setDisplayName("铜镜特写");

        when(assetRepository.findVisuals(List.of(203L, 202L, 201L))).thenReturn(List.of(heroFront, sceneDesign, propDesign));
        when(assetRepository.busyVisualIds(eq(PROJECT_ID), anyCollection())).thenReturn(List.of(303L));

        CreativeArtifact heroArt = CreativeArtifact.builder().id(401L).url("/gen/hero.png").build();
        CreativeArtifact sceneArt = CreativeArtifact.builder().id(402L).url("/gen/scene.png").build();
        when(assetRepository.findArtifacts(List.of(401L, 402L))).thenReturn(List.of(heroArt, sceneArt));
        when(mediaStorageService.previewGeneratedMedia("/gen/hero.png")).thenReturn("https://cdn/hero.png");
        when(mediaStorageService.previewGeneratedMedia("/gen/scene.png")).thenReturn("https://cdn/scene.png");

        ScriptChapterAssetRef ref1 = new ScriptChapterAssetRef();
        ref1.setChapterId(101L);
        ref1.setProjectAssetId(201L);
        ScriptChapterAssetRef ref2 = new ScriptChapterAssetRef();
        ref2.setChapterId(102L);
        ref2.setProjectAssetId(201L);
        ScriptChapterAssetRef ref3 = new ScriptChapterAssetRef();
        ref3.setChapterId(101L);
        ref3.setProjectAssetId(202L);
        ScriptChapterAssetRef foreignRef = new ScriptChapterAssetRef();
        foreignRef.setChapterId(101L);
        foreignRef.setProjectAssetId(999L);
        when(assetRepository.findChapterLinks(List.of(101L, 102L))).thenReturn(List.of(ref1, ref2, ref3, foreignRef));

        CreativeRun waitingRun = CreativeRun.builder()
                .runId("run-wait").operationType(CreativeOperationType.EXTRACT_CHAPTER_ASSETS)
                .targetId(102L).status(CreativeRunStatus.WAITING).createdAt(now).updatedAt(now).build();
        CreativeRun activeRun = CreativeRun.builder()
                .runId("run-active").operationType(CreativeOperationType.GENERATE_ASSET_IMAGE)
                .targetId(303L).status(CreativeRunStatus.ACTIVE).createdAt(now).updatedAt(now).build();
        when(changeSetRepository.findPendingRunIds(USER_ID, PROJECT_ID)).thenReturn(List.of("run-wait"));
        when(creativeRunRepository.findProjectAttentionRuns(eq(USER_ID), eq(PROJECT_ID), any(LocalDateTime.class), anyInt()))
                .thenReturn(List.of(waitingRun, activeRun));
        when(creativeRunRepository.countProjectLiveRuns(USER_ID, PROJECT_ID)).thenReturn(new ProjectOverviewRunCounts(9, 2));

        TaskResponse runningImport = new TaskResponse(
                701L, PROJECT_ID, TaskType.SCRIPT_IMPORT, TaskStatus.RUNNING, "导入第3章", 3, 1, 0, "第3章", null, now, now, null);
        when(scriptTaskService.listProjectAttention(eq(USER_ID), eq(PROJECT_ID), anyInt())).thenReturn(List.of(runningImport));
        when(scriptTaskService.countActiveInProject(USER_ID, PROJECT_ID)).thenReturn(6);

        ProjectOverviewResponse overview = service.getOverview(PROJECT_ID);

        assertThat(overview.workflowStage()).isEqualTo(ProjectWorkflowStage.ASSETS);
        assertThat(overview.artStyle()).isNotNull();
        assertThat(overview.artStyle().name()).isEqualTo("2D 手绘");
        assertThat(overview.artStyle().custom()).isFalse();
        assertThat(overview.artStyle().referenceImageUrl()).contains("anime_cn");

        var pipeline = overview.pipeline();
        assertThat(pipeline.hasScript()).isTrue();
        assertThat(pipeline.chapterCount()).isEqualTo(2);
        assertThat(pipeline.totalWordCount()).isEqualTo(3868L);
        assertThat(pipeline.sceneCount()).isEqualTo(3);
        assertThat(pipeline.totalAssetCount()).isEqualTo(3);
        assertThat(pipeline.assetReadyCount()).isEqualTo(2);
        // 资产顺序为角色、场景、道具。
        assertThat(overview.assets().items()).extracting(ProjectOverviewAssetResponse::displayName)
                .containsExactly("李通崖", "李氏祠堂", "青灰铜镜");
        assertThat(overview.assets().items().get(0).hasPrimaryVisual()).isTrue();
        assertThat(overview.assets().items().get(0).chapterCount()).isEqualTo(2);
        assertThat(overview.assets().items().get(0).firstChapterId()).isEqualTo(101L);
        assertThat(overview.assets().items().get(1).previewUrl()).isEqualTo("https://cdn/scene.png");
        assertThat(overview.assets().items().get(1).hasPrimaryVisual()).isFalse();
        assertThat(overview.assets().items().get(2).generating()).isTrue();

        // 章节进度。
        assertThat(overview.chapters()).hasSize(2);
        assertThat(overview.chapters().get(0).assetCount()).isEqualTo(2);
        assertThat(overview.chapters().get(0).assetReadyCount()).isEqualTo(2);
        // 待办摘要。
        assertThat(overview.attention().activeRunCount()).isEqualTo(9);
        assertThat(overview.attention().waitingRunCount()).isEqualTo(2);
        assertThat(overview.attention().pendingApprovalCount()).isEqualTo(1);
        assertThat(overview.attention().activeScriptTaskCount()).isEqualTo(6);
        assertThat(overview.attention().runs().get(0).hasPendingApproval()).isTrue();

        var json = new ObjectMapper().findAndRegisterModules().valueToTree(overview);
        assertThat(json.at("/workflowStage").asText()).isEqualTo("ASSETS");
        assertThat(json.at("/assets/items/0/hasPrimaryVisual").asBoolean()).isTrue();
    }

    @Test
    void shouldHandleEmptyProjectAndCustomArtStyleCleanly() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 5, 16, 0);
        ProjectResponse project = new ProjectResponse(
                PROJECT_ID, "新项目", null, null, "短剧", null, "9:16",
                ProjectVisibilityScope.PRIVATE, ProjectStatus.DRAFT, ProjectWorkflowStage.SCRIPT,
                "custom", null, "水墨青绿手绘", "水墨青绿", "/style/ref.png", now, now,
                null, "https://cdn/style/ref.png", null);
        when(projectService.findById(PROJECT_ID)).thenReturn(project);
        when(scriptService.findProjectSummary(PROJECT_ID)).thenReturn(null);
        when(assetRepository.findProject(PROJECT_ID)).thenReturn(List.of());
        when(assetRepository.findVisuals(List.of())).thenReturn(List.of());
        when(assetRepository.busyVisualIds(PROJECT_ID, List.of())).thenReturn(List.of());
        when(assetRepository.findArtifacts(List.of())).thenReturn(List.of());
        when(assetRepository.findChapterLinks(List.of())).thenReturn(List.of());
        when(changeSetRepository.findPendingRunIds(USER_ID, PROJECT_ID)).thenReturn(List.of());
        when(creativeRunRepository.findProjectAttentionRuns(eq(USER_ID), eq(PROJECT_ID), any(LocalDateTime.class), anyInt()))
                .thenReturn(List.of());
        when(creativeRunRepository.countProjectLiveRuns(USER_ID, PROJECT_ID)).thenReturn(new ProjectOverviewRunCounts(0, 0));

        ProjectOverviewResponse overview = service.getOverview(PROJECT_ID);

        assertThat(overview.artStyle()).isNotNull();
        assertThat(overview.artStyle().custom()).isTrue();
        assertThat(overview.artStyle().description()).isEqualTo("水墨青绿手绘");
        assertThat(overview.artStyle().referenceImageUrl()).isEqualTo("https://cdn/style/ref.png");
        assertThat(overview.pipeline().hasScript()).isFalse();
        assertThat(overview.pipeline().chapterCount()).isZero();
        assertThat(overview.assets().items()).isEmpty();
        assertThat(overview.chapters()).isEmpty();
    }

    @Test
    void shouldRejectInaccessibleProjectBeforeReadingOverviewData() {
        when(projectService.findById(PROJECT_ID)).thenThrow(new BusinessException(CommonResponseCode.FORBIDDEN));

        assertThatThrownBy(() -> service.getOverview(PROJECT_ID))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(scriptService, assetRepository, creativeRunRepository,
                changeSetRepository, scriptTaskService);
    }
}
