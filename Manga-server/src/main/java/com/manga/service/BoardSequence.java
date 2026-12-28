package com.manga.service;

import com.manga.dto.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static com.manga.common.exception.BusinessException.conflict;

/** 顺序由制作稿决定。前段结尾改变时，后段需按新的动作和持物状态接戏。 */
final class BoardSequence {
    private final List<BoardBeat> beats;
    private final Map<String, BoardScene> scenes = new LinkedHashMap<>();
    private final Map<String, DirectorScript> scripts = new LinkedHashMap<>();

    BoardSequence(StoryboardPlan plan, List<DirectorScript> published) {
        beats = plan.scenes().stream().flatMap(scene -> scene.beats().stream()).toList();
        for (var scene : plan.scenes()) {
            for (var beat : scene.beats()) scenes.put(beat.id(), scene);
        }
        for (var script : published) scripts.put(script.beatId(), script);
    }

    BoardScene scene(String id) {
        return scenes.get(id);
    }

    BoardBeat beat(String id) {
        return beats.stream().filter(item -> item.id().equals(id)).findFirst()
                .orElseThrow(() -> conflict("未找到本章剧情段"));
    }

    DirectorScript previous(BoardBeat beat) {
        int index = beats.indexOf(beat);
        return index == 0 ? null : scripts.get(beats.get(index - 1).id());
    }

    List<DirectorScript> published() {
        return beats.stream().map(beat -> scripts.get(beat.id())).filter(Objects::nonNull).toList();
    }

    BoardJob direction(long storyVersion, DirectionRequest request) {
        var targets = request.beatId() == null
                ? beats.stream().dropWhile(item -> scripts.containsKey(item.id())).toList()
                : List.of(beat(request.beatId()));
        if (targets.isEmpty()) throw conflict("整章导演脚本已完成，可选择单段重做");
        var references = new LinkedHashMap<String, List<Long>>();
        for (var target : targets) {
            if (request.maxSeconds() != null && target.durationSeconds() > request.maxSeconds())
                throw conflict("《" + target.title() + "》超过目标时长上限，请先调整分镜");
            var ids = request.references() == null ? null : request.references().get(target.id());
            if (ids == null || ids.isEmpty()) continue;
            if (request.referenceLimit() != null && ids.size() > request.referenceLimit())
                throw conflict("《" + target.title() + "》超过参考图上限");
            references.put(target.id(), ids);
        }
        return new BoardJob(storyVersion, request.feedback(), targets.stream().map(BoardBeat::id).toList(), references);
    }

    DirectorScript edit(DirectorScript edit) {
        var current = scripts.get(edit.beatId());
        if (current == null) throw conflict("请先为该段生成导演脚本");
        return new DirectorScript(current.beatId(), current.durationSeconds(), current.artifactIds(), edit.script(), edit.endState());
    }

    void publish(DirectorScript script) {
        var old = scripts.put(script.beatId(), script);
        if (old == null || !old.endState().equals(script.endState())) {
            discardFrom(beats.indexOf(beat(script.beatId())) + 1);
        }
    }

    void revise(StoryboardPlan plan) {
        var updated = plan.scenes().stream().flatMap(scene -> scene.beats().stream()).toList();
        if (!beats.stream().map(BoardBeat::id).toList().equals(updated.stream().map(BoardBeat::id).toList()))
            throw conflict("剧情段顺序已变更，请重新规划");
        for (int i = 0; i < beats.size(); i++) {
            if (!beats.get(i).equals(updated.get(i))) {
                discardFrom(i);
                break;
            }
        }
    }

    private void discardFrom(int first) {
        for (int i = first; i < beats.size(); i++) scripts.remove(beats.get(i).id());
    }
}
