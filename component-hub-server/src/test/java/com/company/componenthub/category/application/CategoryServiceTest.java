package com.company.componenthub.category.application;

import com.company.componenthub.auth.application.CurrentUser;
import com.company.componenthub.category.dto.CategoryDtos;
import com.company.componenthub.category.infrastructure.mapper.CategoryMapper;
import com.company.componenthub.common.audit.AuditService;
import com.company.componenthub.common.error.BusinessException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CategoryServiceTest {
    /**
     * 分类数据访问
     */
    private final CategoryMapper categoryMapper = mock(CategoryMapper.class);

    /**
     * 审计服务
     */
    private final AuditService auditService = mock(AuditService.class);

    /**
     * description : 构造维护者身份
     *
     * @param id 用户主键
     * @param departmentId 所属部门
     * @return 用户身份
     */
    private static CurrentUser.UserIdentity maintainer(long id, long departmentId) {
        return new CurrentUser.UserIdentity(id, "FE1001", "维护者", departmentId, List.of("MAINTAINER"));
    }

    /**
     * description : 构造管理员身份
     *
     * @param id 用户主键
     * @return 用户身份
     */
    private static CurrentUser.UserIdentity admin(long id) {
        return new CurrentUser.UserIdentity(id, "AD0001", "管理员", 1L, List.of("ADMIN"));
    }

    /**
     * description : 构造分类详情
     *
     * @param id 分类主键
     * @param departmentId 所属部门
     * @param componentCount 组件数量
     * @return 分类详情
     */
    private static CategoryDtos.CategoryItem category(long id, long departmentId, long componentCount) {
        return new CategoryDtos.CategoryItem(id, "DATA", "数据展示", "BASE", departmentId, "研发一部", 10,
                true, true, "folder", "", componentCount, 1);
    }

    /**
     * description : 构造分类服务
     *
     * @param identity 登录用户
     * @return 分类服务
     */
    private CategoryService service(CurrentUser.UserIdentity identity) {
        CurrentUser currentUser = mock(CurrentUser.class);
        when(currentUser.required()).thenReturn(identity);
        return new CategoryService(categoryMapper, currentUser, auditService);
    }

    @Test
    void treeScopesToTheMaintainerDepartment() {
        when(categoryMapper.findTree(anyBoolean(), any(), any())).thenReturn(List.of());

        service(maintainer(7L, 2L)).tree("数据");

        verify(categoryMapper).findTree(false, 2L, "数据");
    }

    @Test
    void adminSeesEveryDepartment() {
        when(categoryMapper.findTree(anyBoolean(), any(), any())).thenReturn(List.of());

        service(admin(1L)).tree(null);

        // 管理员不参与部门过滤，SQL 里会忽略这个部门参数
        verify(categoryMapper).findTree(true, 1L, null);
    }

    @Test
    void deletesCategoryWithoutComponents() {
        when(categoryMapper.findById(11L)).thenReturn(category(11L, 2L, 0));
        when(categoryMapper.delete(11L, 7L)).thenReturn(1);

        service(maintainer(7L, 2L)).delete(11L);

        verify(categoryMapper).delete(11L, 7L);
        verify(auditService).success(7L, "CATEGORY_DELETE", "COMPONENT_CATEGORY", 11L, "DATA");
    }

    @Test
    void refusesToDeleteCategoryThatStillHasComponents() {
        when(categoryMapper.findById(11L)).thenReturn(category(11L, 2L, 3));
        when(categoryMapper.countComponents(11L)).thenReturn(3);

        assertThatThrownBy(() -> service(maintainer(7L, 2L)).delete(11L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("还有 3 个组件");

        verify(categoryMapper, never()).delete(anyLong(), anyLong());
    }

    @Test
    void refusesToDeleteAnotherDepartmentCategory() {
        when(categoryMapper.findById(11L)).thenReturn(category(11L, 9L, 0));

        assertThatThrownBy(() -> service(maintainer(7L, 2L)).delete(11L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("不能维护其他部门的分类");

        verify(categoryMapper, never()).delete(anyLong(), anyLong());
    }

    @Test
    void adminCanDeleteAnyDepartmentCategory() {
        when(categoryMapper.findById(11L)).thenReturn(category(11L, 9L, 0));
        when(categoryMapper.delete(11L, 1L)).thenReturn(1);

        service(admin(1L)).delete(11L);

        verify(categoryMapper).delete(11L, 1L);
    }

    @Test
    void reportsMissingCategory() {
        when(categoryMapper.findById(99L)).thenReturn(null);

        assertThatThrownBy(() -> service(maintainer(7L, 2L)).delete(99L))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("分类不存在");
    }

    @Test
    void maintainerDepartmentIsForcedOnCreate() {
        when(categoryMapper.countEnabledDepartment(2L)).thenReturn(1);
        when(categoryMapper.nextId()).thenReturn(21L);
        when(categoryMapper.findById(21L)).thenReturn(category(21L, 2L, 0));

        service(maintainer(7L, 2L)).create(new CategoryDtos.SaveRequest(
                "数据展示", "DATA", "BASE", 9L, 10, true, true, "folder", "", null));

        // 请求里传了别部门 9，实际写入必须是维护者自己的部门 2
        verify(categoryMapper).insert(eq(21L), any(), eq("BASE"), eq(2L), eq(10), eq(1), eq(1), eq(7L));
    }

    @Test
    void surfacesOptimisticLockConflict() {
        when(categoryMapper.findById(11L)).thenReturn(category(11L, 2L, 0));
        when(categoryMapper.countEnabledDepartment(2L)).thenReturn(1);
        when(categoryMapper.update(anyLong(), any(), any(), anyLong(), anyInt(), anyInt(), anyInt(), anyLong(), anyInt()))
                .thenReturn(0);

        assertThatThrownBy(() -> service(maintainer(7L, 2L)).update(11L,
                new CategoryDtos.SaveRequest("数据展示", "DATA", "BASE", 2L, 10, true, true, "folder", "", 1)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("已被其他人修改");
    }

    @Test
    void rejectsUnknownComponentType() {
        when(categoryMapper.countEnabledDepartment(2L)).thenReturn(1);

        assertThatThrownBy(() -> service(maintainer(7L, 2L)).create(
                new CategoryDtos.SaveRequest("数据展示", "DATA", "OTHER", 2L, 10, true, true, "folder", "", null)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("组件类型");
    }

    @Test
    void rejectsMissingDepartment() {
        when(categoryMapper.countEnabledDepartment(9L)).thenReturn(0);

        assertThatThrownBy(() -> service(admin(1L)).create(
                new CategoryDtos.SaveRequest("数据展示", "DATA", "BASE", 9L, 10, true, true, "folder", "", null)))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("所属部门不存在");
    }
}
