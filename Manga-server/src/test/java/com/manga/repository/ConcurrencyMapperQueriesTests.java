package com.manga.repository;

import com.manga.agent.domain.SystemActor;
import com.manga.agent.generation.GenerationProviderKey;
import com.manga.mapper.CreativeArtifactMapper;
import com.manga.mapper.CreativeRunMapper;
import com.manga.mapper.GenerationJobMapper;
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
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/** 验证并发优化新增的 Mapper SQL 语义与 V34 索引迁移脚本兼容性。 */
class ConcurrencyMapperQueriesTests {

    /** 仅唤醒指定供应商下未取消、因并发限流被推迟的待提交作业，并将下次执行时间提前到当前时刻。 */
    @Test
    void wakeDeferredPendingPullsForwardOnlyEligibleDeferredJobs() throws Exception {
        try (var session = openSession("wake_deferred_jobs", GenerationJobMapper.class);
                var sql = session.getConnection().createStatement()) {
            sql.execute("""
                    CREATE TABLE manga_generation_job (
                        id BIGINT PRIMARY KEY, job_id VARCHAR(36), provider VARCHAR(32), status VARCHAR(32),
                        cancel_requested BOOLEAN, lease_until TIMESTAMP, next_action_at TIMESTAMP,
                        updated_by VARCHAR(64), updated_at TIMESTAMP
                    )
                    """);
            LocalDateTime now = LocalDateTime.of(2026, 12, 20, 20, 0, 0);
            LocalDateTime future = now.plusSeconds(10);
            LocalDateTime past = now.minusSeconds(2);
            try (var insert = session.getConnection().prepareStatement("""
                    INSERT INTO manga_generation_job
                    (id, job_id, provider, status, cancel_requested, lease_until, next_action_at, updated_by, updated_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, 'init', ?)
                    """)) {
                addJob(insert, 1, "job-eligible-1", "AGNES", "PENDING_SUBMISSION", false, null, future, now);
                addJob(insert, 2, "job-eligible-2", "AGNES", "PENDING_SUBMISSION", false, past, future, now);
                addJob(insert, 3, "job-cancelled", "AGNES", "PENDING_SUBMISSION", true, null, future, now);
                addJob(insert, 4, "job-already-due", "AGNES", "PENDING_SUBMISSION", false, null, past, now);
                addJob(insert, 5, "job-running", "AGNES", "RUNNING", false, null, future, now);
                addJob(insert, 6, "job-other-provider", "MINIMAX", "PENDING_SUBMISSION", false, null, future, now);
            }

            GenerationJobMapper mapper = session.getMapper(GenerationJobMapper.class);
            var repository = new GenerationJobRepository(mapper, mock(CreativeArtifactMapper.class));

            List<String> woken = repository.wakeDeferredPending(
                    GenerationProviderKey.AGNES, now, 10, SystemActor.CREATIVE_RUNTIME.code());

            assertThat(woken).containsExactly("job-eligible-1", "job-eligible-2");
            assertThat(mapper.findDue(now, 10)).containsExactlyInAnyOrder(
                    "job-already-due", "job-eligible-1", "job-eligible-2");
        }
    }

    /** 未投影扫描应仅返回绑定会话的运行，跳过无会话手动任务。 */
    @Test
    void findUnprojectedSkipsManualRunsWithoutConversationId() throws Exception {
        try (var session = openSession("unprojected_filter", CreativeRunMapper.class);
                var sql = session.getConnection().createStatement()) {
            sql.execute("""
                    CREATE TABLE manga_creative_run (
                        id BIGINT PRIMARY KEY, run_id VARCHAR(36), conversation_id VARCHAR(36),
                        next_sequence BIGINT, projected_through_sequence BIGINT
                    )
                    """);
            sql.execute("""
                    INSERT INTO manga_creative_run (id, run_id, conversation_id, next_sequence, projected_through_sequence) VALUES
                    (1, 'manual-run', NULL, 5, 0),
                    (2, 'conv-lagging', 'conv-1', 5, 2),
                    (3, 'conv-caught-up', 'conv-2', 5, 4)
                    """);

            CreativeRunMapper mapper = session.getMapper(CreativeRunMapper.class);
            assertThat(mapper.findUnprojected(null, 20)).containsExactly("conv-lagging");
            assertThat(mapper.findUnprojected("conv-1", 20)).containsExactly("conv-lagging");
        }
    }

    /** V34 迁移应干净删除重复二级索引并保留唯一索引约束。 */
    @Test
    void migrationV34DropsDuplicateCreativeEventIndex() throws Exception {
        try (var session = openSession("v34_index_drop", CreativeRunMapper.class);
                var sql = session.getConnection().createStatement()) {
            sql.execute("""
                    CREATE TABLE manga_creative_event (
                        id BIGINT PRIMARY KEY,
                        run_id VARCHAR(36) NOT NULL,
                        sequence_no BIGINT NOT NULL,
                        CONSTRAINT uk_manga_creative_event_sequence UNIQUE (run_id, sequence_no)
                    )
                    """);
            sql.execute("CREATE INDEX idx_manga_creative_event_run_sequence ON manga_creative_event (run_id, sequence_no)");
            try (var stream = Resources.getResourceAsStream("db/migration/V34__drop_duplicate_creative_event_index.sql")) {
                String migrationSql = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
                sql.execute(migrationSql);
            }
        }
    }

    /** 写入一条媒体作业测试夹具记录。 */
    private void addJob(
            java.sql.PreparedStatement insert,
            long id,
            String jobId,
            String provider,
            String status,
            boolean cancelRequested,
            LocalDateTime leaseUntil,
            LocalDateTime nextActionAt,
            LocalDateTime updatedAt) throws Exception {
        insert.setLong(1, id);
        insert.setString(2, jobId);
        insert.setString(3, provider);
        insert.setString(4, status);
        insert.setBoolean(5, cancelRequested);
        insert.setTimestamp(6, leaseUntil == null ? null : Timestamp.valueOf(leaseUntil));
        insert.setTimestamp(7, Timestamp.valueOf(nextActionAt));
        insert.setTimestamp(8, Timestamp.valueOf(updatedAt));
        insert.executeUpdate();
    }

    /** 打开隔离的 H2 MySQL 模式 MyBatis 会话并加载指定 Mapper XML。 */
    private SqlSession openSession(String dbName, Class<?> mapperType) throws IOException {
        var dataSource = new UnpooledDataSource(
                "org.h2.Driver",
                "jdbc:h2:mem:" + dbName + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
                "sa",
                "");
        var configuration = new Configuration(new Environment("test", new JdbcTransactionFactory(), dataSource));
        configuration.setMapUnderscoreToCamelCase(true);
        String resource = "mapper/" + mapperType.getSimpleName() + ".xml";
        try (var input = Resources.getResourceAsStream(resource)) {
            new XMLMapperBuilder(input, configuration, resource, configuration.getSqlFragments()).parse();
        }
        return new SqlSessionFactoryBuilder().build(configuration).openSession(true);
    }
}
