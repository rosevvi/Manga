package com.manga.agent.capability;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.changeset.ChangeSetKind;
import com.manga.agent.generation.GenerationConstants;
import com.manga.agent.generation.GenerationError;
import com.manga.agent.generation.GenerationJobQueryService;
import com.manga.agent.generation.GenerationJobStatus;
import com.manga.agent.generation.GenerationJobView;
import com.manga.agent.generation.GenerationProviderKey;
import com.manga.agent.harness.ToolInputValidationException;
import com.manga.common.enums.AiModelType;
import com.manga.common.exception.BusinessException;
import com.manga.repository.ProjectRepository;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;

/** 读取当前项目生成作业的真实状态和平台已保存的产物标识。 */
@Component
public class ListGenerationJobsCapability extends AbstractProjectReadCapability {
    private static final int JOB_ID_MAX_LENGTH = 36;
    private static final String SCHEMA = """
            {"type":"object","additionalProperties":false,"properties":{
              "jobId":{"type":"string","minLength":1,"maxLength":%d},
              "beforeId":{"type":"integer","minimum":1},"shotId":{"type":"integer","minimum":1},
              "mediaType":{"type":"string","enum":["IMAGE","VIDEO"]}}}
            """.formatted(JOB_ID_MAX_LENGTH);

    private final GenerationJobQueryService jobs;
    private final ChangeSetCodec codec;
    private final CapabilityDescriptor descriptor;

    /** 与生成作业界面复用用户和项目过滤规则。 */
    public ListGenerationJobsCapability(ProjectRepository projects, ObjectMapper mapper,
            GenerationJobQueryService jobs, ChangeSetCodec codec) {
        super(projects, mapper);
        this.jobs = jobs;
        this.codec = codec;
        descriptor = CapabilityContractSupport.readOnlyDescriptor(mapper, CapabilityName.LIST_GENERATION_JOBS,
                "读取当前项目的图片或视频生成作业状态、进度和平台产物 ID。提供 jobId 时只查询指定作业。列表可按 shotId 或 mediaType 筛选，nextBeforeId 非空时继续分页。",
                SCHEMA, 1);
    }

    @Override
    public CapabilityDescriptor descriptor() {
        return descriptor;
    }

    /** 限定作业归属，并裁去临时预览签名、人工说明和处理过程。 */
    @Override
    public CapabilityResult execute(CapabilityCommand command, AgentRuntimeContext context) {
        Query query = codec.validateForTool(command.input(), Query.class);
        if (query.mediaType() == AiModelType.TEXT) {
            throw new ToolInputValidationException(List.of(new ToolInputValidationException.FieldIssue(
                    "mediaType", "仅支持 IMAGE 或 VIDEO")));
        }
        long projectId = requireAccessibleProject(context).getId();
        if (query.jobId() != null) {
            GenerationJobView job = jobs.find(context.userId(), query.jobId());
            if (!Objects.equals(job.projectId(), projectId)) {
                throw new BusinessException(GenerationError.NOT_FOUND);
            }
            return result(new Page(List.of(Job.from(job)), null),
                    new CapabilitySummary("生成作业 " + job.jobId(), job.status().name()));
        }

        List<GenerationJobView> visible = jobs.list(context.userId(), projectId, null, null,
                query.beforeId(), query.shotId(), query.mediaType());
        Long next = visible.size() == GenerationConstants.PAGE_SIZE ? visible.getLast().id() : null;
        List<Job> items = visible.stream().map(Job::from).toList();
        return result(new Page(items, next), new CapabilitySummary("当前项目", items.size() + " 项生成任务"));
    }

    private record Query(@Size(max = JOB_ID_MAX_LENGTH) @Pattern(regexp = "\\S+") String jobId,
            @Positive Long beforeId, @Positive Long shotId, AiModelType mediaType) { }

    /** 当前页和下一页的稳定游标。 */
    private record Page(List<Job> items, Long nextBeforeId) { }

    /** 为助手保留检查状态及定位产物所需的稳定字段。 */
    private record Job(String jobId, String runId, Long shotId, GenerationProviderKey provider, ChangeSetKind mediaKind,
            GenerationJobStatus status, Integer progress, boolean cancelRequested, String errorCode,
            String errorMessage, Long artifactId) {
        private static Job from(GenerationJobView job) {
            return new Job(job.jobId(), job.runId(), job.shotId(), job.provider(), job.mediaKind(), job.status(),
                    job.progress(), job.cancelRequested(), job.errorCode(), job.errorMessage(), job.artifactId());
        }
    }
}
