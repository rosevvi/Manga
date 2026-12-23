package com.manga.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.generation.GenerationProviderKey;
import com.manga.agent.generation.ImageGenerationOption;
import com.manga.agent.generation.VideoGenerationConfigService;
import com.manga.agent.generation.VideoOutputOptions;
import com.manga.agent.prompt.StoryboardVideoPromptCompiler;
import com.manga.common.enums.AiProviderType;
import com.manga.common.enums.AiProxyType;
import com.manga.common.enums.LipSyncStatus;
import com.manga.common.enums.ModelCallTimeout;
import com.manga.common.enums.MotionDifficulty;
import com.manga.common.enums.NarrativeRealityMode;
import com.manga.common.enums.ProjectResponseCode;
import com.manga.common.enums.QcDimension;
import com.manga.common.enums.QcRollbackStage;
import com.manga.common.enums.QcTargetType;
import com.manga.common.enums.QcVerdict;
import com.manga.common.enums.ShotDriveMode;
import com.manga.common.enums.ShotFrameRole;
import com.manga.common.enums.ShotMediaReviewStatus;
import com.manga.common.enums.StoryboardShotStatus;
import com.manga.common.enums.TimelineExportStatus;
import com.manga.common.enums.TtsSynthesisStatus;
import com.manga.common.exception.BusinessException;
import com.manga.dto.ResolvedAiProviderConfig;
import com.manga.dto.VideoCapabilityOverride;
import com.manga.dto.directing.StoryboardAudioMotionContracts.DialogueTtsSynthesizeRequest;
import com.manga.dto.directing.StoryboardAudioMotionContracts.MotionRefAttachRequest;
import com.manga.dto.directing.StoryboardAudioMotionContracts.TakeLipSyncRequest;
import com.manga.dto.directing.StoryboardAudioMotionContracts.TimelineBuildRequest;
import com.manga.dto.directing.StoryboardAudioMotionContracts.TimelineExportRequest;
import com.manga.dto.directing.StoryboardAudioMotionContracts.VoiceProfileUpdateRequest;
import com.manga.dto.directing.StoryboardDirectingContracts.DialogueItemRequest;
import com.manga.dto.directing.StoryboardDirectingContracts.SceneDialoguesSaveRequest;
import com.manga.dto.directing.StoryboardDirectingContracts.SceneExperimentSummaryResponse;
import com.manga.dto.directing.StoryboardDirectingContracts.SceneUpsertRequest;
import com.manga.dto.directing.StoryboardDirectingContracts.SceneView;
import com.manga.dto.directing.StoryboardDirectingContracts.ShotDirectingUpdateRequest;
import com.manga.dto.directing.StoryboardDirectingContracts.ShotFrameCreateRequest;
import com.manga.dto.directing.StoryboardDirectingContracts.ShotFrameReviewRequest;
import com.manga.dto.directing.StoryboardDirectingContracts.ShotFrameView;
import com.manga.dto.directing.StoryboardDirectingContracts.ShotPromptCompileRequest;
import com.manga.dto.directing.StoryboardDirectingContracts.ShotPromptCompileResponse;
import com.manga.dto.directing.StoryboardDirectingContracts.ShotTakeCreateRequest;
import com.manga.dto.directing.StoryboardDirectingContracts.ShotTakeUpdateRequest;
import com.manga.dto.directing.StoryboardDirectingContracts.ShotTakeView;
import com.manga.dto.directing.StoryboardDirectingModels.AnimaticReviewRecord;
import com.manga.dto.directing.StoryboardDirectingModels.CharacterShotState;
import com.manga.dto.directing.StoryboardDirectingModels.MotionRefMeta;
import com.manga.dto.directing.StoryboardDirectingModels.QcBudgetPolicy;
import com.manga.dto.directing.StoryboardDirectingModels.QcEventCheckItem;
import com.manga.dto.directing.StoryboardDirectingModels.QcIssueItem;
import com.manga.dto.directing.StoryboardDirectingModels.SampledFramePoint;
import com.manga.dto.directing.StoryboardDirectingModels.SceneDirectingNotes;
import com.manga.dto.directing.StoryboardDirectingModels.ShotContinuityState;
import com.manga.dto.directing.StoryboardDirectingModels.ShotRequiredEvent;
import com.manga.dto.directing.StoryboardDirectingModels.ShotTakeEvaluation;
import com.manga.dto.directing.StoryboardDirectingModels.ShotTrigger;
import com.manga.dto.directing.StoryboardDirectingModels.SpatialSlot;
import com.manga.dto.directing.StoryboardDirectingModels.TimelineMixConfig;
import com.manga.dto.directing.StoryboardDirectingModels.VoiceProfile;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.AcknowledgeStaleRequest;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.AnimaticReviewSaveRequest;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.AssetDirectingMetaUpdateRequest;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.FrameCarryOverRequest;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.QcHumanReviewRequest;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.QcVlmReviewRequest;
import com.manga.entity.MangaProject;
import com.manga.entity.StoryboardShot;
import com.manga.mapper.AssetVisualMapper;
import com.manga.mapper.AssetVisualReferenceMapper;
import com.manga.mapper.CreativeArtifactMapper;
import com.manga.mapper.GenerationJobMapper;
import com.manga.mapper.ProjectAssetMapper;
import com.manga.mapper.ProjectScriptDialogueMapper;
import com.manga.mapper.ScriptChapterAssetRefMapper;
import com.manga.mapper.StoryboardDialogueMapper;
import com.manga.mapper.StoryboardQcReviewMapper;
import com.manga.mapper.StoryboardSceneMapper;
import com.manga.mapper.StoryboardShotFrameMapper;
import com.manga.mapper.StoryboardShotMapper;
import com.manga.mapper.StoryboardShotTakeMapper;
import com.manga.mapper.TimelineClipMapper;
import com.manga.mapper.TimelineMapper;
import com.manga.mapper.TimelineTrackMapper;
import com.manga.repository.ProjectAssetRepository;
import com.manga.repository.StoryboardDirectingRepository;
import com.manga.repository.StoryboardQcRepository;
import com.manga.repository.StoryboardShotRepository;
import com.manga.repository.TimelineRepository;
import com.manga.service.storage.LocalStorageStrategy;
import jakarta.validation.Validation;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 端到端验证 Flyway V36 迁移、导演场次与跨镜对白、精确语义标脏、首尾帧/候选视频独立裁切点、
 * 连续性与防分镜过短漂移校验、分模式高信号编译以及 P0 对照实验聚合报表。
 */
class StoryboardDirectingPipelineTests {

    private static final long USER_ID = 1L;
    private static final long PROJECT_ID = 1L;
    private static final long CHAPTER_ID = 1L;
    private static final long SCRIPT_SCENE_ID = 1L;

