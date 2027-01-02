package com.manga.service;

import com.manga.dto.*;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BoardSequenceTests {
    private final BoardBeat a = beat("a", 3);
    private final BoardBeat b = beat("b", 4);
    private final BoardBeat c = beat("c", 5);
    private final StoryboardPlan plan = new StoryboardPlan("夜", List.of(scene(a, b), scene(c)));
    private final DirectorScript pair = new DirectorScript(List.of("a", "b"), 7, List.of(2L), "前两段", "月升");
    private final DirectorScript last = new DirectorScript(List.of("c"), 5, List.of(), "第三段", "清晨");

    @Test
    void combinesOnlyOrderedConsecutiveBeatsIncludingSceneTransitions() {
        var sequence = new BoardSequence(plan, List.of());
        assertThatThrownBy(() -> sequence.direction(1, grouped("a", "c"))).hasMessageContaining("连续");
        assertThatThrownBy(() -> sequence.direction(1, grouped("b", "a"))).hasMessageContaining("连续");
        assertThatThrownBy(() -> sequence.direction(1, grouped("a", "a"))).hasMessageContaining("连续");
        assertThat(sequence.direction(1, grouped("b", "c")).groups()).hasSize(1);
        assertThat(sequence.scenes(List.of("a", "b", "c"))).containsExactlyElementsOf(plan.scenes());
        assertThat(sequence.direction(1, grouped("a", "b")).groups()).hasSize(1);
    }

    @Test
    void preservesASharedScriptOnceAndInvalidatesFromTheAffectedGroup() {
        var sequence = new BoardSequence(plan, List.of(pair, last));
        assertThat(sequence.previous(c)).isEqualTo(pair);
        assertThat(sequence.previous(b)).isNull();
        assertThat(sequence.published()).containsExactly(pair, last);
        sequence.revise(new StoryboardPlan("夜", List.of(scene(a, beat("b", 6)), scene(c))));
        assertThat(sequence.published()).isEmpty();
    }

    private DirectionRequest grouped(String... ids) {
        return new DirectionRequest(1, null, null, null, List.of(new DirectionGroup(List.of(ids), List.of())));
    }

    private BoardBeat beat(String id, int seconds) {
        return new BoardBeat(id, id, seconds, "目的", "事件", null, false, List.of(id), List.of());
    }

    private BoardScene scene(BoardBeat... beats) {
        return new BoardScene("河底", "PHYSICAL", "夜", null, null, List.of(), List.of(beats));
    }
}
