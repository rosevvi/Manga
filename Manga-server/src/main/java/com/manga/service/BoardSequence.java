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
        published.forEach(this::index);
    }

    private void index(DirectorScript script) {
        script.beatIds().forEach(id -> scripts.put(id, script));
    }

    List<BoardScene> scenes(List<String> ids) {
        return ids.stream().map(scenes::get).distinct().toList();
    }

    BoardBeat beat(String id) {
        return beats.stream().filter(item -> item.id().equals(id)).findFirst()
                .orElseThrow(() -> conflict("未找到本章剧情段"));
    }

    DirectorScript previous(BoardBeat beat) {
        int index = beats.indexOf(beat);
        if (index == 0) return null;
        String id = beats.get(index - 1).id();
        var previous = scripts.get(id);
        return previous != null && id.equals(previous.beatIds().getLast()) ? previous : null;
    }

    List<DirectorScript> published() {
        return beats.stream().map(beat -> scripts.get(beat.id())).filter(Objects::nonNull).distinct().toList();
    }

    BoardJob direction(long storyVersion, DirectionRequest request) {
        int cursor = beats.indexOf(beat(request.groups().getFirst().beatIds().getFirst()));
        for (var group : request.groups()) {
            String first = group.beatIds().getFirst();
            long seconds = 0;
            for (String id : group.beatIds()) {
                if (cursor >= beats.size() || !beats.get(cursor).id().equals(id))
                    throw conflict("请按剧情顺序选择连续的分镜");
                seconds += beats.get(cursor++).durationSeconds();
            }
            if (request.maxSeconds() != null && seconds > request.maxSeconds())
                throw conflict("《" + beat(first).title() + "》所在组超过单条时长上限，请拆组或调整分镜");
            if (request.referenceLimit() != null && group.artifactIds().size() > request.referenceLimit())
                throw conflict("《" + beat(first).title() + "》所在组超过参考图上限");
        }
        return new BoardJob(storyVersion, request.feedback(), request.groups());
    }

    String title(List<String> ids) {
        String first = beat(ids.getFirst()).title();
        return ids.size() == 1 ? first : first + " 至 " + beat(ids.getLast()).title() + " · " + ids.size() + " 段";
    }

    DirectorScript edit(DirectorScript edit) {
        var current = published().stream().filter(script -> script.beatIds().equals(edit.beatIds())).findFirst()
                .orElseThrow(() -> conflict("请先生成本组导演脚本"));
        return new DirectorScript(current.beatIds(), current.durationSeconds(), current.artifactIds(), edit.script(), edit.endState());
    }

    void publish(DirectorScript script) {
        String first = script.beatIds().getFirst();
        var old = scripts.get(first);
        if (old == null || !old.beatIds().equals(script.beatIds()) || !old.endState().equals(script.endState())) {
            discardFrom(beats.indexOf(beat(first)));
        }
        index(script);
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
        // 修改合并脚本中的任一段时，整条脚本失效。
        for (int i = first; i < beats.size(); i++) {
            var script = scripts.get(beats.get(i).id());
            if (script != null) script.beatIds().forEach(scripts::remove);
        }
    }
}
