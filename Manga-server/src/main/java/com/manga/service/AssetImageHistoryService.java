package com.manga.service;

import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.generation.ImageGenerationChange;
import com.manga.agent.generation.ImageReference;
import com.manga.common.enums.ProjectAssetError;
import com.manga.common.exception.BusinessException;
import com.manga.dto.AssetCandidate;
import com.manga.dto.AssetImageSnapshot;
import com.manga.entity.AssetVisual;
import com.manga.entity.CreativeArtifact;
import com.manga.entity.GenerationJob;
import com.manga.mapper.StudioMapper;
import com.manga.repository.ProjectAssetRepository;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class AssetImageHistoryService {
    private final StudioMapper mapper;
    private final ProjectAssetRepository assets;
    private final ProjectService projects;
    private final ProjectAssetService visuals;
    private final MediaStorageService storage;
    private final MediaUploadService uploads;
    private final ChangeSetCodec codec;

    public void upload(long projectId, long userId, String actor, long visualId, MultipartFile file,
                       HttpServletRequest request) throws IOException, NoSuchAlgorithmException {
        projects.requireOwnedProject(projectId, userId);
        visual(projectId, visualId);
        var image = uploads.uploadImage(userId, file, "studio-assets", request);
        var digest = MessageDigest.getInstance("SHA-256").digest(file.getBytes());
        mapper.saveUpload(visualId, CreativeArtifact.builder().userId(userId).projectId(projectId)
                    .url(image.path()).mediaType(file.getContentType()).byteSize(image.size())
                    .sha256(HexFormat.of().formatHex(digest)).createdBy(actor).updatedBy(actor).build());
    }

    public List<AssetCandidate> candidates(long projectId, long userId, long visualId) {
        var project = projects.requireAccessibleProject(projectId, userId);
        var visual = visual(projectId, visualId);
        var jobs = mapper.visualJobs(projectId, visualId).stream().collect(Collectors.toMap(
                GenerationJob::getJobId, job -> codec.read(job.getRequestJson(), ImageGenerationChange.class)));
        var referenceIds = jobs.values().stream().flatMap(input -> input.references().stream())
                .map(ImageReference::artifactId).filter(Objects::nonNull).distinct().toList();
        var previews = assets.findArtifacts(referenceIds).stream().filter(a -> a.getProjectId() == projectId)
                .collect(Collectors.toMap(CreativeArtifact::getId, storage::previewAsset));
        return mapper.candidates(projectId, visualId).stream().map(a -> new AssetCandidate(a.getId(),
                storage.previewAsset(a), a.getId().equals(visual.getCurrentArtifactId()), a.getCreatedAt(),
                snapshot(jobs.get(a.getJobId()), previews, project.getOwnerUserId()))).toList();
    }

    private AssetImageSnapshot snapshot(ImageGenerationChange input, Map<Long, String> previews, long ownerId) {
        if (input == null) return null;
        var references = input.references().stream().map(ref -> new ImageReference(
                ref.visualId(), ref.artifactId(), ref.role(), ref.artifactId() == null
                        ? storage.previewUserImage(ref.url(), ownerId) : previews.get(ref.artifactId()))).toList();
        return new AssetImageSnapshot(input.provider(), input.model(), input.width(), input.height(),
                input.prompt(), references);
    }

    @Transactional
    public void adopt(long projectId, long userId, String actor, long visualId, long artifactId) {
        projects.requireOwnedProject(projectId, userId);
        var visual = visual(projectId, visualId);
        if (Long.valueOf(artifactId).equals(visual.getCurrentArtifactId())) return;
        if (mapper.candidates(projectId, visualId).stream().noneMatch(a -> a.getId() == artifactId)) {
            throw new BusinessException(ProjectAssetError.INVALID_VISUAL);
        }
        visuals.publishCurrent(projectId, visualId, artifactId, actor);
    }

    private AssetVisual visual(long projectId, long visualId) {
        return assets.findVisual(visualId)
                .filter(v -> assets.findAsset(projectId, v.getProjectAssetId()).isPresent())
                .orElseThrow(() -> new BusinessException(ProjectAssetError.INVALID_VISUAL));
    }
}
