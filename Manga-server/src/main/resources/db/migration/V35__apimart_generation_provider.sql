ALTER TABLE manga_generation_job DROP CONSTRAINT ck_generation_job_provider;
ALTER TABLE manga_generation_job ADD CONSTRAINT ck_generation_job_provider
    CHECK (provider IN ('FAKE', 'OPENAI', 'AGNES', 'MINIMAX', 'VECTRON_MINIMAX', 'APIMART'));

INSERT INTO manga_generation_capacity (provider, created_by, updated_by)
VALUES ('APIMART', 'system:database-migration', 'system:database-migration');
