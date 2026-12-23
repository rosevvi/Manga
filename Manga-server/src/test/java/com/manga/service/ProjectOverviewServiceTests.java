package com.manga.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.api.ProjectScriptAnalysis;
import com.manga.agent.application.ProjectScriptAnalysisQueryService;
import com.manga.agent.changeset.ChangeSetKind;
import com.manga.agent.domain.CreativeOperationType;
import com.manga.agent.domain.CreativeRunStatus;
import com.manga.common.enums.AssetVisualKind;
import com.manga.common.enums.CommonResponseCode;
import com.manga.common.enums.ProjectAssetKind;
import com.manga.common.enums.ProjectStatus;
import com.manga.common.enums.ProjectVisibilityScope;
import com.manga.common.enums.ProjectWorkflowStage;
import com.manga.common.enums.ScriptChapterParseStatus;
import com.manga.common.enums.StoryboardShotStatus;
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
import com.manga.dto.StoryboardVideoArtifact;
import com.manga.dto.TaskResponse;
import com.manga.entity.AssetVisual;
import com.manga.entity.CreativeArtifact;
import com.manga.entity.CreativeRun;
import com.manga.entity.GenerationJob;
import com.manga.entity.ProjectAsset;
import com.manga.entity.ScriptChapterAssetRef;
import com.manga.entity.StoryboardShot;
import com.manga.repository.CreativeChangeSetRepository;
import com.manga.repository.CreativeRunRepository;
import com.manga.repository.GenerationJobRepository;
import com.manga.repository.ProjectAssetRepository;
import com.manga.repository.StoryboardShotRepository;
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
    private final StoryboardShotRepository shotRepository = mock(StoryboardShotRepository.class);
    private final GenerationJobRepository generationJobRepository = mock(GenerationJobRepository.class);
    private final CreativeRunRepository creativeRunRepository = mock(CreativeRunRepository.class);
    private final CreativeChangeSetRepository changeSetRepository = mock(CreativeChangeSetRepository.class);
    private final ProjectScriptAnalysisQueryService scriptAnalysisQueryService = mock(ProjectScriptAnalysisQueryService.class);
    private final ScriptTaskService scriptTaskService = mock(ScriptTaskService.class);
    private final MediaStorageService mediaStorageService = mock(MediaStorageService.class);

    private final ProjectOverviewService service = new ProjectOverviewService(
            projectService,
            scriptService,
            assetRepository,
            shotRepository,
            generationJobRepository,
            creativeRunRepository,
            changeSetRepository,
            scriptAnalysisQueryService,
            scriptTaskService,
            mediaStorageService
    );

    /** 使用项目概览真实依赖的当前用户上下文。 */
    @BeforeEach
    void authenticateOwner() {
        var principal = new AuthenticatedUser(USER_ID, ACTOR, ACTOR, false, List.of());
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of()));
    }

    @AfterEach
    void clearIdentity() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void shouldAggregateFullProjectOverviewMetricsAssetsChaptersAttentionAndOutputs() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 5, 15, 30);
        ProjectResponse project = new ProjectResponse(
                PROJECT_ID, "玄鉴仙族", "家族修仙群像", "/covers/xj.png", "漫剧", "16:9",
                ProjectVisibilityScope.PRIVATE, ProjectStatus.IN_PROGRESS, ProjectWorkflowStage.STORYBOARD,
                "anime_cn", "国漫", null, null, null, 3, now.minusDays(2), now,
                "https://cdn/covers/xj.png", null);
        when(projectService.findById(PROJECT_ID)).thenReturn(project);

        var ch1 = new ProjectScriptChapterSummaryResponse(
                101L, 1, "第1章 初入", "青灰铜镜降临李家", ScriptChapterParseStatus.COMPLETED, 1768, 2, 1, now);
        var ch2 = new ProjectScriptChapterSummaryResponse(
                102L, 2, "第2章 问道", "宗门试炼开启", ScriptChapterParseStatus.PENDING, 2100, 1, 2, now);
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
        when(mediaStorageService.previewGeneratedMedia("/gen/shot1.mp4")).thenReturn("https://cdn/shot1.mp4");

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

        StoryboardShot shot1 = StoryboardShot.builder()
                .id(601L).projectId(PROJECT_ID).chapterId(101L).shotNumber("S01").title("雨夜铜镜初现")
                .sceneName("李氏祠堂").durationSeconds(6).imageUrl("/gen/s01.png").status(StoryboardShotStatus.COMPLETED).build();
        StoryboardShot shot2 = StoryboardShot.builder()
                .id(602L).projectId(PROJECT_ID).chapterId(101L).shotNumber("S02").title("族人齐聚")
                .durationSeconds(4).status(StoryboardShotStatus.READY).build();
        StoryboardShot unassignedShot = StoryboardShot.builder()
                .id(603L).projectId(PROJECT_ID).chapterId(null).shotNumber("S03").title("片头空镜")
                .durationSeconds(5).status(StoryboardShotStatus.DRAFT).build();
        when(shotRepository.findAllByProjectId(PROJECT_ID, null)).thenReturn(List.of(shot1, shot2, unassignedShot));
        when(generationJobRepository.latestStoryboardVideos(USER_ID, PROJECT_ID, null))
                .thenReturn(List.of(new StoryboardVideoArtifact(601L, "job-video-1", "/gen/shot1.mp4")));

        var analysis = new ProjectScriptAnalysis(
                new ProjectScriptAnalysis.Attempt("run-parse", CreativeRunStatus.COMPLETED, null),
                new ProjectScriptAnalysis.Report("run-parse", now, "## 世界观与主线"));
        when(scriptAnalysisQueryService.find(PROJECT_ID, USER_ID)).thenReturn(analysis);

        CreativeRun waitingRun = CreativeRun.builder()
                .runId("run-wait").operationType(CreativeOperationType.GENERATE_CHAPTER_STORYBOARD)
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

        GenerationJob assetJob = GenerationJob.builder()
                .jobId("job-asset-1").runId("run-a").targetVisualId(301L)
                .mediaKind(ChangeSetKind.IMAGE_GENERATION).finishedAt(now)
                .listingArtifact(CreativeArtifact.builder().id(401L).url("/gen/hero.png").build())
                .build();
        GenerationJob videoJob = GenerationJob.builder()
                .jobId("job-video-1").runId("run-v").shotId(601L)
                .mediaKind(ChangeSetKind.VIDEO_GENERATION).finishedAt(now)
                .listingArtifact(CreativeArtifact.builder().id(405L).url("/gen/shot1.mp4").adoptedAt(now).build())
                .build();
        when(generationJobRepository.findRecentOutputs(eq(USER_ID), eq(PROJECT_ID), anyInt()))
                .thenReturn(List.of(videoJob, assetJob));

        ProjectOverviewResponse overview = service.getOverview(PROJECT_ID);

        assertThat(overview.workflowStage()).isEqualTo(ProjectWorkflowStage.STORYBOARD);
        assertThat(overview.artStyle()).isNotNull();
        assertThat(overview.artStyle().name()).isEqualTo("国漫2D厚涂");
        assertThat(overview.artStyle().custom()).isFalse();
        assertThat(overview.artStyle().referenceImageUrl()).contains("anime_cn");

        var pipeline = overview.pipeline();
        assertThat(pipeline.hasScript()).isTrue();
        assertThat(pipeline.chapterCount()).isEqualTo(2);
        assertThat(pipeline.totalWordCount()).isEqualTo(3868L);
        assertThat(pipeline.sceneCount()).isEqualTo(3);
        assertThat(pipeline.scriptAnalyzed()).isTrue();
        assertThat(pipeline.totalAssetCount()).isEqualTo(3);
        assertThat(pipeline.assetReadyCount()).isEqualTo(2);
        assertThat(pipeline.shotCount()).isEqualTo(3);
        assertThat(pipeline.unassignedShotCount()).isEqualTo(1);
        assertThat(pipeline.totalDurationSeconds()).isEqualTo(15);
        assertThat(pipeline.shotWithImageCount()).isEqualTo(1);
        assertThat(pipeline.shotReadyCount()).isEqualTo(2);
        assertThat(pipeline.shotCompletedCount()).isEqualTo(1);
        assertThat(pipeline.shotWithVideoCount()).isEqualTo(1);

        // Asset Bible: CHARACTER -> SCENE -> PROP
        assertThat(overview.assets().items()).extracting(ProjectOverviewAssetResponse::displayName)
                .containsExactly("李通崖", "李氏祠堂", "青灰铜镜");
        assertThat(overview.assets().items().get(0).hasPrimaryVisual()).isTrue();
        assertThat(overview.assets().items().get(0).chapterCount()).isEqualTo(2);
        assertThat(overview.assets().items().get(0).firstChapterId()).isEqualTo(101L);
        assertThat(overview.assets().items().get(1).previewUrl()).isEqualTo("https://cdn/scene.png");
        assertThat(overview.assets().items().get(1).hasPrimaryVisual()).isFalse();
        assertThat(overview.assets().items().get(2).generating()).isTrue();

        // Chapter progress
        assertThat(overview.chapters()).hasSize(2);
        assertThat(overview.chapters().get(0).assetCount()).isEqualTo(2);
        assertThat(overview.chapters().get(0).assetReadyCount()).isEqualTo(2);
        assertThat(overview.chapters().get(0).shotCount()).isEqualTo(2);
        assertThat(overview.chapters().get(0).shotWithVideoCount()).isEqualTo(1);
        assertThat(overview.chapters().get(0).durationSeconds()).isEqualTo(10);

        // Attention summary
        assertThat(overview.attention().activeRunCount()).isEqualTo(9);
        assertThat(overview.attention().waitingRunCount()).isEqualTo(2);
        assertThat(overview.attention().pendingApprovalCount()).isEqualTo(1);
        assertThat(overview.attention().activeScriptTaskCount()).isEqualTo(6);
        assertThat(overview.attention().runs().get(0).hasPendingApproval()).isTrue();

        // 最近产物携带分镜或资产的定位信息。
        assertThat(overview.recentOutputs()).hasSize(2);
        assertThat(overview.recentOutputs().get(0).outputKind()).isEqualTo("SHOT_VIDEO");
        assertThat(overview.recentOutputs().get(0).title()).isEqualTo("S01 · 雨夜铜镜初现");
        assertThat(overview.recentOutputs().get(0).subtitle()).isEqualTo("李氏祠堂");
        assertThat(overview.recentOutputs().get(0).adopted()).isTrue();
        assertThat(overview.recentOutputs().get(1).outputKind()).isEqualTo("ASSET_IMAGE");
        assertThat(overview.recentOutputs().get(1).title()).isEqualTo("李通崖");
        assertThat(overview.recentOutputs().get(1).subtitle()).isEqualTo("正面定妆");
        assertThat(overview.recentOutputs().get(1).chapterId()).isEqualTo(101L);

        var json = new ObjectMapper().findAndRegisterModules().valueToTree(overview);
        assertThat(json.at("/workflowStage").asText()).isEqualTo("STORYBOARD");
        assertThat(json.at("/assets/items/0/hasPrimaryVisual").asBoolean()).isTrue();
        assertThat(json.at("/recentOutputs/0/shotId").asLong()).isEqualTo(601L);
        assertThat(json.at("/recentOutputs/1/assetId").asLong()).isEqualTo(201L);
    }

    @Test
    void shouldHandleEmptyProjectAndCustomArtStyleCleanly() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 5, 16, 0);
        ProjectResponse project = new ProjectResponse(
                PROJECT_ID, "新项目", null, null, "短剧", "9:16",
                ProjectVisibilityScope.PRIVATE, ProjectStatus.DRAFT, ProjectWorkflowStage.SCRIPT,
                "custom", null, "水墨青绿手绘", "ink wash painting", "/style/ref.png", 0, now, now,
                null, "https://cdn/style/ref.png");
        when(projectService.findById(PROJECT_ID)).thenReturn(project);
        when(scriptService.findProjectSummary(PROJECT_ID)).thenReturn(null);
        when(assetRepository.findProject(PROJECT_ID)).thenReturn(List.of());
        when(assetRepository.findVisuals(List.of())).thenReturn(List.of());
        when(assetRepository.busyVisualIds(PROJECT_ID, List.of())).thenReturn(List.of());
        when(assetRepository.findArtifacts(List.of())).thenReturn(List.of());
        when(assetRepository.findChapterLinks(List.of())).thenReturn(List.of());
        when(shotRepository.findAllByProjectId(PROJECT_ID, null)).thenReturn(List.of());
        when(generationJobRepository.latestStoryboardVideos(USER_ID, PROJECT_ID, null)).thenReturn(List.of());
        when(scriptAnalysisQueryService.find(PROJECT_ID, USER_ID)).thenReturn(new ProjectScriptAnalysis(null, null));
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
        assertThat(overview.recentOutputs()).isEmpty();
    }

    @Test
    void shouldRejectInaccessibleProjectBeforeReadingOverviewData() {
        when(projectService.findById(PROJECT_ID)).thenThrow(new BusinessException(CommonResponseCode.FORBIDDEN));

        assertThatThrownBy(() -> service.getOverview(PROJECT_ID))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(scriptService, assetRepository, shotRepository,
                generationJobRepository, creativeRunRepository, changeSetRepository,
                scriptAnalysisQueryService, scriptTaskService);
    }
}
