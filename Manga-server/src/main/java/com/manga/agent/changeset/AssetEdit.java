package com.manga.agent.changeset;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.manga.common.enums.ProjectAssetKind;
import com.manga.dto.ProjectAssetContracts.Fields;
import com.manga.dto.ProjectAssetContracts.SaveVisual;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.util.StringUtils;

/** 资产提案的公用输入。用户和项目从已授权运行读取。 */
public record AssetEdit(
        /** 本次审批要执行的单项资产操作。 */ @NotNull Action action,
        /** 现有项目资产主键。 */ @Positive Long assetId,
        /** 可选的章节关联或现有章节主键。 */ @Positive Long chapterId,
        /** 只在新建资产时指定类别。 */ ProjectAssetKind assetKind,
        /** 资产资料，更新时仅覆盖明确提供的字段。 */ @Valid FieldPatch fields,
        /** 要编辑或使用的项目图片项。 */ @Positive Long visualId,
        /** 图片项保存请求。 */ @Valid SaveVisual visual,
        /** 采用图片的镜头。 */ @Positive Long shotId,
        /** 用户确认采用的当前图片产物。 */ @Positive Long artifactId
) {
    /** 不同操作只接受有业务含义的目标和输入。 */
    @AssertTrue
    @JsonIgnore
    public boolean isActionScopeValid() {
        if (action == null) {
            return true;
        }
        boolean hasAssetDetails = assetKind != null || fields != null;
        boolean hasVisual = visualId != null || visual != null;
        boolean hasShot = shotId != null || artifactId != null;
        return switch (action) {
            case CREATE_ASSET -> assetId == null && assetKind != null && fields != null
                    && StringUtils.hasText(fields.displayName()) && !hasVisual && !hasShot;
            case UPDATE_ASSET -> assetId != null && chapterId == null && assetKind == null && fields != null
                    && (fields.displayName() == null || StringUtils.hasText(fields.displayName())) && !hasVisual && !hasShot;
            case ATTACH_ASSET, DETACH_ASSET -> assetId != null && chapterId != null && !hasAssetDetails && !hasVisual && !hasShot;
            case SAVE_VISUAL -> assetId != null && chapterId == null && !hasAssetDetails && visual != null && !hasShot;
            case SET_PRIMARY_VISUAL -> assetId != null && chapterId == null && !hasAssetDetails
                    && visualId != null && visual == null && !hasShot;
            case ADOPT_SHOT_IMAGE -> assetId == null && chapterId == null && !hasAssetDetails && visualId != null
                    && visual == null && shotId != null && artifactId != null;
        };
    }

    /** 复用现有资产服务的项目内写入范围。 */
    public enum Action {
        /** 新建资产，可同时挂接章节。 */ CREATE_ASSET,
        /** 修改已有资产资料。 */ UPDATE_ASSET,
        /** 加入章节。 */ ATTACH_ASSET,
        /** 解除本章引用。 */ DETACH_ASSET,
        /** 新建或保存图片项。 */ SAVE_VISUAL,
        /** 设为该资产的基准图。 */ SET_PRIMARY_VISUAL,
        /** 采用当前资产图片作为同章镜头参考图。 */ ADOPT_SHOT_IMAGE
    }

    /** 未提供的字段从当前资产继承，空字符串可以清空描述。 */
    public record FieldPatch(
            @Size(max = 120) String displayName, @Size(max = 2000) String overview,
            @Size(max = 40) String roleLabel, @Size(max = 300) String identityDescription,
            @Size(max = 40) String ageGroup, @Size(max = 800) String appearanceDescription,
            @Size(max = 800) String costumeDescription, @Size(max = 300) String locationDescription,
            @Size(max = 800) String environmentDescription, @Size(max = 300) String lightingDescription,
            @Size(max = 300) String materialDescription
    ) {
        private static final Fields EMPTY = new Fields("", "", "", "", "", "", "", "", "", "", "");

        /** 转换为领域服务使用的完整资料，保留既有场景母子拓扑信息。 */
        public Fields merge(Fields current) {
            Fields source = current == null ? EMPTY : current;
            return new Fields(value(displayName, source.displayName()), value(overview, source.overview()),
                    value(roleLabel, source.roleLabel()), value(identityDescription, source.identityDescription()),
                    value(ageGroup, source.ageGroup()), value(appearanceDescription, source.appearanceDescription()),
                    value(costumeDescription, source.costumeDescription()), value(locationDescription, source.locationDescription()),
                    value(environmentDescription, source.environmentDescription()), value(lightingDescription, source.lightingDescription()),
                    value(materialDescription, source.materialDescription()),
                    source.parentAssetId(), source.spatialRelation());
        }

        private static String value(String replacement, String current) {
            return replacement == null ? current : replacement;
        }
    }
}
