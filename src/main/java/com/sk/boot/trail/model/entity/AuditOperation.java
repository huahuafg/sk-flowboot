package com.sk.boot.trail.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 操作审计轨迹（SHA-256 哈希链）
 *
 * @author sk
 */
@Data
@TableName("flw_audit_operation")
public class AuditOperation implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 业务类型(workflow/rbac/...) */
    private String bizType;

    /** 业务ID(流程实例ID/任务ID等) */
    private String bizId;

    /** 动作(start/approve/transfer/delegate/addSign/reject/revoke) */
    private String action;

    /** 操作人 */
    private String operator;

    /** 操作时间 */
    private LocalDateTime operateTime;

    /** 操作前状态(JSON) */
    private String beforeState;

    /** 操作后状态(JSON) */
    private String afterState;

    /** 操作明细(JSON) */
    private String detail;

    /** 上一条记录哈希(链首为空串) */
    private String prevHash;

    /** 本条记录SHA-256哈希 */
    private String curHash;

    /** 租户id */
    private String tenantId;
}
