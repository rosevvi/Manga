package com.manga.agent.collaboration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.blueprint.CapabilityManifest;
import com.manga.agent.capability.CapabilityContractSupport;
import com.manga.agent.capability.CapabilityDescriptor;
import com.manga.agent.capability.CapabilityName;
import com.manga.agent.capability.CapabilitySchemaStore;
import com.manga.agent.domain.AgentPermissionPolicy;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/** 提供协作工具定义与发布指纹，供工具注册和 Worker Blueprint 共用。 */
@Component
public final class CollaborationToolContract {
    /** 委派协议同时支持已发布配置身份与临时只读声明的语义版本。 */
    public static final int DELEGATION_VERSION = 3;
    /** 结果协议支持字段约束反馈与修订来源读取校验。 */
    public static final int RESULT_VERSION = 2;
    /** 每次恢复后允许的最大领取次数。 */
    public static final int RETRY_ATTEMPTS = 3;
    /** 系统汇合节点名，不接受模型指定。 */
    public static final String JOIN_NODE_KEY = "all_success_join";
    /** 注入单条结果摘要的最大字符数，完整结果通过工具读取。 */
    public static final int SUMMARY_CHARACTERS = 320;
    /** 摘要最多携带的评审问题数。 */
    public static final int SUMMARY_ISSUES = 2;
    /** 每条评审问题的摘要字符数。 */
    public static final int ISSUE_CHARACTERS = 120;
    /** 摘要最多携带的产物引用数。 */
    public static final int SUMMARY_ARTIFACTS = 4;
    /** 单次恢复注入的协作 JSON 上限，原始用户输入仍由会话上下文策略控制。 */
    public static final int CONTEXT_CHARACTERS = 16000;

    private static final List<CapabilityName> WORKER_TOOLS =
            List.of(CapabilityName.READ_DELEGATED_RESULT, CapabilityName.SUBMIT_CREATIVE_STEP_RESULT);

    private final ObjectMapper mapper;
    private final CapabilitySchemaStore schemas;
    private final Map<CapabilityName, CapabilityDescriptor> descriptors;

    /** 初始化随包定义，供注册和冻结快照时复用。 */
    public CollaborationToolContract(ObjectMapper mapper, CapabilitySchemaStore schemas) {
        this.mapper = mapper;
        this.schemas = schemas;
        descriptors = Map.of(
                CapabilityName.DELEGATE_CREATIVE_PLAN, buildDescriptor(mapper, CapabilityName.DELEGATE_CREATIVE_PLAN),
                CapabilityName.READ_DELEGATED_RESULT, buildDescriptor(mapper, CapabilityName.READ_DELEGATED_RESULT),
                CapabilityName.SUBMIT_CREATIVE_STEP_RESULT, buildDescriptor(mapper, CapabilityName.SUBMIT_CREATIVE_STEP_RESULT));
    }

    /** 返回要注册的协作工具定义。 */
    public CapabilityDescriptor descriptor(CapabilityName name) {
        CapabilityDescriptor descriptor = descriptors.get(name);
        if (descriptor == null) {
            throw new IllegalArgumentException(CollaborationMessages.INVALID_PLAN);
        }
        return descriptor;
    }

    /** 冻结新 Worker 的结果工具版本。发布指针直接从 Schema 存储读取。 */
    public List<CapabilityManifest> workerManifests() {
        return WORKER_TOOLS.stream().map(this::descriptor)
                .map(descriptor -> CapabilityContractSupport.publishedManifest(descriptor, schemas, mapper))
                .toList();
    }

    private static CapabilityDescriptor buildDescriptor(ObjectMapper mapper, CapabilityName name) {
        String description = switch (name) {
            case DELEGATE_CREATIVE_PLAN -> "委派一批持久化 Worker DAG。profile 使用已发布标识，或使用 dynamicAgent 声明临时只读 Worker（二选一）。临时规格必须说明 reason，只能使用父权限内的读取能力，不能指定模型、连接或递归委派。必须且只能有一个角色为 continuity_reviewer 的评审节点，可使用已发布配置或临时声明，其传递依赖必须覆盖其他所有节点。提交后停止本次推理，运行时会释放资源并在汇合后恢复。";
            case SUBMIT_CREATIVE_STEP_RESULT -> "Worker 提交不可变结果并结束。SCRIPT_DRAFT candidate 使用 {chapterId,title,synopsis,rawContent,scenes}；STORYBOARD_DRAFT 使用 {chapterId,shots}，每个 shot 含 title,sceneName,shotType,cameraMovement,durationSeconds,content,dialogue,soundEffect,notes；REVIEW 必须 verdict 与 issues；其余 candidate/verdict 为 null。";
            case READ_DELEGATED_RESULT -> "按 stepId 读取本次 Run 内已完成的结果。Worker 只能读取自己的前置依赖；Director 可读取所有子步骤。";
            default -> throw new IllegalArgumentException(CollaborationMessages.INVALID_PLAN);
        };
        int version = name == CapabilityName.DELEGATE_CREATIVE_PLAN ? DELEGATION_VERSION : RESULT_VERSION;
        CapabilityDescriptor base = CapabilityContractSupport.readOnlyResourceDescriptor(mapper, name, description, version);
        boolean readOnly = name == CapabilityName.READ_DELEGATED_RESULT;
        return base.withPolicy(readOnly, readOnly, AgentPermissionPolicy.READ_ONLY);
    }

}
