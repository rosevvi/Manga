package com.manga.agent.profile;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.capability.CapabilityDescriptor;
import com.manga.agent.capability.CapabilityName;
import com.manga.agent.capability.CapabilityRegistry;
import com.manga.agent.config.CreativeAgentProperties;
import com.manga.agent.domain.AgentPermissionPolicy;
import com.manga.agent.domain.CreativeActor;
import com.manga.agent.domain.SystemActor;
import com.manga.agent.model.AgentModelProviderRegistry;
import com.manga.entity.AgentProfileRecord;
import com.manga.entity.AgentProfileVersion;
import com.manga.repository.AgentProfileRepository;
import jakarta.validation.Validator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.DefaultResourceLoader;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 验证内置提示词升级、管理目录摘要与能力元数据。
 */
class AgentProfileManagementServiceTests {

    private AgentProfileRepository repository;
    private AgentProfileDefinitionCodec codec;
    private CapabilityRegistry capabilityRegistry;
    private BuiltInAgentProfileSource builtIns;
    private AgentProfileManagementService service;

    @BeforeEach
    void setUp() {
        repository = mock(AgentProfileRepository.class);
        codec = new AgentProfileDefinitionCodec(new ObjectMapper(), mock(Validator.class));
        capabilityRegistry = mock(CapabilityRegistry.class);
        builtIns = new BuiltInAgentProfileSource(new CreativeAgentProperties(
                "classpath:agent/profiles/manga-director-system.md", 1, 12, 32768), new DefaultResourceLoader());
        service = new AgentProfileManagementService(
                repository,
                codec,
                new AgentProfileDefinitionValidator(capabilityRegistry, mock(AgentModelProviderRegistry.class), codec),
                mock(AgentProfileManagementProperties.class),
                builtIns,
                capabilityRegistry);
    }

    @Test
    void shouldUpgradeSystemStoryPromptsOnlyOnceAndUsePublishedContentAtRuntime() {
        existingProfiles(SystemActor.CREATIVE_RUNTIME.code());

        service.initializeBuiltIns();
        service.initializeBuiltIns();

        var published = ArgumentCaptor.forClass(AgentProfileVersion.class);
        verify(repository, times(6)).create(published.capture());
        verify(repository, times(6)).update(any(AgentProfileRecord.class));
        verify(repository, times(6)).append(any());
        for (var version : published.getAllValues()) {
            when(repository.lockVersion(version.getProfileKey(), version.getVersionNo())).thenReturn(version);
        }
        var runtime = new DatabaseAgentProfileSource(repository, codec);
        for (var key : AgentProfileKey.values()) {
            if (!key.isStoryAgent()) continue;
            var active = runtime.require(key);
            assertThat(active.version()).isEqualTo(builtIns.require(key).version()).isGreaterThan(1L);
            assertThat(active.systemPrompt()).isEqualTo(builtIns.require(key).systemPrompt());
        }
    }

    @Test
    void shouldLeaveAdministratorManagedPromptsUntouchedEvenWhenBuiltInsAreNewer() {
        existingProfiles(CreativeActor.user(1L));

        service.initializeBuiltIns();

        verify(repository, never()).create(any());
        verify(repository, never()).update(any(AgentProfileRecord.class));
        verify(repository, never()).update(any(AgentProfileVersion.class));
        verify(repository, never()).append(any());
    }

    private void existingProfiles(String updatedBy) {
        for (var key : AgentProfileKey.values()) {
            var profile = new AgentProfileRecord();
            profile.setProfileKey(key.code());
            profile.setBuiltIn(true);
            profile.setEnabled(true);
            profile.setLastVersion(1L);
            profile.setActiveVersion(1L);
            profile.setRevision(1L);
            profile.setUpdatedBy(updatedBy);
            when(repository.lock(key.code())).thenReturn(profile);
        }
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
        draftRecord.setProfileKey("chapter_asset_extractor");
        draftRecord.setBuiltIn(true);
        draftRecord.setEnabled(true);
        draftRecord.setActiveVersion(null);
        draftRecord.setLastVersion(1L);
        draftRecord.setRevision(1L);

        AgentProfileDefinition directorDef = new AgentProfileDefinition(
                1,
                AgentProfileKey.MANGA_DIRECTOR,
                "项目管理助手",
                "协调项目剧本与资产生成",
                "system prompt",
                Set.of(CapabilityName.GET_PROJECT_OVERVIEW, CapabilityName.PROPOSE_SCRIPT_CHANGE),
                AgentPermissionPolicy.PROPOSE_CHANGES,
                12,
                new AgentModelPolicy(AgentModelSelection.USER_SELECTABLE, Set.of(), Set.of()));
        AgentProfileDefinition draftDef = new AgentProfileDefinition(
                1,
                AgentProfileKey.CHAPTER_ASSET_EXTRACTOR,
                "章节资产识别师",
                "识别章节资产",
                "system prompt",
                Set.of(),
                AgentPermissionPolicy.READ_ONLY,
                1,
                new AgentModelPolicy(AgentModelSelection.USER_DEFAULT, Set.of(), Set.of()));

        AgentProfileVersion directorSnapshot = new AgentProfileVersion();
        directorSnapshot.setProfileKey("manga_director");
        directorSnapshot.setVersionNo(2L);
        directorSnapshot.setDefinitionJson(codec.write(directorDef));

        AgentProfileVersion draftSnapshot = new AgentProfileVersion();
        draftSnapshot.setProfileKey("chapter_asset_extractor");
        draftSnapshot.setVersionNo(1L);
        draftSnapshot.setDefinitionJson(codec.write(draftDef));

        when(repository.profiles(anyInt())).thenReturn(List.of(directorRecord, draftRecord));
        when(repository.latestVersions(anyInt())).thenReturn(List.of(directorSnapshot, draftSnapshot));

        List<AgentProfileApi.Summary> summaries = service.list();

        assertThat(summaries).hasSize(2);
        assertThat(summaries.get(0).displayName()).isEqualTo("项目管理助手");
        assertThat(summaries.get(0).role()).isEqualTo(AgentProfileKey.MANGA_DIRECTOR);
        assertThat(summaries.get(0).capabilities())
                .containsExactlyInAnyOrder(CapabilityName.GET_PROJECT_OVERVIEW, CapabilityName.PROPOSE_SCRIPT_CHANGE);
        assertThat(summaries.get(1).displayName()).isEqualTo("章节资产识别师");
        assertThat(summaries.get(1).role()).isEqualTo(AgentProfileKey.CHAPTER_ASSET_EXTRACTOR);
        assertThat(summaries.get(1).capabilities()).isEmpty();
    }

    @Test
    void shouldExposeReadOnlyConcurrencyAndVersionOnCapabilityOptions() {
        CapabilityDescriptor descriptor = new CapabilityDescriptor(
                CapabilityName.PROPOSE_SCRIPT_CHANGE,
                "保存章节草稿提案",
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
        assertThat(option.name()).isEqualTo(CapabilityName.PROPOSE_SCRIPT_CHANGE);
        assertThat(option.readOnly()).isFalse();
        assertThat(option.concurrencySafe()).isFalse();
        assertThat(option.implementationVersion()).isEqualTo(2L);
    }
}
