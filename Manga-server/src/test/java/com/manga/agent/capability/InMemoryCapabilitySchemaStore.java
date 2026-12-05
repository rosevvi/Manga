package com.manga.agent.capability;

import com.manga.agent.blueprint.CapabilityManifest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Primary;

import java.util.HashMap;
import java.util.Map;

/** 在不依赖外部 Redis 的应用测试中保存发布指针和冻结快照。 */
@Primary
@TestConfiguration(proxyBeanMethods = false)
public class InMemoryCapabilitySchemaStore implements CapabilitySchemaStore {

    private final Map<CapabilityManifest, String> snapshots = new HashMap<>();
    private final Map<CapabilityManifest, String> active = new HashMap<>();

    @Override
    public synchronized void initialize(CapabilityManifest manifest, String schema, boolean current) {
        snapshots.putIfAbsent(manifest, schema);
        if (current) {
            active.putIfAbsent(manifest.withSchemaSha256(null), manifest.schemaSha256());
        }
    }

    @Override
    public synchronized String activeFingerprint(CapabilityManifest implementation) {
        return active.get(implementation.withSchemaSha256(null));
    }

    @Override
    public synchronized String read(CapabilityManifest manifest) {
        return snapshots.get(manifest);
    }

    @Override
    public synchronized boolean publish(CapabilityManifest manifest, String schema, String expectedFingerprint) {
        if (!expectedFingerprint.equals(activeFingerprint(manifest))) {
            return false;
        }
        snapshots.putIfAbsent(manifest, schema);
        active.put(manifest.withSchemaSha256(null), manifest.schemaSha256());
        return true;
    }
}