    @Test
    void fullSingleSceneClosedLoopWithSelectiveStaleMarkingTrimPointsAndExperiments() throws Exception {
        DataSource dataSource = createMigratedH2DataSource();
        seedBaselineRows(dataSource);

        SqlSessionFactory factory = createSqlSessionFactory(dataSource);
        SqlSessionTemplate template = new SqlSessionTemplate(factory);

        ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
        ChangeSetCodec codec = new ChangeSetCodec(
                objectMapper,
                Validation.buildDefaultValidatorFactory().getValidator());

        StoryboardDirectingRepository directingRepo = new StoryboardDirectingRepository(
                template.getMapper(StoryboardSceneMapper.class),
                template.getMapper(StoryboardDialogueMapper.class),
                template.getMapper(StoryboardShotMapper.class),
                template.getMapper(StoryboardShotFrameMapper.class),
                template.getMapper(StoryboardShotTakeMapper.class),
                template.getMapper(GenerationJobMapper.class),
                template.getMapper(CreativeArtifactMapper.class));
        ProjectAssetRepository assetRepo = new ProjectAssetRepository(
                template.getMapper(ProjectAssetMapper.class),
                template.getMapper(ScriptChapterAssetRefMapper.class),
                template.getMapper(AssetVisualMapper.class),
                template.getMapper(AssetVisualReferenceMapper.class),
                template.getMapper(CreativeArtifactMapper.class));

        MangaProject project = MangaProject.builder()
                .id(PROJECT_ID)
                .ownerUserId(USER_ID)
                .name("玄鉴仙族")
                .artStyle("anime_cn")
                .artStyleImagePrompt("Pure 2D Chinese ink xianxia anime.")
                .build();
        ProjectService projectService = mock(ProjectService.class);
        when(projectService.requireAccessibleProject(PROJECT_ID, USER_ID)).thenReturn(project);
        ProjectRevisionService revisionService = mock(ProjectRevisionService.class);
        when(revisionService.lock(PROJECT_ID, USER_ID)).thenReturn(project);
        MediaStorageService mediaStorage = mock(MediaStorageService.class);
        when(mediaStorage.previewGeneratedMedia(anyString())).thenAnswer(inv -> "signed:" + inv.getArgument(0));
        when(mediaStorage.previewUserImage(anyString(), org.mockito.ArgumentMatchers.anyLong()))
                .thenAnswer(inv -> "user:" + inv.getArgument(0));
        VideoGenerationConfigService videoConfigs = mock(VideoGenerationConfigService.class);
        when(videoConfigs.options(USER_ID)).thenReturn(List.of());

        StoryboardSemanticFingerprint fingerprint = new StoryboardSemanticFingerprint(codec);
        StoryboardContinuityValidator validator = new StoryboardContinuityValidator();
        StoryboardLineageService lineageService = new StoryboardLineageService(directingRepo, fingerprint, codec);
        StoryboardMediaLifecycleService mediaService = new StoryboardMediaLifecycleService(
                directingRepo, assetRepo, projectService, revisionService, mediaStorage, lineageService, codec, objectMapper);
        StoryboardVideoPromptCompiler compiler = new StoryboardVideoPromptCompiler(videoConfigs);
        StoryboardSceneService sceneService = new StoryboardSceneService(
                directingRepo,
                template.getMapper(ProjectScriptDialogueMapper.class),
                projectService,
                revisionService,
                mediaStorage,
                fingerprint,
                validator,
                lineageService,
                mediaService,
                compiler,
                codec);

        // 1. 允许同一剧本场景拆分为两个导演场次，且自动导入原剧本对白到独立对白轨
        SceneView scene1 = sceneService.createScene(PROJECT_ID, USER_ID, "director", new SceneUpsertRequest(
                CHAPTER_ID, SCRIPT_SCENE_ID, null, "云海对峙·威逼段", null,
                NarrativeRealityMode.PHYSICAL,
                "女修威逼李江群交出功法，李江群准备抵抗",
                "第三人称，黄昏云海上方，两人凌空相隔十米",
                "戒备 -> 命令 -> 威胁升级 -> 决定抵抗",
                "黄昏斜阳从画右上方低角度打入",
                "李江群居画左偏低，蒙面女修居画右偏高，机位保持轴线同侧",
                new SceneDirectingNotes("忠实原文核心冲突", List.of("说到交出看伸手", "说到废去看握剑"),
                        List.of("背后俯身", "无依据神魂虚影", "闪白转场"), List.of()),
                true));
        SceneView scene2 = sceneService.createScene(PROJECT_ID, USER_ID, "director", new SceneUpsertRequest(
                CHAPTER_ID, SCRIPT_SCENE_ID, null, "云海对峙·拔剑段", null,
                NarrativeRealityMode.PHYSICAL, "冲突升级为动手", null, null, null, null, null, false));
        assertThat(scene1.scriptSceneId()).isEqualTo(SCRIPT_SCENE_ID);
        assertThat(scene2.scriptSceneId()).isEqualTo(SCRIPT_SCENE_ID);
        assertThat(scene1.dialogues()).hasSize(1);
        Long dialogueId = scene1.dialogues().getFirst().id();

        // 2. 插入镜头并配置 V2 导演契约（跨镜画外对白 + 持剑人物状态）
        StoryboardShotMapper shotMapper = template.getMapper(StoryboardShotMapper.class);
        StoryboardShot reactionShot = StoryboardShot.builder()
                .projectId(PROJECT_ID).chapterId(CHAPTER_ID).sceneId(scene1.id())
                .sortOrder(1).shotNumber("SHOT-001").title("男主握剑反应镜")
                .durationSeconds(4).status(StoryboardShotStatus.DRAFT)
                .createdBy("director").updatedBy("director").build();
        shotMapper.insert(reactionShot);

        var updatedShot = sceneService.updateShotDirecting(PROJECT_ID, reactionShot.getId(), USER_ID, "director",
                new ShotDirectingUpdateRequest(
                        scene1.id(),
                        "让观众看出李江群听见威胁后决定抵抗",
                        NarrativeRealityMode.PHYSICAL,
                        "侧面中近景",
                        "固定机位",
                        ShotDriveMode.I2V,
                        MotionDifficulty.L2,
                        4, 2500, 4000,
                        "李江群听见废去修为后右手由松到紧握住剑柄",
                        "右手松握已出鞘长剑，剑尖斜垂，视线盯住画右上方",
                        "听见“废去”后五指由松到紧扣住剑柄、右肩微沉",
                        "稳稳握紧剑柄，剑尖仍朝下，目光锁死对手",
                        new ShotContinuityState(
                                List.of(new CharacterShotState(101L, "李江群", null, "悬停微侧身",
                                        "面向画右上方", "画面中左", "偏低", "右手", 201L, "长剑",
                                        "已出鞘，剑尖斜垂", "眉峰微压，始终闭口")),
                                new ShotTrigger(dialogueId, 102L, "蒙面女修", "废去", 900, false),
                                List.of("眼睛", "右手", "剑柄"),
                                "T2.8 浅景深",
                                List.of("男主始终闭口不说话", "本镜不提前抬剑"),
                                List.of(),
                                "承接上一镜女修伸手逼迫"),
                        "高空微风与轻鸣剑音",
                        null));
        assertThat(updatedShot.validationIssues()).isEmpty();

        // 3. 登记并审核采纳首帧（v1）
        ShotFrameView firstFrameV1 = mediaService.createFrame(PROJECT_ID, reactionShot.getId(), USER_ID, "director",
                new ShotFrameCreateRequest(ShotFrameRole.FIRST, null, null, "/uploads/images/first-v1.png",
                        "首帧草稿", "首帧提交正文", Map.of("seed", 42), null, false));
        ShotFrameView approvedV1 = mediaService.reviewFrame(PROJECT_ID, reactionShot.getId(), firstFrameV1.id(),
                USER_ID, "director", new ShotFrameReviewRequest(ShotMediaReviewStatus.APPROVED, "站位持剑通过", false, true));
        assertThat(approvedV1.reviewStatus()).isEqualTo(ShotMediaReviewStatus.APPROVED);
        assertThat(approvedV1.adopted()).isTrue();
        assertThat(approvedV1.stale()).isFalse();

        // 4. 分模式编译动作视频提示词（I2V 不再强拼画风大作文，保留核心动作与闭口禁令）
        ShotPromptCompileResponse compiledI2V = sceneService.compileShotPrompt(PROJECT_ID, reactionShot.getId(), USER_ID,
                new ShotPromptCompileRequest("VIDEO", ShotDriveMode.I2V, 4, null, false, true, null));
        assertThat(compiledI2V.styleInjectionApplied()).isFalse();
        assertThat(compiledI2V.finalProviderPrompt())
                .contains("固定机位", "废去", "五指由松到紧扣住剑柄", "全程保持闭口不说话")
                .doesNotContain("Unified art style");

        // 5. 创建两个候选视频 Take，各自保留独立剪辑点并记录 P0 实验评估
        ShotTakeView takeA = mediaService.createTake(PROJECT_ID, reactionShot.getId(), USER_ID, "director",
                new ShotTakeCreateRequest("A", ShotDriveMode.TEXT, null, null, "/uploads/generated/take-a.mp4",
                        "APIMART", "seedance", 8, 0, 8000, "长文草稿", "长文提交", Map.of("seed", 1), null, false));
        mediaService.updateTake(PROJECT_ID, reactionShot.getId(), takeA.id(), USER_ID, "director",
                new ShotTakeUpdateRequest("A", 500, 6500, ShotMediaReviewStatus.REJECTED,
                        new ShotTakeEvaluation(false, "看不清谁逼谁", "人物僵硬", 0, 2, 2200, "KEYFRAME", 180, 45000L, 60000L, "长文漂移"),
                        false, false));

        ShotTakeView takeD = mediaService.createTake(PROJECT_ID, reactionShot.getId(), USER_ID, "director",
                new ShotTakeCreateRequest("D", ShotDriveMode.I2V, null, null, "/uploads/generated/take-d.mp4",
                        "APIMART", "seedance", 4, 1200, 3700, compiledI2V.compiledDraft(), compiledI2V.finalProviderPrompt(),
                        Map.of("seed", 2), null, true));
        mediaService.updateTake(PROJECT_ID, reactionShot.getId(), takeD.id(), USER_ID, "director",
                new ShotTakeUpdateRequest("D", 1200, 3700, ShotMediaReviewStatus.APPROVED,
                        new ShotTakeEvaluation(true, "听见威胁后握紧剑准备抵抗", "节奏克制准确", 2, 2, null, null, 120, 32000L, 40000L, "首帧生效"),
                        false, true));

        // 切换验证：每个 Take 保持各自独立的 trimStartMs/trimEndMs
        SceneView beforeTitleRename = sceneService.getScene(PROJECT_ID, scene1.id(), USER_ID);
        List<ShotTakeView> takesBeforeRename = beforeTitleRename.shots().getFirst().takes();
        assertThat(takesBeforeRename).anySatisfy(t -> {
            assertThat(t.id()).isEqualTo(takeA.id());
            assertThat(t.trimStartMs()).isEqualTo(500);
            assertThat(t.trimEndMs()).isEqualTo(6500);
        });
        assertThat(takesBeforeRename).anySatisfy(t -> {
            assertThat(t.id()).isEqualTo(takeD.id());
            assertThat(t.trimStartMs()).isEqualTo(1200);
            assertThat(t.trimEndMs()).isEqualTo(3700);
            assertThat(t.adopted()).isTrue();
        });

        // 6. 修改场次展示标题（无关字段）-> 绝不触发返工标脏！
        SceneView afterTitleRename = sceneService.updateScene(PROJECT_ID, scene1.id(), USER_ID, "director",
                new SceneUpsertRequest(CHAPTER_ID, SCRIPT_SCENE_ID, null, "云海对峙·威逼段（重命名测试）", null,
                        NarrativeRealityMode.PHYSICAL,
                        scene1.coreConflict(), scene1.perspective(), scene1.emotionalArc(),
                        scene1.lightingDirection(), scene1.spatialAxis(), scene1.directingNotes(), false));
        assertThat(afterTitleRename.contentVersion()).isEqualTo(1);
        assertThat(afterTitleRename.shots().getFirst().frames().getFirst().stale()).isFalse();
        assertThat(afterTitleRename.shots().getFirst().takes()).allSatisfy(t -> assertThat(t.stale()).isFalse());

        // 7. 修改场次主光源方向（实质语义变化）-> 精准标脏，但已采纳视频仍保持 adopted=true 且可继续播放！
        SceneView afterLightingChange = sceneService.updateScene(PROJECT_ID, scene1.id(), USER_ID, "director",
                new SceneUpsertRequest(CHAPTER_ID, SCRIPT_SCENE_ID, null, afterTitleRename.title(), null,
                        NarrativeRealityMode.PHYSICAL,
                        scene1.coreConflict(), scene1.perspective(), scene1.emotionalArc(),
                        "深夜冷月光从画左上方斜射", scene1.spatialAxis(), scene1.directingNotes(), false));
        assertThat(afterLightingChange.contentVersion()).isEqualTo(2);
        assertThat(afterLightingChange.shots().getFirst().adoptedTakeId()).isEqualTo(takeD.id());
        assertThat(afterLightingChange.shots().getFirst().takes())
                .anySatisfy(t -> {
                    assertThat(t.id()).isEqualTo(takeD.id());
                    assertThat(t.adopted()).isTrue();
                    assertThat(t.stale()).isTrue();
                    assertThat(t.previewUrl()).isNotBlank();
                    assertThat(t.staleReason()).contains("v2");
                });

        // 8. 验证 P0 对照实验聚合报表
        SceneExperimentSummaryResponse summary = sceneService.summarizeExperiments(PROJECT_ID, scene1.id(), USER_ID);
        assertThat(summary.groups()).hasSize(2);
        assertThat(summary.groups()).anySatisfy(g -> {
            assertThat(g.experimentGroup()).isEqualTo("A");
            assertThat(g.silentReadableRate()).isEqualTo(0.0);
            assertThat(g.actionCompletionRate()).isEqualTo(0.0);
            assertThat(g.adoptionRate()).isEqualTo(0.0);
        });
        assertThat(summary.groups()).anySatisfy(g -> {
            assertThat(g.experimentGroup()).isEqualTo("D");
            assertThat(g.silentReadableRate()).isEqualTo(1.0);
            assertThat(g.actionCompletionRate()).isEqualTo(1.0);
            assertThat(g.adoptionRate()).isEqualTo(1.0);
            assertThat(g.costPerAdoptedSecondCents()).isGreaterThan(0.0);
        });

        // 9. 验证修改对白文本精准标脏 + 连续短镜防碎片化故事漂移告警
        sceneService.saveDialogues(PROJECT_ID, scene1.id(), USER_ID, "director", new SceneDialoguesSaveRequest(
                List.of(new DialogueItemRequest(dialogueId, null, 102L, "蒙面女修", "DIALOGUE",
                        "将功法交出，否则废去你修为！", "冷声命令", 0, 5200))));
        assertThat(sceneService.getScene(PROJECT_ID, scene1.id(), USER_ID).dialogues().getFirst().contentVersion())
                .isEqualTo(2);

        List<StoryboardShot> fragmentedShots = List.of(
                StoryboardShot.builder().id(11L).editDurationMs(1500).shotType("极特写").purpose("测试").build(),
                StoryboardShot.builder().id(12L).editDurationMs(1400).shotType("近景").purpose("测试").build(),
                StoryboardShot.builder().id(13L).editDurationMs(1600).shotType("中景").purpose("测试").build(),
                StoryboardShot.builder().id(14L).editDurationMs(1500).shotType("中景").purpose("测试").build());
        var issues = validator.validateScene(null, fragmentedShots, Map.of(
                11L, new ShotContinuityState(List.of(), null, List.of("持剑手"), null, List.of(), List.of(), null)));
        assertThat(issues).extracting("code")
                .contains("MUST_SHOW_SHOT_TYPE_CONFLICT", "CONSECUTIVE_SHORT_SHOTS", "SCENE_OVER_FRAGMENTED");
    }

