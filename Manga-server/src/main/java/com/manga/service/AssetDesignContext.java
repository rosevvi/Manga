package com.manga.service;

import com.manga.agent.prompt.ProjectArtStyleResolver;
import com.manga.entity.MangaProject;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/** 章节设定与单图试作使用同一份项目美术信息。 */
@Component
@RequiredArgsConstructor
public class AssetDesignContext {
    private final ProjectArtStyleResolver styles;
    private final WorldVisualBibleCodec world;

    public Map<String, Object> input(MangaProject project) {
        var style = styles.resolve(project);
        var input = new LinkedHashMap<String, Object>();
        input.put("projectName", project.getName());
        input.put("theme", style == null ? null : style.theme());
        input.put("medium", style == null ? null : style.corePromptZh());
        input.put("world", world.textOnly(project.getWorldVisualBibleJson()));
        return input;
    }
}
