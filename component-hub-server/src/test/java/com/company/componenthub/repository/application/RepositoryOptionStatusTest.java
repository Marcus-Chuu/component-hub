package com.company.componenthub.repository.application;

import com.company.componenthub.auth.application.CurrentUser;
import com.company.componenthub.common.audit.AuditService;
import com.company.componenthub.repository.dto.RepositoryDtos;
import com.company.componenthub.repository.infrastructure.mapper.RepositoryMapper;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class RepositoryOptionStatusTest {
    @Test void rejectsNewParsingWhenTheSelectedSystemOrDepartmentWasDisabled() {
        var mapper=mock(RepositoryMapper.class);var current=mock(CurrentUser.class);
        var service=new RepositoryService(mapper,current,mock(AuditService.class),false);
        when(current.required()).thenReturn(new CurrentUser.UserIdentity(1L,"ADMIN","管理员",1L,List.of("ADMIN")));
        when(mapper.findBySystemId(2L)).thenReturn(new RepositoryDtos.RepositoryItem(3L,2L,"CRM","客户系统",1L,"https://git.example/team/repo.git","main","",true,"",0,"",false));
        when(mapper.findSystemDepartment(2L)).thenReturn(null);
        assertThatThrownBy(()->service.findBySystem(2L)).hasMessageContaining("系统或部门已停用");
        assertThatThrownBy(()->service.assertEnabledSystemScope(2L)).hasMessageContaining("系统");
        when(mapper.findSystemDepartment(2L)).thenReturn(1L);
        assertThat(service.findBySystem(2L).systemId()).isEqualTo(2L);
        service.assertEnabledSystemScope(2L);
        when(current.required()).thenReturn(new CurrentUser.UserIdentity(4L,"OTHER","维护者",9L,List.of("MAINTAINER")));
        assertThatThrownBy(()->service.assertEnabledSystemScope(2L)).hasMessageContaining("其他部门");
    }
}