    @Test
    void p2CarryOverLineageReferencePlanAndP3HardGateCircuitBreakerVlmCalibration() throws Exception {
        DataSource dataSource = createMigratedH2DataSource();
        seedBaselineRows(dataSource);
        try (Connection conn = dataSource.getConnection(); Statement stmt = conn.createStatement()) {
            stmt.execute("""
                    INSERT INTO manga_project_asset (id, project_id, asset_kind, display_name, primary_visual_id, created_by, updated_by)
                    VALUES (301, 1, 'SCENE', '黄昏云海', 3001, 'test', 'test')
                    """);
            stmt.execute("""
                    INSERT INTO manga_creative_artifact (id, job_id, project_id, shot_id, url, media_type)
                    VALUES (901, 'j-scene', 1, NULL, '/uploads/generated/scene_cloud.png', 'image/png'),
                           (902, 'j-char', 1, NULL, '/uploads/generated/female_masked.png', 'image/png'),
                           (903, 'j-prop', 1, NULL, '/uploads/generated/sword.png', 'image/png')
                    """);
            stmt.execute("""
                    INSERT INTO manga_asset_visual (id, project_asset_id, visual_kind, display_name, current_artifact_id, created_by, updated_by)
                    VALUES (3001, 301, 'SCENE_DESIGN', '黄昏云海空镜', 901, 'test', 'test'),
                           (1021, 102, 'STATE', '蒙面状态图', 902, 'test', 'test'),
                           (2011, 201, 'PROP_DESIGN', '长剑出鞘', 903, 'test', 'test')
                    """);
            stmt.execute("UPDATE manga_project_asset SET primary_visual_id = 1021 WHERE id = 102");
            stmt.execute("UPDATE manga_project_asset SET primary_visual_id = 2011 WHERE id = 201");
        }

        SqlSessionFactory factory = createSqlSessionFactory(dataSource);
        SqlSessionTemplate template = new SqlSessionTemplate(factory);
        ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
        ChangeSetCodec codec = new ChangeSetCodec(objectMapper, Validation.buildDefaultValidatorFactory().getValidator());

        StoryboardDirectingRepository directingRepo = new StoryboardDirectingRepository(
                template.getMapper(StoryboardSceneMapper.class),
                template.getMapper(StoryboardDialogueMapper.class),
                template.getMapper(StoryboardShotMapper.class),
                template.getMapper(StoryboardShotFrameMapper.class),
                template.getMapper(StoryboardShotTakeMapper.class),
                template.getMapper(GenerationJobMapper.class),
                template.getMapper(CreativeArtifactMapper.class));
        StoryboardQcRepository qcRepo = new StoryboardQcRepository(template.getMapper(StoryboardQcReviewMapper.class));
        ProjectAssetRepository assetRepo = new ProjectAssetRepository(
                template.getMapper(ProjectAssetMapper.class),
                template.getMapper(ScriptChapterAssetRefMapper.class),
                template.getMapper(AssetVisualMapper.class),
                template.getMapper(AssetVisualReferenceMapper.class),
                template.getMapper(CreativeArtifactMapper.class));

        MangaProject project = MangaProject.builder()
                .id(PROJECT_ID).ownerUserId(USER_ID).name("玄鉴仙族").artStyle("anime_cn").build();
        ProjectService projectService = mock(ProjectService.class);
        when(projectService.requireAccessibleProject(PROJECT_ID, USER_ID)).thenReturn(project);
        ProjectRevisionService revisionService = mock(ProjectRevisionService.class);
        when(revisionService.lock(PROJECT_ID, USER_ID)).thenReturn(project);
        MediaStorageService mediaStorage = mock(MediaStorageService.class);
        when(mediaStorage.previewGeneratedMedia(anyString())).thenAnswer(inv -> "signed:" + inv.getArgument(0));
        when(mediaStorage.previewUserImage(anyString(), org.mockito.ArgumentMatchers.anyLong()))
                .thenAnswer(inv -> "user:" + inv.getArgument(0));
        when(mediaStorage.resolveExternalMediaForProvider(anyString(), org.mockito.ArgumentMatchers.anyLong(),
                org.mockito.ArgumentMatchers.anyBoolean(), org.mockito.ArgumentMatchers.anyInt()))
                .thenAnswer(inv -> new MediaStorageService.ResolvedProviderMedia("https://cdn.example/" + inv.getArgument(0), 0));

        StoryboardSemanticFingerprint fingerprint = new StoryboardSemanticFingerprint(codec);
        StoryboardContinuityValidator validator = new StoryboardContinuityValidator();
        StoryboardLineageService lineageService = new StoryboardLineageService(directingRepo, fingerprint, codec);
        StoryboardRetryBudgetGuard budgetGuard = new StoryboardRetryBudgetGuard(directingRepo, qcRepo, codec, objectMapper);
        StoryboardMediaLifecycleService mediaService = new StoryboardMediaLifecycleService(
                directingRepo, assetRepo, projectService, revisionService, mediaStorage, lineageService, codec, objectMapper);
        mediaService.setBudgetGuard(budgetGuard);
        StoryboardVideoPromptCompiler compiler = new StoryboardVideoPromptCompiler(mock(VideoGenerationConfigService.class));
        StoryboardSceneService sceneService = new StoryboardSceneService(
                directingRepo, template.getMapper(ProjectScriptDialogueMapper.class), projectService, revisionService,
                mediaStorage, fingerprint, validator, lineageService, mediaService, compiler, codec);

        AiProviderConfigService aiConfigs = mock(AiProviderConfigService.class);
        when(aiConfigs.resolveDefault(USER_ID)).thenReturn(Optional.of(new ResolvedAiProviderConfig(
                50L, AiProviderType.OPENAI, "https://api.openai.com/v1", "gpt-4o-mini", "sk-test",
                AiProxyType.NONE, null, null, null, null, ModelCallTimeout.MINUTES_5)));
        StoryboardVlmQcClient vlmClient = mock(StoryboardVlmQcClient.class);
        StoryboardFrameSamplingPlanner samplingPlanner = new StoryboardFrameSamplingPlanner();
        StoryboardQcService qcService = new StoryboardQcService(
                directingRepo, qcRepo, projectService, revisionService, mediaStorage,
                aiConfigs, samplingPlanner, budgetGuard, vlmClient, codec, objectMapper);

        // 1. P2 角色多态衣橱标签与场景可站位槽位维护
        mediaService.updateAssetDirectingMeta(PROJECT_ID, 102L, USER_ID, "director",
                new AssetDirectingMetaUpdateRequest(1021L, "MASKED", null));
        var updatedSceneAsset = mediaService.updateAssetDirectingMeta(PROJECT_ID, 301L, USER_ID, "director",
                new AssetDirectingMetaUpdateRequest(null, null, List.of(
                        new SpatialSlot("云海左偏低", "画左偏中", "偏低", "向右上方", "男主持剑守势"))));
        assertThat(updatedSceneAsset.spatialSlots()).hasSize(1);
        assertThat(mediaService.listDirectingAssets(PROJECT_ID, USER_ID))
                .filteredOn(a -> a.assetId().equals(102L))
                .first()
                .satisfies(a -> assertThat(a.visuals().getFirst().variantTag()).isEqualTo("MASKED"));

        // 2. 创建场次与相邻两镜，验证参考图优先级编排与硬阻断
        SceneView scene = sceneService.createScene(PROJECT_ID, USER_ID, "director", new SceneUpsertRequest(
                CHAPTER_ID, SCRIPT_SCENE_ID, 301L, "云海对峙 P2P3", null, NarrativeRealityMode.PHYSICAL,
                "女修索要功法，男主拒绝", "第三人称", "戒备->抵抗", "黄昏斜阳", "男左女右", null, true));
        StoryboardShotMapper shotMapper = template.getMapper(StoryboardShotMapper.class);
        StoryboardShot shot1 = StoryboardShot.builder().projectId(PROJECT_ID).chapterId(CHAPTER_ID).sceneId(scene.id())
                .sortOrder(1).shotNumber("S01").title("女修伸手威逼").durationSeconds(4).status(StoryboardShotStatus.DRAFT)
                .createdBy("director").updatedBy("director").build();
        StoryboardShot shot2 = StoryboardShot.builder().projectId(PROJECT_ID).chapterId(CHAPTER_ID).sceneId(scene.id())
                .sortOrder(2).shotNumber("S02").title("男主握剑回应").durationSeconds(4).status(StoryboardShotStatus.DRAFT)
                .createdBy("director").updatedBy("director").build();
        shotMapper.insert(shot1);
        shotMapper.insert(shot2);

        sceneService.updateShotDirecting(PROJECT_ID, shot1.getId(), USER_ID, "director", new ShotDirectingUpdateRequest(
                scene.id(), "女修伸手命令交出功法", NarrativeRealityMode.PHYSICAL, "中景", "固定",
                ShotDriveMode.FLF2V, MotionDifficulty.L3, 4, 3000, 4000, null,
                "手藏袖中", "抬手掌心向上停住", "手平伸定格",
                new ShotContinuityState(
                        List.of(new CharacterShotState(102L, "蒙面女修", 1021L, "凌空", "向左", "画右", "偏高", "右手", 201L, "长剑", "出鞘", "冷漠")),
                        new ShotTrigger(scene.dialogues().getFirst().id(), 102L, "蒙面女修", "交出", 900, true),
                        List.of("蒙面脸", "伸出的右手"), "T2.8", List.of("不得摘下面纱"),
                        List.of(new ShotRequiredEvent("右手平伸停住且不摘面纱", 800, 2200, true)),
                        null),
                null, null));

        // 尚未采纳首帧时，LAST_FRAME 参考计划必须显式阻断而不静默降级
        var blockedPlan = mediaService.buildReferencePlan(PROJECT_ID, shot1.getId(), "LAST_FRAME", USER_ID);
        assertThat(blockedPlan.blockingErrors()).isNotEmpty();

        ShotFrameView s1First = mediaService.createFrame(PROJECT_ID, shot1.getId(), USER_ID, "director",
                new ShotFrameCreateRequest(ShotFrameRole.FIRST, null, null, "/uploads/s1_first.png", null, null, null, null, true));
        ShotFrameView s1LastV1 = mediaService.createFrame(PROJECT_ID, shot1.getId(), USER_ID, "director",
                new ShotFrameCreateRequest(ShotFrameRole.LAST, null, null, "/uploads/s1_last_v1.png", null, null, null, null, true));

        var readyPlan = mediaService.buildReferencePlan(PROJECT_ID, shot1.getId(), "LAST_FRAME", USER_ID);
        assertThat(readyPlan.blockingErrors()).isEmpty();
        assertThat(readyPlan.references()).extracting("role")
                .containsExactly("FIRST_FRAME", "SCENE", "CHARACTER_VARIANT", "PROP");

        // 3. P2 跨镜末帧接续 + 上游切换尾帧自动级联标脏下游镜头首帧（不删除旧帧）
        var carryOver = mediaService.carryOverPreviousFrame(PROJECT_ID, shot2.getId(), USER_ID, "director",
                new FrameCarryOverRequest(false, true));
        assertThat(carryOver.sourceFrameId()).isEqualTo(s1LastV1.id());
        assertThat(carryOver.frame().dependencyRefs().inheritedFromFrameId()).isEqualTo(s1LastV1.id());

        // Shot1 切换采纳新的尾帧 v2 → Shot2 继承自 v1 的首帧必须自动标脏
        mediaService.createFrame(PROJECT_ID, shot1.getId(), USER_ID, "director",
                new ShotFrameCreateRequest(ShotFrameRole.LAST, null, null, "/uploads/s1_last_v2.png", null, null, null, null, true));
        var lineage = sceneService.inspectSceneLineage(PROJECT_ID, scene.id(), USER_ID);
        assertThat(lineage.staleFrameCount()).isGreaterThanOrEqualTo(1);
        assertThat(lineage.staleItems()).anyMatch(item -> item.targetId().equals(carryOver.frame().id()));

        // 保存 S2.5 预演打卡与 P3 熔断策略不递增语义版本、不标脏
        int versionBeforePolicy = sceneService.getScene(PROJECT_ID, scene.id(), USER_ID).contentVersion();
        SceneView afterReview = sceneService.saveAnimaticAndBudgetPolicy(PROJECT_ID, scene.id(), USER_ID, "director",
                new AnimaticReviewSaveRequest(
                        new AnimaticReviewRecord(true, true, true, "静音完全看懂威逼与拒绝", null, null, null, null),
                        new QcBudgetPolicy(4, 5000, 2, 3, 0.80, 0.15)));
        assertThat(afterReview.contentVersion()).isEqualTo(versionBeforePolicy);
        assertThat(afterReview.directingNotes().animaticReview().allPassed()).isTrue();

        // 批量确认清除待复核
        var clearedLineage = sceneService.acknowledgeSceneStale(PROJECT_ID, scene.id(), USER_ID, "director",
                new AcknowledgeStaleRequest(List.of(carryOver.frame().id()), List.of()));
        assertThat(clearedLineage.staleItems()).noneMatch(item -> item.targetId().equals(carryOver.frame().id()));

        // 4. P3 触发区间加密抽帧计划
        ShotTakeView take1 = mediaService.createTake(PROJECT_ID, shot1.getId(), USER_ID, "director",
                new ShotTakeCreateRequest("D", ShotDriveMode.FLF2V, null, null, "/uploads/s1_t1.mp4",
                        "APIMART", "seedance", 4, 0, 3000, null, null, null, null, false));
        var samplingPlan = qcService.planFrameSampling(PROJECT_ID, shot1.getId(), take1.id(), USER_ID);
        assertThat(samplingPlan.frames()).isNotEmpty();
        assertThat(samplingPlan.frames().size()).isLessThanOrEqualTo(16);
        assertThat(samplingPlan.frames()).anyMatch(SampledFramePoint::hardGate);

        // 5. P3 硬门禁一票否决（即使传 PASS，只要 hardGate=true 事件未通过也强制改为 REJECT 并推导回退阶段）
        var r1 = qcService.submitHumanReview(PROJECT_ID, shot1.getId(), USER_ID, "director",
                new QcHumanReviewRequest(
                        QcTargetType.TAKE, take1.id(), QcVerdict.PASS, null, null,
                        List.of(new QcEventCheckItem("右手平伸停住且不摘面纱", 800, 2200, true, false, 1200, "手穿模", null)),
                        List.of(new QcIssueItem(QcDimension.MOTION_PROCESS, 1200, "ERROR", "右手穿模", "动作失真", null)),
                        List.of(), "高画质但动作硬门禁失败", true));
        assertThat(r1.hardGateFailed()).isTrue();
        assertThat(r1.verdict()).isEqualTo(QcVerdict.REJECT);
        assertThat(r1.recommendedRollbackStage()).isEqualTo(QcRollbackStage.S4_ACTION_OR_MODEL);
        assertThat(r1.firstFailureMs()).isEqualTo(1200);

        // 6. P3 连续 2 次同维度缺陷触发熔断护栏（阻断第 3 次盲抽，支持显式人工覆盖放行）
        ShotTakeView take2 = mediaService.createTake(PROJECT_ID, shot1.getId(), USER_ID, "director",
                new ShotTakeCreateRequest("D", ShotDriveMode.FLF2V, null, null, "/uploads/s1_t2.mp4",
                        "APIMART", "seedance", 4, 0, 3000, null, null, null, null, false));
        qcService.submitHumanReview(PROJECT_ID, shot1.getId(), USER_ID, "director",
                new QcHumanReviewRequest(
                        QcTargetType.TAKE, take2.id(), QcVerdict.REJECT, 1350, null,
                        List.of(),
                        List.of(new QcIssueItem(QcDimension.MOTION_PROCESS, 1350, "ERROR", "再次穿模", "同缺陷复发", null)),
                        List.of(), "连续第二次同维度失败", true));

        var guardStatus = qcService.evaluateBudgetGuard(PROJECT_ID, shot1.getId(), USER_ID);
        assertThat(guardStatus.circuitTripped()).isTrue();
        assertThat(guardStatus.repeatedDefectDimension()).isEqualTo(QcDimension.MOTION_PROCESS);
        assertThat(guardStatus.recommendedRollbackStage()).isEqualTo(QcRollbackStage.S4_ACTION_OR_MODEL);

        assertThatThrownBy(() -> mediaService.createTake(PROJECT_ID, shot1.getId(), USER_ID, "director",
                new ShotTakeCreateRequest("D", ShotDriveMode.FLF2V, null, null, "/uploads/s1_t3.mp4",
                        "APIMART", "seedance", 4, 0, 3000, null, null, null, null, false)))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> {
                    BusinessException biz = (BusinessException) ex;
                    assertThat(biz.getResponseCode()).isEqualTo(ProjectResponseCode.STORYBOARD_QC_CIRCUIT_OPEN);
                    assertThat(biz.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                });

        // 人工修订后显式覆盖放行
        ShotTakeView take3 = mediaService.createTake(PROJECT_ID, shot1.getId(), USER_ID, "director",
                new ShotTakeCreateRequest("E", ShotDriveMode.FLF2V, null, null, "/uploads/s1_t3.mp4",
                        "APIMART", "seedance", 4, 0, 3000, null, null, null, null, true, true));
        qcService.submitHumanReview(PROJECT_ID, shot1.getId(), USER_ID, "director",
                new QcHumanReviewRequest(QcTargetType.TAKE, take3.id(), QcVerdict.PASS, null, null,
                        List.of(new QcEventCheckItem("右手平伸停住且不摘面纱", 800, 2200, true, true, 1100, "清晰到位", null)),
                        List.of(), List.of(), "通过", true));

        // 7. P3 VLM 辅助初筛（低置信度转人工复核 + 3 组配对样本校准矩阵与自动预警资格判定）
        when(vlmClient.inspect(any(), any(), any(), any(), any(), anyList()))
                .thenReturn(new StoryboardVlmQcClient.VlmInspectionResult("gpt-4o-mini", QcVerdict.PASS, 0.55,
                        null, null, "画面有遮挡", List.of(), List.of()))
                .thenReturn(new StoryboardVlmQcClient.VlmInspectionResult("gpt-4o-mini", QcVerdict.REJECT, 0.92,
                        1200, QcRollbackStage.S4_ACTION_OR_MODEL, "检出右手穿模", List.of(),
                        List.of(new QcIssueItem(QcDimension.MOTION_PROCESS, 1200, "ERROR", "穿模", "失真", QcRollbackStage.S4_ACTION_OR_MODEL))))
                .thenReturn(new StoryboardVlmQcClient.VlmInspectionResult("gpt-4o-mini", QcVerdict.REJECT, 0.90,
                        1350, QcRollbackStage.S4_ACTION_OR_MODEL, "再次检出穿模", List.of(),
                        List.of(new QcIssueItem(QcDimension.MOTION_PROCESS, 1350, "ERROR", "穿模", "失真", QcRollbackStage.S4_ACTION_OR_MODEL))))
                .thenReturn(new StoryboardVlmQcClient.VlmInspectionResult("gpt-4o-mini", QcVerdict.PASS, 0.95,
                        null, null, "动作流畅无误", List.of(), List.of()));

        // 低置信度必须自动降级为 NEEDS_HUMAN_REVIEW
        var lowConfVlm = qcService.runVlmAssistedReview(PROJECT_ID, shot1.getId(), USER_ID, "director",
                new QcVlmReviewRequest(QcTargetType.FRAME, s1First.id(), null, null));
        assertThat(lowConfVlm.verdict()).isEqualTo(QcVerdict.NEEDS_HUMAN_REVIEW);

        // 对 3 条已人工标注的 Take 执行 VLM 初筛，计算校准矩阵
        qcService.runVlmAssistedReview(PROJECT_ID, shot1.getId(), USER_ID, "director",
                new QcVlmReviewRequest(QcTargetType.TAKE, take1.id(), null,
                        List.of(new SampledFramePoint(1200, "HARD_GATE", "伸手", true, "data:image/jpeg;base64,AAAA"))));
        qcService.runVlmAssistedReview(PROJECT_ID, shot1.getId(), USER_ID, "director",
                new QcVlmReviewRequest(QcTargetType.TAKE, take2.id(), null,
                        List.of(new SampledFramePoint(1350, "HARD_GATE", "伸手", true, "data:image/jpeg;base64,BBBB"))));
        qcService.runVlmAssistedReview(PROJECT_ID, shot1.getId(), USER_ID, "director",
                new QcVlmReviewRequest(QcTargetType.TAKE, take3.id(), null,
                        List.of(new SampledFramePoint(1100, "HARD_GATE", "伸手", true, "data:image/jpeg;base64,CCCC"))));

        var calibration = qcService.computeCalibrationReport(PROJECT_ID, scene.id(), USER_ID);
        assertThat(calibration.pairedSamples()).isEqualTo(3);
        assertThat(calibration.truePositive()).isEqualTo(2);
        assertThat(calibration.trueNegative()).isEqualTo(1);
        assertThat(calibration.falsePositive()).isZero();
        assertThat(calibration.falseNegative()).isZero();
        assertThat(calibration.overallAccuracy()).isEqualTo(1.0);
        assertThat(calibration.dimensions())
                .filteredOn(d -> d.dimension() == QcDimension.MOTION_PROCESS)
                .first()
                .satisfies(d -> {
                    assertThat(d.autoWarnEligible()).isTrue();
                    assertThat(d.accuracy()).isEqualTo(1.0);
                });
    }

