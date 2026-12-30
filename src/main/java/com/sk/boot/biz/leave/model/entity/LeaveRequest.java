package com.sk.boot.biz.leave.model.entity;

import com.baomidou.mybatisplus.annotation.*;
import com.sk.boot.common.base.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * 请假申请业务实体（独立业务模块 com.sk.boot.biz.leave）
 *
 * <p>与流程引擎通过 {@code flowInstanceId} 松耦合关联，不侵入流程引擎公共包。
 *
 * @author sk
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("biz_leave_request")
public class LeaveRequest extends BaseEntity {

    /** 流程实例ID（发起后回写） */
    private Long flowInstanceId;

    /** 申请人（用户名） */
    private String applicant;

    /** 申请人姓名 */
    private String applicantName;

    /** 部门ID */
    private Long deptId;

    /** 部门名称 */
    private String deptName;

    /** 请假类型 */
    private String leaveType;

    /** 开始日期 */
    private LocalDate startDate;

    /** 结束日期 */
    private LocalDate endDate;

    /** 请假天数 */
    private BigDecimal days;

    /** 请假事由 */
    private String reason;

    /** 业务状态(0草稿 1审批中 2已通过 3已驳回 4已撤销 5已终止) */
    private Integer status;

    /** 审批结果意见 */
    private String resultMessage;

    /** 语义化事项标题（如「张三年假请假单」，动态计算不持久化） */
    @TableField(exist = false)
    private String title;

    /** 下一步处理人（逗号分隔，如 "user:1,user:2"，不持久化到数据库） */
    @TableField(exist = false)
    private String nextHandler;

    /** 租户id */
    private String tenantId;

    /** 创建人 */
    @TableField(fill = FieldFill.INSERT)
    private String createBy;

    /** 更新人 */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private String updateBy;

    /** 删除标志 */
    @TableLogic
    private String isDeleted;
}
