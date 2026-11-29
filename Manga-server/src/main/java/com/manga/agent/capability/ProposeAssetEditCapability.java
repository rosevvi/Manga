package com.manga.agent.capability;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.changeset.AssetEdit;
import com.manga.agent.changeset.ChangeSetKind;
import com.manga.agent.changeset.ChangeSetProposalService;
import com.manga.agent.generation.GenerationProviderKey;
import com.manga.common.enums.AssetVisualKind;
import com.manga.common.enums.ProjectAssetKind;
import com.manga.dto.ProjectAssetContracts;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.stream.Collectors;

/** 提交当前项目的资产写入提案，沿用原有审批和领域写入。 */
@Component
public class ProposeAssetEditCapability extends AbstractChangeSetCapability {
    private static final String SCHEMA = """
            {"type":"object","additionalProperties":false,"required":["action"],"properties":{
              "action":{"type":"string","enum":[%s]},
              "assetId":{"type":"integer","minimum":1},"chapterId":{"type":"integer","minimum":1},
              "assetKind":{"type":"string","enum":[%s]},
              "fields":{"type":"object","additionalProperties":false,"properties":{
                "displayName":{"type":"string","maxLength":120},"overview":{"type":"string","maxLength":2000},
                "roleLabel":{"type":"string","maxLength":40},"identityDescription":{"type":"string","maxLength":300},
                "ageGroup":{"type":"string","maxLength":40},"appearanceDescription":{"type":"string","maxLength":800},
                "costumeDescription":{"type":"string","maxLength":800},"locationDescription":{"type":"string","maxLength":300},
                "environmentDescription":{"type":"string","maxLength":800},"lightingDescription":{"type":"string","maxLength":300},
                "materialDescription":{"type":"string","maxLength":300}}},
              "visualId":{"type":"integer","minimum":1},
              "visual":{"type":"object","additionalProperties":false,"required":["visualKind"],"properties":{
                "visualKind":{"type":"string","enum":[%s]},"displayName":{"type":"string","maxLength":120},
                "prompt":{"type":"string","maxLength":500},"negativePrompt":{"type":"string","maxLength":300},
                "imageWidth":{"type":"integer","minimum":1},"imageHeight":{"type":"integer","minimum":1},
                "provider":{"type":"string","enum":[%s]},"modelConfigId":{"type":"integer","minimum":1},
                "modelName":{"type":"string","maxLength":100},
                "referenceVisualIds":{"type":"array","maxItems":%d,"uniqueItems":true,"items":{"type":"integer","minimum":1}}}},
              "shotId":{"type":"integer","minimum":1},"artifactId":{"type":"integer","minimum":1}}}
            """.formatted(enumNames(AssetEdit.Action.values()), enumNames(ProjectAssetKind.values()), enumNames(AssetVisualKind.values()),
                    enumNames(GenerationProviderKey.values()), ProjectAssetContracts.MAX_REFERENCES);
    private static final String DESCRIPTION = """
            对当前项目提交一项资产变更提案，平台审批后执行。先从项目目录读取真实资源标识。
            CREATE_ASSET 传 assetKind、fields（含 displayName）和可选 chapterId。UPDATE_ASSET 传 assetId 和需要修改的 fields；未给出的字段保留。
            ATTACH_ASSET / DETACH_ASSET 传 assetId、chapterId，解除关联会保留项目资产。
            SAVE_VISUAL 传 assetId、完整 visual 设置；已有图片项还须传 visualId 且保留需要沿用的旧设置。
            SET_PRIMARY_VISUAL 传 assetId、visualId，图片项须已有生成产物。
            ADOPT_SHOT_IMAGE 传 shotId、visualId、当前 artifactId，将章节关联资产的图片采用为镜头参考图。
            """;

    public ProposeAssetEditCapability(ChangeSetProposalService service, ObjectMapper mapper) {
        super(service, mapper, ChangeSetKind.ASSET_EDIT, CapabilityName.PROPOSE_ASSET_EDIT, DESCRIPTION, SCHEMA);
    }

    private static String enumNames(Enum<?>[] values) {
        return Arrays.stream(values).map(value -> "\"" + value.name() + "\"").collect(Collectors.joining(","));
    }
}
