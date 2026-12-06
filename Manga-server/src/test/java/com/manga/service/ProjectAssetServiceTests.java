package com.manga.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import com.manga.agent.generation.ImageGenerationConfigService;
import com.manga.common.enums.AssetVisualKind;
import com.manga.common.enums.ProjectAssetError;
import com.manga.common.exception.BusinessException;
import com.manga.dto.ProjectAssetContracts.SaveVisual;
import com.manga.mapper.AssetVisualMapper;
import com.manga.mapper.AssetVisualReferenceMapper;
import com.manga.mapper.CreativeArtifactMapper;
import com.manga.mapper.ProjectAssetMapper;
import com.manga.mapper.ScriptChapterAssetRefMapper;
import com.manga.repository.GenerationMediaObjectRepository;
import com.manga.repository.ProjectAssetRepository;
import com.manga.repository.StoryboardShotRepository;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.Statement;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;

/**
 * 验证资产图片项删除的自身/引用方任务拦截、基准图清空、参考关系清理、保存与删除统一项目锁及真实 Spring 事务回滚。
 */
class ProjectAssetServiceTests {

    private static final long PROJECT_ID = 7L;
    private static final long USER_ID = 11L;
    private static final long ASSET_ID = 101L;

    @Test
    void deleteVisualBlocksSelfAndReferencingBusyVisualsAndClearsPrimaryWhenIdle() throws Exception {
        var env = createTransactionalEnvironment();
        try (Connection conn = env.dataSource().getConnection(); Statement sql = conn.createStatement()) {
            seedFixture(sql);
            // 202 引用了 201，且 202 当前存在排队中的生图任务；203 自身正在生成中。
            sql.execute("""
                    INSERT INTO manga_creative_run (id, project_id, target_type, target_id, operation_type, status) VALUES
                    (1, 7, 'ASSET_VISUAL', 203, 'GENERATE_ASSET_IMAGE', 'ACTIVE'),
                    (2, 7, 'ASSET_VISUAL', 202, 'GENERATE_ASSET_IMAGE', 'QUEUED')""");
        }

        // 1. 自身生成中不可删除（409 GENERATING）
        assertThatThrownBy(() -> env.service().deleteVisual(PROJECT_ID, ASSET_ID, 203L, USER_ID))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> {
                    BusinessException business = (BusinessException) ex;
                    assertThat(business.getResponseCode()).isEqualTo(ProjectAssetError.GENERATING);
                    assertThat(business.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                });

        // 2. 自身空闲但被正在排队/待审批的 202 作为参考图引用，不可删除（409 REFERENCE_IN_USE）
        assertThatThrownBy(() -> env.service().deleteVisual(PROJECT_ID, ASSET_ID, 201L, USER_ID))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> {
                    BusinessException business = (BusinessException) ex;
                    assertThat(business.getResponseCode()).isEqualTo(ProjectAssetError.REFERENCE_IN_USE);
                    assertThat(business.getStatus()).isEqualTo(HttpStatus.CONFLICT);
                });
        assertThat(env.repository().findVisual(201L)).isPresent();
        assertThat(env.repository().findAsset(PROJECT_ID, ASSET_ID).orElseThrow().getPrimaryVisualId()).isEqualTo(201L);
        assertThat(env.repository().findReferencingVisualIds(201L)).containsExactly(202L);

        // 3. 跨资产图片不可越权删除（404 NOT_FOUND）
        assertThatThrownBy(() -> env.service().deleteVisual(PROJECT_ID, ASSET_ID, 204L, USER_ID))
                .isInstanceOf(BusinessException.class)
                .satisfies(ex -> {
                    BusinessException business = (BusinessException) ex;
                    assertThat(business.getResponseCode()).isEqualTo(ProjectAssetError.NOT_FOUND);
                    assertThat(business.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
                });

        // 4. 等引用方 202 的任务结束后，删除基准图 201 应清空 primary_visual_id 并清理双向参考关系
        try (Connection conn = env.dataSource().getConnection(); Statement sql = conn.createStatement()) {
            sql.execute("UPDATE manga_creative_run SET status = 'COMPLETED' WHERE id = 2");
        }
        env.service().deleteVisual(PROJECT_ID, ASSET_ID, 201L, USER_ID);

        assertThat(env.repository().findVisual(201L)).isEmpty();
        assertThat(env.repository().findVisual(202L)).isPresent();
        assertThat(env.repository().findVisual(203L)).isPresent();
        assertThat(env.repository().findAsset(PROJECT_ID, ASSET_ID).orElseThrow().getPrimaryVisualId()).isNull();
        assertThat(env.repository().findReferences(List.of(201L, 202L))).isEmpty();
    }

