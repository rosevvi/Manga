package com.manga.agent.changeset;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.common.enums.ProjectAssetError;
import com.manga.common.enums.ProjectAssetKind;
import com.manga.common.exception.BusinessException;
import com.manga.dto.ProjectAssetContracts.Fields;
import com.manga.entity.AssetVisual;
import com.manga.entity.CreativeChangeSet;
import com.manga.entity.ProjectAsset;
import com.manga.repository.ProjectAssetRepository;
import com.manga.repository.StoryboardShotRepository;
import com.manga.service.ProjectAssetService;
import com.manga.service.ProjectRevisionService;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 验证助手只预览目标，批准后保留未编辑的字段并拦截过期目标。 */
class AssetEditApprovalServiceTests {
    private static final long USER_ID = 7;
    private static final long PROJECT_ID = 42;
    private static final long ASSET_ID = 12;
    private static final long VISUAL_ID = 13;
    private static final String EXISTING_OVERVIEW = "住在码头的守夜人";
    private final ObjectMapper mapper = new ObjectMapper();
    private final ProjectAssetRepository repository = mock(ProjectAssetRepository.class);
    private final ProjectAssetService assets = mock(ProjectAssetService.class);

    @Test
    void prepareDoesNotWriteAndApprovedRenameKeepsOtherAssetFields() throws Exception {
        when(repository.findAsset(PROJECT_ID, ASSET_ID)).thenReturn(Optional.of(asset()));
        try (var validator = Validation.buildDefaultValidatorFactory()) {
            var codec = new ChangeSetCodec(mapper, validator.getValidator());
            var service = service(codec);
            var preview = service.prepare(mapper.readTree("""
                    {"action":"UPDATE_ASSET","assetId":12,"fields":{"displayName":"林舟"}}
                    """), PROJECT_ID, USER_ID);
            verifyNoInteractions(assets);

            var result = service.apply(proposal(codec, preview), USER_ID, null);
            assertThat(result.status()).isEqualTo(ApprovalStatus.APPROVED);
            assertThat(result.resourceIds()).containsExactly(ASSET_ID);
            verify(assets).edit(eq(PROJECT_ID), eq(ASSET_ID), eq(USER_ID), eq(new Fields("林舟", EXISTING_OVERVIEW,
                    null, null, null, null, null, null, null, null, null)));
        }
    }

    @Test
    void choosingPrimaryVisualAfterReplacementConflicts() throws Exception {
        when(repository.findAsset(PROJECT_ID, ASSET_ID)).thenReturn(Optional.of(asset()));
        var visual = new AssetVisual();
        visual.setId(VISUAL_ID);
        visual.setProjectAssetId(ASSET_ID);
        visual.setCurrentArtifactId(19L);
        when(repository.findVisual(VISUAL_ID)).thenReturn(Optional.of(visual));
        when(repository.lockVisual(VISUAL_ID)).thenReturn(Optional.of(visual));
        try (var validator = Validation.buildDefaultValidatorFactory()) {
            var codec = new ChangeSetCodec(mapper, validator.getValidator());
            var service = service(codec);
            var preview = service.prepare(mapper.readTree("""
                    {"action":"SET_PRIMARY_VISUAL","assetId":12,"visualId":13}
                    """), PROJECT_ID, USER_ID);
            visual.setCurrentArtifactId(20L);

            var result = service.apply(proposal(codec, preview), USER_ID, null);
            assertThat(result.status()).isEqualTo(ApprovalStatus.CONFLICTED);
            verifyNoInteractions(assets);
        }
    }

    @Test
    void anotherProjectsAssetIsUnavailable() throws Exception {
        try (var validator = Validation.buildDefaultValidatorFactory()) {
            var codec = new ChangeSetCodec(mapper, validator.getValidator());
            var input = mapper.readTree("""
                    {"action":"ATTACH_ASSET","assetId":12,"chapterId":6}
                    """);
            assertThatThrownBy(() -> service(codec).prepare(input, PROJECT_ID, USER_ID))
                    .isInstanceOf(BusinessException.class).hasMessage(ProjectAssetError.NOT_FOUND.message());
            verifyNoInteractions(assets);
        }
    }

    private AssetEditApprovalService service(ChangeSetCodec codec) {
        return new AssetEditApprovalService(codec, assets, repository, mock(StoryboardShotRepository.class), mock(ProjectRevisionService.class));
    }

    private ProjectAsset asset() {
        var asset = new ProjectAsset();
        asset.setId(ASSET_ID);
        asset.setProjectId(PROJECT_ID);
        asset.setAssetKind(ProjectAssetKind.CHARACTER);
        asset.setDisplayName("小舟");
        asset.setOverview(EXISTING_OVERVIEW);
        return asset;
    }

    private CreativeChangeSet proposal(ChangeSetCodec codec, AssetEditApprovalService.Prepared preview) {
        return CreativeChangeSet.builder().kind(ChangeSetKind.ASSET_EDIT).status(ChangeSetStatus.PENDING)
                .projectId(PROJECT_ID).userId(USER_ID).changeSetId("asset-proposal").baseProjectRevision(1L)
                .payloadJson(codec.write(preview.proposed())).beforeJson(codec.write(preview.before())).build();
    }
}
