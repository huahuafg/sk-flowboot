package com.sk.boot.flowengine.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.sk.boot.flowengine.mapper.FlowFormConfigMapper;
import com.sk.boot.flowengine.mapper.FlowFormFieldMapper;
import com.sk.boot.flowengine.model.entity.FlowFormConfig;
import com.sk.boot.flowengine.model.entity.FlowFormField;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.*;
import java.util.stream.Collectors;

/**
 * ============================================================
 *  流程-表单配置服务（表驱动 / 多表 / 可维护 / 强制主表）
 * ============================================================
 *
 *  <p>把「流程字段的来源」从写死的 Java 注册表改为 <b>绑定主表 → 从表结构自动带出列 → 人工可维护</b>。
 *
 *  <h3>核心能力：</h3>
 *  <ol>
 *    <li>{@link #listTables()} 列出当前库所有业务表（供「绑定表单」下拉选择）</li>
 *    <li>{@link #listTableColumns(String)} 读取某表所有列（表.列 + 列注释 + MySQL 类型 + 主键/审计标记），
 *        自动识别主键(PRI)与审计列并标记为不可配，供导入字段清单</li>
 *    <li>{@link #saveConfig} 保存 flow 的绑定配置（主表必填）+ 字段清单（可增删、可加关联表）</li>
 *    <li>{@link #listFieldsForPermission(String)} 返回该 flow 的「可配字段清单」，供流程设计器「字段权限」Tab 使用</li>
 *  </ol>
 *
 *  <p><b>强制约束：</b>flow 必须先绑定主表（main_table 非空）才能配置字段权限。</p>
 *
 *  @author sk
 */
@Slf4j
@Service
public class FlowFormConfigService {

    /** 通用审计/公共列：自动过滤，不进入字段权限配置 */
    private static final Set<String> AUDIT_COLUMNS = Set.of(
            "id", "create_by", "create_time", "update_by", "update_time",
            "creator", "created_by", "created_time", "is_deleted", "del_flag",
            "version", "tenant_id", "deleted"
    );

    private final DataSource dataSource;
    private final FlowFormConfigMapper formConfigMapper;
    private final FlowFormFieldMapper formFieldMapper;

    public FlowFormConfigService(DataSource dataSource,
                                 FlowFormConfigMapper formConfigMapper,
                                 FlowFormFieldMapper formFieldMapper) {
        this.dataSource = dataSource;
        this.formConfigMapper = formConfigMapper;
        this.formFieldMapper = formFieldMapper;
    }

    /* ==================== VO（嵌套 record，便于 Jackson 序列化） ==================== */

    /** 表元信息（「绑定表单」下拉） */
    public record TableMeta(String tableName, String remark) {}

    /** 列元信息（表.列 + 注释 + MySQL 类型 + 主键/审计/是否可配） */
    public record ColumnMeta(String tableName, String columnName, String label,
                             String columnType, String columnComment,
                             boolean primaryKey, boolean audit, boolean configurable) {}

    /** 字段清单条目（自动导入后可人工维护） */
    public record FieldItem(String fieldKey, String tableName, String columnName,
                            String label, String columnType, String columnComment,
                            boolean primaryKey, boolean audit, boolean configurable,
                            String defaultPerm) {

        public static FieldItem from(ColumnMeta c) {
            return new FieldItem(c.tableName() + "." + c.columnName(), c.tableName(), c.columnName(),
                    c.label(), c.columnType(), c.columnComment(),
                    c.primaryKey(), c.audit(), c.configurable(), c.configurable() ? "readonly" : null);
        }
    }

    /** 绑定配置 + 字段清单 完整视图 */
    public record FormConfigVO(String flowCode, String flowName, String mainTable, String bizType,
                               String statusField, String messageField, String flowInstanceField,
                               List<FieldItem> fields) {}

    /** 保存请求体 */
    public record SaveConfigRequest(String flowCode, String flowName, String mainTable, String bizType,
                                    String statusField, String messageField, String flowInstanceField,
                                    List<FieldItem> fields) {}

