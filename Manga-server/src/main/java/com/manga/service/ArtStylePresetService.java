package com.manga.service;

import com.manga.common.constant.ProjectConstants;
import com.manga.common.enums.ProjectResponseCode;
import com.manga.common.exception.BusinessException;
import com.manga.dto.ArtStylePresetRequest;
import com.manga.dto.ArtStylePresetResponse;
import com.manga.entity.ArtStylePreset;
import com.manga.mapper.ArtStylePresetMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ArtStylePresetService {
    private final ArtStylePresetMapper mapper;
    private final MediaStorageService storage;

    public ArtStylePreset find(String key) {
        if (!StringUtils.hasText(key) || ProjectConstants.CUSTOM_ART_STYLE_KEY.equals(key)) return null;
        return mapper.selectById(key);
    }

    public Map<String, String> names() {
        return mapper.listNames().stream().collect(Collectors.toMap(ArtStylePreset::getStyleKey, ArtStylePreset::getName));
    }

    public List<ArtStylePresetResponse> list() {
        return mapper.listOrdered().stream().map(this::response).toList();
    }

    /** 停用只限制新选择，项目可以继续使用原有媒介。 */
    public List<ArtStylePresetResponse> choices(String current) {
        return mapper.listOrdered().stream()
                .filter(item -> item.isEnabled() || item.getStyleKey().equals(current))
                .map(this::response).toList();
    }

    public String preview(ArtStylePreset item) {
        return item.getReferenceOwnerId() == null ? item.getReferenceImagePath()
                : storage.previewUserImage(item.getReferenceImagePath(), item.getReferenceOwnerId());
    }

    @Transactional
    public ArtStylePresetResponse save(String key, ArtStylePresetRequest input, long userId) {
        var item = key == null ? new ArtStylePreset() : require(key);
        item.setName(input.name().strip());
        item.setDescription(text(input.description()));
        String path = storage.normalizeStoredMediaReference(input.referenceImagePath());
        if (!Objects.equals(path, item.getReferenceImagePath())) {
            item.setReferenceImagePath(path);
            item.setReferenceOwnerId(path == null ? null : userId);
        }
        item.setImagePromptZh(input.imagePromptZh().strip());
        item.setSheetStylePromptZh(text(input.sheetStylePromptZh()));
        item.setNegativePromptZh(text(input.negativePromptZh()));
        item.setSortOrder(input.sortOrder());
        item.setEnabled(input.enabled());
        try {
            if (key == null) mapper.insert(item);
            else mapper.updateById(item);
        } catch (DuplicateKeyException conflict) {
            throw new BusinessException(ProjectResponseCode.ART_STYLE_DUPLICATE, HttpStatus.CONFLICT);
        }
        return response(item);
    }

    @Transactional
    public void delete(String key) {
        require(key);
        if (mapper.usedByProject(key)) {
            throw new BusinessException(ProjectResponseCode.ART_STYLE_IN_USE, HttpStatus.CONFLICT);
        }
        mapper.deleteById(key);
    }

    private ArtStylePreset require(String key) {
        var item = find(key);
        if (item == null) throw new BusinessException(ProjectResponseCode.ART_STYLE_NOT_FOUND, HttpStatus.NOT_FOUND);
        return item;
    }

    private ArtStylePresetResponse response(ArtStylePreset item) {
        return new ArtStylePresetResponse(item.getStyleKey(), item.getName(), item.getDescription(),
                item.getReferenceImagePath(), preview(item), item.getImagePromptZh(), item.getSheetStylePromptZh(),
                item.getNegativePromptZh(), item.getSortOrder(), item.isEnabled());
    }

    private String text(String value) {
        return StringUtils.hasText(value) ? value.strip() : null;
    }
}
