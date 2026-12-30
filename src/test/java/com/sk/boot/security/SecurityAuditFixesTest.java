package com.sk.boot.security;

import com.sk.boot.common.annotation.DataPermission;
import com.sk.boot.common.aspect.RepeatSubmitAspect;
import com.sk.boot.common.base.BaseQuery;
import com.sk.boot.common.enums.DataScopeEnum;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import java.util.Set;
import com.sk.boot.config.CorsConfig;
import com.sk.boot.config.property.SecurityProperties;
import com.sk.boot.flowengine.mapper.FlowFormConfigMapper;
import com.sk.boot.flowengine.mapper.FlowFormFieldMapper;
import com.sk.boot.flowengine.service.FlowFormConfigService;
import com.sk.boot.framework.mybatis.MyDataPermissionHandler;
import com.sk.boot.framework.security.model.RoleDataScope;
import com.sk.boot.framework.security.model.SecurityUserDetails;
import com.sk.boot.support.file.service.impl.LocalFileServiceImpl;
import com.sk.boot.system.controller.FileController;
import com.sk.boot.system.controller.LogController;
import com.sk.boot.trail.mapper.AuditOperationMapper;
import com.sk.boot.trail.model.entity.AuditOperation;
import com.sk.boot.trail.service.impl.AuditOperationServiceImpl;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import net.sf.jsqlparser.expression.Expression;
import net.sf.jsqlparser.parser.CCJSqlParserUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;

import javax.sql.DataSource;
import java.io.ByteArrayInputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * 安全漏洞整改回归单元测试（覆盖整改报告 #1、#2、#4、#5、#8、#9、#10）
 */
class SecurityAuditFixesTest {

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    // ==================== #1 日志统计接口鉴权 ====================

    @Test
    void logControllerAnalyticsEndpointsShouldRequirePermission() throws Exception {
        Method pageMethod = LogController.class.getMethod("getLogPage", com.sk.boot.system.model.query.LogQuery.class);
        Method trendMethod = LogController.class.getMethod("getVisitTrend", String.class, String.class);
        Method overviewMethod = LogController.class.getMethod("getVisitOverview");

        for (Method m : List.of(pageMethod, trendMethod, overviewMethod)) {
            PreAuthorize ann = m.getAnnotation(PreAuthorize.class);
            assertNotNull(ann, "LogController." + m.getName() + " 必须配置 @PreAuthorize");
            assertTrue(ann.value().contains("sys:log:list"), "应校验 sys:log:list 权限: " + m.getName());
        }
    }

    // ==================== #2 表单字段清单表名拦截 ====================

    @Test
    void flowFormConfigShouldRejectProtectedTableInFields() {
        FlowFormConfigService service = new FlowFormConfigService(
                Mockito.mock(DataSource.class),
                Mockito.mock(FlowFormConfigMapper.class),
                Mockito.mock(FlowFormFieldMapper.class)
        );
        FlowFormConfigService.FieldItem illegalField = new FlowFormConfigService.FieldItem(
                "sys_user.password", "sys_user", "password", "密码", "varchar", "", false, false, true, "readonly"
        );
        FlowFormConfigService.SaveConfigRequest req = new FlowFormConfigService.SaveConfigRequest(
                "F-TEST", "测试流程", "biz_leave_request", "leave",
                "status", "result_message", "flow_instance_id",
                List.of(illegalField)
        );
        assertThrows(IllegalArgumentException.class, () -> service.saveConfig(req));
    }

    // ==================== #4 本地文件删除鉴权与路径穿越防护 ====================

    @Test
    void fileControllerDeleteShouldRequirePermission() throws Exception {
        Method deleteMethod = FileController.class.getMethod("deleteFile", String.class);
        PreAuthorize ann = deleteMethod.getAnnotation(PreAuthorize.class);
        assertNotNull(ann, "FileController.deleteFile 必须配置 @PreAuthorize");
        assertTrue(ann.value().contains("sys:file:delete"));
    }

    @Test
    void localFileDeleteShouldBlockPathTraversalAndDirectories(@TempDir Path tempDir) throws Exception {
        Path storageRoot = Files.createDirectory(tempDir.resolve("storage"));
        Path outsideFile = Files.writeString(tempDir.resolve("secret.txt"), "do-not-delete");
        Path subDir = Files.createDirectory(storageRoot.resolve("20261120"));
        Path insideFile = Files.writeString(subDir.resolve("ok.txt"), "can-delete");

        LocalFileServiceImpl service = new LocalFileServiceImpl();
        service.setPath(storageRoot.toString());

        // 1. 相对路径穿越必须被拦截，外部文件不可被删
        assertFalse(service.deleteFile("../secret.txt"));
        assertFalse(service.deleteFile("/../../secret.txt"));
        assertFalse(service.deleteFile("20261120/../../secret.txt"));
        assertTrue(Files.exists(outsideFile));

        // 2. 目录与空路径不可被删
        assertFalse(service.deleteFile("20261120"));
        assertFalse(service.deleteFile(""));
        assertFalse(service.deleteFile("/"));
        assertTrue(Files.exists(subDir));

        // 3. 存储根目录内的合法文件允许删除
        assertTrue(service.deleteFile("/20261120/ok.txt"));
        assertFalse(Files.exists(insideFile));
    }