    /* ==================== 1. 表 / 列 元数据（JDBC） ==================== */

    /** 列出当前库所有业务表（排除系统表），供「绑定表单」选择主表 */
    /** 受保护系统表前缀，禁止通过表单配置枚举列或绑定回写 */
    private static final List<String> PROTECTED_TABLE_PREFIXES = List.of(
            "sys_", "flow", "flw_", "workflow_", "gen_", "audit_"
    );

    /**
     * 判断表名是否为允许绑定的业务表（合法标识符且非系统/引擎/审计表）
     */
    public static boolean isAllowedBusinessTable(String tableName) {
        if (!StringUtils.hasText(tableName)) {
            return false;
        }
        String t = tableName.trim();
        if (!t.matches("[A-Za-z0-9_]+")) {
            return false;
        }
        String lower = t.toLowerCase(java.util.Locale.ROOT);
        for (String prefix : PROTECTED_TABLE_PREFIXES) {
            if (lower.startsWith(prefix)) {
                return false;
            }
        }
        return true;
    }

    public List<TableMeta> listTables() {
        List<TableMeta> result = new ArrayList<>();
        try (Connection conn = dataSource.getConnection()) {
            DatabaseMetaData md = conn.getMetaData();
            String catalog = conn.getCatalog();
            Set<String> tables = new TreeSet<>();
            try (ResultSet rs = md.getTables(catalog, null, "%", new String[]{"TABLE"})) {
                while (rs.next()) {
                    String name = rs.getString("TABLE_NAME");
                    if (isAllowedBusinessTable(name)) {
                        tables.add(name);
                    }
                }
            }
            for (String t : tables) {
                result.add(new TableMeta(t, readTableComment(md, catalog, t)));
            }
        } catch (SQLException e) {
            log.error("[表单配置] 列出业务表失败", e);
        }
        return result;
    }

    /** 读取某表的所有列（表.列 + 注释 + MySQL 类型 + 主键/审计 + 是否可配） */
    public List<ColumnMeta> listTableColumns(String tableName) {
        List<ColumnMeta> result = new ArrayList<>();
        if (!StringUtils.hasText(tableName)) return result;
        if (!isAllowedBusinessTable(tableName)) {
            throw new IllegalArgumentException("禁止访问受保护的系统表: " + tableName);
        }
        try (Connection conn = dataSource.getConnection()) {
            DatabaseMetaData md = conn.getMetaData();
            String catalog = conn.getCatalog();

            Set<String> pks = readPrimaryKeys(md, catalog, tableName);
            try (ResultSet rs = md.getColumns(catalog, null, tableName, "%")) {
                while (rs.next()) {
                    String column = rs.getString("COLUMN_NAME");
                    String type = rs.getString("TYPE_NAME");
                    String remark = rs.getString("REMARKS");
                    boolean pri = pks.contains(column);
                    boolean audit = AUDIT_COLUMNS.contains(column);
                    boolean configurable = !pri && !audit;
                    result.add(new ColumnMeta(tableName, column,
                            StringUtils.hasText(remark) ? remark : column,
                            normalizeType(type), remark, pri, audit, configurable));
                }
            }
        } catch (SQLException e) {
            log.error("[表单配置] 读取表列失败 table={}", tableName, e);
        }
        return result;
    }

    /* ==================== 2. 绑定配置 / 字段清单 CRUD ==================== */

    /** 读取 flow 的绑定配置 + 字段清单；未配置时返回仅含 flowCode 的空视图 */
    public FormConfigVO getConfig(String flowCode) {
        FlowFormConfig cfg = getConfigByCode(flowCode);
        List<FieldItem> fields = listFieldsOf(flowCode).stream().map(this::toItem).toList();
        if (cfg == null) return new FormConfigVO(flowCode, null, null, null, null, null, null, fields);
        return new FormConfigVO(cfg.getFlowCode(), cfg.getFlowName(), cfg.getMainTable(), cfg.getBizType(),
                cfg.getStatusField(), cfg.getMessageField(), cfg.getFlowInstanceField(), fields);
    }