    @Test
    void p35CustomCapabilityAutoDirectP4AudioTimelineAndP5MotionControlClosedLoop() throws Exception {
        // 1. 验证用户显式自定义视频能力覆盖（突破模型名前缀限制）
        VideoOutputOptions base = new VideoOutputOptions(
                List.of("720P"), 4, 5, 1, false, false, List.of());
        VideoOutputOptions overridden = base.withOverride(new VideoCapabilityOverride(
                List.of("720P", "1080P"), 4, 10, 4, true, true, true, true, "zh"));
        assertThat(overridden.resolutions()).containsExactly("720P", "1080P");
        assertThat(overridden.minSeconds()).isEqualTo(4);
        assertThat(overridden.maxSeconds()).isEqualTo(10);
        assertThat(overridden.supportsSeed()).isTrue();
        assertThat(overridden.supportsAudio()).isTrue();
        assertThat(overridden.maxReferenceImages()).isEqualTo(4);

        // 2. 验证纯 Java WAV RIFF 头精确时长探测（2400ms 16kHz mono PCM = 76800 bytes）
        StoryboardAudioDurationProbe durationProbe = new StoryboardAudioDurationProbe();
        byte[] fakeWav = buildSilentWavBytes(16000, 1, 16, 2400);
        assertThat(durationProbe.probeDurationMs(fakeWav, "交出功法")).isEqualTo(2400);

        // 3. 启动 V36+V37+V38 全量迁移后的 H2 数据库测试 P4 + P5 全链路
        DataSource dataSource = createMigratedH2DataSource();
        seedBaselineRows(dataSource);
        SqlSessionFactory factory = createSqlSessionFactory(dataSource);
        SqlSessionTemplate template = new SqlSessionTemplate(factory);

        ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
        ChangeSetCodec codec = new ChangeSetCodec(objectMapper, Validation.buildDefaultValidatorFactory().getValidator());

        StoryboardDirectingRepository directingRepo = new StoryboardDirectingRepository(
                template.getMapper(StoryboardSceneMapper.class),
                template.getMapper(StoryboardDialogueMapper.class),
                template.getMapper(StoryboardShotMapper.class),
                template.getMapper(StoryboardShotFrameMapper.class),
                template.getMapper(StoryboardShotTakeMapper.class),
                template.getMapper(GenerationJobMapper.class),
                template.getMapper(CreativeArtifactMapper.class));
        ProjectAssetRepository assetRepo = new ProjectAssetRepository(
                template.getMapper(ProjectAssetMapper.class),
                template.getMapper(ScriptChapterAssetRefMapper.class),
                template.getMapper(AssetVisualMapper.class),
                template.getMapper(AssetVisualReferenceMapper.class),
                template.getMapper(CreativeArtifactMapper.class));
        TimelineRepository timelineRepo = new TimelineRepository(
                template.getMapper(TimelineMapper.class),
                template.getMapper(TimelineTrackMapper.class),
                template.getMapper(TimelineClipMapper.class));

        MangaProject project = MangaProject.builder()
                .id(PROJECT_ID).ownerUserId(USER_ID).name("玄鉴仙族").artStyle("anime_cn").build();
        ProjectService projectService = mock(ProjectService.class);
        when(projectService.requireAccessibleProject(PROJECT_ID, USER_ID)).thenReturn(project);
        ProjectRevisionService revisionService = mock(ProjectRevisionService.class);
        when(revisionService.lock(PROJECT_ID, USER_ID)).thenReturn(project);
        MediaStorageService mediaStorage = mock(MediaStorageService.class);
        when(mediaStorage.normalizeStoredMediaReference(anyString())).thenAnswer(inv -> inv.getArgument(0));
        when(mediaStorage.isLocalUploadPath(anyString())).thenAnswer(inv -> {
            String arg = inv.getArgument(0);
            return arg != null && arg.startsWith("/uploads/");
        });
        when(mediaStorage.readVideoInput(org.mockito.ArgumentMatchers.eq("/uploads/tts/dlg1.wav"),
                org.mockito.ArgumentMatchers.eq(USER_ID), org.mockito.ArgumentMatchers.eq(true), org.mockito.ArgumentMatchers.anyInt()))
                .thenReturn(fakeWav);
        when(mediaStorage.previewGeneratedMedia(anyString())).thenAnswer(inv -> "signed:" + inv.getArgument(0));
        when(mediaStorage.previewUserImage(anyString(), org.mockito.ArgumentMatchers.anyLong())).thenAnswer(inv -> "img:" + inv.getArgument(0));
        when(mediaStorage.previewUserAudio(anyString(), org.mockito.ArgumentMatchers.anyLong())).thenAnswer(inv -> "aud:" + inv.getArgument(0));

        StoryboardSemanticFingerprint fingerprint = new StoryboardSemanticFingerprint(codec);
        StoryboardLineageService lineageService = new StoryboardLineageService(directingRepo, fingerprint, codec);
        StoryboardMediaLifecycleService mediaService = new StoryboardMediaLifecycleService(
                directingRepo, assetRepo, projectService, revisionService, mediaStorage, lineageService, codec, objectMapper);
        VideoGenerationConfigService videoConfigs = mock(VideoGenerationConfigService.class);
        when(videoConfigs.options(USER_ID)).thenReturn(List.of());
        StoryboardSceneService sceneService = new StoryboardSceneService(
                directingRepo, template.getMapper(ProjectScriptDialogueMapper.class),
                projectService, revisionService, mediaStorage, fingerprint, new StoryboardContinuityValidator(),
                lineageService, mediaService, new StoryboardVideoPromptCompiler(videoConfigs), codec);

        // 4. 验证 AI 自动拆场结构化 JSON 落库（V2 导演场次 + 独立对白 + 镜头三态）
        StoryboardShotRepository shotRepo = new StoryboardShotRepository(template.getMapper(StoryboardShotMapper.class));
        StoryboardAutoDirectingService autoDirecting = new StoryboardAutoDirectingService(
                revisionService, assetRepo, directingRepo, shotRepo,
                sceneService, fingerprint, null, null, codec, objectMapper);
        String aiJson = """
                {
                  "scenes": [
                    {
                      "sceneCode": "SCENE-AUTO-01",
                      "title": "云海高空劫道",
                      "realityMode": "PHYSICAL",
                      "coreConflict": "蒙面女修半空拦截李江群逼交功法，李江群决意抵抗",
                      "perspective": "第三人称客观对峙",
                      "lightingDirection": "逆光残阳自右上方打下",
                      "spatialAxis": "李江群居左持剑，蒙面女修居右悬空对峙",
                      "dialogues": [
                        {"speakerName": "蒙面女修", "dialogueType": "DIALOGUE", "spokenText": "交出太阴功法，饶你不死。", "deliveryTone": "冷冽压迫", "startOffsetMs": 200, "endOffsetMs": 2600},
                        {"speakerName": "李江群", "dialogueType": "DIALOGUE", "spokenText": "休想！", "deliveryTone": "决绝低喝", "startOffsetMs": 3200, "endOffsetMs": 4500}
                      ],
                      "shots": [
                        {
                          "title": "蒙面女修冷声威逼",
                          "purpose": "交代蒙面反派威逼动机",
                          "shotType": "中近景",
                          "cameraMovement": "缓慢推镜",
                          "driveMode": "I2V",
                          "motionDifficulty": "L2",
                          "editDurationMs": 3000,
                          "generationDurationMs": 4000,
                          "content": "黑纱蒙面女修悬停云海右侧，冷目逼视发声",
                          "startState": "黑纱蒙面女修双袖垂立于右半画",
                          "coreChange": "女修抬指指向左侧，袖摆随风猎猎",
                          "endState": "手指停在画左方向，目光冷峻",
                          "triggerDialogueIndex": 0,
                          "speakerVisible": true
                        },
                        {
                          "title": "李江群听后转头握剑",
                          "purpose": "展示听者压迫感与抵抗决心",
                          "shotType": "中景",
                          "cameraMovement": "固定机位",
                          "driveMode": "I2V",
                          "motionDifficulty": "L4",
                          "editDurationMs": 2800,
                          "generationDurationMs": 4000,
                          "content": "李江群在云海左侧听见画外威逼声，右手握紧长剑转头迎视",
                          "startState": "李江群右手垂握长剑立于左侧",
                          "coreChange": "听见威逼声后迅速转头抬剑横于胸前",
                          "endState": "剑锋斜指右上方，眼神坚定",
                          "triggerDialogueIndex": 0,
                          "speakerVisible": false
                        },
                        {
                          "title": "李江群正面怒喝回应",
                          "purpose": "正面露脸发声回击",
                          "shotType": "特写",
                          "cameraMovement": "固定机位",
                          "driveMode": "I2V",
                          "motionDifficulty": "L2",
                          "editDurationMs": 2500,
                          "generationDurationMs": 4000,
                          "content": "李江群正面特写，目光凛冽吐字铿锵",
                          "startState": "李江群正对镜头眉头紧锁",
                          "coreChange": "张口低喝一声，眼神凌厉",
                          "endState": "下颌紧绷凝视画右",
                          "triggerDialogueIndex": 1,
                          "speakerVisible": true
                        }
                      ]
                    }
                  ]
                }
                """;
        List<SceneView> autoScenes = autoDirecting.persistStructuredDirectingJson(
                PROJECT_ID, CHAPTER_ID, USER_ID, "test", aiJson, assetRepo.findProject(PROJECT_ID));
        assertThat(autoScenes).hasSize(1);
        SceneView autoScene = autoScenes.getFirst();
        assertThat(autoScene.dialogues()).hasSize(2);
        assertThat(autoScene.shots()).hasSize(3);

        // 5. P4 角色固定音色档案 + 对白干声绑定实测时长 + 反推镜头时长
        StoryboardTtsService ttsService = new StoryboardTtsService(
                directingRepo, assetRepo, projectService, revisionService,
                null, null, mediaStorage, mediaService, durationProbe, codec, objectMapper);
        var updatedAsset = ttsService.updateCharacterVoiceProfile(
                PROJECT_ID, 101L, USER_ID, "test",
                new VoiceProfileUpdateRequest(new VoiceProfile("MINIMAX_T2A", null, "male-qn-qingse", "speech-02-hd", null, 1.05, 0, 0.35, "沉稳青年剑修")));
        assertThat(updatedAsset.voiceProfile()).isNotNull();
        assertThat(updatedAsset.voiceProfile().voiceId()).isEqualTo("male-qn-qingse");

        Long dlg1Id = autoScene.dialogues().get(0).id();
        var ttsResp = ttsService.synthesizeDialogue(
                PROJECT_ID, dlg1Id, USER_ID, "test",
                new DialogueTtsSynthesizeRequest("交出太阴功法，饶你不死。", 0.32, null, null, null, "/uploads/tts/dlg1.wav", null));
        assertThat(ttsResp.ttsStatus()).isEqualTo(TtsSynthesisStatus.READY);
        assertThat(ttsResp.actualDurationMs()).isEqualTo(2400);

        var backCalc = ttsService.backCalculateShotDurations(PROJECT_ID, autoScene.id(), USER_ID, "test", true);
        assertThat(backCalc.updatedShotCount()).isGreaterThanOrEqualTo(1);
        assertThat(backCalc.items().get(0).recommendedEditDurationMs()).isEqualTo(2800); // 2400 + 400ms 呼吸余量
        assertThat(backCalc.items().get(0).recommendedGenerationDurationMs()).isEqualTo(4000);

        // 6. P4 按需口型同步门禁：蒙面女修自动 SKIPPED_MASKED、画外听者镜自动 SKIPPED_OFFSCREEN、正面露脸李江群放行并绑定 READY
        StoryboardLipSyncService lipSyncService = new StoryboardLipSyncService(
                directingRepo, assetRepo, projectService, revisionService, mediaStorage, codec);
        Long maskedShotId = autoScene.shots().get(0).id();
        Long listenerShotId = autoScene.shots().get(1).id();
        Long frontalShotId = autoScene.shots().get(2).id();

        ShotTakeView maskedTake = mediaService.createTake(PROJECT_ID, maskedShotId, USER_ID, "test",
                new ShotTakeCreateRequest("PROD", ShotDriveMode.I2V, null, null, "/uploads/s1.mp4", "V", "m", 4, 0, 2800, null, null, null, null, true));
        ShotTakeView listenerTake = mediaService.createTake(PROJECT_ID, listenerShotId, USER_ID, "test",
                new ShotTakeCreateRequest("PROD", ShotDriveMode.I2V, null, null, "/uploads/s2.mp4", "V", "m", 4, 200, 2900, null, null, null, null, true));
        ShotTakeView frontalTake = mediaService.createTake(PROJECT_ID, frontalShotId, USER_ID, "test",
                new ShotTakeCreateRequest("PROD", ShotDriveMode.I2V, null, null, "/uploads/s3.mp4", "V", "m", 4, 0, 2500, null, null, null, null, true));

        var maskedLip = lipSyncService.processTakeLipSync(PROJECT_ID, maskedShotId, maskedTake.id(), USER_ID, "test", new TakeLipSyncRequest(null, null, null, false));
        assertThat(maskedLip.skipped()).isTrue();
        assertThat(maskedLip.lipsyncStatus()).isEqualTo(LipSyncStatus.SKIPPED_MASKED);

        var listenerLip = lipSyncService.processTakeLipSync(PROJECT_ID, listenerShotId, listenerTake.id(), USER_ID, "test", new TakeLipSyncRequest(null, null, null, false));
        assertThat(listenerLip.skipped()).isTrue();
        assertThat(listenerLip.lipsyncStatus()).isEqualTo(LipSyncStatus.SKIPPED_OFFSCREEN);

        var frontalLip = lipSyncService.processTakeLipSync(PROJECT_ID, frontalShotId, frontalTake.id(), USER_ID, "test",
                new TakeLipSyncRequest(null, "/uploads/s3_lipsync.mp4", null, false));
        assertThat(frontalLip.skipped()).isFalse();
        assertThat(frontalLip.lipsyncStatus()).isEqualTo(LipSyncStatus.READY);

        // 7. P4 多轨时间线装配（自动优先采纳口型版 + J/L-Cut + BGM 闪避 + EBU R128 + SRT 导出）
        LocalStorageStrategy localStorage = mock(LocalStorageStrategy.class);
        when(localStorage.resolveLocalMediaPath(anyString())).thenReturn(Optional.empty());
        FfmpegTimelineExporter exporter = new FfmpegTimelineExporter(mediaStorage, localStorage);
        StoryboardTimelineService timelineService = new StoryboardTimelineService(
                timelineRepo, directingRepo, projectService, revisionService, mediaStorage, exporter, durationProbe, codec);

        var timeline = timelineService.buildFromScene(PROJECT_ID, USER_ID, "test",
                new TimelineBuildRequest(autoScene.id(), "云海对峙精剪", 24, 1920, 1080, "/uploads/bgm.mp3", TimelineMixConfig.defaults()));
        assertThat(timeline.tracks()).hasSize(5);
        // 第 3 镜视频轨自动采用了口型同步后的 /uploads/s3_lipsync.mp4
        assertThat(timeline.tracks().get(0).clips().get(2).mediaUrl()).isEqualTo("/uploads/s3_lipsync.mp4");
        // 第 2 镜保留了独立裁切点 trimStart=200ms
        assertThat(timeline.tracks().get(0).clips().get(1).sourceTrimStartMs()).isEqualTo(200);

        var exported = timelineService.exportTimeline(PROJECT_ID, timeline.id(), USER_ID, "test",
                new TimelineExportRequest(TimelineMixConfig.defaults(), true));
        assertThat(exported.exportStatus()).isEqualTo(TimelineExportStatus.SCRIPT_ONLY);
        assertThat(exported.exportScript()).contains("loudnorm=I=-16.0:TP=-1.5:LRA=11.0");
        assertThat(exported.exportScript()).contains("sidechaincompress");
        assertThat(exported.exportScript()).contains("adelay=200|200");
        assertThat(exported.srtContent()).contains("00:00:00,200 --> 00:00:02,600");
        assertThat(exported.srtContent()).contains("交出太阴功法，饶你不死。");

        // 8. P5 L4/L5 动作控制（3D 白模挂载）与 ROI 对比报表
        StoryboardMotionControlService motionService = new StoryboardMotionControlService(
                directingRepo, projectService, revisionService, mediaStorage, mediaService, codec);
        ShotTakeView whiteboxTake = mediaService.createTake(PROJECT_ID, listenerShotId, USER_ID, "test",
                new ShotTakeCreateRequest("WB", ShotDriveMode.I2V, null, null, "/uploads/s2_wb.mp4", "V", "m", 4, 0, 2800, null, null, null, null, true));
        ShotTakeView attached = motionService.attachMotionReference(PROJECT_ID, listenerShotId, whiteboxTake.id(), USER_ID, "test",
                new MotionRefAttachRequest("/uploads/whitebox/s2.webm",
                        new MotionRefMeta("WHITEBOX_3D", 0.80, "REFERENCE_MOTION",
                                "/uploads/whitebox/start.png", "/uploads/whitebox/end.png", "{}", "{}", "第三视角抬剑"),
                        true));
        assertThat(attached.driveMode()).isEqualTo(ShotDriveMode.MOTION_REF);
        assertThat(attached.motionRefMeta().sourceType()).isEqualTo("WHITEBOX_3D");

        mediaService.updateTake(PROJECT_ID, listenerShotId, listenerTake.id(), USER_ID, "test",
                new ShotTakeUpdateRequest("BASE", 200, 2900, ShotMediaReviewStatus.REJECTED,
                        new ShotTakeEvaluation(false, "未抬剑", null, 0, 2, 900, "S4", 200, 30000L, 60000L, null), false, false));
        mediaService.updateTake(PROJECT_ID, listenerShotId, whiteboxTake.id(), USER_ID, "test",
                new ShotTakeUpdateRequest("WB", 0, 2800, ShotMediaReviewStatus.APPROVED,
                        new ShotTakeEvaluation(true, "清晰抬剑", null, 2, 2, null, null, 220, 35000L, 45000L, null), false, true));

        var roi = motionService.summarizeMotionRoi(PROJECT_ID, autoScene.id(), USER_ID);
        assertThat(roi.l4L5ShotCount()).isEqualTo(1);
        assertThat(roi.rows()).hasSize(2);
        assertThat(roi.recommendation()).contains("MOTION_REF/WHITEBOX_3D");
    }

