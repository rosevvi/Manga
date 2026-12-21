package com.manga.agent.prompt;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.domain.CreativeOperationType;
import com.manga.agent.domain.CreativeStepInput;
import com.manga.agent.execution.AgentStepResult;
import com.manga.entity.CreativeStep;
import com.manga.repository.CreativeStepRepository;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

/**
 * 验证 {@link PromptDraftStepReader} 对根步骤快照的读取、损坏 JSON 容错跳过与数据库异常透传语义。
 */
@ExtendWith(MockitoExtension.class)
class PromptDraftStepReaderTests {

    private final ChangeSetCodec codec = new ChangeSetCodec(
            new ObjectMapper().findAndRegisterModules(),
            Validation.buildDefaultValidatorFactory().getValidator());

    @Mock
    private CreativeStepRepository stepRepository;

    @Test
    void readsRootStepPayloadAndIgnoresChildSteps() {
        PromptDraftStepReader reader = new PromptDraftStepReader(stepRepository, codec);
        CreativeStep child = new CreativeStep();
        child.setStepId("step-child");
        child.setParentStepId("step-root");
        child.setInputJson("{}");
        child.setOutputJson("{}");

        CreativeStep root = new CreativeStep();
        root.setStepId("step-root");
        root.setParentStepId(null);
        root.setInputJson(codec.write(new CreativeStepInput("{\"snapshot\":true}", CreativeOperationType.GENERATE_WORLD_BIBLE, null)));
        root.setOutputJson(codec.write(new AgentStepResult("{\"renderingMedium\":\"2D\"}")));

        when(stepRepository.findByRunId("run-1")).thenReturn(List.of(child, root));

        Optional<CompletedPromptDraftStep> result = reader.readCompletedRoot("run-1");

        assertThat(result).isPresent();
        assertThat(result.orElseThrow().snapshotJson()).isEqualTo("{\"snapshot\":true}");
        assertThat(result.orElseThrow().outputContent()).isEqualTo("{\"renderingMedium\":\"2D\"}");
    }

    @Test
    void returnsEmptyWhenStepJsonIsCorrupted() {
        PromptDraftStepReader reader = new PromptDraftStepReader(stepRepository, codec);
        CreativeStep root = new CreativeStep();
        root.setStepId("step-corrupted");
        root.setInputJson("{not-valid-json");
        root.setOutputJson("{}");
        when(stepRepository.findByRunId("run-corrupted")).thenReturn(List.of(root));

        assertThat(reader.readCompletedRoot("run-corrupted")).isEmpty();
    }

    @Test
    void propagatesDatabaseExceptionInsteadOfSwallowing() {
        PromptDraftStepReader reader = new PromptDraftStepReader(stepRepository, codec);
        when(stepRepository.findByRunId("run-db-fail"))
                .thenThrow(new DataAccessResourceFailureException("db connection lost"));

        assertThatThrownBy(() -> reader.readCompletedRoot("run-db-fail"))
                .isInstanceOf(DataAccessResourceFailureException.class);
    }
}
