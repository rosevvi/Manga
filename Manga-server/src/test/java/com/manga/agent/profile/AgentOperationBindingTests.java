package com.manga.agent.profile;

import com.manga.agent.domain.CreativeOperationType;
import com.manga.agent.domain.CreativeResourceType;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 验证业务操作到 Agent Profile 的显式路由契约。
 */
class AgentOperationBindingTests {

    @Test
    void shouldRouteProjectOperationsToBuiltInAgents() {
        AgentOperationBinding binding = AgentOperationBinding.find(CreativeOperationType.EXTRACT_CHAPTER_ASSETS)
                .orElseThrow();

        assertThat(binding.profileKey()).isEqualTo(AgentProfileKey.CHAPTER_ASSET_EXTRACTOR);
        assertThat(binding.targetType()).isEqualTo(CreativeResourceType.CHAPTER);
        assertThat(AgentOperationBinding.find(CreativeOperationType.ASSISTANT_CHAT).orElseThrow().profileKey())
                .isEqualTo(AgentProfileKey.MANGA_DIRECTOR);
        AgentOperationBinding draft = AgentOperationBinding.find(CreativeOperationType.GENERATE_PROMPT_DRAFT)
                .orElseThrow();
        assertThat(draft.profileKey()).isEqualTo(AgentProfileKey.PROMPT_DESIGNER);
        assertThat(draft.targetType()).isEqualTo(CreativeResourceType.PROJECT);

        AgentOperationBinding concept = AgentOperationBinding.find(CreativeOperationType.ENHANCE_ASSET_CONCEPT)
                .orElseThrow();
        assertThat(concept.profileKey()).isEqualTo(AgentProfileKey.ASSET_CONCEPT_DESIGNER);
        assertThat(concept.targetType()).isEqualTo(CreativeResourceType.PROJECT);
    }
}
