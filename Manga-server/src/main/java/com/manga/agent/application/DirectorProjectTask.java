package com.manga.agent.application;

import com.manga.agent.domain.AgentPermissionPolicy;
import com.manga.agent.domain.CreativeOperationType;
import com.manga.agent.domain.CreativeResourceType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Positive;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** 对话可调度的项目任务及其可信资源类型和执行权限。 */
public record DirectorProjectTask(
        /** 调用现有任务的业务类型。 */ @NotNull Operation operationType,
        /** 目标主键，项目和用户由助手运行提供。 */ @NotNull @Positive Long resourceId
) {

    /** 映射专用运行的资源范围，工具调用方无法自行选择执行权限。 */
    @RequiredArgsConstructor
    @Getter
    public enum Operation {
        EXTRACT_CHAPTER_ASSETS(CreativeResourceType.CHAPTER, AgentPermissionPolicy.AUTOMATION, "识别并登记本章的角色、场景和道具"),
        GENERATE_ASSET_IMAGE(CreativeResourceType.ASSET_VISUAL, AgentPermissionPolicy.PROPOSE_CHANGES, "按图片项已保存的设置生成资产图片");

        private final CreativeResourceType targetType;
        private final AgentPermissionPolicy permission;
        private final String label;

        /** 业务执行复用现有手动运行契约。 */
        public CreativeOperationType runtimeType() {
            return CreativeOperationType.valueOf(name());
        }

        /** 资产识别专用运行会直接登记结果，因此由对话先确认启动。 */
        public boolean requiresLaunchApproval() {
            return this == EXTRACT_CHAPTER_ASSETS;
        }
    }

    /** 查询和取消任务时使用的运行标识。 */
    public record Reference(@NotBlank @Size(max = 36) String runId) { }
}
