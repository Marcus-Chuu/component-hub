package com.company.componenthub.ai.application;

import com.company.componenthub.ai.infrastructure.mapper.AutoDraftMapper;
import com.company.componenthub.ai.infrastructure.mapper.AutoDraftSettingMapper;
import com.company.componenthub.ai.model.ModelGateway;
import com.company.componenthub.category.application.CategoryService;
import com.company.componenthub.component.application.AdminComponentService;
import com.company.componenthub.component.dto.AdminComponentDtos;
import com.company.componenthub.common.error.BusinessException;
import com.company.componenthub.repository.application.RepositoryService;
import com.company.componenthub.repository.application.RepositoryWorktreeService;
import com.company.componenthub.repository.dto.RepositoryDtos;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * description : 用 sample-repository 模拟仓库做自动扫描验收：
 * 先按文件规则判定组件文件（页面、应用入口、示例、测试都要跳过），再由模型复核候选并命名。
 * 模型调用被替换为桩数据，不依赖数据库与真实模型。
 */
class AutoDraftScanAcceptanceTest {
    /**
     * 模拟仓库目录
     */
    private static final Path REPOSITORY = Path.of("..", "test-data", "repositories", "workbench").toAbsolutePath().normalize();

    /**
     * 仓库配置里的路径别名
     */
    private static final String ALIASES = "@=src,@theme=src/theme";

    /**
     * 仓库中真实存在的组件
     */
    private static final List<String> COMPONENTS = List.of("AuditSummary", "DashboardPanel", "FilterBar",
            "HubButton", "MetricCard", "StatusTag", "UserForm", "UserTable");

