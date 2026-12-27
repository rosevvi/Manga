package com.manga.service.art;

import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.prompt.ProjectArtStyleResolver;
import com.manga.agent.prompt.ResolvedArtStyle;
import com.manga.entity.MangaProject;
import com.manga.mapper.StyleEditionMapper;
import com.manga.repository.ProjectAssetRepository;
import com.manga.service.AssetVisualReferenceResolver;
import com.manga.service.MediaStorageService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import static com.manga.common.exception.BusinessException.conflict;

@Service
@RequiredArgsConstructor
public class StyleHistory {
    private final StyleEditionMapper mapper;
    private final ChangeSetCodec codec;
    private final ProjectArtStyleResolver styles;
    private final ProjectAssetRepository assets;
    private final MediaStorageService storage;
    private final AssetVisualReferenceResolver references;

    StyleEdition latest(long projectId) {
        String document = mapper.latest(projectId);
        return document == null ? null : codec.read(document, StyleEdition.class);
    }

    /** 只在有效画风变化时开启下一版，既有图片和手稿保持原样。 */
    public void recordSettings(MangaProject project) {
        var style = styles.resolve(project);
        var previous = latest(project.getId());
        if (Objects.equals(previous == null ? null : previous.style(), style)) return;
        append(project.getId(), previous, style, false, Map.of());
    }

    private void append(long projectId, StyleEdition previous, ResolvedArtStyle style, boolean confirmed,
                        Map<StyleSlot, StyleSample> samples) {
        int version = previous == null ? 1 : previous.version() + 1;
        var edition = new StyleEdition(version, LocalDateTime.now(), style, confirmed, samples);
        mapper.insert(projectId, version, codec.write(edition));
    }

    public StyleBoard board(MangaProject project) {
        var editions = mapper.history(project.getId()).stream().map(json -> codec.read(json, StyleEdition.class)).toList();
        var ids = editions.stream().flatMap(e -> e.samples().values().stream()).map(StyleSample::artifactId).distinct().toList();
        var previews = assets.findArtifacts(ids).stream().filter(a -> project.getId().equals(a.getProjectId()))
                .collect(Collectors.toMap(a -> a.getId(), storage::previewAsset));
        boolean changed = !Objects.equals(styles.resolve(project), editions.isEmpty() ? null : editions.getFirst().style());
        return new StyleBoard(editions, previews, changed);
    }

    @Transactional
    public void confirm(MangaProject project, StyleSelection request) {
        long id = project.getId();
        var current = latest(id);
        var style = styles.resolve(project);
        if (style == null || style.imageStyle() == null) throw conflict("请先在项目设置填写核心画风");
        if (request.version() != (current == null ? 0 : current.version())) throw conflict("画风已更新，请刷新后重新确认");
        if (request.artifacts() == null || request.artifacts().isEmpty()) throw conflict("请至少选择一张样板");
        var samples = new EnumMap<StyleSlot, StyleSample>(StyleSlot.class);
        for (var option : references.buildReferenceVisualOptions(id, project.getStyleAnchorVisualId())) {
            var slot = StyleSlot.of(option.visualKind());
            if (Objects.equals(request.artifacts().get(slot), option.artifactId())) {
                samples.put(slot, new StyleSample(option.visualId(), option.artifactId(),
                        option.assetName() + " · " + option.visualName()));
            }
        }
        if (samples.size() != request.artifacts().size()) throw conflict("样板已变化，请重新选择已采纳的图片");
        if (current != null && style.equals(current.style())) {
            if (!current.confirmed()) {
                var edition = new StyleEdition(current.version(), LocalDateTime.now(), style, true, samples);
                mapper.confirm(id, current.version(), codec.write(edition));
                return;
            }
            if (samples.equals(current.samples())) return;
        }
        append(id, current, style, true, samples);
    }
}
