package com.manga.agent.capability;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.changeset.ChangeSetKind;
import com.manga.agent.changeset.ChangeSetProposalService;
import org.springframework.stereotype.Component;

/** 提交当前项目的资产写入提案，沿用原有审批和领域写入。 */
@Component
public class ProposeAssetEditCapability extends AbstractChangeSetCapability {
    private static final String DESCRIPTION = """
            对当前项目提交一项资产变更提案，平台审批后执行。先从项目目录读取真实资源标识。
            CREATE_ASSET 传 assetKind、fields（含 displayName）和可选 chapterId。UPDATE_ASSET 传 assetId 和需要修改的 fields；未给出的字段保留。
            ATTACH_ASSET / DETACH_ASSET 传 assetId、chapterId，解除关联会保留项目资产。
            SAVE_VISUAL 传 assetId、完整 visual 设置；已有图片项还须传 visualId 且保留需要沿用的旧设置。
            SET_PRIMARY_VISUAL 传 assetId、visualId，图片项须已有生成产物。
            """;

    public ProposeAssetEditCapability(ChangeSetProposalService service, ObjectMapper mapper) {
        super(service, mapper, ChangeSetKind.ASSET_EDIT, CapabilityName.PROPOSE_ASSET_EDIT, DESCRIPTION, 6L);
    }
}
