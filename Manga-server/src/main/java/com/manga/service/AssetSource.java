package com.manga.service;

import com.manga.dto.AssetOccurrence;
import com.manga.dto.DetectedOccurrence;
import com.manga.dto.ProductionScript;

import java.util.ArrayList;
import java.util.Objects;

import static com.manga.common.exception.BusinessException.conflict;

/** 模型只负责指认，来源、版本、场次和原文位置以实际制作稿为准。 */
record AssetSource(long revision, Long editionId, ProductionScript script, String raw) {
    AssetOccurrence resolve(long variantId, DetectedOccurrence point) {
        String quote = Objects.toString(point.quote(), "").strip();
        if (script == null) {
            int offset = quote.isEmpty() ? -1 : raw.indexOf(quote);
            if (offset < 0) throw conflict("资产引用未匹配到章节原文，请重新识别");
            return new AssetOccurrence(variantId, null, null, quote, "SOURCE", revision, null,
                    offset, offset + quote.length());
        }

        var matches = new ArrayList<AssetOccurrence>();
        for (var scene : script.scenes()) {
            for (var block : scene.content()) {
                boolean quoted = !quote.isEmpty() && block.text().contains(quote);
                boolean located = scene.id().equals(point.sceneId()) && block.id().equals(point.blockId());
                if (!quoted && !located) continue;
                var source = new AssetOccurrence(variantId, scene.id(), block.id(), quoted ? quote : block.text(),
                        block.origin(), revision, editionId, null, null);
                if (located) return source;
                matches.add(source);
            }
        }
        if (matches.size() == 1) return matches.getFirst();
        var withinScene = matches.stream().filter(match -> match.sceneId().equals(point.sceneId())).toList();
        if (withinScene.size() == 1) return withinScene.getFirst();
        throw conflict("无法唯一定位资产的剧本场次和段落，请重新识别");
    }
}