    /**
     * 保存 flow 的绑定配置 + 字段清单。
     * <p><b>强制约束：</b> mainTable 必须非空，否则抛错（flow 必须先绑定主表）。
     * <p>字段清单采用「整体替换」语义：先删旧（按 flowCode 物理删除），再写入新清单。
     */
    @Transactional(rollbackFor = Exception.class)
    public void saveConfig(SaveConfigRequest req) {
        if (req == null || !StringUtils.hasText(req.flowCode())) {
            throw new IllegalArgumentException("flowCode 不能为空");
        }
        if (!StringUtils.hasText(req.mainTable())) {
            throw new IllegalArgumentException("流程必须先绑定一张主表");
        }
        if (!isAllowedBusinessTable(req.mainTable())) {
            throw new IllegalArgumentException("禁止将流程绑定到受保护的系统表: " + req.mainTable());
        }

        // upsert 绑定配置
        FlowFormConfig cfg = getConfigByCode(req.flowCode());
        if (cfg == null) {
            cfg = new FlowFormConfig();
            cfg.setFlowCode(req.flowCode());
            cfg.setCreateTime(java.time.LocalDateTime.now());
        } else {
            cfg.setUpdateTime(java.time.LocalDateTime.now());
        }
        cfg.setFlowName(req.flowName());
        cfg.setMainTable(req.mainTable());
        cfg.setBizType(req.bizType());
        cfg.setStatusField(req.statusField());
        cfg.setMessageField(req.messageField());
        cfg.setFlowInstanceField(req.flowInstanceField());
        cfg.setDeleted(0);
        if (cfg.getId() == null) {
            formConfigMapper.insert(cfg);
        } else {
            formConfigMapper.updateById(cfg);
        }

        // 整体替换字段清单
        formFieldMapper.delete(new LambdaQueryWrapper<FlowFormField>()
                .eq(FlowFormField::getFlowCode, req.flowCode()));
        List<FieldItem> items = req.fields() == null ? List.of() : req.fields();
        for (FieldItem item : items) {
            if (item != null && StringUtils.hasText(item.tableName()) && !isAllowedBusinessTable(item.tableName())) {
                throw new IllegalArgumentException("禁止在字段清单中绑定受保护的系统表: " + item.tableName());
            }
        }
        int order = 0;
        for (FieldItem item : items) {
            FlowFormField f = new FlowFormField();
            f.setFlowCode(req.flowCode());
            f.setFieldKey(item.fieldKey());
            f.setTableName(item.tableName());
            f.setColumnName(item.columnName());
            f.setLabel(item.label());
            f.setColumnType(item.columnType());
            f.setColumnComment(item.columnComment());
            f.setIsPri(item.primaryKey() ? 1 : 0);
            f.setIsAudit(item.audit() ? 1 : 0);
            f.setConfigurable(item.configurable() ? 1 : 0);
            f.setFieldOrder(order++);
            f.setDeleted(0);
            formFieldMapper.insert(f);
        }
        log.info("[表单配置] 已保存 flow={} mainTable={} bizType={} fields={}", req.flowCode(), req.mainTable(), req.bizType(), req.fields() == null ? 0 : req.fields().size());
    }

    /**
     * 返回该 flow 的「可配字段清单」（排好序，供流程设计器「字段权限」Tab / 运行态动态表单读取）。
     * 未绑定主表或无字段时返回空列表。
     */
    public List<FieldItem> listFieldsForPermission(String flowCode) {
        return listFieldsOf(flowCode).stream()
                .filter(f -> f.getConfigurable() != null && f.getConfigurable() == 1)
                .sorted(Comparator.comparing(FlowFormField::getFieldOrder, Comparator.nullsLast(Integer::compareTo)))
                .map(this::toItem)
                .toList();
    }

