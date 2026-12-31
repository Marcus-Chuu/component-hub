package com.company.componenthub.auth.infrastructure;

import org.apache.ibatis.builder.xml.XMLMapperBuilder;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;

class UserManagementMapperTest {
    private Configuration configuration() throws Exception {
        var configuration = new Configuration();
        configuration.setMapUnderscoreToCamelCase(true);
        for (String resource : List.of("mapper/auth/UserManagementMapper.xml","mapper/auth/AuthMapper.xml")) {
            try (var input = getClass().getClassLoader().getResourceAsStream(resource)) {
                new XMLMapperBuilder(input,configuration,resource,configuration.getSqlFragments()).parse();
            }
        }
        return configuration;
    }
    private String sql(Configuration configuration, String name, Map<String,Object> params) {
        return configuration.getMappedStatement("com.company.componenthub.auth.infrastructure."+name).getBoundSql(params).getSql().replaceAll("\\s+"," ").toLowerCase();
    }
    @Test void bindsOraclePaginationFiltersAndNeverSelectsPasswordForAdminLists() throws Exception {
        var configuration = configuration();
        var params = new HashMap<String,Object>();
        params.put("keyword","%test%"); params.put("status","CANCELLED");params.put("role","ADMIN");params.put("departmentId",10L);params.put("offset",20L);params.put("end",40L);
        String list = sql(configuration,"UserManagementMapper.list",params);
        assertThat(list).contains("rownum <= ?","rn > ?","u.deleted = 1","r.code = ?","u.dept_id = ?").doesNotContain("password","offset 20","fetch next");
        assertThat(sql(configuration,"UserManagementMapper.rolesForUsers",Map.of("ids",List.of(1L,2L)))).contains("ur.user_id in", "? , ?");
        assertThat(sql(configuration,"UserManagementMapper.cancel",Map.of("id",2L,"version",3L,"actor",1L)))
                .contains("set deleted = 1","version_lock = version_lock + 1","version_lock = ?").doesNotContain("delete from");
        assertThat(sql(configuration,"UserManagementMapper.lockAdminRole",Map.of())).contains("for update");
        assertThat(sql(configuration,"AuthMapper.countEmployee",Map.of("employeeNo","E2"))).doesNotContain("deleted = 0");
        assertThat(sql(configuration,"AuthMapper.findSession",Map.of("userId",2L)))
                .contains("u.deleted = 0", "password_change_required").doesNotContain("password_hash");
    }
}
