package com.manga.agent.prompt;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.api.CreativeRuntimeResponseCode;
import com.manga.agent.application.CreativeRunStartResult;
import com.manga.agent.application.RunAdmissionService;
import com.manga.agent.application.StartCreativeRunCommand;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.domain.CreativeOperationType;
import com.manga.agent.domain.CreativeResourceReference;
import com.manga.agent.domain.CreativeResourceType;
import com.manga.agent.domain.CreativeRunStatus;
import com.manga.agent.domain.CreativeStepInput;
import com.manga.agent.domain.SystemActor;
import com.manga.agent.execution.AgentStepResult;
import com.manga.agent.generation.VideoGenerationMode;
import com.manga.common.enums.AssetVisualKind;
import com.manga.common.enums.ProjectAssetKind;
import com.manga.common.exception.BusinessException;
import com.manga.entity.AssetVisual;
import com.manga.entity.CreativeRun;
import com.manga.entity.CreativeStep;
import com.manga.entity.MangaProject;
import com.manga.entity.ProjectAsset;
import com.manga.entity.StoryboardShot;
import com.manga.mapper.AssetVisualMapper;
import com.manga.mapper.AssetVisualReferenceMapper;
import com.manga.mapper.CreativeArtifactMapper;
import com.manga.mapper.ProjectAssetMapper;
import com.manga.mapper.ScriptChapterAssetRefMapper;
import com.manga.mapper.StoryboardShotMapper;
import com.manga.repository.CreativeRunRepository;
import com.manga.repository.CreativeStepRepository;
import com.manga.repository.ProjectAssetRepository;
import com.manga.repository.StoryboardShotRepository;
import com.manga.service.ProjectRevisionService;
import com.manga.service.WorldVisualBibleCodec;
import jakarta.validation.Validation;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.io.Resources;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 验证提示词草稿服务的画风预设补全、基准图自动回填、双语互译受理、同步等待与 V24 迁移 SQL 兼容性。
 */
class PromptDraftServiceTests {

    private static final long PROJECT_ID = 7L;
    private static final long USER_ID = 9L;
    private static final long ASSET_ID = 101L;

    private final ProjectRevisionService revisions = mock(ProjectRevisionService.class);
    private final ProjectAssetRepository assets = mock(ProjectAssetRepository.class);
    private final StoryboardShotRepository shots = mock(StoryboardShotRepository.class);
    private final CreativeRunRepository runs = mock(CreativeRunRepository.class);
    private final CreativeStepRepository steps = mock(CreativeStepRepository.class);
    private final RunAdmissionService admission = mock(RunAdmissionService.class);
    @SuppressWarnings("unchecked")
    private final ObjectProvider<RunAdmissionService> admissionProvider = mock(ObjectProvider.class);
    private final ChangeSetCodec codec = new ChangeSetCodec(
            new ObjectMapper().findAndRegisterModules(),
            Validation.buildDefaultValidatorFactory().getValidator());
    private final PromptTranslationPersistenceService translationPersistence =
            new PromptTranslationPersistenceService(assets, shots, codec);
    private final PromptDraftService service = new PromptDraftService(
            revisions,
            runs,
            steps,
            codec,
            admissionProvider,
            translationPersistence,
            new WorldVisualBibleCodec(codec),
            new AssetPromptContextBuilder(revisions, assets),
            new StoryboardPromptContextBuilder(revisions, assets, shots),
            new WorldBiblePromptContextBuilder(assets, null, null));