    /**
     * 返回【全部 flow 的并集】可配字段清单（供设计器「字段权限」Tab 的 nodeExt 无状态接口使用）。
     * <p>nodeExt 接口不感知 flowCode，故此处返回所有已绑定流程字段的并集，
     * 前端再按当前 flowCode 调用 {@link #listFieldsForPermission(String)} 精确覆写到单 flow。
     * <p>按 fieldKey（表.列）去重，未绑定任何主表时返回空列表。
     */
    public List<FieldItem> listAllFieldsForPermission() {
        List<FlowFormField> all = formFieldMapper.selectList(
                new LambdaQueryWrapper<FlowFormField>()
                        .eq(FlowFormField::getDeleted, 0)
                        .orderByAsc(FlowFormField::getFieldOrder));
        return all.stream()
                .filter(f -> f.getConfigurable() != null && f.getConfigurable() == 1)
                .collect(Collectors.toMap(FlowFormField::getFieldKey, x -> x, (a, b) -> a, LinkedHashMap::new))
                .values().stream()
                .sorted(Comparator.comparing(FlowFormField::getFieldOrder, Comparator.nullsLast(Integer::compareTo)))
                .map(this::toItem)
                .toList();
    }

    /** 删除 flow 的绑定配置（含字段清单） */
    @Transactional(rollbackFor = Exception.class)
    public void deleteConfig(String flowCode) {
        if (!StringUtils.hasText(flowCode)) return;
        FlowFormConfig cfg = getConfigByCode(flowCode);
        if (cfg != null) {
            cfg.setDeleted(1);
            cfg.setUpdateTime(java.time.LocalDateTime.now());
            formConfigMapper.updateById(cfg);
        }
        formFieldMapper.delete(new LambdaQueryWrapper<FlowFormField>().eq(FlowFormField::getFlowCode, flowCode));
    }

    /* ==================== 私有工具 ==================== */

    private FlowFormConfig getConfigByCode(String flowCode) {
        if (!StringUtils.hasText(flowCode)) return null;
        return formConfigMapper.selectOne(new LambdaQueryWrapper<FlowFormConfig>()
                .eq(FlowFormConfig::getDeleted, 0)
                .eq(FlowFormConfig::getFlowCode, flowCode)
                .last("LIMIT 1"));
    }

    private List<FlowFormField> listFieldsOf(String flowCode) {
        if (!StringUtils.hasText(flowCode)) return List.of();
        return formFieldMapper.selectList(new LambdaQueryWrapper<FlowFormField>()
                .eq(FlowFormField::getDeleted, 0)
                .eq(FlowFormField::getFlowCode, flowCode));
    }

    private FieldItem toItem(FlowFormField f) {
        return new FieldItem(f.getFieldKey(), f.getTableName(), f.getColumnName(),
                f.getLabel(), f.getColumnType(), f.getColumnComment(),
                f.getIsPri() != null && f.getIsPri() == 1,
                f.getIsAudit() != null && f.getIsAudit() == 1,
                f.getConfigurable() != null && f.getConfigurable() == 1,
                f.getConfigurable() != null && f.getConfigurable() == 1 ? "readonly" : null);
    }

    private Set<String> readPrimaryKeys(DatabaseMetaData md, String catalog, String table) throws SQLException {
        Set<String> pks = new HashSet<>();
        try (ResultSet rs = md.getPrimaryKeys(catalog, null, table)) {
            while (rs.next()) pks.add(rs.getString("COLUMN_NAME"));
        }
        return pks;
    }

    private String readTableComment(DatabaseMetaData md, String catalog, String table) {
        try (ResultSet rs = md.getTables(catalog, null, table, new String[]{"TABLE"})) {
            if (rs.next()) {
                String remark = rs.getString("REMARKS");
                return StringUtils.hasText(remark) ? remark : table;
            }
        } catch (SQLException e) {
            log.debug("[表单配置] 读取表注释失败 table={}", table, e);
        }
        return table;
    }

    /** JDBC TYPE_NAME → 小写 MySQL 类型，便于展示 */
    private String normalizeType(String type) {
        if (!StringUtils.hasText(type)) return "";
        int idx = type.indexOf('(');
        String base = (idx > 0 ? type.substring(0, idx) : type).trim().toLowerCase(Locale.ROOT);
        return base + (idx > 0 ? type.substring(idx) : "");
    }
}