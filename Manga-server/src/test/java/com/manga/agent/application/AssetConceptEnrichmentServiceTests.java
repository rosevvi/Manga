package com.manga.agent.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.capability.AgentRuntimeContext;
import com.manga.agent.capability.CapabilityCommand;
import com.manga.agent.capability.RegisterChapterAssetsCapability;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.domain.AgentPermissionPolicy;
import com.manga.agent.domain.CreativeRunStatus;
import com.manga.agent.prompt.AssetConceptPersistenceService;
import com.manga.agent.prompt.PromptAssetContext;
import com.manga.agent.prompt.PromptAutoApplyOutcome;
import com.manga.agent.prompt.PromptDraftContext;
import com.manga.agent.prompt.PromptDraftRequest;
import com.manga.agent.prompt.PromptDraftService;
import com.manga.agent.prompt.PromptDraftSnapshot;
import com.manga.agent.prompt.PromptDraftStepReader;
import com.manga.common.enums.ProjectAssetKind;
import com.manga.dto.ProjectAssetContracts;
import com.manga.entity.ProjectAsset;
import com.manga.repository.CreativeStepRepository;
import com.manga.repository.ProjectAssetRepository;
import com.manga.service.ProjectAssetService;
import com.manga.service.ProjectRevisionService;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 验证章节资产提取后的自动概念深化具备全量并行提交、失败降级、截止预算保护与防覆盖安全自动落库特性。 */
@ExtendWith(MockitoExtension.class)
class AssetConceptEnrichmentServiceTests {

    private final ChangeSetCodec codec = new ChangeSetCodec(
            new ObjectMapper().findAndRegisterModules(),
            Validation.buildDefaultValidatorFactory().getValidator());

    @Mock
    private PromptDraftService promptDrafts;
    @Mock
    private ProjectAssetService assets;

    @Test
    void enrichesSuccessfulAssetsAndGracefullySkipsFailedOnes() {
        var service = new AssetConceptEnrichmentService(
                promptDrafts, assets, codec, null, new PromptDraftSyncWaiter(promptDrafts));
        var enrichedFields = new ProjectAssetContracts.Fields(
                "陆江仙", "双形态古铜镜器灵", "主角 / 镜灵", "寄宿于古镜中的现代青年神魂", "青年",
                "【人形/神魂形象】清瘦灰青青年", "灰青素布长衫", "", "", "", "");
        String serialized = codec.write(enrichedFields);

        when(promptDrafts.startAutoAssetConcept(10L, 1L, 20L, 100L, "parent-run-99"))
                .thenReturn(new PromptDraftService.Result("run-100", CreativeRunStatus.QUEUED, null, null));
        when(promptDrafts.startAutoAssetConcept(10L, 1L, 20L, 101L, "parent-run-99"))
                .thenReturn(new PromptDraftService.Result("run-101", CreativeRunStatus.QUEUED, null, null));
        when(promptDrafts.find(10L, 1L, "run-100"))
                .thenReturn(new PromptDraftService.Result("run-100", CreativeRunStatus.COMPLETED, serialized, null));
        when(promptDrafts.find(10L, 1L, "run-101"))
                .thenReturn(new PromptDraftService.Result("run-101", CreativeRunStatus.FAILED, null, "model error"));

        int count = service.enrichNewlyCreated(10L, 20L, 1L, List.of(100L, 101L), Instant.now().plusSeconds(60), "parent-run-99");

        assertThat(count).isEqualTo(1);
        var captor = ArgumentCaptor.forClass(ProjectAssetContracts.Fields.class);
        verify(assets).edit(eq(10L), eq(100L), eq(1L), captor.capture());
        assertThat(captor.getValue().appearanceDescription()).contains("清瘦灰青青年");
        verify(assets, never()).edit(eq(10L), eq(101L), eq(1L), any());
    }

    @Test
    void skipsEnrichmentWhenDeadlineBudgetExhausted() {
        var service = new AssetConceptEnrichmentService(
                promptDrafts, assets, codec, null, new PromptDraftSyncWaiter(promptDrafts));
        int count = service.enrichNewlyCreated(10L, 20L, 1L, List.of(100L), Instant.now().plusSeconds(1));
        assertThat(count).isZero();
        verify(promptDrafts, never()).startAutoAssetConcept(10L, 1L, 20L, 100L);
    }

