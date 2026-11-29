package com.manga.agent.capability;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.application.DirectorProjectTaskService;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.domain.AgentPermissionPolicy;
import com.manga.agent.prompt.PromptDraftRequest.Field;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.stream.Collectors;

/** 项目管理助手从当前项目的已保存素材创建提示词草稿。 */
@Component
public class StartPromptDraftCapability implements MangaAgentCapability {
    private static final String FIELDS = Arrays.stream(Field.values())
            .map(field -> "\"" + field.name() + "\"").collect(Collectors.joining(","));
    private static final String SCHEMA = """
            {"type":"object","additionalProperties":false,"required":["field"],"properties":{
              "field":{"type":"string","enum":[%s]},"chapterId":{"type":"integer","minimum":1},
              "assetId":{"type":"integer","minimum":1},"visualId":{"type":"integer","minimum":1},
              "shotId":{"type":"integer","minimum":1}}}
            """.formatted(FIELDS);
    private final DirectorProjectTaskService tasks;
    private final ChangeSetCodec codec;
    private final ObjectMapper mapper;
    private final CapabilityDescriptor descriptor;

    public StartPromptDraftCapability(DirectorProjectTaskService tasks, ChangeSetCodec codec, ObjectMapper mapper) {
        this.tasks = tasks;
        this.codec = codec;
        this.mapper = mapper;
        String description = "对当前项目中已保存的镜头或资产图片项生成单字段文本草稿。IMAGE_PROMPT 或 IMAGE_NEGATIVE_PROMPT 需要 assetId 和 visualId，"
                + "镜头字段需要 shotId。chapterId 可选。使用 get_project_task 读取草稿。此工具只生成文本。";
        var schema = CapabilityContractSupport.readOnlyDescriptor(mapper, CapabilityName.START_PROMPT_DRAFT, description, SCHEMA, 1);
        descriptor = new CapabilityDescriptor(schema.name(), description, schema.inputSchema(), schema.schemaSha256(),
                false, false, AgentPermissionPolicy.PROPOSE_CHANGES, 1);
    }

    @Override
    public CapabilityDescriptor descriptor() {
        return descriptor;
    }

    /** 由 Director 服务校验根助手身份和所属项目。 */
    @Override
    public CapabilityResult execute(CapabilityCommand command, AgentRuntimeContext context) {
        var input = codec.validateForTool(command.input(), Input.class);
        var result = tasks.startPromptDraft(input.field(), input.chapterId(), input.assetId(), input.visualId(), input.shotId(), context);
        return new CapabilityResult(mapper.valueToTree(result), new CapabilitySummary("提示词草稿", "草稿任务已受理",
                "生成提示词草稿", new CapabilityTarget(CapabilityTarget.Kind.PROJECT_TASK, result.runId(), null)));
    }

    public record Input(@NotNull Field field, @Positive Long chapterId, @Positive Long assetId,
                        @Positive Long visualId, @Positive Long shotId) {}
}
