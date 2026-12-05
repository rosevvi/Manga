package com.manga.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.capability.CapabilityRegistry;
import com.manga.agent.capability.CapabilitySchemaManagementService;
import com.manga.agent.capability.GetProjectOverviewCapability;
import com.manga.agent.capability.InMemoryCapabilitySchemaStore;
import com.manga.common.enums.UserRole;
import com.manga.common.exception.GlobalExceptionHandler;
import com.manga.common.security.AuthenticatedUser;
import com.manga.repository.ProjectRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 验证管理员权限与 Schema 发布的 HTTP 版本条件。 */
@SpringJUnitWebConfig(AdminAgentCapabilitySchemaWebConfiguration.class)
class AdminAgentCapabilitySchemaControllerTests {

    private static final String PATH = "/api/v1/admin/agent-capabilities/get_project_overview/schema";
    private static final String UPDATE = """
            {"type":"object","properties":{},"additionalProperties":false,"title":"项目概览"}
            """;

    @Autowired
    private WebApplicationContext context;

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void adminCanPublishWithCurrentEtagAndStaleEditIsRejected() throws Exception {
        authenticate(UserRole.ADMIN);
        var mvc = MockMvcBuilders.webAppContextSetup(context).build();
        String before = mvc.perform(get(PATH)).andExpect(status().isOk())
                .andReturn().getResponse().getHeader(HttpHeaders.ETAG);
        assertThat(before).matches("\"[0-9a-f]{64}\"");

        mvc.perform(put(PATH).contentType(MediaType.APPLICATION_JSON).content(UPDATE))
                .andExpect(status().isPreconditionRequired());
        String after = mvc.perform(put(PATH).header(HttpHeaders.IF_MATCH, before)
                        .contentType(MediaType.APPLICATION_JSON).content(UPDATE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.inputSchema.title").value("项目概览"))
                .andReturn().getResponse().getHeader(HttpHeaders.ETAG);
        assertThat(after).isNotEqualTo(before);

        mvc.perform(put(PATH).header(HttpHeaders.IF_MATCH, before)
                        .contentType(MediaType.APPLICATION_JSON).content(UPDATE))
                .andExpect(status().isPreconditionFailed());
    }

    @Test
    void ordinaryUserCannotPublishSchema() throws Exception {
        authenticate(UserRole.USER);
        MockMvcBuilders.webAppContextSetup(context).build()
                .perform(put(PATH).contentType(MediaType.APPLICATION_JSON).content(UPDATE))
                .andExpect(status().isForbidden());
    }

    private void authenticate(UserRole role) {
        var principal = new AuthenticatedUser(1L, "schema-user", "Schema User", false, List.of(role.name()));
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null,
                        List.of(new SimpleGrantedAuthority(role.authority()))));
    }
}

/** 单独加载控制器和方法鉴权，不依赖应用数据库。 */
@TestConfiguration(proxyBeanMethods = false)
@EnableWebMvc
@EnableMethodSecurity
@Import({AdminAgentCapabilitySchemaController.class, GlobalExceptionHandler.class})
class AdminAgentCapabilitySchemaWebConfiguration {

    @Bean
    CapabilitySchemaManagementService management() {
        var mapper = new ObjectMapper();
        var capability = new GetProjectOverviewCapability(mock(ProjectRepository.class), mapper);
        var registry = new CapabilityRegistry(List.of(capability), new InMemoryCapabilitySchemaStore(), mapper);
        return new CapabilitySchemaManagementService(registry);
    }
}
