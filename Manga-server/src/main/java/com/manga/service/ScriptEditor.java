package com.manga.service;

import com.manga.dto.ProductionScript;
import com.manga.dto.ScriptBlock;
import com.manga.dto.ScriptScene;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static com.manga.common.exception.BusinessException.conflict;
import static org.springframework.util.StringUtils.hasText;

/** 由服务端签发场次和内容编号，改稿只能沿用本章现有编号。 */
@Component
public class ScriptEditor {
    private static final Set<String> SPACES = Set.of("PHYSICAL", "ILLUSION", "DREAM", "FLASHBACK", "INNER_SPACE");
    private static final Set<String> TYPES = Set.of("ACTION", "DIALOGUE", "INNER_MONOLOGUE", "VOICEOVER");

    ProductionScript normalize(ProductionScript input, ProductionScript previous, String raw,
                               boolean manual, boolean faithful) {
        if (input == null || !hasText(input.synopsis()) || input.scenes() == null || input.scenes().isEmpty())
            throw conflict("剧本缺少概览或场次");
        var result = new ArrayList<ScriptScene>();
        var used = new HashSet<String>();
        for (var scene : input.scenes()) {
            if (scene == null || !hasText(scene.title()) || !hasText(scene.realityMode())
                    || !SPACES.contains(scene.realityMode()) || scene.content() == null || scene.content().isEmpty())
                throw conflict("场次缺少标题、叙事空间或表演内容");
            var old = previous == null ? null : previous.scenes().stream()
                    .filter(item -> item.id().equals(scene.id())).findFirst().orElse(null);
            String id = id(old == null ? null : old.id(), used);
            var blocks = new ArrayList<ScriptBlock>();
            List<ScriptBlock> before = old == null ? List.of() : old.content();
            for (var line : scene.content()) {
                if (line == null || !hasText(line.text()) || !hasText(line.type()) || !TYPES.contains(line.type()))
                    throw conflict("剧本内容缺少有效动作或台词");
                if (("DIALOGUE".equals(line.type()) || "INNER_MONOLOGUE".equals(line.type())) && !hasText(line.speaker()))
                    throw conflict("对白或内心独白缺少说话人");
                var prior = before.stream().filter(item -> item.id().equals(line.id())).findFirst().orElse(null);
                String blockId = id(prior == null ? null : prior.id(), used);
                boolean quoted = raw.contains(line.text().strip());
                if (faithful && !quoted && !"ACTION".equals(line.type()) && !unchanged(prior, line))
                    throw conflict("忠实模式出现了原文以外的台词，请重新优化");
                String origin = unchanged(prior, line) ? prior.origin() : manual ? "USER" : quoted ? "SOURCE" : "AI";
                blocks.add(new ScriptBlock(blockId, line.type(), line.text().strip(), line.speaker(), line.emotion(), origin));
            }
            result.add(new ScriptScene(id, scene.title(), Objects.toString(scene.location(), ""),
                    Objects.toString(scene.time(), ""), scene.realityMode(), Objects.toString(scene.source(), ""),
                    Objects.toString(scene.addition(), ""), blocks));
        }
        return new ProductionScript(input.synopsis().strip(), result);
    }

    private boolean unchanged(ScriptBlock old, ScriptBlock line) {
        return old != null && old.type().equals(line.type()) && old.text().equals(line.text().strip())
                && Objects.equals(old.speaker(), line.speaker()) && Objects.equals(old.emotion(), line.emotion());
    }

    private String id(String existing, Set<String> used) {
        if (existing == null) return UUID.randomUUID().toString();
        if (!used.add(existing)) throw conflict("场次或内容编号重复，请重新编辑");
        return existing;
    }
}
