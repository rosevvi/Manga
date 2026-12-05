package com.manga.repository;

import com.manga.dto.ProjectOverviewRunCounts;
import com.manga.entity.GenerationJob;
import com.manga.entity.MangaTask;
import com.manga.mapper.CreativeArtifactMapper;
import com.manga.mapper.CreativeRunMapper;
import com.manga.mapper.GenerationJobMapper;
import com.manga.mapper.MangaTaskMapper;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.io.Resources;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactoryBuilder;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/** 验证概览查询在数据库侧按用户、项目和状态过滤后再分页。 */
class ProjectOverviewQueriesTests {

    @Test
    void galleryFiltersBeforeLimitingWhileJobHistoryStillIncludesPendingJobs() throws Exception {
        try (var session = openSession("overview_gallery", GenerationJobMapper.class);
                var sql = session.getConnection().createStatement()) {
            sql.execute("""
                    CREATE TABLE manga_generation_job (
                        id BIGINT PRIMARY KEY, job_id VARCHAR(36), run_id VARCHAR(36), step_id VARCHAR(36),
                        change_set_id VARCHAR(36), user_id BIGINT, project_id BIGINT, shot_id BIGINT,
                        target_visual_id BIGINT, provider VARCHAR(32), status VARCHAR(32), progress INT,
                        cancel_requested BOOLEAN, error_code VARCHAR(40), error_message VARCHAR(255),
                        submitted_at TIMESTAMP, finished_at TIMESTAMP, reconciliation_note VARCHAR(255),
                        created_at TIMESTAMP, updated_at TIMESTAMP
                    )
                    """);
            sql.execute("CREATE TABLE manga_creative_change_set (change_set_id VARCHAR(36), kind VARCHAR(40))");
            sql.execute("""
                    CREATE TABLE manga_creative_artifact (
                        id BIGINT, job_id VARCHAR(36), user_id BIGINT, project_id BIGINT, url VARCHAR(255),
                        adopted_at TIMESTAMP, adopted_by VARCHAR(50)
                    )
                    """);
            sql.execute("""
                    INSERT INTO manga_generation_job (id, job_id, user_id, project_id) VALUES
                    (1, 'published', 7, 10), (2, 'wrong-owner', 7, 10), (3, 'empty-url', 7, 10),
                    (4, 'pending', 7, 10), (5, 'other-project', 7, 11)
                    """);
            sql.execute("""
                    INSERT INTO manga_creative_artifact (id, job_id, user_id, project_id, url) VALUES
                    (1, 'published', 7, 10, '/generated/shot.png'), (2, 'wrong-owner', 8, 10, '/generated/other.png'),
                    (3, 'empty-url', 7, 10, ' '), (4, 'other-project', 7, 11, '/generated/other.png')
                    """);

            var jobs = new GenerationJobRepository(session.getMapper(GenerationJobMapper.class), mock(CreativeArtifactMapper.class));
            var outputs = jobs.findRecentOutputs(7L, 10L, 1);
            assertThat(outputs).extracting(GenerationJob::getJobId).containsExactly("published");
            assertThat(outputs.getFirst().getListingArtifact().getUrl()).isEqualTo("/generated/shot.png");
            assertThat(jobs.visible(7L, 10L, null, null, null, 1))
                    .extracting(GenerationJob::getJobId).containsExactly("pending");
        }
    }

    @Test
    void scriptTaskRowsPreferActiveTasksInTheRequestedProject() throws Exception {
        try (var session = openSession("overview_tasks", MangaTaskMapper.class);
                var sql = session.getConnection().createStatement()) {
            sql.execute("""
                    CREATE TABLE manga_task (
                        id BIGINT PRIMARY KEY, owner_user_id BIGINT, project_id BIGINT, task_type VARCHAR(40),
                        status VARCHAR(32), title VARCHAR(80), total_units INT, completed_units INT, failed_units INT,
                        current_unit VARCHAR(80), last_error VARCHAR(255), created_at TIMESTAMP,
                        started_at TIMESTAMP, finished_at TIMESTAMP
                    )
                    """);
            sql.execute("""
                    INSERT INTO manga_task (id, owner_user_id, project_id, status, created_at) VALUES
                    (1, 7, 10, 'RUNNING', '2026-12-01 10:00:00'), (2, 7, 10, 'FAILED', '2026-12-02 10:00:00'),
                    (3, 7, 11, 'QUEUED', '2026-12-03 10:00:00'), (4, 8, 10, 'QUEUED', '2026-12-03 10:00:00'),
                    (5, 7, 10, 'COMPLETED', '2026-12-03 10:00:00')
                    """);

            var tasks = session.getMapper(MangaTaskMapper.class);
            assertThat(tasks.findProjectAttention(7L, 10L, 1)).extracting(MangaTask::getId).containsExactly(1L);
            assertThat(tasks.findProjectAttention(7L, 10L, 5)).extracting(MangaTask::getId).containsExactly(1L, 2L);
        }
    }

    @Test
    void runCountsUseTheFullProjectScopeAndReturnZerosForEmptyProjects() throws Exception {
        try (var session = openSession("overview_runs", CreativeRunMapper.class);
                var sql = session.getConnection().createStatement()) {
            sql.execute("CREATE TABLE manga_creative_run (user_id BIGINT, project_id BIGINT, status VARCHAR(32))");
            sql.execute("""
                    INSERT INTO manga_creative_run (user_id, project_id, status) VALUES
                    (7, 10, 'QUEUED'), (7, 10, 'ACTIVE'), (7, 10, 'CANCEL_REQUESTED'),
                    (7, 10, 'WAITING'), (7, 10, 'FAILED'), (7, 11, 'ACTIVE'), (8, 10, 'WAITING')
                    """);

            var runs = session.getMapper(CreativeRunMapper.class);
            assertThat(runs.countProjectLiveRuns(7L, 10L)).isEqualTo(new ProjectOverviewRunCounts(3, 1));
            assertThat(runs.countProjectLiveRuns(7L, 99L)).isEqualTo(new ProjectOverviewRunCounts(0, 0));
        }
    }

    /** 使用生产 Mapper XML 和隔离的测试库执行查询。 */
    private SqlSession openSession(String database, Class<?> mapper) throws IOException {
        var source = new UnpooledDataSource("org.h2.Driver", "jdbc:h2:mem:" + database + ";MODE=MySQL", "sa", "");
        var configuration = new Configuration(new Environment(database, new JdbcTransactionFactory(), source));
        configuration.setMapUnderscoreToCamelCase(true);
        String resource = "mapper/" + mapper.getSimpleName() + ".xml";
        try (var stream = Resources.getResourceAsStream(resource)) {
            new XMLMapperBuilder(stream, configuration, resource, configuration.getSqlFragments()).parse();
        }
        return new SqlSessionFactoryBuilder().build(configuration).openSession();
    }
}
