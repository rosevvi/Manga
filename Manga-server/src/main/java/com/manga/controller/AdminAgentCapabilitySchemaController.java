package com.manga.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.manga.agent.capability.CapabilitySchemaManagementService;
import com.manga.agent.capability.CapabilitySchemaResponse;
import com.manga.common.api.ApiResponse;
import com.manga.common.constant.OpenApiConstants;
import com.manga.common.constant.SecurityExpressionConstants;
import com.manga.common.security.SecurityUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 管理已注册 Agent 工具可热发布的参数 Schema。 */
@RestController
@RequiredArgsConstructor
@Slf4j
@RequestMapping("/api/v1/admin/agent-capabilities")
@PreAuthorize(SecurityExpressionConstants.HAS_ADMIN_ROLE)
@SecurityRequirement(name = OpenApiConstants.BEARER_AUTH_SCHEME)
public class AdminAgentCapabilitySchemaController {

    private final CapabilitySchemaManagementService schemas;

    /** 获取当前发布的参数契约。 */
    @GetMapping("/{name}/schema")
    @Operation(summary = "获取当前工具 Schema")
    public ResponseEntity<ApiResponse<CapabilitySchemaResponse>> current(@PathVariable String name) {
        return schemaResponse(schemas.current(name));
    }

    /** 使用请求体中的 JSON Schema 发布新快照。 */
    @PutMapping("/{name}/schema")
    @Operation(summary = "发布工具 Schema",
            description = "If-Match 使用查询接口返回的 ETag。参数约束可热发布，字段说明随应用发布。")
    public ResponseEntity<ApiResponse<CapabilitySchemaResponse>> publish(@PathVariable String name,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch, @RequestBody JsonNode schema) {
        long adminId = SecurityUtils.requireCurrentUserId();
        CapabilitySchemaResponse published = schemas.publish(name, schema, ifMatch);
        log.info("Admin published tool schema adminId={} capability={} fingerprint={}",
                adminId, name, published.manifest().schemaSha256());
        return schemaResponse(published);
    }

    private ResponseEntity<ApiResponse<CapabilitySchemaResponse>> schemaResponse(CapabilitySchemaResponse schema) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).eTag(schema.manifest().schemaSha256())
                .body(ApiResponse.success(schema));
    }
}