    @Test
    void deleteVisualRollsBackPrimaryPointerAndReferencesWhenVisualDeletionFails() throws Exception {
        var env = createTransactionalEnvironment();
        try (Connection conn = env.dataSource().getConnection(); Statement sql = conn.createStatement()) {
            seedFixture(sql);
        }

        // 在清空基准图指针和清理参考关系之后、真正删除图片记录时抛出运行期异常，验证整笔 Spring 事务完整回滚。
        doThrow(new IllegalStateException("simulated delete failure"))
                .when(env.repository()).deleteVisual(201L);

        assertThatThrownBy(() -> env.service().deleteVisual(PROJECT_ID, ASSET_ID, 201L, USER_ID))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("simulated delete failure");

        assertThat(env.repository().findVisual(201L)).isPresent();
        assertThat(env.repository().findAsset(PROJECT_ID, ASSET_ID).orElseThrow().getPrimaryVisualId()).isEqualTo(201L);
        assertThat(env.repository().findReferences(List.of(201L, 202L))).hasSize(2);
    }

    @Test
    void saveVisualLocksProjectBeforeReadingAndLockingVisuals() throws Exception {
        var env = createTransactionalEnvironment();
        try (Connection conn = env.dataSource().getConnection(); Statement sql = conn.createStatement()) {
            seedFixture(sql);
            sql.execute("UPDATE manga_asset_visual SET current_artifact_id = 900 WHERE id = 201");
        }

        SaveVisual request = new SaveVisual(
                AssetVisualKind.SIDE,
                "侧面精修图",
                "Side profile view of cultivator",
                null,
                1024,
                1536,
                null,
                null,
                null,
                List.of(201L));
        long savedId = env.service().saveVisual(PROJECT_ID, ASSET_ID, 202L, USER_ID, request);

        assertThat(savedId).isEqualTo(202L);
        var order = inOrder(env.revisions(), env.repository());
        order.verify(env.revisions()).lock(PROJECT_ID, USER_ID);
        order.verify(env.repository()).lockVisual(202L);
        order.verify(env.repository()).findVisualIds(List.of(201L));
    }

    /** 构造基于真实 H2 JDBC 连接与 Spring @Transactional 代理的测试环境。 */
    private TestEnv createTransactionalEnvironment() throws Exception {
        String dbName = "asset_visual_tx_" + UUID.randomUUID().toString().replace("-", "");
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                "jdbc:h2:mem:" + dbName + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", "");
        DataSourceTransactionManager transactionManager = new DataSourceTransactionManager(dataSource);

        MybatisConfiguration configuration = new MybatisConfiguration();
        configuration.setMapUnderscoreToCamelCase(true);
        configuration.addMapper(ProjectAssetMapper.class);
        configuration.addMapper(AssetVisualReferenceMapper.class);

        MybatisSqlSessionFactoryBean factoryBean = new MybatisSqlSessionFactoryBean();
        factoryBean.setDataSource(dataSource);
        factoryBean.setConfiguration(configuration);
        factoryBean.setMapperLocations(new ClassPathResource("mapper/AssetVisualMapper.xml"));
        SqlSessionFactory sqlSessionFactory = factoryBean.getObject();
        SqlSessionTemplate sqlSessionTemplate = new SqlSessionTemplate(sqlSessionFactory);

        ProjectAssetRepository repository = spy(new ProjectAssetRepository(
                sqlSessionTemplate.getMapper(ProjectAssetMapper.class),
                mock(ScriptChapterAssetRefMapper.class),
                sqlSessionTemplate.getMapper(AssetVisualMapper.class),
                sqlSessionTemplate.getMapper(AssetVisualReferenceMapper.class),
                mock(CreativeArtifactMapper.class)));
        ProjectRevisionService revisions = mock(ProjectRevisionService.class);

        ProjectAssetService target = new ProjectAssetService(
                repository,
                mock(ProjectService.class),
                revisions,
                mock(ImageGenerationConfigService.class),
                mock(MediaStorageService.class),
                mock(GenerationMediaObjectRepository.class),
                mock(StoryboardShotRepository.class),
                mock(StoryboardShotService.class));

        ProxyFactory proxyFactory = new ProxyFactory(target);
        proxyFactory.setProxyTargetClass(true);
        proxyFactory.addAdvice(new TransactionInterceptor(
                transactionManager, new AnnotationTransactionAttributeSource()));
        ProjectAssetService proxiedService = (ProjectAssetService) proxyFactory.getProxy();

        return new TestEnv(dataSource, repository, revisions, proxiedService);
    }