    /** 构造标准 RIFF PCM WAV 字节数组，用于精确验证无 ffprobe 环境下的时长解析。 */
    private static byte[] buildSilentWavBytes(int sampleRate, int channels, int bitsPerSample, int durationMs) {
        int byteRate = sampleRate * channels * (bitsPerSample / 8);
        int dataSize = (int) Math.round((byteRate * (long) durationMs) / 1000.0);
        byte[] wav = new byte[44 + dataSize];
        wav[0] = 'R'; wav[1] = 'I'; wav[2] = 'F'; wav[3] = 'F';
        writeLeInt(wav, 4, 36 + dataSize);
        wav[8] = 'W'; wav[9] = 'A'; wav[10] = 'V'; wav[11] = 'E';
        wav[12] = 'f'; wav[13] = 'm'; wav[14] = 't'; wav[15] = ' ';
        writeLeInt(wav, 16, 16);
        wav[20] = 1; wav[22] = (byte) channels;
        writeLeInt(wav, 24, sampleRate);
        writeLeInt(wav, 28, byteRate);
        wav[32] = (byte) (channels * (bitsPerSample / 8));
        wav[34] = (byte) bitsPerSample;
        wav[36] = 'd'; wav[37] = 'a'; wav[38] = 't'; wav[39] = 'a';
        writeLeInt(wav, 40, dataSize);
        return wav;
    }

