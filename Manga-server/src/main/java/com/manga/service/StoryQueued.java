package com.manga.service;

/** 在章节或重试请求提交以后唤醒本项目的制作任务。 */
record StoryQueued(long projectId) {}