    @Test
    void startEnrichesPresetArtStyleProjectMetadataAndAutoPrimaryAnchor() {
        MangaProject project = MangaProject.builder()
                .id(PROJECT_ID)
                .name("玄鉴仙族")
                .description("家族修仙群像古风世界观")
                .genre("修真")
                .aspectRatio("16:9")
                .artStyle("anime_cn")
                .build();
        ProjectAsset asset = new ProjectAsset();
        asset.setId(ASSET_ID);
        asset.setProjectId(PROJECT_ID);
        asset.setAssetKind(ProjectAssetKind.CHARACTER);
        asset.setDisplayName("李通崖");
        asset.setPrimaryVisualId(201L);

        AssetVisual primaryVisual = new AssetVisual();
        primaryVisual.setId(201L);
        primaryVisual.setProjectAssetId(ASSET_ID);
        primaryVisual.setVisualKind(AssetVisualKind.FRONT);
        primaryVisual.setDisplayName("正面设定图");
        primaryVisual.setPrompt("Official character design sheet, front view, muted slate-blue linen robe.");

        when(revisions.lock(PROJECT_ID, USER_ID)).thenReturn(project);
        when(runs.findByRequestId(USER_ID, "req-1")).thenReturn(Optional.empty());
        when(assets.findAsset(PROJECT_ID, ASSET_ID)).thenReturn(Optional.of(asset));
        when(assets.findVisuals(List.of(ASSET_ID))).thenReturn(List.of(primaryVisual));
        when(admissionProvider.getObject()).thenReturn(admission);
        when(admission.admit(any(StartCreativeRunCommand.class))).thenReturn(new CreativeRunStartResult(
                "run-1", null, PROJECT_ID, CreativeRunStatus.ACTIVE, LocalDateTime.now(), null, null, null));

        var request = new PromptDraftRequest(
                "req-1",
                PromptDraftRequest.Field.IMAGE_PROMPT,
                null,
                ASSET_ID,
                null,
                null,
                new PromptDraftRequest.ImageDraft(AssetVisualKind.SIDE, "", "", List.of(), 1024, 1536),
                null,
                "Show faint weathered scar on left cheek");
        service.start(PROJECT_ID, USER_ID, request);

        var captor = ArgumentCaptor.forClass(StartCreativeRunCommand.class);
        verify(admission).admit(captor.capture());
        String instruction = PromptDraftRuntime.instruction(captor.getValue().instruction(), codec);
        assertThat(instruction).contains(
                "家族修仙群像古风世界观",
                "Modern Chinese animation style",
                "Official character design sheet, front view, muted slate-blue linen robe.",
                "Show faint weathered scar on left cheek",
                "90-degree side profile view",
                "#FFFFFF");
    }

    @Test
    void startVideoPromptEnrichesNotesNeighborShotsFallbackChapterAssetsAndReferences() {
        long chapterId = 55L;
        long shotId = 202L;
        MangaProject project = MangaProject.builder()
                .id(PROJECT_ID)
                .name("玄鉴仙族")
                .description("古风家族修仙")
                .genre("仙侠")
                .aspectRatio("16:9")
                .artStyle("anime_cn")
                .build();

        StoryboardShot prevShot = new StoryboardShot();
        prevShot.setId(201L);
        prevShot.setChapterId(chapterId);
        prevShot.setShotNumber("SHOT-001");
        prevShot.setTitle("推门而入");
        prevShot.setContent("少年推开静室木门");

        StoryboardShot currentShot = new StoryboardShot();
        currentShot.setId(shotId);
        currentShot.setChapterId(chapterId);
        currentShot.setShotNumber("SHOT-002");
        currentShot.setTitle("铜镜发声");
        currentShot.setNotes("镜头紧盯镜面微光波动");

        StoryboardShot nextShot = new StoryboardShot();
        nextShot.setId(203L);
        nextShot.setChapterId(chapterId);
        nextShot.setShotNumber("SHOT-003");
        nextShot.setTitle("惊退半步");
        nextShot.setContent("少年神色大变，后退半步");

        ProjectAsset mirrorAsset = new ProjectAsset();
        mirrorAsset.setId(301L);
        mirrorAsset.setProjectId(PROJECT_ID);
        mirrorAsset.setAssetKind(ProjectAssetKind.PROP);
        mirrorAsset.setDisplayName("玄鉴古镜");
        mirrorAsset.setMaterialDescription("氧化青铜，镜面暗纹");

        ProjectAsset heroAsset = new ProjectAsset();
        heroAsset.setId(302L);
        heroAsset.setProjectId(PROJECT_ID);
        heroAsset.setAssetKind(ProjectAssetKind.CHARACTER);
        heroAsset.setDisplayName("陆江仙");
        heroAsset.setCostumeDescription("月白长袍");

        when(revisions.lock(PROJECT_ID, USER_ID)).thenReturn(project);
        when(runs.findByRequestId(USER_ID, "req-video-ctx")).thenReturn(Optional.empty());
        when(shots.findByProjectAndId(PROJECT_ID, shotId)).thenReturn(Optional.of(currentShot));
        when(shots.findAllByProjectId(PROJECT_ID, chapterId)).thenReturn(List.of(prevShot, currentShot, nextShot));
        when(assets.findChapter(PROJECT_ID, chapterId)).thenReturn(List.of(mirrorAsset, heroAsset));
        when(assets.findVisuals(any())).thenReturn(List.of());
        when(admissionProvider.getObject()).thenReturn(admission);
        when(admission.admit(any(StartCreativeRunCommand.class))).thenReturn(new CreativeRunStartResult(
                "run-video-ctx", null, PROJECT_ID, CreativeRunStatus.ACTIVE, LocalDateTime.now(), null, null, null));

        var request = new PromptDraftRequest(
                "req-video-ctx",
                PromptDraftRequest.Field.VIDEO_PROMPT,
                chapterId,
                null,
                null,
                shotId,
                null,
                new PromptDraftRequest.ShotDraft(
                        "铜镜发声", "静室", "特写", "慢推", 4,
                        "他紧盯案上古镜，镜面忽然泛起水波般的白光。",
                        "「将《太阴吐纳练气诀》与《月华纪要秘旨》交出，我等可以只废去你修为。」",
                        "低沉嗡鸣", "", 8, "16:9",
                        null,
                        VideoGenerationMode.REFERENCE,
                        List.of(new PromptDraftRequest.VideoReferenceHint("@Picture1", "IMAGE", "陆江仙 · 正面"))),
                null);

        service.start(PROJECT_ID, USER_ID, request);

        var captor = ArgumentCaptor.forClass(StartCreativeRunCommand.class);
        verify(admission).admit(captor.capture());
        String instruction = PromptDraftRuntime.instruction(captor.getValue().instruction(), codec);
        assertThat(instruction).contains(
                "镜头紧盯镜面微光波动",
                "推门而入",
                "惊退半步",
                "玄鉴古镜",
                "陆江仙",
                "\"recommendedSeconds\":8",
                "@Picture1 (IMAGE: 陆江仙 · 正面)");
    }

