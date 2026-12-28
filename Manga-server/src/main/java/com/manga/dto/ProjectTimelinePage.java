package com.manga.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.manga.agent.api.CreativeConversationHistory;
import com.manga.entity.ProjectTurn;

import java.util.List;

public record ProjectTimelinePage(String conversationId,
                                  @JsonInclude(JsonInclude.Include.ALWAYS) List<ProjectTurn> items,
                                  Long nextBeforeId, CreativeConversationHistory.ActiveRun activeRun) {}
