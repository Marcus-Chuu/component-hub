package com.company.componenthub.option.infrastructure;

import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.assertj.core.api.Assertions.assertThat;

class OptionMapperTest {
    private Configuration configuration() throws Exception {
        var configuration=new Configuration();configuration.setMapUnderscoreToCamelCase(true);
        for(String resource:List.of("mapper/option/OptionMapper.xml","mapper/system/AdminSystemMapper.xml","mapper/component/PublicCatalogMapper.xml","mapper/repository/RepositoryMapper.xml","mapper/auth/AuthMapper.xml")) {
            try(var input=getClass().getClassLoader().getResourceAsStream(resource)) { new XMLMapperBuilder(input,configuration,resource,configuration.getSqlFragments()).parse(); }
        }
        return configuration;
    }
    private String sql(Configuration configuration,String name,Map<String,Object> args) { return configuration.getMappedStatement("com.company.componenthub."+name).getBoundSql(args).getSql().replaceAll("\\s+"," ").toLowerCase(); }
    @Test void protectsHistoricalReferencesAndUsesVersionsForLogicalDeletion() throws Exception {
        var c=configuration();var args=Map.<String,Object>of("id",1L,"version",3L,"actor",9L);
        String department=sql(c,"option.infrastructure.OptionMapper.deleteDepartment",args);
        assertThat(department).contains("deleted = 1","version_lock = ?","not exists (select 1 from sys_user","not exists (select 1 from biz_system","not exists (select 1 from component_category","not exists (select 1 from component where");
        String system=sql(c,"option.infrastructure.OptionMapper.deleteSystem",args);
        for(String table:List.of("component","system_repository","ai_parse_task","auto_draft_log")) assertThat(system).contains("not exists (select 1 from "+table+" where system_id = ?)");
        assertThat(system).doesNotContain("delete from");
        String code=sql(c,"option.infrastructure.OptionMapper.systemCodeCount",Map.of("code","CRM"));
        assertThat(code).doesNotContain("deleted = 0");
        var params=new HashMap<String,Object>();params.put("keyword","%dev%");params.put("status","DISABLED");
        assertThat(sql(c,"option.infrastructure.OptionMapper.departments",params)).contains("d.deleted = 0","d.status = ?","as users","as systems");
    }
    @Test void removesDisabledParentsFromOptionsAndScansButKeepsHistoricalRepositoryLists() throws Exception {
        var c=configuration();
        assertThat(sql(c,"system.infrastructure.mapper.AdminSystemMapper.findOptions",Map.of("admin",true,"departmentId",1L))).contains("d.status = 'enabled'","s.status = 'enabled'");
        assertThat(sql(c,"component.infrastructure.mapper.PublicCatalogMapper.findSystems",Map.of())).contains("d.status = 'enabled'","s.status = 'enabled'");
        assertThat(sql(c,"repository.infrastructure.mapper.RepositoryMapper.findEnabled",Map.of())).contains("d.status = 'enabled'","s.status = 'enabled'","r.enabled = 1");
        assertThat(sql(c,"repository.infrastructure.mapper.RepositoryMapper.findAll",Map.of("admin",true,"departmentId",1L))).doesNotContain("s.status = 'enabled'");
        assertThat(sql(c,"auth.infrastructure.AuthMapper.findSession",Map.of("userId",1L))).doesNotContain("d.status = 'enabled'");
    }
}
