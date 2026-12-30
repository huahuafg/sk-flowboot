package com.sk.boot.flowengine.service;

import com.sk.boot.flowengine.spi.BizFlowHandler;
import com.sk.boot.flowengine.spi.BizFlowHandlerRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.warm.flow.core.entity.Instance;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 流程-业务表通用状态同步服务（表驱动，按绑定配置回写）
 *
 * <p>依据「绑定表单」配置（workflow_form），在流程运行过程中把引擎数据
 * 通用回写到业务主表：
 * <ul>
 *   <li>流程发起/流转时：写入 流程实例ID字段（flow_instance_id）+ 状态字段=审批中</li>
 *   <li>流程结束/终止/驳回/作废等终态时：写入 状态字段 + 审批结果字段（审批意见）</li>
 * </ul>
 *
 * <p><b>容错机制（均不抛异常，绝不影响流程主流程）：</b>
 * <ul>
 *   <li>未配置绑定 / 未绑主表 / 三个字段未配置 → 静默跳过（三个字段均为可选）</li>
 *   <li>每列独立 UPDATE、独立 try/catch：单列失败（列不存在/类型不匹配）仅告警，不影响其他列</li>
 *   <li>状态列类型自适应：数值型列写状态码（1/2/4/8…），字符串型列写中文标签（审批中/审批通过…）</li>
 *   <li>列类型探测结果按 表.列 缓存，避免重复查 information_schema</li>
 * </ul>
 *
 * @author sk
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FlowBizSyncService {

    private final JdbcTemplate jdbcTemplate;
    private final FlowFormConfigService flowFormConfigService;
    private final BizFlowHandlerRegistry bizFlowHandlerRegistry;

    /** 数值型 MySQL 类型（状态列为此类型时写状态码，否则写中文标签） */
    private static final Set<String> NUMERIC_TYPES = Set.of(
            "int", "bigint", "smallint", "tinyint", "mediumint", "bit", "decimal", "numeric");

    /** 运行中状态（assignment 时写入）：1=审批中 */
    private static final String STATUS_RUNNING = "1";

    /** 列类型缓存：key = table.column，value = data_type（小写） */
    private final Map<String, String> columnTypeCache = new ConcurrentHashMap<>();

    /* ==================== 对外入口（由 FlowGlobalListener 调用） ==================== */

    /**
     * 流程发起/流转时同步：写实例ID + 状态=审批中（幂等，可重复触发）
     */
    public void syncRunning(String flowCode, Instance instance) {
        doSync(flowCode, instance, STATUS_RUNNING, null);
    }

    /**
     * 流程到达终态时同步：写状态 + 审批结果（message 可为空）
     * <p>由调用方保证仅在终态时调用；中间审批不调用此方法，避免结果列被中间意见覆盖。
     */
    public void syncFinished(String flowCode, Instance instance, String message) {
        doSync(flowCode, instance, instance == null ? null : instance.getFlowStatus(), message);
    }

    /* ==================== 流程重置：业务数据通用回滚 ==================== */

    /**
     * 管理员重置流程（删除实例）时，按绑定配置通用回滚业务表数据：
     * <ul>
     *   <li>流程实例ID字段 → 清空（NULL）</li>
     *   <li>状态字段 → 重置为初始状态（数值列写 0，字符串列写「待提交」）</li>
     *   <li>审批结果字段 → 清空（NULL）</li>
     * </ul>
     * 三个字段均为可选：未配置静默跳过；单列失败仅告警，不影响重置主流程。
     */
    public void resetBizOnFlowReset(String flowCode, Instance instance) {
        if (isBlank(flowCode) || instance == null) {
            return;
        }
        try {
            FlowFormConfigService.FormConfigVO cfg = flowFormConfigService.getConfig(flowCode);
            if (cfg == null || isBlank(cfg.mainTable())) {
                return; // 未绑定主表：未启用通用同步，静默跳过
            }
            String businessId = instance.getBusinessId();
            if (isBlank(businessId)) {
                log.warn("[通用重置] flowCode={} 实例 businessId 为空，跳过业务数据重置", flowCode);
                return;
            }
            String mainTable = cfg.mainTable().trim();
            if (!FlowFormConfigService.isAllowedBusinessTable(mainTable)) {
                log.warn("[通用重置] 拒绝操作受保护系统表: {}", mainTable);
                return;
            }
            if (notBlank(cfg.flowInstanceField())) {
                updateColumn(mainTable, resolveColumn(mainTable, cfg.flowInstanceField()), null, businessId, "重置-清空实例ID");
            }
            if (notBlank(cfg.statusField())) {
                String statusCol = resolveColumn(mainTable, cfg.statusField());
                Object initVal = resolveStatusValue(mainTable, statusCol, "0");
                updateColumn(mainTable, statusCol, initVal, businessId, "重置-状态");
            }
            if (notBlank(cfg.messageField())) {
                updateColumn(mainTable, resolveColumn(mainTable, cfg.messageField()), null, businessId, "重置-清空审批结果");
            }
        } catch (Exception e) {
            // 任何异常都不影响重置主流程
            log.warn("[通用重置] flowCode={} 业务数据重置失败（忽略）: {}", flowCode, e.getMessage());
        }
    }

    /* ==================== 业务 → 流程编码解析 ==================== */

    /**
     * 按业务主表名（+可选业务类型标识）解析流程编码（workflow_form 绑定配置）。
     *
     * <p>解析规则（三级）：
     * <ol>
     *   <li>指定 bizType → 精确匹配 main_table + biz_type，未命中抛异常（配置缺失/写错）</li>
     *   <li>未指定 bizType → 按主表查全部绑定：唯一 → 直接返回（一表一流程，缺省零配置）</li>
     *   <li>多条绑定且无法区分 → 抛异常并列出候选，明确提示两种解决方式</li>
     * </ol>
     *
     * @param mainTable 业务主表名（如 biz_leave_request）
     * @param bizType   业务类型标识，可空；一表多流程时由业务提供（如 reimbursement_major）
     * @return 绑定的流程编码；未绑定任何流程返回 null（调用方自行回退）
     * @throws IllegalStateException 一表多流程且无法区分时（业务必须显式路由）
     */
    public String resolveFlowCodeByMainTable(String mainTable, String bizType) {
        if (mainTable == null || mainTable.isBlank()) return null;

        // 1) 精确匹配：main_table + biz_type
        if (bizType != null && !bizType.isBlank()) {
            var exact = jdbcTemplate.queryForList(
                    "SELECT flow_code FROM workflow_form WHERE main_table = ? AND biz_type = ? AND deleted = 0 LIMIT 1",
                    String.class, mainTable, bizType);
            if (!exact.isEmpty()) return exact.get(0);
            throw new IllegalStateException(String.format(
                    "业务表 %s 未绑定 biz_type='%s' 的流程，请检查设计器「绑定表单」的业务类型标识配置", mainTable, bizType));
        }

        // 2) 按主表查全部绑定
        var rows = jdbcTemplate.queryForList(
                "SELECT flow_code, biz_type FROM workflow_form WHERE main_table = ? AND deleted = 0",
                mainTable);
        if (rows.isEmpty()) return null;
        if (rows.size() == 1) return (String) rows.get(0).get("flow_code");

        // 3) 一表多流程且业务未显式路由 → 拒绝猜测
        String candidates = rows.stream()
                .map(r -> r.get("flow_code") + (r.get("biz_type") == null ? "" : "(biz_type=" + r.get("biz_type") + ")"))
                .reduce((a, b) -> a + ", " + b).orElse("");
        throw new IllegalStateException(String.format(
                "业务表 %s 绑定了 %d 条流程 [%s]。请二选一：① 在业务 Service 中覆盖 resolveFlowCode() 通过 resolveByBizType() 显式路由；"
                        + "② 在设计器为每条流程配置不同的业务类型标识并在业务发起时传入", mainTable, rows.size(), candidates));
    }

    /* ==================== 内部实现 ==================== */

    private void doSync(String flowCode, Instance instance, String flowStatus, String message) {
        if (flowCode == null || flowCode.isBlank() || instance == null) {
            return;
        }
        try {
            FlowFormConfigService.FormConfigVO cfg = flowFormConfigService.getConfig(flowCode);
            if (cfg == null || isBlank(cfg.mainTable())) {
                return; // 未绑定主表：未启用通用同步，静默跳过
            }
            String businessId = instance.getBusinessId();
            if (isBlank(businessId)) {
                log.warn("[通用同步] flowCode={} 实例 businessId 为空，跳过回写", flowCode);
                return;
            }
            String mainTable = cfg.mainTable().trim();
            if (!FlowFormConfigService.isAllowedBusinessTable(mainTable)) {
                log.warn("[通用同步] 拒绝向受保护系统表写入: {}", mainTable);
                return;
            }

            // 优先委托业务 SPI 处理状态同步，避免双轨写入不同口径的状态码（例如 warm-flow 的 8 vs 业务层的 2）
            Optional<BizFlowHandler> spiHandler = bizFlowHandlerRegistry.findByMainTable(mainTable);
            boolean spiHandlesStatus = spiHandler.map(BizFlowHandler::handlesStatusSync).orElse(false);

            // 实例ID字段始终可安全回写
            if (notBlank(cfg.flowInstanceField())) {
                updateColumn(mainTable, resolveColumn(mainTable, cfg.flowInstanceField()), instance.getId(), businessId, "实例ID");
            }

            if (spiHandlesStatus) {
                if (notBlank(flowStatus) && !STATUS_RUNNING.equals(flowStatus)) {
                    try {
                        int fs = Integer.parseInt(flowStatus);
                        spiHandler.get().onFlowStatusChanged(instance.getId(), businessId, fs, message);
                    } catch (NumberFormatException ignored) {
                    }
                }
                return;
            }

            // 未注册业务 SPI 时，走表驱动通用兜底回写
            if (notBlank(cfg.statusField()) && notBlank(flowStatus)) {
                String statusCol = resolveColumn(mainTable, cfg.statusField());
                Object statusVal = resolveStatusValue(mainTable, statusCol, flowStatus);
                updateColumn(mainTable, statusCol, statusVal, businessId, "状态");
            }
            if (notBlank(cfg.messageField()) && message != null) {
                updateColumn(mainTable, resolveColumn(mainTable, cfg.messageField()), truncate(message, 500), businessId, "审批结果");
            }
        } catch (Exception e) {
            // 任何异常都不影响流程主流程
            log.warn("[通用同步] flowCode={} 回写失败（忽略）: {}", flowCode, e.getMessage());
        }
    }

    /** 单列回写：独立 try/catch，失败仅告警 */
    private void updateColumn(String table, String column, Object value, String businessId, String label) {
        try {
            String sql = "UPDATE " + safeIdent(table) + " SET " + safeIdent(column) + " = ? WHERE id = ?";
            int rows = jdbcTemplate.update(sql, value, Long.valueOf(businessId));
            if (rows > 0) {
                log.info("[通用同步] {} {}.{} = {} (businessId={})", label, table, column, value, businessId);
            } else {
                log.warn("[通用同步] {} 未命中业务行: {}.{} WHERE id={}", label, table, column, businessId);
            }
        } catch (Exception e) {
            log.warn("[通用同步] {} 回写失败（忽略）: {}.{} = {}, 原因: {}", label, table, column, value, e.getMessage());
        }
    }

    /**
     * 状态值自适应：数值型列写状态码，字符串型列写中文标签
     */
    private Object resolveStatusValue(String table, String column, String flowStatus) {
        String type = columnType(table, column);
        if (type != null && NUMERIC_TYPES.contains(type)) {
            try {
                return Integer.valueOf(flowStatus);
            } catch (NumberFormatException e) {
                return flowStatus;
            }
        }
        return flowStatusText(flowStatus);
    }

    /** 查列类型（information_schema，带缓存）；查询失败返回 null（按字符串处理） */
    private String columnType(String table, String column) {
        String key = table + "." + column;
        return columnTypeCache.computeIfAbsent(key, k -> {
            try {
                var list = jdbcTemplate.queryForList(
                        "SELECT DATA_TYPE FROM information_schema.COLUMNS "
                                + "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = ? AND COLUMN_NAME = ?",
                        String.class, table, column);
                return list.isEmpty() ? null : list.get(0).toLowerCase();
            } catch (Exception e) {
                log.warn("[通用同步] 查询列类型失败: {}, 原因: {}", k, e.getMessage());
                return null;
            }
        });
    }

    /** 流程状态码 → 中文标签（与 FlowEngineService.flowStatusText 保持一致） */
    private String flowStatusText(String flowStatus) {
        if (flowStatus == null) return null;
        return switch (flowStatus) {
            case "0" -> "待提交";
            case "1" -> "审批中";
            case "2" -> "审批通过";
            case "3" -> "自动完成";
            case "4" -> "终止";
            case "5" -> "作废";
            case "6" -> "撤销";
            case "7" -> "取回";
            case "8" -> "已完成";
            case "9" -> "已退回";
            case "10" -> "失效";
            case "11" -> "拿回";
            case "12" -> "重启";
            case "13" -> "暂存";
            default -> flowStatus;
        };
    }

    /**
     * 解析绑定字段为「列名」：兼容 表.列 与裸列名两种写法。
     * <p>绑定配置存储格式为 {@code biz_leave_request.status}（表.列）。
     * 若带表前缀，表名必须与绑定的主表一致，否则拒绝（防止回写到主表之外的表）。
     *
     * @return 纯列名；表不匹配时抛 IllegalArgumentException
     */
    private String resolveColumn(String mainTable, String bound) {
        String b = bound.trim();
        int dot = b.indexOf('.');
        if (dot < 0) {
            return b; // 裸列名（兼容旧数据）
        }
        String tbl = b.substring(0, dot);
        String col = b.substring(dot + 1);
        if (!tbl.equalsIgnoreCase(mainTable)) {
            throw new IllegalArgumentException(
                    "绑定字段表名 " + tbl + " 与主表 " + mainTable + " 不一致: " + bound);
        }
        return col;
    }

    /** 表/列名白名单校验：仅允许字母数字下划线，防 SQL 注入（来自配置数据） */
    private String safeIdent(String ident) {
        if (ident == null || !ident.matches("[A-Za-z0-9_]+")) {
            throw new IllegalArgumentException("非法表/列名: " + ident);
        }
        return ident;
    }

    private String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
