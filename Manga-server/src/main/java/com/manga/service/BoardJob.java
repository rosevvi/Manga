package com.manga.service;

import com.manga.agent.profile.AgentProfileKey;
import com.manga.dto.DirectionGroup;

import java.util.List;

/** 仅记录一次执行的输入。分组为空表示规划整章。 */
record BoardJob(long storyVersion, String feedback, List<DirectionGroup> groups) {
    AgentProfileKey agent() {
        return groups.isEmpty() ? AgentProfileKey.STORYBOARD_PLANNER : AgentProfileKey.PERFORMANCE_DIRECTOR;
    }
}