    // ==================== #5 数据权限 Fail-Closed 与父接口注解缓存 ====================

    interface ParentMapper {
        @DataPermission(deptAlias = "u", deptIdColumnName = "dept_id", userAlias = "u", userIdColumnName = "create_by")
        void selectInherited();
    }

    interface ChildMapper extends ParentMapper {
        void selectUnprotected();
    }

    @Test
    void dataPermissionShouldFailClosedWhenDataScopesEmpty() throws Exception {
        SecurityUserDetails user = new SecurityUserDetails();
        user.setUserId(100L);
        user.setDeptId(10L);
        user.setUsername("norole");
        user.setDataScopes(List.of());
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of(new SimpleGrantedAuthority("ROLE_GUEST")))
        );

        MyDataPermissionHandler handler = new MyDataPermissionHandler();
        Expression originWhere = CCJSqlParserUtil.parseCondExpression("u.is_deleted = 0");

        // 标注了 @DataPermission（含继承自父接口）且无 dataScopes => 必须 Fail-Closed 追加 1 = 0
        Expression protectedResult = handler.getSqlSegment(
                originWhere, ChildMapper.class.getName() + ".selectInherited");
        assertTrue(protectedResult.toString().contains("1 = 0"),
                "空 dataScopes 必须拒绝访问而非放行，实际 SQL: " + protectedResult);

        // 未标注 @DataPermission 的查询不受影响
        Expression unprotectedResult = handler.getSqlSegment(
                originWhere, ChildMapper.class.getName() + ".selectUnprotected");
        assertEquals(originWhere.toString(), unprotectedResult.toString());

        // 若包含 ALL 数据范围则放行
        user.setDataScopes(List.of(RoleDataScope.all("ADMIN")));
        Expression allScopeResult = handler.getSqlSegment(
                originWhere, ChildMapper.class.getName() + ".selectInherited");
        assertEquals(originWhere.toString(), allScopeResult.toString());

        // 若仅包含 SELF 数据范围则过滤本人数据
        user.setDataScopes(List.of(RoleDataScope.self("EMPLOYEE")));
        Expression selfResult = handler.getSqlSegment(
                originWhere, ChildMapper.class.getName() + ".selectInherited");
        assertTrue(selfResult.toString().contains("u.create_by = 100"),
                "SELF 数据权限应拼接 create_by 过滤，实际 SQL: " + selfResult);

        // 验证枚举值映射仍兼容
        assertEquals(DataScopeEnum.SELF.getValue(), RoleDataScope.self("EMPLOYEE").getDataScope());
    }

    // ==================== #8 审计哈希链时间一致性与分布式锁 ====================

    @Test
    @SuppressWarnings("unchecked")
    void auditRecordShouldUseSingleTimestampAndDistributedLock() throws Exception {
        AuditOperationMapper mapper = Mockito.mock(AuditOperationMapper.class);
        RedissonClient redissonClient = Mockito.mock(RedissonClient.class);
        RLock lock = Mockito.mock(RLock.class);
        when(redissonClient.getLock("audit:chain:workflow:1001")).thenReturn(lock);
        when(lock.tryLock(anyLong(), eq(TimeUnit.SECONDS))).thenReturn(true);
        when(lock.isHeldByCurrentThread()).thenReturn(true);

        ObjectProvider<RedissonClient> redissonProvider = Mockito.mock(ObjectProvider.class);
        when(redissonProvider.getIfAvailable()).thenReturn(redissonClient);
        ObjectProvider<PlatformTransactionManager> txProvider = Mockito.mock(ObjectProvider.class);
        when(txProvider.getIfAvailable()).thenReturn(null);

        when(mapper.selectOne(any())).thenReturn(null);

        AuditOperationServiceImpl service = new AuditOperationServiceImpl(mapper, redissonProvider, txProvider);
        service.record("workflow", "1001", "approve", Map.of("ok", true));

        ArgumentCaptor<AuditOperation> captor = ArgumentCaptor.forClass(AuditOperation.class);
        verify(mapper).insert(captor.capture());
        AuditOperation inserted = captor.getValue();

        // 时间戳已截断至秒，且用同一记录回放校验哈希链必须通过
        assertEquals(0, inserted.getOperateTime().getNano());
        when(mapper.selectList(any())).thenReturn(List.of(inserted));
        assertNull(service.verifyChain("workflow", "1001"), "哈希链校验应通过");

        verify(lock).tryLock(anyLong(), eq(TimeUnit.SECONDS));
        verify(lock).unlock();
    }

    // ==================== #9 CORS 白名单配置化 ====================

    @Test
    void corsConfigShouldRespectConfiguredOriginWhitelist() throws Exception {
        SecurityProperties props = new SecurityProperties();
        props.getCors().setAllowedOriginPatterns(List.of("https://trusted.example.com"));

        CorsConfig corsConfig = new CorsConfig(props);
        CorsFilter filter = corsConfig.filterRegistrationBean().getFilter();
        Field configSourceField = CorsFilter.class.getDeclaredField("configSource");
        configSourceField.setAccessible(true);
        CorsConfigurationSource source = (CorsConfigurationSource) configSourceField.get(filter);

        CorsConfiguration cfg = source.getCorsConfiguration(new MockHttpServletRequest("GET", "/api/v1/users"));
        assertNotNull(cfg);
        assertEquals(List.of("https://trusted.example.com"), cfg.getAllowedOriginPatterns());
        assertEquals(Boolean.TRUE, cfg.getAllowCredentials());

        // 白名单为空时不放行任意来源且不开启 allowCredentials
        SecurityProperties emptyProps = new SecurityProperties();
        CorsFilter emptyFilter = new CorsConfig(emptyProps).filterRegistrationBean().getFilter();
        CorsConfigurationSource emptySource = (CorsConfigurationSource) configSourceField.get(emptyFilter);
        CorsConfiguration emptyCfg = emptySource.getCorsConfiguration(new MockHttpServletRequest("GET", "/api/v1/users"));
        assertNotNull(emptyCfg);
        assertTrue(emptyCfg.getAllowedOriginPatterns() == null || emptyCfg.getAllowedOriginPatterns().isEmpty());
        assertEquals(Boolean.FALSE, emptyCfg.getAllowCredentials());
    }

    // ==================== #10 防重提交切面参数过滤 ====================

    @Test
    void repeatSubmitAspectShouldFilterNonSerializableFrameworkArgs() {
        RepeatSubmitAspect aspect = new RepeatSubmitAspect(Mockito.mock(RedissonClient.class));
        HttpServletRequest req = new MockHttpServletRequest();
        HttpServletResponse resp = new MockHttpServletResponse();
        MockMultipartFile file = new MockMultipartFile("file", "a.png", "image/png", "123".getBytes(StandardCharsets.UTF_8));
        BeanPropertyBindingResult bindingResult = new BeanPropertyBindingResult(new Object(), "dto");
        ByteArrayInputStream stream = new ByteArrayInputStream(new byte[]{1, 2, 3});

        // 反射调用包级方法 serializeArgs
        Object[] args = new Object[]{req, resp, file, bindingResult, stream, Map.of("name", "leave", "days", 3)};
        String json = assertDoesNotThrow(() -> {
            Method m = RepeatSubmitAspect.class.getDeclaredMethod("serializeArgs", Object[].class);
            m.setAccessible(true);
            return (String) m.invoke(aspect, (Object) args);
        });
        assertTrue(json.contains("\"name\":\"leave\""));
        assertTrue(json.contains("\"days\":3"));
    }

    // ==================== #12 BaseQuery 排序参数 SQL 注入校验 ====================

    @Test
    void baseQueryShouldRejectSqlInjectionInSortByAndOrder() {
        Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

        BaseQuery validQuery = new BaseQuery();
        validQuery.setSortBy("create_time");
        validQuery.setOrder("DESC");
        assertTrue(validator.validate(validQuery).isEmpty(), "合法排序参数应通过校验");

        BaseQuery injectedOrder = new BaseQuery();
        injectedOrder.setSortBy("create_time");
        injectedOrder.setOrder("DESC, (SELECT 1)");
        Set<ConstraintViolation<BaseQuery>> orderViolations = validator.validate(injectedOrder);
        assertFalse(orderViolations.isEmpty(), "非法 order 注入载荷必须被 @ValidField 拦截");

        BaseQuery injectedSortBy = new BaseQuery();
        injectedSortBy.setSortBy("id; DROP TABLE sys_user--");
        injectedSortBy.setOrder("ASC");
        Set<ConstraintViolation<BaseQuery>> sortByViolations = validator.validate(injectedSortBy);
        assertFalse(sortByViolations.isEmpty(), "非法 sortBy 注入载荷必须被 @ValidField 拦截");
    }
}
