package com.manga.service;

import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.changeset.ChangeSetCorruptedException;
import com.manga.common.enums.ProjectAssetKind;
import com.manga.dto.AssetArtGuide;
import com.manga.dto.WorldVisualBible;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.EnumMap;

/**
 * 负责项目级《世界美术圣经》结构化 JSON 的容错反序列化与规范化序列化，避免业务服务直接散落编解码细节。
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class WorldVisualBibleCodec {

    /** 平台统一规范化 JSON 编解码器。 */
    private final ChangeSetCodec codec;

    /**
     * 将数据库中保存的 JSON 文本解析为规范化的 {@link WorldVisualBible}；为空或格式异常时安全返回 {@code null}。
     *
     * @param rawJson 数据库持久化 JSON 字符串
     * @return 解析后的非空世界美术圣经对象，为空时返回 {@code null}
     */
    public WorldVisualBible parseOrNull(String rawJson) {
        if (!StringUtils.hasText(rawJson)) {
            return null;
        }
        try {
            WorldVisualBible parsed = codec.read(rawJson, WorldVisualBible.class);
            if (parsed == null) {
                return null;
            }
            WorldVisualBible normalized = parsed.normalized();
            return normalized.isEmpty() ? null : normalized;
        } catch (ChangeSetCorruptedException exception) {
            log.warn("Failed to parse persisted world visual bible JSON reason={}", exception.getMessage());
            return null;
        }
    }

    /** 文本创作只读取美术指导，参考图由用户在生图时选择。 */
    public WorldVisualBible textOnly(String json) {
        var bible = parseOrNull(json);
        if (bible == null || bible.guides() == null) return bible;
        var guides = new EnumMap<ProjectAssetKind, AssetArtGuide>(ProjectAssetKind.class);
        bible.guides().forEach((kind, guide) -> {
            if (StringUtils.hasText(guide.instruction())) guides.put(kind, new AssetArtGuide(guide.instruction(), null));
        });
        var text = new WorldVisualBible(bible.renderingMedium(), bible.colorScript(), bible.architectureMaterials(),
                bible.natureLandscape(), bible.avoidRules(), guides);
        return text.isEmpty() ? null : text;
    }

    /**
     * 将世界美术圣经规范化后序列化为紧凑 JSON；当全部字段为空时返回 {@code null} 以便清空数据库列。
     *
     * @param bible 待序列化的世界美术圣经
     * @return 规范化 JSON 文本或 {@code null}
     */
    public String writeOrNull(WorldVisualBible bible) {
        if (bible == null) {
            return null;
        }
        WorldVisualBible normalized = bible.normalized();
        if (normalized.isEmpty()) {
            return null;
        }
        return codec.write(normalized);
    }
}