    private static void writeLeInt(byte[] buf, int offset, int value) {
        buf[offset] = (byte) (value & 0xFF);
        buf[offset + 1] = (byte) ((value >>> 8) & 0xFF);
        buf[offset + 2] = (byte) ((value >>> 16) & 0xFF);
        buf[offset + 3] = (byte) ((value >>> 24) & 0xFF);
    }

    @Test
    void resolveImageDimensionsMatchesProviderNativeSizes() {
        ImageGenerationOption apiMart = new ImageGenerationOption(
                GenerationProviderKey.APIMART, 1L, "APIMart", "gemini-image",
                List.of("1024x1024", "1536x1024", "1024x1536", "1920x1080", "1080x1920", "1440x1080", "1080x1440"), true);
        assertThat(StoryboardDirectingDispatchService.resolveImageDimensions(apiMart, "16:9", null, null))
                .containsExactly(1920, 1080);
        assertThat(StoryboardDirectingDispatchService.resolveImageDimensions(apiMart, "9:16", null, null))
                .containsExactly(1080, 1920);
        assertThat(StoryboardDirectingDispatchService.resolveImageDimensions(apiMart, "1:1", null, null))
                .containsExactly(1024, 1024);

        ImageGenerationOption agnes = new ImageGenerationOption(
                GenerationProviderKey.AGNES, 2L, "Agnes", "agnes-img",
                List.of("1024x1024", "1248x832", "832x1248"), true);
        assertThat(StoryboardDirectingDispatchService.resolveImageDimensions(agnes, "16:9", null, null))
                .containsExactly(1248, 832);
        assertThat(StoryboardDirectingDispatchService.resolveImageDimensions(agnes, "9:16", null, null))
                .containsExactly(832, 1248);

        ImageGenerationOption openai = new ImageGenerationOption(
                GenerationProviderKey.OPENAI, 3L, "OpenAI", "gpt-image-1",
                List.of("1024x1024", "1536x1024", "1024x1536"), true);
        assertThat(StoryboardDirectingDispatchService.resolveImageDimensions(openai, "16:9", null, null))
                .containsExactly(1536, 1024);
        assertThat(StoryboardDirectingDispatchService.resolveImageDimensions(openai, "16:9", 1024, 1024))
                .containsExactly(1024, 1024);
    }

