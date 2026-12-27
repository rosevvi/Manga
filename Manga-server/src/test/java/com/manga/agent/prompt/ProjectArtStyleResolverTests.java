package com.manga.agent.prompt;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.extension.spring.MybatisSqlSessionFactoryBean;
import com.manga.common.exception.BusinessException;
import com.manga.dto.ArtStylePresetRequest;
import com.manga.dto.ProjectUpdateRequest;
import com.manga.entity.MangaProject;
import com.manga.mapper.ArtStylePresetMapper;
import com.manga.service.ArtStylePresetService;
import com.manga.service.MediaStorageService;
import com.manga.service.ProjectService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 用实际迁移和 Mapper 验证系统配置、项目选择与起草时的媒介解析。 */
class ProjectArtStyleResolverTests {
    private final MediaStorageService storage = mock(MediaStorageService.class);
    private ArtStylePresetService presets;
    private ProjectArtStyleResolver resolver;
    private JdbcTemplate jdbc;

    @BeforeEach
    void setup() throws Exception {
        var source = new DriverManagerDataSource("jdbc:h2:mem:presets_" + UUID.randomUUID()
                + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1", "sa", "");
        jdbc = new JdbcTemplate(source);
        jdbc.execute("CREATE TABLE manga_project(art_style VARCHAR(64))");
        new ResourceDatabasePopulator(new ClassPathResource("db/migration/V42__art_style_presets.sql")).execute(source);
        var config = new MybatisConfiguration();
        config.setMapUnderscoreToCamelCase(true);
        config.addMapper(ArtStylePresetMapper.class);
        var factory = new MybatisSqlSessionFactoryBean();
        factory.setDataSource(source);
        factory.setConfiguration(config);
        factory.setMapperLocations(new ClassPathResource("mapper/ArtStylePresetMapper.xml"));
        var mapper = new SqlSessionTemplate(factory.getObject()).getMapper(ArtStylePresetMapper.class);
        presets = new ArtStylePresetService(mapper, storage);
        resolver = new ProjectArtStyleResolver(presets);
    }

    @Test
    void sortsChangesAndDisablesWithoutBreakingExistingProjects() {
        assertThat(presets.choices(null)).hasSize(8);
        var request = new ArtStylePresetRequest("剪纸", "剪纸叠层", null, "宣纸纤维", "平铺剪影", "油画", 1, true);
        var key = presets.save(null, request, 1L).key();
        assertThat(presets.choices(null).getFirst().key()).isEqualTo(key);
        assertThatThrownBy(() -> presets.save(null, request, 1L)).isInstanceOf(BusinessException.class);
        var project = MangaProject.builder().artStyle(key).build();
        assertThat(resolver.resolve(project).sheetPromptZh()).isEqualTo("平铺剪影");
        presets.save(key, new ArtStylePresetRequest("剪纸动画", null, null, "多层宣纸", null, null, 2, false), 1L);
        assertThat(presets.choices(null)).hasSize(8);
        assertThat(presets.choices(key).getFirst().name()).isEqualTo("剪纸动画");
        assertThat(presets.names()).containsEntry(key, "剪纸动画");
        var projects = new ProjectService(null, null, null, null, storage, presets, null);
        var edit = new ProjectUpdateRequest("测试", null, null, null, null, null, null, null, key, null, null, null);
        projects.validateSettings(edit, key);
        assertThatThrownBy(() -> projects.validateSettings(edit, null)).isInstanceOf(BusinessException.class);
        assertThat(resolver.resolve(project).corePromptZh()).isEqualTo("多层宣纸");
        assertThat(resolver.resolve(project).sheetPromptZh()).isNull();
        assertThat(resolver.resolve(project).negativePromptZh()).isNull();
        jdbc.update("INSERT INTO manga_project (art_style) VALUES (?)", key);
        assertThatThrownBy(() -> presets.delete(key)).isInstanceOf(BusinessException.class);
        jdbc.update("DELETE FROM manga_project");
        presets.delete(key);
        assertThat(presets.find(key)).isNull();
    }

    @Test
    void preservesImageOwnerWhenAnotherAdminEditsOnlyText() {
        var path = "/uploads/medium.png";
        when(storage.normalizeStoredMediaReference(path)).thenReturn(path);
        when(storage.previewUserImage(path, 1L)).thenReturn("/preview/medium");
        var key = presets.save(null, new ArtStylePresetRequest(
                "定格", null, path, "模型摄影", null, null, 5, true), 1L).key();
        var result = presets.save(key, new ArtStylePresetRequest(
                "定格动画", null, path, "模型摄影", null, null, 5, true), 2L);
        assertThat(result.previewUrl()).isEqualTo("/preview/medium");
        assertThat(presets.find(key).getReferenceOwnerId()).isEqualTo(1L);
        presets.save(key, new ArtStylePresetRequest(
                "定格动画", null, null, "模型摄影", null, null, 5, true), 2L);
        assertThat(presets.find(key).getReferenceImagePath()).isNull();
        assertThat(presets.find(key).getReferenceOwnerId()).isNull();
    }

    @Test
    void visualThemeAndMediumCanBeSetIndependently() {
        var themeOnly = resolver.resolve(MangaProject.builder().visualTheme("历史").build());
        assertThat(themeOnly.theme()).isEqualTo("历史");
        var style = resolver.resolve(MangaProject.builder().artStyle("anime_cn_3d")
                .visualTheme("仙侠").artStyleImagePrompt("材质清透").build());
        assertThat(style.name()).isEqualTo("3D 动画");
        assertThat(style.theme()).isEqualTo("仙侠");
        assertThat(style.sheetPromptZh()).isNull();
        assertThat(style.corePromptZh()).isEqualTo("材质清透");
        assertThat(themeOnly.imageStyle()).isNull();
    }

    @Test
    void assetImageStyleUsesTheFullCore() {
        var style = resolver.resolve(MangaProject.builder().artStyle("anime_cn").build());
        var header = style.imageStyle();
        assertThat(header).startsWith("【统一画风】2D手绘动画").contains("避免：3D建模渲染");
        assertThat(style.sheetPromptZh()).startsWith("2D手绘设定图");
        String body = "【构图与视角】湖面。\n【分类表现】水面留白。";
        String compiled = VisualPromptCompiler.compile("【画风与渲染】照片写实\n" + body, header);
        assertThat(compiled).isEqualTo(header + "\n" + body);
        assertThat(VisualPromptCompiler.compile(compiled, header)).isEqualTo(compiled);
        assertThat(VisualPromptCompiler.compile(body, null)).isEqualTo(body);
    }
}
