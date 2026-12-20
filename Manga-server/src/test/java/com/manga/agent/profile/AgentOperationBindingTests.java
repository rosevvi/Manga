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
    void shouldRouteScriptParseToReadOnlyScriptParser() {
        AgentOperationBinding binding = AgentOperationBinding.find(CreativeOperationType.PARSE_SCRIPT)
                .orElseThrow();

        assertThat(binding.profileKey()).isEqualTo(AgentProfileKey.SCRIPT_PARSER);
        assertThat(binding.targetType()).isEqualTo(CreativeResourceType.SCRIPT);
        assertThat(AgentOperationBinding.find(CreativeOperationType.ASSISTANT_CHAT).orElseThrow().profileKey())
                .isEqualTo(AgentProfileKey.MANGA_DIRECTOR);
        AgentOperationBinding staging = AgentOperationBinding.find(CreativeOperationType.GENERATE_SHOT_STAGING)
                .orElseThrow();
        assertThat(staging.profileKey()).isEqualTo(AgentProfileKey.STAGING_DIRECTOR);
        assertThat(staging.targetType()).isEqualTo(CreativeResourceType.PROJECT);

        AgentOperationBinding concept = AgentOperationBinding.find(CreativeOperationType.ENHANCE_ASSET_CONCEPT)
                .orElseThrow();
        assertThat(concept.profileKey()).isEqualTo(AgentProfileKey.ASSET_CONCEPT_DESIGNER);
        assertThat(concept.targetType()).isEqualTo(CreativeResourceType.PROJECT);
    }
}
