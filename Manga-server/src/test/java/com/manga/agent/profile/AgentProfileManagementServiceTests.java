package com.manga.agent.profile;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.capability.CapabilityDescriptor;
import com.manga.agent.capability.CapabilityName;
import com.manga.agent.capability.CapabilityRegistry;
import com.manga.agent.collaboration.CollaborationProperties;
import com.manga.agent.domain.AgentPermissionPolicy;
import com.manga.entity.AgentProfileRecord;
import com.manga.entity.AgentProfileVersion;
import com.manga.repository.AgentProfileRepository;
import jakarta.validation.Validator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 验证管理目录汇总返回中文展示名称、能力白名单摘要以及能力元数据。
 */
class AgentProfileManagementServiceTests {

    private AgentProfileRepository repository;
    private AgentProfileDefinitionCodec codec;
    private CapabilityRegistry capabilityRegistry;
    private AgentProfileManagementService service;

    @BeforeEach
    void setUp() {
        repository = mock(AgentProfileRepository.class);
        codec = new AgentProfileDefinitionCodec(new ObjectMapper(), mock(Validator.class));
        capabilityRegistry = mock(CapabilityRegistry.class);
        service = new AgentProfileManagementService(
                repository,
                codec,
                mock(AgentProfileDefinitionValidator.class),
                mock(AgentProfileManagementProperties.class),
                mock(BuiltInAgentProfileSource.class),
                mock(CollaborationProperties.class),
                capabilityRegistry,
                mock(AgentProfileCatalogService.class));
    }

    @Test
    void shouldPopulateChineseDisplayNameAndCapabilitiesInAdminList() {
        AgentProfileRecord directorRecord = new AgentProfileRecord();
        directorRecord.setProfileKey("manga_director");
        directorRecord.setBuiltIn(true);
        directorRecord.setEnabled(true);
        directorRecord.setActiveVersion(2L);
        directorRecord.setLastVersion(2L);
        directorRecord.setRevision(3L);
        directorRecord.setUpdatedAt(LocalDateTime.now());
        directorRecord.setUpdatedBy("user:1");

        AgentProfileRecord draftRecord = new AgentProfileRecord();
        draftRecord.setProfileKey("style_reviewer");
        draftRecord.setBuiltIn(false);
        draftRecord.setEnabled(true);
        draftRecord.setActiveVersion(null);
        draftRecord.setLastVersion(1L);
        draftRecord.setRevision(1L);

        AgentProfileDefinition directorDef = new AgentProfileDefinition(
                1,
                AgentProfileKey.MANGA_DIRECTOR,
                "项目管理助手",
                "协调项目剧本、分镜与媒体生成",
                "system prompt",
                Set.of(CapabilityName.GET_PROJECT_OVERVIEW, CapabilityName.PROPOSE_STORYBOARD_CHANGE),
                AgentPermissionPolicy.PROPOSE_CHANGES,
                12,
                new AgentModelPolicy(AgentModelSelection.USER_SELECTABLE, Set.of(), Set.of()),
                new AgentBudgetLimits(32, 3, 3, 2, 24, 256));
        AgentProfileDefinition draftDef = new AgentProfileDefinition(
                1,
                AgentProfileKey.CONTINUITY_REVIEWER,
                "画风一致性审校",
                "检查镜头间角色与光影一致性",
                "system prompt",
                Set.of(CapabilityName.GET_PROJECT_OVERVIEW),
                AgentPermissionPolicy.READ_ONLY,
                8,
                new AgentModelPolicy(AgentModelSelection.INHERIT_PARENT, Set.of(), Set.of()),
                new AgentBudgetLimits(16, 2, 2, 1, 12, 128));

        AgentProfileVersion directorSnapshot = new AgentProfileVersion();
        directorSnapshot.setProfileKey("manga_director");
        directorSnapshot.setVersionNo(2L);
        directorSnapshot.setDefinitionJson(codec.write(directorDef));

        AgentProfileVersion draftSnapshot = new AgentProfileVersion();
        draftSnapshot.setProfileKey("style_reviewer");
        draftSnapshot.setVersionNo(1L);
        draftSnapshot.setDefinitionJson(codec.write(draftDef));

        when(repository.profiles(anyInt())).thenReturn(List.of(directorRecord, draftRecord));
        when(repository.latestVersions(anyInt())).thenReturn(List.of(directorSnapshot, draftSnapshot));

        List<AgentProfileApi.Summary> summaries = service.list();

        assertThat(summaries).hasSize(2);
        assertThat(summaries.get(0).displayName()).isEqualTo("项目管理助手");
        assertThat(summaries.get(0).role()).isEqualTo(AgentProfileKey.MANGA_DIRECTOR);
        assertThat(summaries.get(0).capabilities())
                .containsExactlyInAnyOrder(CapabilityName.GET_PROJECT_OVERVIEW, CapabilityName.PROPOSE_STORYBOARD_CHANGE);
        assertThat(summaries.get(1).displayName()).isEqualTo("画风一致性审校");
        assertThat(summaries.get(1).role()).isEqualTo(AgentProfileKey.CONTINUITY_REVIEWER);
        assertThat(summaries.get(1).capabilities()).containsExactly(CapabilityName.GET_PROJECT_OVERVIEW);
    }

    @Test
    void shouldExposeReadOnlyConcurrencyAndVersionOnCapabilityOptions() {
        CapabilityDescriptor descriptor = new CapabilityDescriptor(
                CapabilityName.PROPOSE_STORYBOARD_CHANGE,
                "保存批量分镜草稿提案",
                new ObjectMapper().createObjectNode(),
                "abcdef1234567890",
                false,
                false,
                AgentPermissionPolicy.PROPOSE_CHANGES,
                2L);
        when(capabilityRegistry.descriptors(any())).thenReturn(List.of(descriptor));

        List<AgentProfileApi.CapabilityOption> options = service.capabilities();

        assertThat(options).hasSize(1);
        AgentProfileApi.CapabilityOption option = options.getFirst();
        assertThat(option.name()).isEqualTo(CapabilityName.PROPOSE_STORYBOARD_CHANGE);
        assertThat(option.readOnly()).isFalse();
        assertThat(option.concurrencySafe()).isFalse();
        assertThat(option.implementationVersion()).isEqualTo(2L);
    }
}