    private static DataSource createMigratedH2DataSource() throws Exception {
        DriverManagerDataSource ds = new DriverManagerDataSource(
                "jdbc:h2:mem:storyboard_v2_" + UUID.randomUUID() + ";MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
                "sa", "");
        try (Connection conn = ds.getConnection(); Statement stmt = conn.createStatement()) {
            // 先创建 V1-V35 所需前置基表（与线上表结构一致），再直接执行真实的 V36 迁移脚本验证语法与约束。
            stmt.execute("""
                    CREATE TABLE manga_user (
                        id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
                        username VARCHAR(64) NOT NULL,
                        display_name VARCHAR(64) NOT NULL,
                        status VARCHAR(20) NOT NULL,
                        created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                        updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                        created_by VARCHAR(64) NOT NULL,
                        updated_by VARCHAR(64) NOT NULL
                    );
                    CREATE TABLE manga_project (
                        id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
                        owner_user_id BIGINT NOT NULL,
                        name VARCHAR(120) NOT NULL,
                        aspect_ratio VARCHAR(20) NOT NULL DEFAULT '16:9',
                        visibility_scope VARCHAR(20) NOT NULL DEFAULT 'PRIVATE',
                        status VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
                        created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                        updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                        created_by VARCHAR(64) NOT NULL,
                        updated_by VARCHAR(64) NOT NULL
                    );
                    CREATE TABLE manga_project_script (
                        id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
                        project_id BIGINT NOT NULL,
                        title VARCHAR(120) NOT NULL,
                        created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                        updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                        created_by VARCHAR(64) NOT NULL,
                        updated_by VARCHAR(64) NOT NULL
                    );
                    CREATE TABLE manga_project_script_chapter (
                        id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
                        script_id BIGINT NOT NULL,
                        title VARCHAR(120) NOT NULL,
                        raw_content CLOB NOT NULL,
                        sort_order INT NOT NULL,
                        created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                        updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                        created_by VARCHAR(64) NOT NULL,
                        updated_by VARCHAR(64) NOT NULL
                    );
                    CREATE TABLE manga_project_script_scene (
                        id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
                        chapter_id BIGINT NOT NULL,
                        scene_number INT NOT NULL,
                        location VARCHAR(120),
                        time_description VARCHAR(120),
                        sort_order INT NOT NULL,
                        created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                        updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                    );
                    CREATE TABLE manga_project_script_dialogue (
                        id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
                        scene_id BIGINT NOT NULL,
                        speaker VARCHAR(120),
                        text VARCHAR(5000) NOT NULL,
                        dialogue_type VARCHAR(20) NOT NULL DEFAULT 'DIALOGUE',
                        sort_order INT NOT NULL,
                        created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                        updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                        created_by VARCHAR(64) DEFAULT 'test',
                        updated_by VARCHAR(64) DEFAULT 'test'
                    );
                    CREATE TABLE manga_project_asset (
                        id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
                        project_id BIGINT NOT NULL,
                        asset_kind VARCHAR(24) NOT NULL,
                        display_name VARCHAR(120) NOT NULL,
                        overview VARCHAR(2000) NULL,
                        role_label VARCHAR(40) NULL,
                        identity_description VARCHAR(300) NULL,
                        age_group VARCHAR(40) NULL,
                        appearance_description VARCHAR(800) NULL,
                        costume_description VARCHAR(800) NULL,
                        location_description VARCHAR(300) NULL,
                        environment_description VARCHAR(800) NULL,
                        lighting_description VARCHAR(300) NULL,
                        material_description VARCHAR(300) NULL,
                        primary_visual_id BIGINT NULL,
                        parent_asset_id BIGINT NULL,
                        spatial_relation VARCHAR(300) NULL,
                        created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                        updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                        created_by VARCHAR(64) NOT NULL,
                        updated_by VARCHAR(64) NOT NULL
                    );
                    CREATE TABLE manga_asset_visual (
                        id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
                        project_asset_id BIGINT NOT NULL,
                        visual_kind VARCHAR(32) NOT NULL,
                        display_name VARCHAR(120) NOT NULL,
                        current_artifact_id BIGINT NULL,
                        prompt TEXT NULL,
                        prompt_zh TEXT NULL,
                        negative_prompt TEXT NULL,
                        negative_prompt_zh TEXT NULL,
                        image_width INT NULL,
                        image_height INT NULL,
                        provider VARCHAR(32) NULL,
                        model_config_id BIGINT NULL,
                        model_name VARCHAR(160) NULL,
                        created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                        updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                        created_by VARCHAR(64) NOT NULL,
                        updated_by VARCHAR(64) NOT NULL
                    );
                    CREATE TABLE manga_storyboard_shot (
                        id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
                        project_id BIGINT NOT NULL,
                        chapter_id BIGINT NULL,
                        sort_order INT NOT NULL,
                        shot_number VARCHAR(20) NOT NULL,
                        title VARCHAR(120) NOT NULL,
                        scene_name VARCHAR(120) NULL,
                        shot_type VARCHAR(32) NULL,
                        camera_movement VARCHAR(64) NULL,
                        duration_seconds INT NOT NULL DEFAULT 0,
                        content VARCHAR(2000) NULL,
                        dialogue VARCHAR(2000) NULL,
                        sound_effect VARCHAR(500) NULL,
                        image_url VARCHAR(1024) NULL,
                        image_artifact_id BIGINT NULL,
                        notes VARCHAR(2000) NULL,
                        video_prompt TEXT NULL,
                        video_prompt_zh TEXT NULL,
                        status VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
                        created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                        updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                        created_by VARCHAR(64) NOT NULL,
                        updated_by VARCHAR(64) NOT NULL
                    );
                    CREATE TABLE manga_generation_job (
                        id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
                        job_id VARCHAR(64) NOT NULL,
                        project_id BIGINT NOT NULL,
                        shot_id BIGINT NULL,
                        provider VARCHAR(32) NOT NULL,
                        config_id BIGINT NULL,
                        status VARCHAR(32) NOT NULL,
                        progress INT NULL,
                        cancel_requested BOOLEAN DEFAULT FALSE,
                        error_code VARCHAR(64) NULL,
                        error_message VARCHAR(1000) NULL,
                        submitted_at TIMESTAMP NULL,
                        finished_at TIMESTAMP NULL
                    );
                    CREATE TABLE manga_ai_provider_config (
                        id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
                        owner_user_id BIGINT NOT NULL,
                        name VARCHAR(120) NOT NULL
                    );
                    CREATE TABLE manga_creative_artifact (
                        id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
                        job_id VARCHAR(64) NOT NULL,
                        project_id BIGINT NOT NULL,
                        shot_id BIGINT NULL,
                        url VARCHAR(1024) NOT NULL,
                        media_type VARCHAR(64) NOT NULL,
                        byte_size BIGINT NULL,
                        sha256 VARCHAR(64) NULL,
                        adopted_at TIMESTAMP NULL,
                        created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                    );
                    """);
            for (String migration : List.of(
                    "db/migration/V36__storyboard_v2_directing_and_candidates.sql",
                    "db/migration/V37__storyboard_v2_qc_and_vlm_calibration.sql",
                    "db/migration/V38__storyboard_v2_audio_timeline_and_motion.sql")) {
                String sqlScript = new ClassPathResource(migration).getContentAsString(StandardCharsets.UTF_8);
                for (String statement : sqlScript.split(";")) {
                    String cleaned = statement.replaceAll("(?m)^--.*$", "").strip();
                    if (!cleaned.isEmpty()) {
                        stmt.execute(cleaned);
                    }
                }
            }
        }
        return ds;
    }