    /** 初始化资产、图片项、双向参考关系和运行记录表及基础夹具数据。 */
    private void seedFixture(Statement sql) throws Exception {
        sql.execute("""
                CREATE TABLE manga_project_asset (
                    id BIGINT PRIMARY KEY,
                    project_id BIGINT NOT NULL,
                    asset_kind VARCHAR(16) NOT NULL,
                    display_name VARCHAR(120) NOT NULL,
                    overview VARCHAR(2000) NULL,
                    role_label VARCHAR(40) NULL,
                    identity_description VARCHAR(300) NULL,
                    age_group VARCHAR(40) NULL,
                    appearance_description VARCHAR(800) NULL,
                    costume_description VARCHAR(800) NULL,
                    location_description VARCHAR(300) NULL,
                    environment_description VARCHAR(800) NULL,
                    lighting_description VARCHAR(300) NULL,
                    material_description VARCHAR(300) NULL,
                    primary_visual_id BIGINT NULL,
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    created_by VARCHAR(128) NOT NULL DEFAULT 'user:11',
                    updated_by VARCHAR(128) NOT NULL
                )""");
        sql.execute("""
                CREATE TABLE manga_asset_visual (
                    id BIGINT PRIMARY KEY,
                    project_asset_id BIGINT NOT NULL,
                    visual_kind VARCHAR(24) NOT NULL,
                    display_name VARCHAR(120) NOT NULL,
                    current_artifact_id BIGINT NULL,
                    prompt VARCHAR(4000) NULL,
                    prompt_zh VARCHAR(4000) NULL,
                    negative_prompt VARCHAR(1000) NULL,
                    negative_prompt_zh VARCHAR(1000) NULL,
                    image_width INT NULL,
                    image_height INT NULL,
                    provider VARCHAR(24) NULL,
                    model_config_id BIGINT NULL,
                    model_name VARCHAR(100) NULL,
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    created_by VARCHAR(128) NOT NULL,
                    updated_by VARCHAR(128) NOT NULL
                )""");
        sql.execute("""
                CREATE TABLE manga_asset_visual_reference (
                    id BIGINT PRIMARY KEY AUTO_INCREMENT,
                    visual_id BIGINT NOT NULL,
                    reference_visual_id BIGINT NOT NULL,
                    display_order INT NOT NULL,
                    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                    created_by VARCHAR(128) NOT NULL,
                    updated_by VARCHAR(128) NOT NULL
                )""");
        sql.execute("""
                CREATE TABLE manga_creative_run (
                    id BIGINT PRIMARY KEY,
                    project_id BIGINT NOT NULL,
                    target_type VARCHAR(32) NOT NULL,
                    target_id BIGINT NOT NULL,
                    operation_type VARCHAR(32) NOT NULL,
                    status VARCHAR(32) NOT NULL
                )""");
        sql.execute("""
                INSERT INTO manga_project_asset (id, project_id, asset_kind, display_name, primary_visual_id, updated_by) VALUES
                (101, 7, 'CHARACTER', '李通崖', 201, 'user:11'),
                (102, 7, 'CHARACTER', '李渊修', NULL, 'user:11')""");
        sql.execute("""
                INSERT INTO manga_asset_visual (id, project_asset_id, visual_kind, display_name, created_by, updated_by) VALUES
                (201, 101, 'FRONT', '正面主设定图', 'user:11', 'user:11'),
                (202, 101, 'SIDE', '侧面设定图', 'user:11', 'user:11'),
                (203, 101, 'BACK', '背面生成中', 'user:11', 'user:11'),
                (204, 102, 'FRONT', '其他角色图', 'user:11', 'user:11')""");
        sql.execute("""
                INSERT INTO manga_asset_visual_reference (visual_id, reference_visual_id, display_order, created_by, updated_by) VALUES
                (202, 201, 0, 'user:11', 'user:11'),
                (201, 202, 0, 'user:11', 'user:11')""");
    }

    private record TestEnv(
            DataSource dataSource,
            ProjectAssetRepository repository,
            ProjectRevisionService revisions,
            ProjectAssetService service) {
    }
}
