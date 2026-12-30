package com.sk.boot.flowengine.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 流程节点字段权限配置
 *
 * @author sk
 */
@Data
@TableName("flw_field_permission")
public class FlowFieldPermission implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 流程编码 */
    private String flowCode;

    /** 节点编码 */
    private String nodeCode;

    /** 字段标识 */
    private String fieldKey;

    /** 字段名称 */
    private String fieldLabel;

    /** 权限(readonly只读 edit编辑 hidden隐藏) */
    private String permission;

    /** 租户id */
    private String tenantId;
}