    private static void seedBaselineRows(DataSource ds) throws Exception {
        try (Connection conn = ds.getConnection(); Statement stmt = conn.createStatement()) {
            stmt.execute("""
                    INSERT INTO manga_user (id, username, display_name, status, created_by, updated_by)
                    VALUES (1, 'director', 'Director', 'ACTIVE', 'test', 'test')
                    """);
            stmt.execute("""
                    INSERT INTO manga_project (id, owner_user_id, name, aspect_ratio, visibility_scope, status, created_by, updated_by)
                    VALUES (1, 1, '玄鉴仙族', '16:9', 'PRIVATE', 'DRAFT', 'test', 'test')
                    """);
            stmt.execute("""
                    INSERT INTO manga_project_script (id, project_id, title, created_by, updated_by)
                    VALUES (1, 1, '第一卷', 'test', 'test')
                    """);
            stmt.execute("""
                    INSERT INTO manga_project_script_chapter (id, script_id, title, raw_content, sort_order, created_by, updated_by)
                    VALUES (1, 1, '第一章', '云海对峙原文', 1, 'test', 'test')
                    """);
            stmt.execute("""
                    INSERT INTO manga_project_script_scene (id, chapter_id, scene_number, location, time_description, sort_order)
                    VALUES (1, 1, 1, '云海上方', '黄昏', 1)
                    """);
            stmt.execute("""
                    INSERT INTO manga_project_script_dialogue (id, scene_id, speaker, text, dialogue_type, sort_order)
                    VALUES (1, 1, '蒙面女修', '将《太阴吐纳练气诀》与《月华纪要秘旨》交出，我等可以只废去你修为。', 'DIALOGUE', 1)
                    """);
            stmt.execute("""
                    INSERT INTO manga_project_asset (id, project_id, asset_kind, display_name, created_by, updated_by)
                    VALUES (101, 1, 'CHARACTER', '李江群', 'test', 'test'),
                           (102, 1, 'CHARACTER', '蒙面女修', 'test', 'test'),
                           (201, 1, 'PROP', '长剑', 'test', 'test')
                    """);
        }
    }

    private static SqlSessionFactory createSqlSessionFactory(DataSource dataSource) throws Exception {
        MybatisSqlSessionFactoryBean factory = new MybatisSqlSessionFactoryBean();
        factory.setDataSource(dataSource);
        MybatisConfiguration config = new MybatisConfiguration();
        config.setMapUnderscoreToCamelCase(true);
        config.addMapper(StoryboardSceneMapper.class);
        config.addMapper(StoryboardDialogueMapper.class);
        config.addMapper(StoryboardShotMapper.class);
        config.addMapper(StoryboardShotFrameMapper.class);
        config.addMapper(StoryboardShotTakeMapper.class);
        config.addMapper(StoryboardQcReviewMapper.class);
        config.addMapper(GenerationJobMapper.class);
        config.addMapper(CreativeArtifactMapper.class);
        config.addMapper(ProjectAssetMapper.class);
        config.addMapper(ScriptChapterAssetRefMapper.class);
        config.addMapper(AssetVisualMapper.class);
        config.addMapper(AssetVisualReferenceMapper.class);
        config.addMapper(ProjectScriptDialogueMapper.class);
        config.addMapper(TimelineMapper.class);
        config.addMapper(TimelineTrackMapper.class);
        config.addMapper(TimelineClipMapper.class);
        factory.setConfiguration(config);
        factory.setMapperLocations(
                new ClassPathResource("mapper/StoryboardSceneMapper.xml"),
                new ClassPathResource("mapper/StoryboardDialogueMapper.xml"),
                new ClassPathResource("mapper/StoryboardShotMapper.xml"),
                new ClassPathResource("mapper/StoryboardShotFrameMapper.xml"),
                new ClassPathResource("mapper/StoryboardShotTakeMapper.xml"),
                new ClassPathResource("mapper/StoryboardQcReviewMapper.xml"),
                new ClassPathResource("mapper/GenerationJobMapper.xml"),
                new ClassPathResource("mapper/CreativeArtifactMapper.xml"),
                new ClassPathResource("mapper/ProjectAssetMapper.xml"),
                new ClassPathResource("mapper/AssetVisualMapper.xml"),
                new ClassPathResource("mapper/AssetVisualReferenceMapper.xml"),
                new ClassPathResource("mapper/ProjectScriptDialogueMapper.xml"),
                new ClassPathResource("mapper/TimelineMapper.xml"),
                new ClassPathResource("mapper/TimelineTrackMapper.xml"),
                new ClassPathResource("mapper/TimelineClipMapper.xml"));
        return factory.getObject();
    }
}
