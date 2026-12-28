package com.manga.service;

import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.dto.AssetEvidence;
import com.manga.dto.AssetVariantView;
import com.manga.dto.DetectedVariant;
import com.manga.entity.AssetVariant;
import com.manga.entity.ProjectAsset;
import com.manga.entity.ScriptChapterAssetRef;
import com.manga.mapper.AssetVariantMapper;
import com.manga.mapper.ScriptChapterAssetRefMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.manga.common.exception.BusinessException.conflict;
import static com.manga.service.SceneTopologySupport.normalizeName;

/** 形态归项目长期复用，识别依据只对产生它的章节生效。 */
@Component
@RequiredArgsConstructor
class AssetVariants {
    private final AssetVariantMapper variants;
    private final ScriptChapterAssetRefMapper links;
    private final ChangeSetCodec codec;

    Map<Long, List<AssetVariant>> group(List<ProjectAsset> assets) {
        if (assets.isEmpty()) return new HashMap<>();
        return variants.findByAssets(assets.stream().map(ProjectAsset::getId).toList()).stream()
                .collect(Collectors.groupingBy(AssetVariant::getAssetId));
    }

    Map<Long, AssetEvidence> evidence(long chapterId) {
        return links.findByChapter(chapterId).stream().collect(Collectors.toMap(
                ScriptChapterAssetRef::getProjectAssetId, link -> link.getEvidenceJson() == null
                        ? AssetEvidence.EMPTY : codec.read(link.getEvidenceJson(), AssetEvidence.class)));
    }

    void keepLink(long chapterId, long assetId) {
        links.keep(chapterId, assetId);
    }

    /** 只撤销本章旧识别自动添加的关联，手动挂接的资产保留并清理失效依据。 */
    void replaceEvidence(long chapterId, long userId, Map<Long, AssetEvidence> evidence) {
        var previous = links.findByChapter(chapterId).stream()
                .collect(Collectors.toMap(ScriptChapterAssetRef::getProjectAssetId, Function.identity()));
        evidence.forEach((assetId, source) -> {
            var link = previous.remove(assetId);
            if (link == null) {
                link = ProjectAssetService.chapterLink(chapterId, assetId, userId);
                link.setRecognized(true);
                link.setEvidenceJson(codec.write(source));
                links.insert(link);
            } else {
                link.setEvidenceJson(codec.write(source));
                links.updateById(link);
            }
        });
        for (var link : previous.values()) {
            if (link.isRecognized()) links.deleteById(link.getId());
            else if (link.getEvidenceJson() != null) links.clearEvidence(link.getId());
        }
    }

    AssetVariant add(long assetId, String stateName, DetectedVariant state) {
        var item = new AssetVariant();
        item.setAssetId(assetId);
        item.setStateName(stateName);
        if (state != null) {
            item.setClue(state.clue());
            item.setRelationText(state.relation());
            item.setActions(state.actions());
        }
        variants.insert(item);
        return item;
    }

    /** 手工资产创建时已有常态，首次识别后补上稿件中的关系和行为依据。 */
    void describe(AssetVariant item, DetectedVariant state) {
        if (item.isEdited() || item.getDescription() != null) return;
        item.setClue(state.clue());
        item.setRelationText(state.relation());
        item.setActions(state.actions());
        variants.updateClues(item);
    }

    AssetVariant require(long assetId, long id) {
        var state = variants.selectById(id);
        if (state == null || state.getAssetId() != assetId) throw conflict("该资产没有指定形态");
        return state;
    }

    void save(AssetVariant state, String description, List<String> anchors, boolean edited) {
        state.setDescription(description.strip());
        state.setAnchorsJson(codec.write(anchors == null ? List.of() : anchors.stream()
                .filter(StringUtils::hasText).map(String::strip).distinct().toList()));
        state.setEdited(edited);
        if (variants.saveDesign(state) == 0) throw conflict("形态设定已更新，请刷新后重试");
        state.setRevision(state.getRevision() + 1);
    }

    AssetVariantView view(AssetVariant state) {
        return new AssetVariantView(state.getId(), state.getStateName(), Objects.toString(state.getClue(), ""),
                Objects.toString(state.getRelationText(), ""), Objects.toString(state.getActions(), ""),
                Objects.toString(state.getDescription(), ""), strings(state.getAnchorsJson()),
                state.isEdited(), state.getRevision());
    }

    List<String> aliases(ProjectAsset asset) {
        return strings(asset.getAliasesJson());
    }

    void mergeAliases(ProjectAsset asset, String otherName, List<String> incoming) {
        String name = normalizeName(asset.getDisplayName());
        var names = Stream.concat(aliases(asset).stream(), Stream.concat(Stream.of(otherName), incoming.stream()))
                .filter(StringUtils::hasText).map(String::strip)
                .filter(alias -> !normalizeName(alias).equals(name)).distinct().toList();
        asset.setAliasesJson(codec.write(names));
    }

    private List<String> strings(String json) {
        return json == null ? List.of() : List.of(codec.read(json, String[].class));
    }
}
