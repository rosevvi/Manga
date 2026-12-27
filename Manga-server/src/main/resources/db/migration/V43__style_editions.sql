CREATE TABLE manga_style_edition (
    project_id BIGINT NOT NULL,
    version INT NOT NULL,
    document LONGTEXT NOT NULL,
    PRIMARY KEY (project_id, version),
    CONSTRAINT fk_style_edition_project FOREIGN KEY (project_id) REFERENCES manga_project (id) ON DELETE CASCADE
);
