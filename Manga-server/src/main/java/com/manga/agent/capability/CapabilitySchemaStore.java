package com.manga.agent.capability;

import com.manga.agent.blueprint.CapabilityManifest;

/** 保存已发布的工具 Schema，以及当前 Java 实现选用的指纹。 */
public interface CapabilitySchemaStore {

    /** 登记随包 Schema，启动时保留已经发布的指纹。 */
    void initialize(CapabilityManifest manifest, String schema, boolean active);

    /** 获取对应 Java 实现当前发布的 Schema 指纹。 */
    String activeFingerprint(CapabilityManifest implementation);

    /** 获取冻结指纹对应的 Schema。 */
    String read(CapabilityManifest manifest);

    /** 当前指纹匹配时，同时写入 Schema 快照和发布指纹。 */
    boolean publish(CapabilityManifest manifest, String schema, String expectedFingerprint);
}