    /**
     * description : 复制模拟仓库，并补一个示例目录、一个测试文件和一个组件目录之外的候选文件
     *
     * @param target 临时目录
     * @return 工作目录
     * @throws IOException 复制失败
     */
    private static Path copyRepository(Path target) throws IOException {
        Path root = target.resolve("repo");
        try (Stream<Path> stream = Files.walk(REPOSITORY)) {
            for (Path path : stream.toList()) {
                Path relative = REPOSITORY.relativize(path);
                String first = relative.getNameCount() == 0 ? "" : relative.getName(0).toString();
                if (List.of("node_modules", ".git", "dist").contains(first)) continue;
                Path destination = root.resolve(relative.toString());
                if (Files.isDirectory(path)) {
                    Files.createDirectories(destination);
                } else if (relative.getNameCount() > 0) {
                    Files.createDirectories(destination.getParent());
                    Files.copy(path, destination, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
        Files.createDirectories(root.resolve("examples"));
        Files.writeString(root.resolve("examples/BasicUsage.vue"), "<template><div>示例</div></template>");
        Files.writeString(root.resolve("src/components/MetricCard/MetricCard.spec.vue"), "<template><div /></template>");
        // 不在组件目录、但有组件接口，规则阶段会放行，交给模型复核
        Files.createDirectories(root.resolve("src/shared"));
        Files.writeString(root.resolve("src/shared/ChartToolbar.vue"),
                "<script setup>const props = defineProps({ title: String })</script><template><div>{{ props.title }}</div></template>");
        return root;
    }

    /**
     * description : 构造被测服务
     *
     * @param workTree 工作目录
     * @param gateway 模型网关
     * @param autoDraftMapper 自动草稿数据访问
     * @param adminComponentService 组件管理服务
     * @param lastSuccessCommit 该仓库上次成功扫描的提交号
     * @return 服务实例
     */
    private static AutoDraftService service(Path workTree, ModelGateway gateway, AutoDraftMapper autoDraftMapper,
                                            AdminComponentService adminComponentService,
                                            String lastSuccessCommit) throws Exception {
        return service(workTree, gateway, autoDraftMapper, adminComponentService, lastSuccessCommit,
                mock(CategoryService.class));
    }

    /**
     * description : 构造被测服务，可指定分类服务与覆盖策略
     *
     * @param workTree 工作目录
     * @param gateway 模型网关
     * @param autoDraftMapper 自动草稿数据访问
     * @param adminComponentService 组件管理服务
     * @param lastSuccessCommit 该仓库上次成功扫描的提交号
     * @param categoryService 分类服务
     * @return 服务实例
     */
    private static AutoDraftService service(Path workTree, ModelGateway gateway, AutoDraftMapper autoDraftMapper,
                                            AdminComponentService adminComponentService,
                                            String lastSuccessCommit, CategoryService categoryService) throws Exception {
        return service(workTree, gateway, autoDraftMapper, adminComponentService, lastSuccessCommit, categoryService,
                AutoDraftProperties.OverwritePolicy.SKIP);
    }

    /**
     * description : 构造被测服务，可指定覆盖策略
     *
     * @param workTree 工作目录
     * @param gateway 模型网关
     * @param autoDraftMapper 自动草稿数据访问
     * @param adminComponentService 组件管理服务
     * @param lastSuccessCommit 该仓库上次成功扫描的提交号
     * @param categoryService 分类服务
     * @param overwrite 覆盖策略
     * @return 服务实例
     */
    private static AutoDraftService service(Path workTree, ModelGateway gateway, AutoDraftMapper autoDraftMapper,
                                            AdminComponentService adminComponentService, String lastSuccessCommit,
                                            CategoryService categoryService,
                                            AutoDraftProperties.OverwritePolicy overwrite) throws Exception {
        RepositoryWorktreeService worktreeService = mock(RepositoryWorktreeService.class);
        RepositoryService repositoryService = mock(RepositoryService.class);
        PreviewVendorBundler previewBundle = mock(PreviewVendorBundler.class);

        RepositoryDtos.RepositoryItem repository = new RepositoryDtos.RepositoryItem(1000L, 1L, "BASE_COMPONENTS",
                "基础组件库", 1L, "file:///mock/sample-repository", "main", ALIASES, true, "", 1, null, false);
        when(repositoryService.enabledRepositories()).thenReturn(List.of(repository));
        when(worktreeService.checkout(repository, "main")).thenReturn(workTree);
        when(worktreeService.commitId(workTree)).thenReturn("commit-1");
        when(autoDraftMapper.findLastSuccessCommit(1L)).thenReturn(lastSuccessCommit);
        when(autoDraftMapper.findComponentId(any())).thenReturn(null);
        // 预览包由真实组装器产出，第三方依赖打包替换为直接透传
        when(previewBundle.enrich(any(), any(), any())).thenAnswer(invocation -> invocation.getArgument(0));

        AutoDraftProperties properties = new AutoDraftProperties();
        properties.setMaxComponents(20);
        properties.setMaxScanResults(200);
        properties.setOverwrite(overwrite);
        return new AutoDraftService(autoDraftMapper, mock(AutoDraftSettingMapper.class), gateway, new AiDraftGenerator(gateway, new RuleDraftParser(), new ObjectMapper()), new ComponentDiscovery(gateway, properties, new ObjectMapper()), new PreviewAssembler(),
                previewBundle, new ObjectMapper(), adminComponentService, properties, worktreeService,
                repositoryService, categoryService, Runnable::run, Duration.ofSeconds(30), 2 * 1024 * 1024);
    }

    /**
     * description : 构造只返回桩数据的模型网关，草稿生成固定走规则兜底，因此组件编码就是复核出的组件名
     *
     * @param classifyResponse 复核响应
     * @return 模型网关
     */
    private static ModelGateway gateway(String classifyResponse) {
        ModelGateway gateway = mock(ModelGateway.class);
        when(gateway.generateWithSystem(argThat(prompt -> prompt != null && prompt.contains("审查器")), any(), any(), any()))
                .thenReturn(classifyResponse);
        when(gateway.generate(any(), any(), any())).thenReturn("不是 JSON");
        when(gateway.defaultModelName()).thenReturn("deepseek-flash");
        when(gateway.models()).thenReturn(List.of(new ModelGateway.ModelOption("deepseek-flash", "DeepSeek V4.1 Flash")));
        when(gateway.check()).thenReturn(new ModelGateway.ModelHealth(true, "已配置"));
        return gateway;
    }

    /**
     * description : 取出本次创建的组件编码
     *
     * @param adminComponentService 组件管理服务
     * @param expected 期望次数
     * @return 组件编码
     */
    private static List<String> createdCodes(AdminComponentService adminComponentService, int expected) {
        ArgumentCaptor<AdminComponentDtos.SaveRequest> requests = ArgumentCaptor.forClass(AdminComponentDtos.SaveRequest.class);
        verify(adminComponentService, times(expected)).create(requests.capture(), any());
        return requests.getAllValues().stream().map(request -> request.basicInfo().code()).toList();
    }

    @Test
    void scansComponentFilesAndLetsTheModelRefineTheCandidates(@TempDir Path target) throws Exception {
        assumeTrue(Files.isDirectory(REPOSITORY), "模拟仓库不存在");
        Path workTree = copyRepository(target);
        AutoDraftMapper autoDraftMapper = mock(AutoDraftMapper.class);
        AdminComponentService adminComponentService = mock(AdminComponentService.class);
        // 规则阶段放行了组件目录之外的 ChartToolbar，模型判定它不是组件；并把 MetricCard 改名为 KpiCard
        ModelGateway gateway = gateway("""
                [{"path":"src/shared/ChartToolbar.vue","name":"ChartToolbar","component":false,"reason":"页面内的局部片段"},
                 {"path":"src/components/MetricCard/index.vue","name":"KpiCard","component":true,"reason":"指标卡片"}]
                """);

        AutoDraftService service = service(workTree, gateway, autoDraftMapper, adminComponentService, null);
        service.run();

        assertThat(createdCodes(adminComponentService, COMPONENTS.size()))
                .containsExactlyInAnyOrder("AuditSummary", "DashboardPanel", "FilterBar", "HubButton",
                        "KpiCard", "StatusTag", "UserForm", "UserTable");

        // 跳过 6 个非组件文件 + 模型判定为非组件的 1 个候选
        ArgumentCaptor<Integer> skipped = ArgumentCaptor.forClass(Integer.class);
        verify(autoDraftMapper).insertLog(eq(1L), eq("commit-1"), eq("SUCCESS"), eq(COMPONENTS.size()),
                skipped.capture(), isNull(), anyLong());
        assertThat(skipped.getValue()).isEqualTo(7);

        // 复核请求必须是纯文本分类：候选清单走上下文，且不依赖工具调用
        verify(gateway).generateWithSystem(argThat(prompt -> prompt.contains("审查器")),
                argThat(context -> context.contains("src/components/HubButton/index.vue")
                        && context.contains("src/shared/ChartToolbar.vue")), any(), any());
    }

    @Test
    void keepsComponentDirectoryCandidatesTheModelRejects(@TempDir Path target) throws Exception {
        assumeTrue(Files.isDirectory(REPOSITORY), "模拟仓库不存在");
        Path workTree = copyRepository(target);
        AutoDraftMapper autoDraftMapper = mock(AutoDraftMapper.class);
        AdminComponentService adminComponentService = mock(AdminComponentService.class);
        // 组件目录下的候选即使被模型否定也保留，目录约定比模型判断更可靠
        ModelGateway gateway = gateway("""
                [{"path":"src/components/FilterBar/index.vue","name":"FilterBar","component":false,"reason":"看起来像布局"},
                 {"path":"src/shared/ChartToolbar.vue","name":"ChartToolbar","component":false,"reason":"页面内的局部片段"}]
                """);

        AutoDraftService service = service(workTree, gateway, autoDraftMapper, adminComponentService, null);
        service.run();

        assertThat(createdCodes(adminComponentService, COMPONENTS.size())).contains("FilterBar");
        ArgumentCaptor<Integer> skipped = ArgumentCaptor.forClass(Integer.class);
        verify(autoDraftMapper).insertLog(eq(1L), eq("commit-1"), eq("SUCCESS"), eq(COMPONENTS.size()),
                skipped.capture(), isNull(), anyLong());
        assertThat(skipped.getValue()).isEqualTo(7);
    }

    @Test
    void fallsBackToRuleResultWhenTheModelCannotReview(@TempDir Path target) throws Exception {
        assumeTrue(Files.isDirectory(REPOSITORY), "模拟仓库不存在");
        Path workTree = copyRepository(target);
        AutoDraftMapper autoDraftMapper = mock(AutoDraftMapper.class);
        AdminComponentService adminComponentService = mock(AdminComponentService.class);
        ModelGateway gateway = gateway("模型没有返回 JSON 数组");

        AutoDraftService service = service(workTree, gateway, autoDraftMapper, adminComponentService, null);
        service.run();

        // 模型不可用时保留规则判定结果：组件目录之外的 ChartToolbar 也保留
        assertThat(createdCodes(adminComponentService, COMPONENTS.size() + 1))
                .containsExactlyInAnyOrderElementsOf(Stream.concat(COMPONENTS.stream(), Stream.of("ChartToolbar")).toList());

        ArgumentCaptor<Integer> skipped = ArgumentCaptor.forClass(Integer.class);
        verify(autoDraftMapper).insertLog(eq(1L), eq("commit-1"), eq("SUCCESS"), eq(COMPONENTS.size() + 1),
                skipped.capture(), isNull(), anyLong());
        // 跳过的 6 个：3 个页面、1 个应用入口、1 个示例目录文件、1 个 spec 文件
        assertThat(skipped.getValue()).isEqualTo(6);
    }

    @Test
    void skipsUnchangedRepositoryOnScheduledRun(@TempDir Path target) throws Exception {
        assumeTrue(Files.isDirectory(REPOSITORY), "模拟仓库不存在");
        Path workTree = copyRepository(target);
        AutoDraftMapper autoDraftMapper = mock(AutoDraftMapper.class);
        AdminComponentService adminComponentService = mock(AdminComponentService.class);
        ModelGateway gateway = gateway("[]");

        // 该提交号已经成功扫描过：定时任务按增量跳过，记录跳过原因，不生成草稿
        AutoDraftService service = service(workTree, gateway, autoDraftMapper, adminComponentService, "commit-1");
        service.run();

        verify(adminComponentService, never()).create(any(), any());
        verify(autoDraftMapper).insertLog(eq(1L), eq("commit-1"), eq("SKIPPED"), eq(0), eq(0), argThat(note -> note.contains("无新提交")), anyLong());
    }

    @Test
    void forcesRescanOnManualTrigger(@TempDir Path target) throws Exception {
        assumeTrue(Files.isDirectory(REPOSITORY), "模拟仓库不存在");
        Path workTree = copyRepository(target);
        AutoDraftMapper autoDraftMapper = mock(AutoDraftMapper.class);
        AdminComponentService adminComponentService = mock(AdminComponentService.class);
        ModelGateway gateway = gateway("[]");

        // 同一提交号下，手动触发必须忽略增量跳过，否则维护者点了按钮看不到任何结果
        AutoDraftService service = service(workTree, gateway, autoDraftMapper, adminComponentService, "commit-1");
        assertThat(service.trigger()).isTrue();
        assertThat(service.isRunning()).isFalse();

        assertThat(createdCodes(adminComponentService, COMPONENTS.size() + 1)).contains("HubButton");
        verify(autoDraftMapper).insertLog(eq(1L), eq("commit-1"), eq("SUCCESS"), anyInt(), anyInt(), isNull(), anyLong());
    }

    @Test
    void keepsScanningWhenComponentCodeIsOccupiedByDeletedComponent(@TempDir Path target) throws Exception {
        assumeTrue(Files.isDirectory(REPOSITORY), "模拟仓库不存在");
        Path workTree = copyRepository(target);
        AutoDraftMapper autoDraftMapper = mock(AutoDraftMapper.class);
        AdminComponentService adminComponentService = mock(AdminComponentService.class);
        ModelGateway gateway = gateway("[]");
        // 同名组件被逻辑删除后仍占用编码：入库会撞唯一约束，这不能算整仓扫描失败
        doThrow(new BusinessException("COMPONENT_409", "组件英文名已经存在"))
                .when(adminComponentService).create(any(), any());

        AutoDraftService service = service(workTree, gateway, autoDraftMapper, adminComponentService, null);
        service.run();

        verify(adminComponentService, times(COMPONENTS.size() + 1)).create(any(), any());
        ArgumentCaptor<Integer> count = ArgumentCaptor.forClass(Integer.class);
        ArgumentCaptor<Integer> skipped = ArgumentCaptor.forClass(Integer.class);
        ArgumentCaptor<String> message = ArgumentCaptor.forClass(String.class);
        verify(autoDraftMapper).insertLog(eq(1L), eq("commit-1"), eq("SUCCESS"), count.capture(), skipped.capture(),
                message.capture(), anyLong());
        assertThat(count.getValue()).isZero();
        assertThat(skipped.getValue()).isEqualTo(6);
        assertThat(message.getValue()).contains("组件编码已被占用");
    }

    @Test
    void fillsCategoryFromTheModelChoiceAndBumpsVersionFromDatabase(@TempDir Path target) throws Exception {
        assumeTrue(Files.isDirectory(REPOSITORY), "模拟仓库不存在");
        Path workTree = copyRepository(target);
        AutoDraftMapper autoDraftMapper = mock(AutoDraftMapper.class);
        AdminComponentService adminComponentService = mock(AdminComponentService.class);
        CategoryService categoryService = mock(CategoryService.class);
        ModelGateway gateway = mock(ModelGateway.class);
        // 先构造服务（内部会用 any() 打通用桩），再打具体桩，避免被通用桩覆盖
        AutoDraftService service = service(workTree, gateway, autoDraftMapper, adminComponentService, null,
                categoryService, AutoDraftProperties.OverwritePolicy.OVERWRITE);
        // 候选复核返回空数组，草稿由模型给出分类名
        when(gateway.generateWithSystem(argThat(prompt -> prompt != null && prompt.contains("审查器")), any(), any(), any()))
                .thenReturn("[]");
        when(gateway.generate(any(), any(), any())).thenReturn(
                "{\"name\":\"指标卡片\",\"code\":\"MetricCard\",\"componentType\":\"BASE\",\"categoryName\":\"数据展示\"}");
        when(gateway.defaultModelName()).thenReturn("deepseek-flash");
        when(gateway.models()).thenReturn(List.of(new ModelGateway.ModelOption("deepseek-flash", "DeepSeek V4.1 Flash")));
        when(gateway.check()).thenReturn(new ModelGateway.ModelHealth(true, "已配置"));
        when(categoryService.optionNames("BASE", 1L)).thenReturn(List.of("表单组件", "数据展示"));
        when(categoryService.resolveId(1L, "BASE", "数据展示")).thenReturn(2L);
        // 该编码已存在且策略为覆盖：版本号要接续库里的 v1.0.0
        when(autoDraftMapper.findComponentId("MetricCard")).thenReturn(1012L);
        when(autoDraftMapper.findWritableDraft(1012L, 1L, 0L))
                .thenReturn(new AutoDraftMapper.DraftVersion("v1.0.0", 6));

        service.run();

        // 编码以仓库目录名为准：只有 MetricCard 入口命中已存在组件走覆盖，其余入口各建各的
        ArgumentCaptor<AdminComponentDtos.SaveRequest> updates = ArgumentCaptor.forClass(AdminComponentDtos.SaveRequest.class);
        verify(adminComponentService).update(eq(1012L), updates.capture(), any());
        assertThat(updates.getValue().basicInfo().code()).isEqualTo("MetricCard");
        // 分类来自模型给出的 categoryName，按仓库部门解析成主键
        assertThat(updates.getValue().basicInfo().categoryId()).isEqualTo(2L);
        // 版本号在库里版本基础上 +1，而不是沿用模型或默认值
        assertThat(updates.getValue().basicInfo().versionNo()).isEqualTo("v1.0.1");
        assertThat(updates.getValue().versionLock()).isEqualTo(6);
        // 模型对别的入口也返回了 MetricCard：必须按目录名纠正，不能顶替 MetricCard 组件
        verify(adminComponentService, never())
                .create(argThat(request -> "MetricCard".equals(request.basicInfo().code())), any());
        // 分类清单通过引导说明进入提示词
        verify(gateway, atLeastOnce()).generate(any(), argThat(guidance -> guidance.contains("可选组件分类")), any());
    }
}
