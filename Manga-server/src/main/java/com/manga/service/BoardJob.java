package com.manga.service;

import com.manga.agent.profile.AgentProfileKey;

import java.util.List;
import java.util.Map;

/** 仅记录一次执行的输入。目标段为空表示规划整章。 */
record BoardJob(long storyVersion, String feedback, List<String> targets, Map<String, List<Long>> references) {
    AgentProfileKey agent() {
        return targets.isEmpty() ? AgentProfileKey.STORYBOARD_PLANNER : AgentProfileKey.PERFORMANCE_DIRECTOR;
    }
}