    @Test
    void startTranslationAndAwaitResultReturnsTranslatedText() {
        when(revisions.lock(PROJECT_ID, USER_ID)).thenReturn(MangaProject.builder().id(PROJECT_ID).build());
        when(runs.findByRequestId(USER_ID, "tr-1")).thenReturn(Optional.empty());
        when(admissionProvider.getObject()).thenReturn(admission);
        when(admission.admit(any(StartCreativeRunCommand.class))).thenReturn(new CreativeRunStartResult(
                "run-tr-1", null, PROJECT_ID, CreativeRunStatus.ACTIVE, LocalDateTime.now(), null, null, null));

        var translateRequest = new PromptTranslateRequest(
                "tr-1",
                PromptDraftRequest.Field.IMAGE_PROMPT,
                "Official character turnaround sheet, pure white background (#FFFFFF).",
                PromptLanguage.EN,
                PromptLanguage.ZH,
                AssetVisualKind.TURNAROUND);
        var started = service.startTranslation(PROJECT_ID, USER_ID, translateRequest);
        assertThat(started.runId()).isEqualTo("run-tr-1");

        CreativeRun running = CreativeRun.builder()
                .runId("run-tr-1").projectId(PROJECT_ID).operationType(CreativeOperationType.GENERATE_PROMPT_DRAFT)
                .status(CreativeRunStatus.ACTIVE).build();
        CreativeRun completed = CreativeRun.builder()
                .runId("run-tr-1").projectId(PROJECT_ID).operationType(CreativeOperationType.GENERATE_PROMPT_DRAFT)
                .status(CreativeRunStatus.COMPLETED).build();
        CreativeStep rootStep = CreativeStep.builder()
                .runId("run-tr-1").parentStepId(null)
                .outputJson(codec.write(new AgentStepResult("官方角色三视图设定表，纯白无影底（#FFFFFF）。")))
                .build();
        when(runs.findOwned("run-tr-1", USER_ID)).thenReturn(Optional.of(running), Optional.of(completed));
        when(steps.findByRunId("run-tr-1")).thenReturn(List.of(rootStep));

        PromptDraftService.Result settled = service.awaitResult(PROJECT_ID, USER_ID, "run-tr-1", Duration.ofSeconds(3));
        assertThat(settled.status()).isEqualTo(CreativeRunStatus.COMPLETED);
        assertThat(settled.value()).isEqualTo("官方角色三视图设定表，纯白无影底（#FFFFFF）。");
    }