    @Test
    void autoApplyPersistenceWritesWhenUnmodifiedAndSkipsIfUserManuallyEdited() {
        ProjectRevisionService revisions = mock(ProjectRevisionService.class);
        ProjectAssetRepository assetRepo = mock(ProjectAssetRepository.class);
        CreativeStepRepository stepRepo = mock(CreativeStepRepository.class);
        ProjectAssetService assetService = mock(ProjectAssetService.class);
        var persistence = new AssetConceptPersistenceService(
                revisions, assetRepo, new PromptDraftStepReader(stepRepo, codec), assetService, codec);

        var baseline = new ProjectAssetContracts.Fields(
                "田芸", "乡间妇人", "配角", "田家女眷", "中年", "朴素", "", "", "", "", "");
        var enriched = new ProjectAssetContracts.Fields(
                "田芸", "田家持家主妇，面容清苦却神情沉静", "配角", "田家女眷", "中年（约38岁）",
                "鹅蛋脸微瘦，眉梢微蹙，木簪盘发", "靛蓝粗布斜襟短襦配深灰长裙", "", "", "", "");
        String snapshot = codec.write(new PromptDraftSnapshot(
                "fp-auto-1",
                PromptDraftContext.builder()
                        .field(PromptDraftRequest.Field.ASSET_PROFILE)
                        .asset(new PromptAssetContext(ProjectAssetKind.CHARACTER, baseline))
                        .targetAssetId(39L)
                        .autoApply(Boolean.TRUE)
                        .build()));

        // 1. 数据库仍与基线一致 -> 允许自动落库
        ProjectAsset unmodified = new ProjectAsset();
        unmodified.setId(39L);
        unmodified.setProjectId(2L);
        unmodified.setDisplayName("田芸");
        unmodified.setOverview("乡间妇人");
        unmodified.setRoleLabel("配角");
        unmodified.setIdentityDescription("田家女眷");
        unmodified.setAgeGroup("中年");
        unmodified.setAppearanceDescription("朴素");
        when(assetRepo.findAsset(2L, 39L)).thenReturn(Optional.of(unmodified));

        assertThat(persistence.applyIfApplicable(2L, 1L, snapshot, codec.write(enriched))).isTrue();
        verify(assetService).edit(2L, 39L, 1L, enriched);

        // 2. 用户已在后台并发手工改过外观 -> 严禁覆盖用户手工精修
        ProjectAsset manuallyEdited = new ProjectAsset();
        manuallyEdited.setId(39L);
        manuallyEdited.setProjectId(2L);
        manuallyEdited.setDisplayName("田芸");
        manuallyEdited.setOverview("用户手工重写后的简介");
        manuallyEdited.setRoleLabel("配角");
        when(assetRepo.findAsset(2L, 39L)).thenReturn(Optional.of(manuallyEdited));

        assertThat(persistence.applyIfApplicable(2L, 1L, snapshot, codec.write(enriched))).isFalse();

        // 3. 手工预览模式（autoApply 未开启）绝不自动写库
        String manualSnapshot = codec.write(new PromptDraftSnapshot(
                "fp-manual-1",
                PromptDraftContext.builder()
                        .field(PromptDraftRequest.Field.ASSET_PROFILE)
                        .asset(new PromptAssetContext(ProjectAssetKind.CHARACTER, baseline))
                        .build()));
        assertThat(persistence.applyIfApplicable(2L, 1L, manualSnapshot, codec.write(enriched))).isFalse();
    }

