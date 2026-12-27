package com.manga.agent.prompt;

/** 持久化请求指纹与起草上下文，支持幂等重放。 */
public record PromptDraftSnapshot(String requestFingerprint, PromptDraftContext context) {}
