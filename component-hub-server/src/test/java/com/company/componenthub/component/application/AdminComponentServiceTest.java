package com.company.componenthub.component.application;

import com.company.componenthub.auth.application.CurrentUser;
import com.company.componenthub.common.audit.AuditService;
import com.company.componenthub.component.dto.AdminComponentDtos.*;
import com.company.componenthub.component.infrastructure.mapper.AdminComponentMapper;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

/** 保存契约回归，确保合并遍历后 SQL 次数、空条目过滤和缺省排序保持一致。 */
class AdminComponentServiceTest {
    @Test void savesEachNamedSectionOnceAndKeepsOriginalPositionForDefaultSort() {
        var mapper = mock(AdminComponentMapper.class);
        var previews = mock(ComponentPreviewService.class);
        var service = new AdminComponentService(mapper,mock(CurrentUser.class),mock(AuditService.class),previews);
        when(mapper.nextComponentId()).thenReturn(7L);
        var row = mock(AdminComponentMapper.ComponentRow.class);
        when(mapper.findComponent(7L)).thenReturn(row);
        var blank = new PropItem(null," ","","string","",false,"","",null);
        var prop = new PropItem(null,"value","","string","",false,"","",null);
        var event = new EventItem(null,"change","","","","","",42);
        var slot = new SlotItem(null,"default","","","","",null);
        var method = new MethodItem(null,"reset","","","",false,"",30);
        var css = new CssVariableItem(null,"--accent","","","","",null);
        var info = new BasicInfo("上传","Upload","BASE",null,null,1L,"dev","v1",List.of(),"","","","");
        service.create(new SaveRequest(info,List.of(blank,prop),List.of(event),List.of(slot),List.of(method),List.of(css),
                null,null,null,null,null),new CurrentUser.UserIdentity(2L,"E2","dev",1L,List.of("ADMIN")));
        var order = inOrder(mapper);
        order.verify(mapper).deleteChildren(7L);
        order.verify(mapper).insertProp(7L,prop,20,2L);
        order.verify(mapper).insertEvent(7L,event,42,2L);
        order.verify(mapper).insertSlot(7L,slot,10,2L);
        order.verify(mapper).insertMethod(7L,method,30,2L);
        order.verify(mapper).insertCssVariable(7L,css,10,2L);
        verify(mapper,never()).insertProp(eq(7L),eq(blank),anyInt(),anyLong());
        verify(previews).save(7L,null,2L);
    }
}
