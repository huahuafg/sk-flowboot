package com.sk.boot.flowengine.model.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import com.sk.boot.common.base.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 流程-主表单绑定配置（表驱动、多表）
 *
 * <p>记录一个 flow 绑定到的主表 + 关联表（关联表通过字段清单的 table_name 体现）+ 通用状态同步列。
 * 主表必填；字段清单见 {@link FlowFormField}。
 *
 * @author sk
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("workflow_form")
public class FlowFormConfig extends BaseEntity {

    /** 流程编码 */
    private String flowCode;

    /** 流程名称（可读） */
    private String flowName;

    /** 主表（必填，字段清单的来源表之一） */
    private String mainTable;

    /** 业务类型标识（选填；一表多流程时用于业务路由，如 reimbursement_major） */
    private String bizType;

    /** 业务状态字段（表.列，通用状态同步用，如 biz_leave_request.status） */
    private String statusField;

    /** 审批结果消息字段（表.列，如 biz_leave_request.result_message） */
    private String messageField;

    /** 流程实例ID字段（表.列，如 biz_leave_request.flow_instance_id） */
    private String flowInstanceField;

    /** 删除标志(0未删 1删) */
    private Integer deleted;
}