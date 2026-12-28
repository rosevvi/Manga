package com.manga.service;

import com.manga.common.enums.ProjectAssetError;
import com.manga.common.exception.BusinessException;
import com.manga.dto.AssetEvidence;
import com.manga.dto.AssetRecognition;
import com.manga.dto.DetectedAsset;
import com.manga.dto.DetectedVariant;
import com.manga.dto.ProjectAssetContracts.Fields;
import com.manga.entity.AssetVariant;
import com.manga.entity.ProjectAsset;
import com.manga.repository.ProjectAssetRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static com.manga.common.enums.ProjectAssetKind.CHARACTER;
import static com.manga.common.enums.ProjectAssetKind.PROP;
import static com.manga.common.enums.ProjectAssetKind.SCENE;
import static com.manga.common.exception.BusinessException.conflict;
import static com.manga.entity.AssetVariant.BASE;
import static com.manga.service.SceneTopologySupport.normalizeName;
import static org.springframework.util.StringUtils.hasText;

/** 按项目主体对齐识别清单，常态和特殊形态各自积累，章节出场记录整批替换。 */
@Component
@RequiredArgsConstructor
class AssetIdentification {
    private final ProjectAssetService assets;
    private final ProjectAssetRepository repository;
    private final AssetVariants variants;

    int apply(long projectId, long chapterId, long userId, AssetSource source, AssetRecognition result) {
        if (result == null || result.assets() == null) throw new BusinessException(ProjectAssetError.EXTRACTION_NOT_SUBMITTED);
        var catalog = new ArrayList<>(repository.findProject(projectId));
        var states = variants.group(catalog);
        var evidence = new LinkedHashMap<Long, AssetEvidence>();
        // 先登记角色，再处理可能与角色本体重名的道具。
        var items = result.assets().stream().sorted(Comparator.comparing(item -> item.assetKind() == PROP)).toList();
        for (var item : items) {
            if (item.assetKind() == null || !hasText(item.displayName()) || list(item.occurrences()).isEmpty())
                throw conflict("识别结果缺少资产类型、名称或出现位置");
            var owner = item.assetKind() == PROP ? embodiment(item, catalog, states) : null;
            var asset = owner == null ? align(projectId, userId, item, catalog) : owner;
            var forms = states.computeIfAbsent(asset.getId(), id -> new ArrayList<>());
            var entries = evidence.computeIfAbsent(asset.getId(), id ->
                    new AssetEvidence(new ArrayList<>(), new ArrayList<>(), new ArrayList<>()));
            for (String clue : list(item.sourceClues())) {
                if (hasText(clue) && !entries.sourceClues().contains(clue)) entries.sourceClues().add(clue);
            }
            var definitions = new LinkedHashMap<String, DetectedVariant>();
            definitions.put(BASE, null);
            if (owner == null) {
                for (var state : list(item.variantStates())) {
                    if (hasText(state.stateName())) definitions.put(state.stateName().strip(), state);
                }
            }
            definitions.forEach((name, state) -> {
                var form = form(asset.getId(), forms, name, state);
                if (!entries.variantIds().contains(form.getId())) entries.variantIds().add(form.getId());
            });
            for (var point : item.occurrences()) {
                String name = owner != null ? item.displayName() : hasText(point.stateName()) ? point.stateName().strip() : BASE;
                var form = form(asset.getId(), forms, name, null);
                if (!entries.variantIds().contains(form.getId())) entries.variantIds().add(form.getId());
                var occurrence = source.resolve(form.getId(), point);
                if (!entries.occurrences().contains(occurrence)) entries.occurrences().add(occurrence);
            }
        }
        variants.replaceEvidence(chapterId, userId, evidence);
        return evidence.size();
    }

    private ProjectAsset align(long projectId, long userId, DetectedAsset item, List<ProjectAsset> catalog) {
        String reality = item.assetKind() == SCENE
                ? Objects.requireNonNullElse(item.sceneRealityType(), "PHYSICAL") : null;
        if (reality != null && !ScriptEditor.SPACES.contains(reality)) throw conflict("识别结果包含未知的场景空间");
        var candidates = catalog.stream().filter(asset -> asset.getAssetKind() == item.assetKind())
                .filter(asset -> reality == null || reality.equals(Objects.requireNonNullElse(asset.getSceneRealityType(), "PHYSICAL")))
                .toList();
        var asset = match(item, candidates);
        if (asset == null) {
            var fields = new Fields(item.displayName(), item.overview(), null, null, null, null, null, null, null, null, null);
            asset = assets.insertAsset(projectId, userId, item.assetKind(), fields);
            catalog.add(asset);
        }
        variants.mergeAliases(asset, item.displayName(), list(item.aliases()));
        asset.setSceneRealityType(reality);
        if (!"PRIMARY".equals(asset.getRoleImportance()) && hasText(item.roleImportance()))
            asset.setRoleImportance(item.roleImportance());
        repository.updateIdentity(asset);
        return asset;
    }

    private ProjectAsset match(DetectedAsset item, List<ProjectAsset> candidates) {
        if (item.matchedExistingAssetId() != null) {
            return candidates.stream().filter(asset -> asset.getId().equals(item.matchedExistingAssetId())).findFirst()
                    .orElseThrow(() -> new BusinessException(ProjectAssetError.INVALID_MATCH));
        }
        String name = normalizeName(item.displayName());
        var exact = candidates.stream().filter(asset -> normalizeName(asset.getDisplayName()).equals(name)).toList();
        if (!exact.isEmpty()) return unique(exact);
        var aliases = list(item.aliases()).stream().filter(StringUtils::hasText)
                .map(SceneTopologySupport::normalizeName).toList();
        return unique(candidates.stream().filter(asset -> aliases.contains(normalizeName(asset.getDisplayName()))
                || variants.aliases(asset).stream().anyMatch(alias -> normalizeName(alias).equals(name))).toList());
    }

    private ProjectAsset embodiment(DetectedAsset prop, List<ProjectAsset> catalog,
                                     Map<Long, List<AssetVariant>> states) {
        String name = normalizeName(prop.displayName());
        return unique(catalog.stream().filter(asset -> asset.getAssetKind() == CHARACTER)
                .filter(asset -> states.getOrDefault(asset.getId(), List.of()).stream()
                        .anyMatch(state -> !BASE.equals(state.getStateName()) && normalizeName(state.getStateName()).equals(name)))
                .toList());
    }

    private static ProjectAsset unique(List<ProjectAsset> matches) {
        if (matches.size() > 1) throw new BusinessException(ProjectAssetError.INVALID_MATCH);
        return matches.isEmpty() ? null : matches.getFirst();
    }

    private AssetVariant form(long assetId, List<AssetVariant> forms, String name, DetectedVariant definition) {
        String key = normalizeName(name);
        for (var form : forms) {
            if (!normalizeName(form.getStateName()).equals(key)) continue;
            if (definition != null) variants.describe(form, definition);
            return form;
        }
        var form = variants.add(assetId, name, definition);
        forms.add(form);
        return form;
    }

    private static <T> List<T> list(List<T> items) {
        return items == null ? List.of() : items;
    }
}
