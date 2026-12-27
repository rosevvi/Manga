package com.manga.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.manga.common.constant.WorldVisualBibleConstants;
import com.manga.common.enums.ProjectAssetKind;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.EnumMap;
import java.util.Map;
import org.springframework.util.StringUtils;

/**
 * 项目级《世界美术圣经》结构化规范，统一全项目角色、场景、道具的渲染介质、色盘、建筑材质与自然地貌。
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record WorldVisualBible(
        /** 跨类别共用的画面媒介与基调。 */
        @Size(max = WorldVisualBibleConstants.SECTION_MAX_LENGTH) String renderingMedium,
        /** 全局色彩脚本与光影基调（主/辅/点缀色系与对比氛围规范）。 */
        @Size(max = WorldVisualBibleConstants.SECTION_MAX_LENGTH) String colorScript,
        /** 建筑与人造物材质辞典（房屋形制、墙体屋顶、道路围栏与年代磨损统一规范）。 */
        @Size(max = WorldVisualBibleConstants.SECTION_MAX_LENGTH) String architectureMaterials,
        /** 自然地貌与植被规范（远山轮廓、水体表现、树种与植物细节规范）。 */
        @Size(max = WorldVisualBibleConstants.SECTION_MAX_LENGTH) String natureLandscape,
        /** 全局美术排斥项（严禁混入的异质渲染风格与违和元素）。 */
        @Size(max = WorldVisualBibleConstants.SECTION_MAX_LENGTH) String avoidRules,
        Map<ProjectAssetKind, @Valid @NotNull AssetArtGuide> guides
) {

    /**
     * 判断当前世界美术圣经是否全部字段均为空白。
     *
     * @return 当全部维度与分类指导为空时返回 {@code true}
     */
    @JsonIgnore
    public boolean isEmpty() {
        return !StringUtils.hasText(renderingMedium)
                && !StringUtils.hasText(colorScript)
                && !StringUtils.hasText(architectureMaterials)
                && !StringUtils.hasText(natureLandscape)
                && !StringUtils.hasText(avoidRules) && (guides == null || guides.isEmpty());
    }

    /**
     * 规范化各维度字符串（去除首尾空白并将空串归一为 {@code null}）。
     *
     * @return 规范化后的世界美术圣经副本
     */
    public WorldVisualBible normalized() {
        var selected = new EnumMap<ProjectAssetKind, AssetArtGuide>(ProjectAssetKind.class);
        if (guides != null) guides.forEach((kind, guide) -> {
            String instruction = normalizeField(guide.instruction());
            if (instruction != null || guide.visualId() != null) selected.put(kind, new AssetArtGuide(instruction, guide.visualId()));
        });
        return new WorldVisualBible(
                normalizeField(renderingMedium),
                normalizeField(colorScript),
                normalizeField(architectureMaterials),
                normalizeField(natureLandscape),
                normalizeField(avoidRules), selected.isEmpty() ? null : selected);
    }

    /** 去除首尾空白并将纯空白字符串归一为 {@code null}。 */
    private static String normalizeField(String value) {
        return StringUtils.hasText(value) ? value.strip() : null;
    }
}
