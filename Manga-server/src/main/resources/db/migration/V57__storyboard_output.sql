-- 每轮分镜或导演任务按调用顺序保留模型正文，独立于已发布的分镜与脚本。
CREATE TABLE manga_storyboard_output (
    turn_id BIGINT NOT NULL,
    call_number INT NOT NULL,
    label TEXT NOT NULL,
    content LONGTEXT NOT NULL,
    PRIMARY KEY (turn_id, call_number),
    CONSTRAINT fk_storyboard_output_turn FOREIGN KEY (turn_id) REFERENCES manga_project_turn(id) ON DELETE CASCADE
);
