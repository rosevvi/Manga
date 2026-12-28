-- 普通对话写入 TRUE，沙箱留空。未绑定项目的对话仍可独立创建。
ALTER TABLE manga_creative_conversation ADD COLUMN assistant_chat BOOLEAN;
CREATE UNIQUE INDEX uk_project_assistant_chat ON manga_creative_conversation(user_id, project_id, assistant_chat);