    @Test
    void registerChapterAssetsCapabilityTriggersEnrichmentOnlyForNewlyCreatedAssets() {
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        ChapterAssetExtraction extraction = mock(ChapterAssetExtraction.class);
        AssetConceptEnrichmentService enrichment = mock(AssetConceptEnrichmentService.class);
        var capability = new RegisterChapterAssetsCapability(extraction, codec, mapper, enrichment,
                mock(WorldVisualBibleOrchestrationService.class));
        Instant deadline = Instant.now().plusSeconds(90);
        AgentRuntimeContext context = new AgentRuntimeContext(
                1L, 10L, null, "run-1", "step-1", "session-1", "owner-1", 1L, deadline, AgentPermissionPolicy.AUTOMATION);

        var inputJson = mapper.createObjectNode().put("revision", 1L).put("synopsis", "开篇章节摘要");
        inputJson.putArray("assets");
        when(extraction.registerDetailed(eq(context), any()))
                .thenReturn(new ChapterAssetExtraction.RegistrationReceipt("本章已识别 3 项资产", 10L, 20L, 1L, List.of(100L, 101L)));
        when(enrichment.enrichNewlyCreated(10L, 20L, 1L, List.of(100L, 101L), deadline, "run-1")).thenReturn(2);

        var result = capability.execute(new CapabilityCommand(inputJson), context);

        verify(enrichment).enrichNewlyCreated(10L, 20L, 1L, List.of(100L, 101L), deadline, "run-1");
        assertThat(result.data().asText()).isEqualTo("本章已识别 3 项资产（已由美术概念设计师深化 2 项新资产设定）");
    }

    @Test
    void persistenceSeparatesParseFailuresFromDatabaseExceptions() {
        ProjectRevisionService revisions = mock(ProjectRevisionService.class);
        ProjectAssetRepository assetRepo = mock(ProjectAssetRepository.class);
        CreativeStepRepository stepRepo = mock(CreativeStepRepository.class);
        ProjectAssetService assetService = mock(ProjectAssetService.class);
        var persistence = new AssetConceptPersistenceService(
                revisions, assetRepo, new PromptDraftStepReader(stepRepo, codec), assetService, codec);

        var baseline = new ProjectAssetContracts.Fields(
                "田芸", "乡间妇人", "配角", "田家女眷", "中年", "朴素", "", "", "", "", "");
        var enriched = new ProjectAssetContracts.Fields(
                "田芸", "深化后的简介", "配角", "田家女眷", "中年", "木簪盘发", "靛蓝粗布短襦", "", "", "", "");
        String snapshot = codec.write(new PromptDraftSnapshot(
                "fp-auto-err",
                PromptDraftContext.builder()
                        .field(PromptDraftRequest.Field.ASSET_PROFILE)
                        .asset(new PromptAssetContext(ProjectAssetKind.CHARACTER, baseline))
                        .targetAssetId(39L)
                        .autoApply(Boolean.TRUE)
                        .build()));

        // 1. JSON 格式损坏在加锁前安全返回未落库，不触发数据库调用
        PromptAutoApplyOutcome parseFailed = persistence.applyWithOutcome(2L, 1L, snapshot, "{invalid-json");
        assertThat(parseFailed.persisted()).isFalse();
        assertThat(parseFailed.message()).contains("格式无效");
        assertThat(persistence.applyIfApplicable(2L, 1L, snapshot, "{invalid-json")).isFalse();
        verify(revisions, never()).lock(anyLong(), anyLong());

        // 2. 写库期间抛出数据库异常必须透传以触发事务回滚，绝不可吞掉返回 false
        ProjectAsset unmodified = new ProjectAsset();
        unmodified.setId(39L);
        unmodified.setProjectId(2L);
        unmodified.setDisplayName("田芸");
        unmodified.setOverview("乡间妇人");
        unmodified.setRoleLabel("配角");
        unmodified.setIdentityDescription("田家女眷");
        unmodified.setAgeGroup("中年");
        unmodified.setAppearanceDescription("朴素");
        when(assetRepo.findAsset(2L, 39L)).thenReturn(Optional.of(unmodified));
        doThrow(new DataAccessResourceFailureException("db deadlock"))
                .when(assetService).edit(eq(2L), eq(39L), eq(1L), any());

        assertThatThrownBy(() -> persistence.applyIfApplicable(2L, 1L, snapshot, codec.write(enriched)))
                .isInstanceOf(DataAccessResourceFailureException.class);
    }
}
