package com.manga.agent.api;

import com.manga.agent.domain.AgentPermissionPolicy;
import com.manga.agent.domain.CreativeOperationType;
import com.manga.agent.domain.CreativeResourceType;
import com.manga.agent.domain.CreativeRunTriggerSource;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 验证会话和手动创建 Run 的 Bean Validation 与跨字段约束。
 */
class CreateCreativeRunRequestValidationTests {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    void shouldAcceptConversationRequest() {
        CreateCreativeRunRequest request = new CreateCreativeRunRequest(
                "request-chat", CreativeRunTriggerSource.CONVERSATION, CreativeOperationType.ASSISTANT_CHAT,
                null, 101L, null, AgentPermissionPolicy.READ_ONLY, "分析项目节奏");

        assertThat(validator.validate(request)).isEmpty();
    }

    @Test
    void shouldAcceptManualChapterAssetsRequest() {
        CreateCreativeRunRequest request = new CreateCreativeRunRequest(
                "request-assets", CreativeRunTriggerSource.MANUAL,
                CreativeOperationType.EXTRACT_CHAPTER_ASSETS, null, 101L,
                new CreativeTargetRequest(CreativeResourceType.CHAPTER, 202L),
                AgentPermissionPolicy.AUTOMATION, "识别本章资产");

        assertThat(validator.validate(request)).isEmpty();
    }

    @Test
    void shouldAcceptManualAssetImageRequest() {
        CreateCreativeRunRequest request = new CreateCreativeRunRequest(
                "request-asset-image", CreativeRunTriggerSource.MANUAL,
                CreativeOperationType.GENERATE_ASSET_IMAGE, null, 101L,
                new CreativeTargetRequest(CreativeResourceType.ASSET_VISUAL, 303L),
                AgentPermissionPolicy.PROPOSE_CHANGES, "生成资产图片");

        assertThat(validator.validate(request)).isEmpty();
    }

    @Test
    void shouldRejectManualRequestWithoutTarget() {
        CreateCreativeRunRequest request = new CreateCreativeRunRequest(
                "request-assets", CreativeRunTriggerSource.MANUAL,
                CreativeOperationType.EXTRACT_CHAPTER_ASSETS, null, 101L, null,
                AgentPermissionPolicy.AUTOMATION, "识别本章资产");

        Set<ConstraintViolation<CreateCreativeRunRequest>> violations = validator.validate(request);

        assertThat(violations).extracting(ConstraintViolation::getPropertyPath)
                .extracting(Object::toString)
                .contains("scopeValid");
    }

    @Test
    void shouldRejectConversationRequestWithManualTarget() {
        CreateCreativeRunRequest request = new CreateCreativeRunRequest(
                "request-chat", CreativeRunTriggerSource.CONVERSATION, CreativeOperationType.ASSISTANT_CHAT,
                null, 101L, new CreativeTargetRequest(CreativeResourceType.CHAPTER, 202L),
                AgentPermissionPolicy.READ_ONLY, "分析项目节奏");

        assertThat(validator.validate(request)).isNotEmpty();
    }

    @Test
    void autoApplyRequiresProjectAndWritePermission() {
        var unbound = new CreateCreativeRunRequest("auto-unbound", CreativeRunTriggerSource.CONVERSATION,
                CreativeOperationType.ASSISTANT_CHAT, null, null, null, AgentPermissionPolicy.PROPOSE_CHANGES,
                "修改章节", null, true, false);
        var readOnly = new CreateCreativeRunRequest("auto-read-only", CreativeRunTriggerSource.CONVERSATION,
                CreativeOperationType.ASSISTANT_CHAT, null, 101L, null, AgentPermissionPolicy.READ_ONLY,
                "修改章节", null, true, false);
        assertThat(validator.validate(unbound)).isNotEmpty();
        assertThat(validator.validate(readOnly)).isNotEmpty();
    }
}
