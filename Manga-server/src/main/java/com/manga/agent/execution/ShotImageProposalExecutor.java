package com.manga.agent.execution;

import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.changeset.ChangeSetKind;
import com.manga.agent.domain.CreativeStepInput;
import com.manga.agent.domain.CreativeStepType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 将页面冻结的镜头生图参数交给既有提案和作业流程。 */
@Component
@RequiredArgsConstructor
public class ShotImageProposalExecutor implements CreativeStepExecutor {
    private final ChangeSetCodec codec;
    private final ManualMediaProposalFlow flow;

    /** 注册无需模型推理的镜头生图步骤。 */
    @Override
    public CreativeStepType stepType() {
        return CreativeStepType.SHOT_IMAGE_PROPOSAL;
    }

    /** 直接读取受理时保存的生成参数。 */
    @Override
    public void execute(ClaimedCreativeStep claim) {
        flow.execute(claim, ChangeSetKind.IMAGE_GENERATION,
                () -> codec.tree(codec.read(claim.inputJson(), CreativeStepInput.class).instruction()));
    }
}
