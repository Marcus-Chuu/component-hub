package com.company.componenthub.component.application;

import com.company.componenthub.component.dto.CatalogDtos;
import com.company.componenthub.component.infrastructure.mapper.PublicCatalogMapper;
import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PublicCatalogServiceTest {

    @Test
    void forwardsOptionalDepartmentFilterToMapper() {
        PublicCatalogMapper mapper = mock(PublicCatalogMapper.class);
        ComponentPreviewService previewService = mock(ComponentPreviewService.class);
        PublicCatalogService service = new PublicCatalogService(mapper, previewService);

        when(mapper.findComponents("btn", "BASE", 20L, 5L, 8L, 0, 30)).thenReturn(List.of());

        var page = service.components("  btn ", " BASE ", 20L, 5L, 8L, 1, 30);
        assertThat(page.total()).isZero();
        verify(mapper).findComponents("btn", "BASE", 20L, 5L, 8L, 0, 30);
        verify(mapper, org.mockito.Mockito.never()).countComponents("btn", "BASE", 20L, 5L, 8L);
    }

    @Test
    void includesDepartmentPredicateInPublicCatalogXmlOnlyWhenDepartmentProvided() throws Exception {
        Configuration configuration = new Configuration();
        configuration.setMapUnderscoreToCamelCase(true);
        try (var input = getClass().getClassLoader().getResourceAsStream("mapper/component/PublicCatalogMapper.xml")) {
            new XMLMapperBuilder(input, configuration, "mapper/component/PublicCatalogMapper.xml", configuration.getSqlFragments()).parse();
        }
        var stmt = configuration.getMappedStatement("com.company.componenthub.component.infrastructure.mapper.PublicCatalogMapper.findComponents");

        String ranked = stmt.getBoundSql(Map.of("keyword", "file-upload", "offset", 0, "pageSize", 8)).getSql();
        assertThat(ranked).contains("instr(upper(c.name)", "translate(upper(c.code)", "case").doesNotContain("file-upload");
        assertThat(stmt.getBoundSql(Map.of("pageSize", 8, "offset", 0)).getSql()).doesNotContain("translate(", "case");

        Map<String, Object> withDept = new HashMap<>();
        withDept.put("departmentId", 20L);
        withDept.put("offset", 0);
        withDept.put("pageSize", 20);
        String sqlWithDept = stmt.getBoundSql(withDept).getSql().replaceAll("\\s+", " ").toLowerCase();
        assertThat(sqlWithDept).contains("c.dept_id = ?");

        Map<String, Object> withoutDept = new HashMap<>();
        withoutDept.put("departmentId", null);
        withoutDept.put("offset", 0);
        withoutDept.put("pageSize", 20);
        String sqlWithoutDept = stmt.getBoundSql(withoutDept).getSql().replaceAll("\\s+", " ").toLowerCase();
        assertThat(sqlWithoutDept).doesNotContain("c.dept_id = ?");
    }

    @Test void countsOnlyWhenNeededAndKeepsOutOfRangePageTotals() {
        var mapper = mock(PublicCatalogMapper.class);
        var service = new PublicCatalogService(mapper, mock(ComponentPreviewService.class));
        var item = mock(CatalogDtos.ComponentSummary.class);
        when(mapper.findComponents(null, null, null, null, null, 0, 2)).thenReturn(List.of(item, item));
        when(mapper.findComponents(null, null, null, null, null, 2, 2)).thenReturn(List.of(item));
        when(mapper.countComponents(null, null, null, null, null)).thenReturn(3L);
        for (int page = 1; page <= 3; page++) {
            assertThat(service.components(null, null, null, null, null, page, 2).total()).isEqualTo(3);
        }
        verify(mapper, org.mockito.Mockito.times(2)).countComponents(null, null, null, null, null);
    }
}
