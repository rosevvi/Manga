package com.manga.agent.capability;

import com.fasterxml.jackson.databind.JsonNode;
import com.manga.agent.blueprint.CapabilityManifest;
import com.manga.agent.domain.CreativeRuntimeMessages;
import com.manga.common.enums.CommonResponseCode;
import com.manga.common.exception.BusinessException;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.regex.Pattern;

/** 查询和发布模型参数契约，权限与执行行为由原工具实现提供。 */
@Service
@RequiredArgsConstructor
public class CapabilitySchemaManagementService {

    private static final Schema META_SCHEMA = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_7)
            .getSchema(SchemaLocation.of("http://json-schema.org/draft-07/schema#"));
    private static final Pattern SCHEMA_ETAG = Pattern.compile("\"([0-9a-f]{64})\"");

    private final CapabilityRegistry registry;

    /** 返回当前发布的 Schema，供管理员编辑与复核。 */
    public CapabilitySchemaResponse current(String code) {
        try {
            CapabilityDescriptor descriptor = registry.require(resolveName(code)).descriptor();
            return new CapabilitySchemaResponse(CapabilityManifest.fromDescriptor(descriptor), descriptor.inputSchema());
        } catch (DataAccessException failure) {
            throw unavailable();
        }
    }

    /** 校验对象型工具入参契约，发布后由新任务读取。 */
    public CapabilitySchemaResponse publish(String code, JsonNode schema, String ifMatch) {
        CapabilityName name = resolveName(code);
        String expectedFingerprint = expectedFingerprint(ifMatch);
        if (schema == null || !schema.isObject() || !"object".equals(schema.path("type").asText())
                || !META_SCHEMA.validate(schema).isEmpty()) {
            throw new BusinessException(CommonResponseCode.VALIDATION_ERROR,
                    CreativeRuntimeMessages.CAPABILITY_SCHEMA_INVALID, HttpStatus.BAD_REQUEST);
        }
        JsonNode contract = CapabilitySchemaDescriptions.contract(schema);
        if (!CapabilitySchemaCompatibility.supports(registry.bundledSchema(name), contract)) {
            throw new BusinessException(CommonResponseCode.VALIDATION_ERROR,
                    CreativeRuntimeMessages.CAPABILITY_SCHEMA_INCOMPATIBLE, HttpStatus.BAD_REQUEST);
        }
        try {
            CapabilityManifest published = registry.publishSchema(name, contract, expectedFingerprint);
            if (published == null) {
                throw new BusinessException(CommonResponseCode.VALIDATION_ERROR,
                        CreativeRuntimeMessages.CAPABILITY_SCHEMA_VERSION_CHANGED, HttpStatus.PRECONDITION_FAILED);
            }
            return new CapabilitySchemaResponse(published, registry.describeSchema(name, contract));
        } catch (DataAccessException failure) {
            throw unavailable();
        }
    }

    private String expectedFingerprint(String ifMatch) {
        if (ifMatch == null || ifMatch.isBlank()) {
            throw new BusinessException(CommonResponseCode.VALIDATION_ERROR,
                    CreativeRuntimeMessages.CAPABILITY_SCHEMA_VERSION_REQUIRED, HttpStatus.PRECONDITION_REQUIRED);
        }
        var matcher = SCHEMA_ETAG.matcher(ifMatch.trim());
        if (!matcher.matches()) {
            throw new BusinessException(CommonResponseCode.VALIDATION_ERROR,
                    CreativeRuntimeMessages.CAPABILITY_SCHEMA_VERSION_REQUIRED, HttpStatus.BAD_REQUEST);
        }
        return matcher.group(1);
    }

    private BusinessException unavailable() {
        return new BusinessException(CommonResponseCode.INTERNAL_ERROR,
                CreativeRuntimeMessages.CAPABILITY_SCHEMA_STORE_UNAVAILABLE, HttpStatus.SERVICE_UNAVAILABLE);
    }

    private CapabilityName resolveName(String code) {
        try {
            return CapabilityName.fromCode(code);
        } catch (IllegalArgumentException failure) {
            throw new BusinessException(CommonResponseCode.VALIDATION_ERROR, failure.getMessage(), HttpStatus.NOT_FOUND);
        }
    }
}
