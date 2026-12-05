package com.manga.agent.capability;

import com.manga.agent.blueprint.CapabilityManifest;
import com.manga.repository.RedisKeyFactory;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Repository;

import java.util.List;

/** 以工具名和 Java 实现版本划分 Redis Hash，按 Schema 指纹保留历史内容。 */
@Repository
@RequiredArgsConstructor
public class RedisCapabilitySchemaStore implements CapabilitySchemaStore {

    private static final String ACTIVE = "active";
    private static final DefaultRedisScript<Long> PUBLISH = new DefaultRedisScript<>("""
            if redis.call('HGET', KEYS[1], ARGV[1]) ~= ARGV[2] then
                return 0
            end
            redis.call('HSET', KEYS[1], ARGV[3], ARGV[4], ARGV[1], ARGV[3])
            return 1
            """, Long.class);

    private final StringRedisTemplate redis;
    private final RedisKeyFactory keyFactory;

    @Override
    public void initialize(CapabilityManifest manifest, String schema, boolean active) {
        var hashes = redis.<String, String>opsForHash();
        String key = key(manifest);
        hashes.putIfAbsent(key, manifest.schemaSha256(), schema);
        if (active) {
            hashes.putIfAbsent(key, ACTIVE, manifest.schemaSha256());
        }
    }

    @Override
    public String activeFingerprint(CapabilityManifest implementation) {
        return redis.<String, String>opsForHash().get(key(implementation), ACTIVE);
    }

    @Override
    public String read(CapabilityManifest manifest) {
        return redis.<String, String>opsForHash().get(key(manifest), manifest.schemaSha256());
    }

    @Override
    public boolean publish(CapabilityManifest manifest, String schema, String expectedFingerprint) {
        return Long.valueOf(1L).equals(redis.execute(PUBLISH, List.of(key(manifest)), ACTIVE, expectedFingerprint,
                manifest.schemaSha256(), schema));
    }

    private String key(CapabilityManifest manifest) {
        return keyFactory.creativeCapabilitySchema(manifest.name().code(), manifest.implementationVersion());
    }
}