    @Test
    void startTranslationReturnsPersistedVisualChineseDirectlyWithIdempotentRunAndFindSupport() {
        long visualId = 301L;
        String english = "Official anime character front sheet, pure solid white background (#FFFFFF).";
        String cachedZh = "官方动画角色正面设定图，纯白无影底（#FFFFFF）。";
        AssetVisual visual = new AssetVisual();
        visual.setId(visualId);
        visual.setProjectAssetId(ASSET_ID);
        visual.setPrompt(english);
        visual.setPromptZh(cachedZh);

        ProjectAsset asset = new ProjectAsset();
        asset.setId(ASSET_ID);
        asset.setProjectId(PROJECT_ID);

        when(revisions.lock(PROJECT_ID, USER_ID)).thenReturn(MangaProject.builder().id(PROJECT_ID).build());
        when(runs.findByRequestId(USER_ID, "tr-cached-1")).thenReturn(Optional.empty());
        when(assets.findVisual(visualId)).thenReturn(Optional.of(visual));
        when(assets.findAsset(PROJECT_ID, ASSET_ID)).thenReturn(Optional.of(asset));
        when(admissionProvider.getObject()).thenReturn(admission);
        when(admission.admitCompletedPromptDraft(any(StartCreativeRunCommand.class), anyString()))
                .thenReturn(new CreativeRunStartResult(
                        "run-cached-1", null, PROJECT_ID, CreativeRunStatus.COMPLETED,
                        LocalDateTime.now(), LocalDateTime.now(), null, null));

        var request = new PromptTranslateRequest(
                "tr-cached-1",
                PromptDraftRequest.Field.IMAGE_PROMPT,
                english,
                PromptLanguage.EN,
                PromptLanguage.ZH,
                AssetVisualKind.FRONT,
                visualId,
                null);
        PromptDraftService.Result result = service.startTranslation(PROJECT_ID, USER_ID, request);

        assertThat(result.status()).isEqualTo(CreativeRunStatus.COMPLETED);
        assertThat(result.runId()).isEqualTo("run-cached-1");
        assertThat(result.value()).isEqualTo(cachedZh);
        ArgumentCaptor<StartCreativeRunCommand> commandCaptor = ArgumentCaptor.forClass(StartCreativeRunCommand.class);
        ArgumentCaptor<String> outputCaptor = ArgumentCaptor.forClass(String.class);
        verify(admission).admitCompletedPromptDraft(commandCaptor.capture(), outputCaptor.capture());
        verify(admission, never()).admit(any());
        assertThat(codec.read(outputCaptor.getValue(), AgentStepResult.class).content()).isEqualTo(cachedZh);

        // 模拟已落库的 COMPLETED Run + Root Step，验证相同 requestId 幂等重放、异 payload 409 与 GET /{runId} 查询一致。
        CreativeRun persistedRun = CreativeRun.builder()
                .runId("run-cached-1")
                .projectId(PROJECT_ID)
                .operationType(CreativeOperationType.GENERATE_PROMPT_DRAFT)
                .status(CreativeRunStatus.COMPLETED)
                .build();
        CreativeStep persistedRootStep = CreativeStep.builder()
                .runId("run-cached-1")
                .parentStepId(null)
                .inputJson(codec.write(new CreativeStepInput(
                        commandCaptor.getValue().instruction(),
                        CreativeOperationType.GENERATE_PROMPT_DRAFT,
                        new CreativeResourceReference(CreativeResourceType.PROJECT, PROJECT_ID))))
                .outputJson(outputCaptor.getValue())
                .build();
        when(runs.findByRequestId(USER_ID, "tr-cached-1")).thenReturn(Optional.of(persistedRun));
        when(runs.findOwned("run-cached-1", USER_ID)).thenReturn(Optional.of(persistedRun));
        when(steps.findByRunId("run-cached-1")).thenReturn(List.of(persistedRootStep));

        PromptDraftService.Result replayed = service.startTranslation(PROJECT_ID, USER_ID, request);
        assertThat(replayed.runId()).isEqualTo("run-cached-1");
        assertThat(replayed.status()).isEqualTo(CreativeRunStatus.COMPLETED);
        assertThat(replayed.value()).isEqualTo(cachedZh);

        PromptDraftService.Result queried = service.find(PROJECT_ID, USER_ID, "run-cached-1");
        assertThat(queried.runId()).isEqualTo("run-cached-1");
        assertThat(queried.status()).isEqualTo(CreativeRunStatus.COMPLETED);
        assertThat(queried.value()).isEqualTo(cachedZh);

        var conflictingRequest = new PromptTranslateRequest(
                "tr-cached-1",
                PromptDraftRequest.Field.IMAGE_PROMPT,
                "Different English prompt text.",
                PromptLanguage.EN,
                PromptLanguage.ZH,
                AssetVisualKind.FRONT,
                visualId,
                null);
        assertThatThrownBy(() -> service.startTranslation(PROJECT_ID, USER_ID, conflictingRequest))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> assertThat(((BusinessException) ex).getResponseCode())
                        .isEqualTo(CreativeRuntimeResponseCode.IDEMPOTENCY_KEY_CONFLICT));
    }

    @Test
    void backfillPersistsTranslatedChineseToAssetVisualWhenEnglishUnchanged() {
        long visualId = 302L;
        String english = "Official prop turnaround sheet, pure white background (#FFFFFF).";
        AssetVisual visual = new AssetVisual();
        visual.setId(visualId);
        visual.setProjectAssetId(ASSET_ID);
        ProjectAsset asset = new ProjectAsset();
        asset.setId(ASSET_ID);
        asset.setProjectId(PROJECT_ID);
        when(assets.findVisual(visualId)).thenReturn(Optional.of(visual));
        when(assets.findAsset(PROJECT_ID, ASSET_ID)).thenReturn(Optional.of(asset));

        String snapshotJson = codec.write(PromptDraftSnapshot.translate(
                "fp-backfill",
                PromptTranslationContext.builder()
                        .field(PromptDraftRequest.Field.IMAGE_PROMPT)
                        .sourceText(english)
                        .sourceLanguage(PromptLanguage.EN)
                        .targetLanguage(PromptLanguage.ZH)
                        .visualKind(AssetVisualKind.PROP_DESIGN)
                        .visualId(visualId)
                        .build()));
        translationPersistence.backfillIfApplicable(PROJECT_ID, snapshotJson, "官方道具三视图设定表，纯白无影底（#FFFFFF）。");

        verify(assets).backfillVisualPromptZh(visualId, english, "官方道具三视图设定表，纯白无影底（#FFFFFF）。");
    }

    @Test
    void backfillRequiresExactSourceAndEmptyTranslationAndRecordsTheWorker() throws Exception {
        var source = new UnpooledDataSource(
                "org.h2.Driver", "jdbc:h2:mem:backfill_guard_verify;MODE=MySQL;DATABASE_TO_LOWER=TRUE", "sa", "");
        var configuration = new MybatisConfiguration(new Environment("backfill_guard", new JdbcTransactionFactory(), source));
        configuration.setMapUnderscoreToCamelCase(true);
        for (String resource : List.of("mapper/AssetVisualMapper.xml", "mapper/StoryboardShotMapper.xml")) {
            try (var stream = Resources.getResourceAsStream(resource)) {
                new XMLMapperBuilder(stream, configuration, resource, configuration.getSqlFragments()).parse();
            }
        }

        try (SqlSession session = new MybatisSqlSessionFactoryBuilder().build(configuration).openSession();
                Statement statement = session.getConnection().createStatement()) {
            statement.execute("""
                    CREATE TABLE manga_asset_visual (
                        id BIGINT PRIMARY KEY,
                        project_asset_id BIGINT, visual_kind VARCHAR(32), display_name VARCHAR(120),
                        variant_tag VARCHAR(64) NULL,
                        current_artifact_id BIGINT, image_width INT, image_height INT,
                        provider VARCHAR(32), model_config_id BIGINT, model_name VARCHAR(100),
                        prompt VARCHAR_IGNORECASE(6000) NULL,
                        prompt_zh VARCHAR(6000) NULL,
                        negative_prompt VARCHAR_IGNORECASE(1000) NULL,
                        negative_prompt_zh VARCHAR(1000) NULL,
                        created_at TIMESTAMP, updated_at TIMESTAMP, created_by VARCHAR(128), updated_by VARCHAR(128)
                    )""");
            statement.execute("""
                    CREATE TABLE manga_storyboard_shot (
                        id BIGINT PRIMARY KEY,
                        project_id BIGINT NOT NULL,
                        video_prompt VARCHAR_IGNORECASE(6000) NULL,
                        video_prompt_zh TEXT NULL,
                        updated_by VARCHAR(64)
                    )""");
            statement.execute("""
                    INSERT INTO manga_asset_visual (id, prompt, prompt_zh, negative_prompt, negative_prompt_zh) VALUES
                    (1, 'en-prompt', NULL, 'en-neg', ''),
                    (2, 'en-prompt', '人工精修正向译文', 'en-neg', '人工精修负向译文'),
                    (3, 'EN-prompt', NULL, 'EN-neg', NULL)""");
            statement.execute("""
                    INSERT INTO manga_storyboard_shot (id, project_id, video_prompt, video_prompt_zh) VALUES
                    (11, 7, 'en-video', NULL),
                    (12, 7, 'en-video', ''),
                    (13, 7, 'en-video', '人工精修视频译文'),
                    (14, 7, 'EN-video', NULL)""");

            ProjectAssetRepository assetRepository = new ProjectAssetRepository(
                    mock(ProjectAssetMapper.class),
                    mock(ScriptChapterAssetRefMapper.class),
                    session.getMapper(AssetVisualMapper.class),
                    mock(AssetVisualReferenceMapper.class),
                    mock(CreativeArtifactMapper.class));
            StoryboardShotRepository shotRepository = new StoryboardShotRepository(
                    session.getMapper(StoryboardShotMapper.class));

            // NULL 或空字符串允许回填
            assertThat(assetRepository.backfillVisualPromptZh(1L, "en-prompt", "AI 正向译文")).isEqualTo(1);
            assertThat(assetRepository.backfillVisualNegativePromptZh(1L, "en-neg", "AI 负向译文")).isEqualTo(1);
            assertThat(shotRepository.backfillVideoPromptZh(7L, 11L, "en-video", "AI 视频译文1")).isEqualTo(1);
            assertThat(shotRepository.backfillVideoPromptZh(7L, 12L, "en-video", "AI 视频译文2")).isEqualTo(1);

            // 人工已保存非空中文译文，即使英文原稿未变也绝对不可覆盖
            assertThat(assetRepository.backfillVisualPromptZh(2L, "en-prompt", "较晚到达的 AI 译文")).isZero();
            assertThat(assetRepository.backfillVisualNegativePromptZh(2L, "en-neg", "较晚到达的 AI 负向译文")).isZero();
            assertThat(shotRepository.backfillVideoPromptZh(7L, 13L, "en-video", "较晚到达的 AI 视频译文")).isZero();
            assertThat(assetRepository.backfillVisualPromptZh(3L, "en-prompt", "过期正向译文")).isZero();
            assertThat(assetRepository.backfillVisualNegativePromptZh(3L, "en-neg", "过期负向译文")).isZero();
            assertThat(shotRepository.backfillVideoPromptZh(7L, 14L, "en-video", "过期视频译文")).isZero();

            try (var rs = statement.executeQuery(
                    "SELECT id, prompt_zh, negative_prompt_zh, updated_by FROM manga_asset_visual ORDER BY id")) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getString(2)).isEqualTo("AI 正向译文");
                assertThat(rs.getString(3)).isEqualTo("AI 负向译文");
                assertThat(rs.getString(4)).isEqualTo(SystemActor.STEP_EXECUTION.code());
                assertThat(rs.next()).isTrue();
                assertThat(rs.getString(2)).isEqualTo("人工精修正向译文");
                assertThat(rs.getString(3)).isEqualTo("人工精修负向译文");
                assertThat(rs.getString(4)).isNull();
                assertThat(rs.next()).isTrue();
                assertThat(rs.getString(2)).isNull();
                assertThat(rs.getString(3)).isNull();
            }
            try (var rs = statement.executeQuery(
                    "SELECT id, video_prompt_zh, updated_by FROM manga_storyboard_shot ORDER BY id")) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getString(2)).isEqualTo("AI 视频译文1");
                assertThat(rs.getString(3)).isEqualTo(SystemActor.STEP_EXECUTION.code());
                assertThat(rs.next()).isTrue();
                assertThat(rs.getString(2)).isEqualTo("AI 视频译文2");
                assertThat(rs.next()).isTrue();
                assertThat(rs.getString(2)).isEqualTo("人工精修视频译文");
                assertThat(rs.getString(3)).isNull();
                assertThat(rs.next()).isTrue();
                assertThat(rs.getString(2)).isNull();
            }
            session.commit();
        }
    }

    @Test
    void v24AndV25MigrationSqlExecuteCleanlyAgainstMysqlCompatibleSchema() throws Exception {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                "jdbc:h2:mem:v24_v25_verify;MODE=MySQL;DATABASE_TO_LOWER=TRUE", "sa", "");
        String v24Sql = new ClassPathResource("db/migration/V24__prompt_upgrade_and_model_web_search.sql")
                .getContentAsString(StandardCharsets.UTF_8);
        String v25Sql = new ClassPathResource("db/migration/V25__persisted_chinese_prompt_columns.sql")
                .getContentAsString(StandardCharsets.UTF_8);

        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            statement.execute("""
                    CREATE TABLE manga_asset_visual (
                        id BIGINT PRIMARY KEY,
                        prompt VARCHAR(500) NULL,
                        negative_prompt VARCHAR(300) NULL
                    )""");
            statement.execute("""
                    CREATE TABLE manga_ai_provider_config (
                        id BIGINT PRIMARY KEY,
                        call_timeout VARCHAR(16) NOT NULL DEFAULT 'MINUTES_30'
                    )""");
            statement.execute("""
                    CREATE TABLE manga_storyboard_shot (
                        id BIGINT PRIMARY KEY,
                        video_prompt TEXT NULL
                    )""");
            for (String script : List.of(v24Sql, v25Sql)) {
                for (String ddl : script.split(";")) {
                    String trimmed = ddl.trim();
                    if (!trimmed.isEmpty()) {
                        statement.execute(trimmed);
                    }
                }
            }
            statement.execute("INSERT INTO manga_asset_visual(id, prompt, prompt_zh, negative_prompt, negative_prompt_zh) VALUES (1, '"
                    + "P".repeat(2500) + "', '中文正向提示词', '" + "N".repeat(800) + "', '中文负向约束')");
            statement.execute("INSERT INTO manga_ai_provider_config(id, web_search_mode) VALUES (1, 'AUTO')");
            statement.execute("INSERT INTO manga_storyboard_shot(id, video_prompt, video_prompt_zh) VALUES (1, 'English video prompt', '中文视频提示词')");
            try (var rs = statement.executeQuery("SELECT LENGTH(prompt), prompt_zh, LENGTH(negative_prompt), negative_prompt_zh FROM manga_asset_visual WHERE id = 1")) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getInt(1)).isEqualTo(2500);
                assertThat(rs.getString(2)).isEqualTo("中文正向提示词");
                assertThat(rs.getInt(3)).isEqualTo(800);
                assertThat(rs.getString(4)).isEqualTo("中文负向约束");
            }
            try (var rs = statement.executeQuery("SELECT web_search_mode FROM manga_ai_provider_config WHERE id = 1")) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getString(1)).isEqualTo("AUTO");
            }
            try (var rs = statement.executeQuery("SELECT video_prompt_zh FROM manga_storyboard_shot WHERE id = 1")) {
                assertThat(rs.next()).isTrue();
                assertThat(rs.getString(1)).isEqualTo("中文视频提示词");
            }
        }
    }

    @Test
    void startAssetProfileRoutesToEnhanceAssetConceptWithSameKindSiblingsFirst() {
        MangaProject project = MangaProject.builder()
                .id(PROJECT_ID)
                .name("玄鉴仙族")
                .artStyle("anime_cn")
                .build();
        ProjectAsset target = new ProjectAsset();
        target.setId(ASSET_ID);
        target.setProjectId(PROJECT_ID);
        target.setAssetKind(ProjectAssetKind.CHARACTER);
        target.setDisplayName("陆江仙");
        target.setOverview("镜灵主角");

        ProjectAsset sceneSibling = new ProjectAsset();
        sceneSibling.setId(201L);
        sceneSibling.setProjectId(PROJECT_ID);
        sceneSibling.setAssetKind(ProjectAssetKind.SCENE);
        sceneSibling.setDisplayName("清澈小河");

        ProjectAsset charSibling = new ProjectAsset();
        charSibling.setId(202L);
        charSibling.setProjectId(PROJECT_ID);
        charSibling.setAssetKind(ProjectAssetKind.CHARACTER);
        charSibling.setDisplayName("李江群");

        when(revisions.lock(PROJECT_ID, USER_ID)).thenReturn(project);
        when(runs.findByRequestId(USER_ID, "req-concept-1")).thenReturn(Optional.empty());
        when(assets.findAsset(PROJECT_ID, ASSET_ID)).thenReturn(Optional.of(target));
        when(assets.findProject(PROJECT_ID)).thenReturn(List.of(target, sceneSibling, charSibling));
        when(admissionProvider.getObject()).thenReturn(admission);
        var commandCaptor = ArgumentCaptor.forClass(StartCreativeRunCommand.class);
        when(admission.admit(commandCaptor.capture())).thenReturn(new CreativeRunStartResult(
                "run-concept-1", null, PROJECT_ID, CreativeRunStatus.QUEUED, null, null, null, null));

        PromptDraftService.Result started = service.start(PROJECT_ID, USER_ID, new PromptDraftRequest(
                "req-concept-1",
                PromptDraftRequest.Field.ASSET_PROFILE,
                null,
                ASSET_ID,
                null,
                null,
                null,
                null,
                "本体是一面古铜镜"));

        assertThat(started.runId()).isEqualTo("run-concept-1");
        StartCreativeRunCommand admitted = commandCaptor.getValue();
        assertThat(admitted.operationType()).isEqualTo(CreativeOperationType.ENHANCE_ASSET_CONCEPT);
        assertThat(admitted.parentRunId()).isNull();
        assertThat(admitted.targetLabel()).isEqualTo("陆江仙");
        PromptDraftSnapshot snapshot = codec.read(admitted.instruction(), PromptDraftSnapshot.class);
        assertThat(snapshot.context().asset().fields().displayName()).isEqualTo("陆江仙");
        assertThat(snapshot.context().userInstruction()).isEqualTo("本体是一面古铜镜");
        assertThat(snapshot.context().siblingAssets())
                .extracting(sibling -> sibling.fields().displayName())
                .containsExactly("李江群", "清澈小河");
        assertThat(snapshot.context().autoApply()).isNull();

        // autoApply=true 仅对 ASSET_PROFILE 生效并在快照中冻结 targetAssetId 与 autoApply 标记
        when(runs.findByRequestId(USER_ID, "req-concept-auto")).thenReturn(Optional.empty());
        service.start(PROJECT_ID, USER_ID, new PromptDraftRequest(
                "req-concept-auto",
                PromptDraftRequest.Field.ASSET_PROFILE,
                null,
                ASSET_ID,
                null,
                null,
                null,
                null,
                null,
                Boolean.TRUE));
        PromptDraftSnapshot autoSnapshot = codec.read(commandCaptor.getValue().instruction(), PromptDraftSnapshot.class);
        assertThat(autoSnapshot.context().autoApply()).isTrue();
        assertThat(autoSnapshot.context().targetAssetId()).isEqualTo(ASSET_ID);
        assertThat(commandCaptor.getValue().targetLabel()).isEqualTo("陆江仙");

        // 章节自动深化可挂载 parentRunId 形成父子任务关系
        when(runs.findByRequestId(eq(USER_ID), any())).thenReturn(Optional.empty());
        service.startAutoAssetConcept(PROJECT_ID, USER_ID, 20L, ASSET_ID, "parent-extract-run-1");
        StartCreativeRunCommand childAdmitted = commandCaptor.getValue();
        assertThat(childAdmitted.parentRunId()).isEqualTo("parent-extract-run-1");
        assertThat(childAdmitted.targetLabel()).isEqualTo("陆江仙");
        PromptDraftSnapshot childSnapshot = codec.read(childAdmitted.instruction(), PromptDraftSnapshot.class);
        assertThat(childSnapshot.context().autoApply()).isTrue();

        // 非 ASSET_PROFILE 字段携带 autoApply=true 必须被拒绝
        PromptDraftRequest invalidAuto = new PromptDraftRequest(
                "req-invalid-auto",
                PromptDraftRequest.Field.VIDEO_PROMPT,
                null,
                null,
                null,
                55L,
                null,
                null,
                null,
                Boolean.TRUE);
        assertThat(invalidAuto.isTargetValid()).isFalse();
    }
}
