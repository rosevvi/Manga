package com.manga.agent.prompt;

import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.changeset.ChangeSetCorruptedException;
import com.manga.agent.domain.CreativeStepInput;
import com.manga.agent.execution.AgentStepResult;
import com.manga.entity.CreativeStep;
import com.manga.repository.CreativeStepRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.Optional;

/**
 * 读取已完成提示词草稿任务的根步骤快照与输出结果。
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class PromptDraftStepReader {

    private final CreativeStepRepository stepRepository;
    private final ChangeSetCodec codec;

    /**
     * 按运行标识读取已完成根步骤的输入快照与模型输出；JSON 损坏时返回空，数据库异常原样上抛。
     *
     * @param runId 提示词草稿运行标识
     * @return 解析成功的根步骤载荷
     */
    @Transactional(readOnly = true)
    public Optional<CompletedPromptDraftStep> readCompletedRoot(String runId) {
        if (!StringUtils.hasText(runId)) {
            return Optional.empty();
        }
        CreativeStep root = stepRepository.findByRunId(runId).stream()
                .filter(step -> step.getParentStepId() == null)
                .findFirst()
                .orElse(null);
        if (root == null || !StringUtils.hasText(root.getInputJson()) || !StringUtils.hasText(root.getOutputJson())) {
            return Optional.empty();
        }
        try {
            CreativeStepInput input = codec.read(root.getInputJson(), CreativeStepInput.class);
            AgentStepResult output = codec.read(root.getOutputJson(), AgentStepResult.class);
            if (input == null || output == null
                    || !StringUtils.hasText(input.instruction())
                    || !StringUtils.hasText(output.content())) {
                return Optional.empty();
            }
            return Optional.of(new CompletedPromptDraftStep(input.instruction(), output.content()));
        } catch (ChangeSetCorruptedException exception) {
            log.warn("Skip reading corrupted prompt draft root step JSON runId={} stepId={} reason={}",
                    runId, root.getStepId(), exception.getMessage());
            return Optional.empty();
        }
    }
}
