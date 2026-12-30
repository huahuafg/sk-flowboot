package com.sk.boot.flowengine.model.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

/**
 * 流程抄送记录
 *
 * <p>节点扩展属性 {@code users1} 中配置的抄送人，在任务分配（GlobalListener.assignment）
 * 时写入本表，供业务系统查询"我收到的抄送"。
 *
 * @author sk
 */
@Data
@TableName("flw_carbon_copy")
public class FlowCarbonCopy implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 流程编码 */
    private String flowCode;

    /** 流程实例id */
    private Long instanceId;

    /** 任务id */
    private Long taskId;

    /** 节点编码 */
    private String nodeCode;

    /** 节点名称 */
    private String nodeName;

    /** 抄送人（用户标识，多个用英文逗号隔开） */
    private String ccUsers;

    /** 业务id */
    private String businessId;

    /** 是否已读（0未读 1已读） */
    private Integer readFlag;

    /** 租户id */
    private String tenantId;

    /** 创建时间 */
    private Date createTime;
}
