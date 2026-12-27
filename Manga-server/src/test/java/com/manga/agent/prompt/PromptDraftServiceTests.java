package com.manga.agent.prompt;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.application.CreativeRunStartResult;
import com.manga.agent.application.RunAdmissionService;
import com.manga.agent.application.StartCreativeRunCommand;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.domain.CreativeOperationType;
import com.manga.agent.domain.CreativeRunStatus;
import com.manga.common.enums.AssetVisualKind;
import com.manga.common.enums.ProjectAssetKind;
import com.manga.service.ArtStylePresetService;
import com.manga.entity.ArtStylePreset;
import com.manga.entity.AssetVisual;
import com.manga.entity.MangaProject;
import com.manga.entity.ProjectAsset;
import com.manga.repository.CreativeRunRepository;
import com.manga.repository.CreativeStepRepository;
import com.manga.repository.ProjectAssetRepository;
import com.manga.service.ProjectRevisionService;
import com.manga.service.WorldVisualBibleCodec;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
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
    private final CreativeRunRepository runs = mock(CreativeRunRepository.class);
    private final CreativeStepRepository steps = mock(CreativeStepRepository.class);
    private final RunAdmissionService admission = mock(RunAdmissionService.class);
    @SuppressWarnings("unchecked")
    private final ObjectProvider<RunAdmissionService> admissionProvider = mock(ObjectProvider.class);
    private final ChangeSetCodec codec = new ChangeSetCodec(
            new ObjectMapper().findAndRegisterModules(),
            Validation.buildDefaultValidatorFactory().getValidator());
    private final ArtStylePresetService presets = mock(ArtStylePresetService.class);
    private final PromptDraftService service = new PromptDraftService(
            revisions,
            runs,
            steps,
            codec,
            admissionProvider,
            new WorldVisualBibleCodec(codec),
            new AssetPromptContextBuilder(revisions, assets),
            new WorldBiblePromptContextBuilder(assets, null, null), new ProjectArtStyleResolver(presets));

    @Test
    void startEnrichesPresetArtStyleProjectMetadataAndAutoPrimaryAnchor() {
        var preset = new ArtStylePreset();
        preset.setName("2D 手绘");
        preset.setSheetStylePromptZh("淡彩衣纹与光影");
        when(presets.find("anime_cn")).thenReturn(preset);
        MangaProject project = MangaProject.builder()
                .id(PROJECT_ID)
                .name("玄鉴仙族")
                .description("家族修仙群像古风世界观")
                .genre("修真")
                .aspectRatio("16:9")
                .artStyle("anime_cn")
                .visualTheme("历史")
                .worldVisualBibleJson("""
                        {"guides":{"CHARACTER":{"instruction":"保留衣纹","visualId":98765},
                        "SCENE":{"instruction":"仅用于湖泊场景"}}}
                        """)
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
                new PromptDraftRequest.ImageDraft(AssetVisualKind.SIDE, "", "", List.of(), null, 1024, 1536),
                "Show faint weathered scar on left cheek", null);
        service.start(PROJECT_ID, USER_ID, request);

        var captor = ArgumentCaptor.forClass(StartCreativeRunCommand.class);
        verify(admission).admit(captor.capture());
        String instruction = PromptDraftRuntime.instruction(captor.getValue().instruction(), codec);
        assertThat(instruction).doesNotContain("仅用于湖泊场景", "98765").contains(
                "家族修仙群像古风世界观", "保留衣纹",
                "2D 手绘", "历史", "淡彩衣纹与光影",
                "Official character design sheet, front view, muted slate-blue linen robe.",
                "Show faint weathered scar on left cheek",
                "90-degree side profile view",
                "#FFFFFF");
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
                "本体是一面古铜镜", null));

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

        // 图片提示词不支持自动写回
        PromptDraftRequest invalidAuto = new PromptDraftRequest(
                "req-invalid-auto", PromptDraftRequest.Field.IMAGE_PROMPT,
                null, ASSET_ID, 55L, null, null, Boolean.TRUE);
        assertThat(invalidAuto.isTargetValid()).isFalse();
    }
}
