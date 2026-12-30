package com.sk.boot.flowengine.spi;

import com.sk.boot.flowengine.designer.vo.ListenerVo;
import org.dromara.warm.flow.core.dto.Tree;

import java.util.Collections;
import java.util.List;

/**
 * 业务流程扩展 SPI（解耦流程引擎与具体业务模块）
 *
 * <p>具体业务模块（如 {@code com.sk.boot.biz.leave}、报销、采购等）实现本接口并注册为 Spring Bean，
 * 流程引擎通过 {@link BizFlowHandlerRegistry} 动态发现并调度，引擎本身零反向依赖任何具体业务。
 *
 * @author sk
 */
public interface BizFlowHandler {

    /**
     * 业务主表名（如 {@code biz_leave_request}），用于与 workflow_form 配置关联。
     */
    String getMainTable();

    /**
     * 业务稳定标识（如 {@code leave}），用于日志与历史固定编码兜底。
     */
    String getBizCode();

    /**
     * 构造业务单据展示标签（如 {@code 请假单 #12}）。
     * 若本处理器不匹配该实例，返回 {@code null}。
     */
    String buildBusinessLabel(Long instanceId, String businessId);

    /**
     * 构造语义化的业务待办事项名称（如 {@code 张三年假请假单}），供待办/已办/抄送/首页等列表突出展示。
     * <p>新增业务流程实现本方法即可统一沿用语义化事项标题规范；未覆盖时默认回退 {@link #buildBusinessLabel}。
     */
    default String buildBizTitle(Long instanceId, String businessId) {
        return buildBusinessLabel(instanceId, businessId);
    }

    /**
     * 当流程终态同步到达时，是否由业务侧接管状态回写（避免与通用 JDBC 同步双写冲突）。
     * 默认 {@code true}。
     */
    default boolean handlesStatusSync() {
        return true;
    }

    /**
     * 流程状态变更回调（例如定时超时自动审批、通用入口 /api/v1/flow/* 触发终态时回写业务状态）。
     */
    default void onFlowStatusChanged(Long instanceId, String businessId, int flowStatus, String message) {
        // 默认空实现，由具体业务按需覆盖
    }

    /**
     * 向流程设计器注册本业务可用的自定义表单路径树节点。
     */
    default List<Tree> getFormPathTrees() {
        return Collections.emptyList();
    }

    /**
     * 向流程设计器注册本业务提供的节点级监听器。
     */
    default List<ListenerVo> getNodeListeners() {
        return Collections.emptyList();
    }
}
