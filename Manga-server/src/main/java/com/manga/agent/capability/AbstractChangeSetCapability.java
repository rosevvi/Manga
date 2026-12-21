package com.manga.agent.capability;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.changeset.ChangeSetKind;
import com.manga.agent.changeset.ChangeSetProposalService;
import com.manga.agent.domain.AgentPermissionPolicy;
import com.manga.agent.harness.ToolInputValidationException;

import java.util.List;
import java.util.function.Consumer;

/** 提案工具共有适配；工具本身没有批准或业务应用能力。 */
abstract class AbstractChangeSetCapability implements MangaAgentCapability {
    private static final long INITIAL_VERSION = 1;
    private static final String LEGACY_FIELD_UNSUPPORTED = "当前工具版本不支持该字段";
    private static final String LEGACY_FIELD_TOO_LONG = "当前工具版本的字段长度上限为 %d";
    private static final String LEGACY_FIELD_EXCEEDS_MAX = "当前工具版本的字段数值上限为 %d";
    private final ChangeSetProposalService service;
    private final ObjectMapper mapper;
    private final ChangeSetKind kind;
    private final CapabilityDescriptor descriptor;

    /** 固定提案业务类型及模型可见 Schema。 */
    protected AbstractChangeSetCapability(ChangeSetProposalService service, ObjectMapper mapper, ChangeSetKind kind,
            CapabilityName name, String description) {
        this(service, mapper, kind, name, description, INITIAL_VERSION);
    }

    /** 固定受理提案的当前工具契约和实现版本。 */
    protected AbstractChangeSetCapability(ChangeSetProposalService service, ObjectMapper mapper, ChangeSetKind kind,
            CapabilityName name, String description, long version) {
        this.service = service;
        this.mapper = mapper;
        this.kind = kind;
        descriptor = proposalDescriptor(name, description, version);
    }

    /** 用历史 Schema 公开工具，并在提交提案前执行旧版入参约束。 */
    protected final MangaAgentCapability initialVersion(Consumer<JsonNode> validate) {
        return legacyVersion(INITIAL_VERSION, validate);
    }

    /** 绑定指定版本的历史 Schema 与对应入参校验。 */
    protected final MangaAgentCapability legacyVersion(long version, Consumer<JsonNode> validate) {
        CapabilityDescriptor legacy = proposalDescriptor(descriptor.name(), descriptor.description(), version);
        return new VersionedAgentCapability(legacy, (command, context) -> {
            validate.accept(command.input());
            return execute(command, context);
        });
    }

    /** 为受审批约束的提案工具计算精确契约。 */
    private CapabilityDescriptor proposalDescriptor(CapabilityName name, String description, long version) {
        CapabilityDescriptor base =
                CapabilityContractSupport.readOnlyResourceDescriptor(mapper, name, description, version);
        return base.withPolicy(false, false, AgentPermissionPolicy.PROPOSE_CHANGES);
    }

    /** 标记历史契约中尚未引入的字段。 */
    protected static ToolInputValidationException unsupportedLegacyField(String path) {
        return new ToolInputValidationException(List.of(
                new ToolInputValidationException.FieldIssue(path, LEGACY_FIELD_UNSUPPORTED)));
    }

    /** 校验历史契约中后来被放宽的文本长度。 */
    protected static void requireLegacyLength(JsonNode value, String path, int maxLength) {
        if (value.isTextual() && value.textValue().length() > maxLength) {
            throw new ToolInputValidationException(List.of(
                    new ToolInputValidationException.FieldIssue(path, LEGACY_FIELD_TOO_LONG.formatted(maxLength))));
        }
    }

    /** 校验历史契约中后来被放宽的整数数值上限。 */
    protected static void requireLegacyMaximum(JsonNode value, String path, int maxValue) {
        if (value.isNumber() && value.intValue() > maxValue) {
            throw new ToolInputValidationException(List.of(
                    new ToolInputValidationException.FieldIssue(path, LEGACY_FIELD_EXCEEDS_MAX.formatted(maxValue))));
        }
    }

    /** 返回需提案权限且不可并发的工具契约。 */
    @Override
    public CapabilityDescriptor descriptor() { return descriptor; }

    /** 仅保存草稿引用，执行器负责关闭模型调用后开放审批。 */
    @Override
    public CapabilityResult execute(CapabilityCommand command, AgentRuntimeContext context) {
        return new CapabilityResult(mapper.valueToTree(service.propose(kind, command.input(), context)));
    }
}
