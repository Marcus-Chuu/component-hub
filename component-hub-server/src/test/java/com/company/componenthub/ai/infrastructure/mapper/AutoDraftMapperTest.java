package com.company.componenthub.ai.infrastructure.mapper;

import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.session.Configuration;
import org.apache.ibatis.type.JdbcType;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AutoDraftMapperTest {
    private Configuration mappings() throws IOException {
        var configuration = new Configuration();
        for (String file : List.of("AutoDraftMapper", "AutoDraftSettingMapper")) {
            String resource = "mapper/ai/" + file + ".xml";
            try (var input = getClass().getClassLoader().getResourceAsStream(resource)) {
                new XMLMapperBuilder(input, configuration, resource, configuration.getSqlFragments()).parse();
            }
        }
        return configuration;
    }

    @Test
    void bindsMissingCommitAndMessageAsOracleStrings() throws IOException {
        var statement = mappings().getMappedStatement(AutoDraftMapper.class.getName() + ".insertLog");
        var params = statement.getBoundSql(Map.of()).getParameterMappings();
        assertThat(params).filteredOn(p -> List.of("commitId", "errorMessage").contains(p.getProperty()))
                .hasSize(2).allMatch(p -> p.getJdbcType() == JdbcType.VARCHAR);
    }

    @Test
    void restrictsOverwriteToUntouchedAutomaticDraftsInTheSameSystem() throws IOException {
        var statement = mappings().getMappedStatement(AutoDraftMapper.class.getName() + ".findWritableDraft");
        String sql = statement.getBoundSql(Map.of()).getSql().replaceAll("\\s+", " ");
        assertThat(sql).contains("version_lock", "system_id = ?", "deleted = 0", "status = 'DRAFT'",
                "published_at is null", "maintainer_name = '系统自动生成'", "created_by = ?", "updated_by = ?");
    }
}
