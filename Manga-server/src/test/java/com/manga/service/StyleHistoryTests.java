package com.manga.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.prompt.ProjectArtStyleResolver;
import com.manga.common.enums.AssetVisualKind;
import com.manga.common.enums.ProjectAssetKind;
import com.manga.common.exception.BusinessException;
import com.manga.dto.ProjectReferenceVisualOption;
import com.manga.entity.MangaProject;
import com.manga.mapper.StyleEditionMapper;
import com.manga.repository.ProjectAssetRepository;
import com.manga.service.art.StyleHistory;
import com.manga.service.art.StyleSelection;
import com.manga.service.art.StyleSlot;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class StyleHistoryTests {
    private final ObjectMapper json = new ObjectMapper().findAndRegisterModules();

    @Test
    void changesCreateEditionsAndConfirmedSamplesKeepTheirArtifact() throws Exception {
        var source = new DriverManagerDataSource("jdbc:h2:mem:style_history;MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
        var jdbc = new JdbcTemplate(source);
        jdbc.execute("CREATE TABLE manga_project (id BIGINT PRIMARY KEY)");
        jdbc.update("INSERT INTO manga_project VALUES (1)");
        new ResourceDatabasePopulator(new ClassPathResource("db/migration/V43__style_editions.sql")).execute(source);
        var config = new MybatisConfiguration();
        config.addMapper(StyleEditionMapper.class);
        var factory = new MybatisSqlSessionFactoryBean();
        factory.setDataSource(source);
        factory.setConfiguration(config);
        factory.setMapperLocations(new ClassPathResource("mapper/StyleEditionMapper.xml"));
        var mapper = new SqlSessionTemplate(factory.getObject()).getMapper(StyleEditionMapper.class);
        var refs = mock(AssetVisualReferenceResolver.class);
        var service = new StyleHistory(mapper, new ChangeSetCodec(json, null),
                new ProjectArtStyleResolver(mock(ArtStylePresetService.class)),
                mock(ProjectAssetRepository.class), mock(MediaStorageService.class), refs);
        var project = MangaProject.builder().id(1L).artStyleImagePrompt("水彩").build();
        service.recordSettings(project);
        service.recordSettings(project);
        when(refs.buildReferenceVisualOptions(1, null)).thenReturn(List.of(option(15)));
        var selection = new StyleSelection(1, Map.of(StyleSlot.FUSION, 15L));
        service.confirm(project, selection);
        service.confirm(project, selection);
        var first = service.board(project).editions().getFirst();
        assertThat(first.version()).isOne();
        assertThat(first.confirmed()).isTrue();
        assertThat(first.header()).isEqualTo("【统一画风】水彩");
        when(refs.buildReferenceVisualOptions(1, null)).thenReturn(List.of(option(16)));
        assertThatThrownBy(() -> service.confirm(project, selection)).isInstanceOf(BusinessException.class);
        service.confirm(project, new StyleSelection(1, Map.of(StyleSlot.FUSION, 16L)));
        project.setArtStyleImagePrompt("水墨");
        assertThat(service.board(project).changed()).isTrue();
        service.recordSettings(project);
        var board = service.board(project);
        assertThat(board.changed()).isFalse();
        assertThat(board.editions()).hasSize(3);
        assertThat(board.editions().getFirst().samples()).isEmpty();
        assertThat(board.editions().get(1).samples().get(StyleSlot.FUSION).artifactId()).isEqualTo(16);
        assertThat(board.editions().getLast().samples().get(StyleSlot.FUSION).artifactId()).isEqualTo(15);
        assertThatThrownBy(() -> service.confirm(project, selection)).isInstanceOf(BusinessException.class);
    }

    private ProjectReferenceVisualOption option(long artifact) {
        return new ProjectReferenceVisualOption(2, artifact, 3, ProjectAssetKind.CHARACTER,
                "青年", AssetVisualKind.CONTEXT, "湖岸", null, false, false, "/sample");
    }
}
