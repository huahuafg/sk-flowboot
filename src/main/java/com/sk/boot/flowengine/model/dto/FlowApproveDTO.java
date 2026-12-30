package com.sk.boot.flowengine.model.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;
import org.dromara.warm.flow.core.enums.SkipType;

import java.io.Serializable;
import java.util.List;
import java.util.Map;

/**
 * 审批 DTO（通过 / 驳回 / 加签 / 委派 / 转办 共用）
 *
 * @author sk
 */
@Data
public class FlowApproveDTO implements Serializable {

    /**
     * 任务ID
     */
    @NotNull(message = "任务ID不能为空")
    private Long taskId;

    /**
     * 流程实例ID（用于taskId无效时兜底查找正确任务）
     */
    private Long instanceId;

    /**
     * 操作人，为空时由控制器自动填充当前登录用户
     */
    private String handler;

    /** 跳转类型：PASS=通过，REJECT=驳回 */
    private SkipType skipType;

    /** 下一个办理人（转办/委派时用） */
    private String nextHandler;

    /**
     * 下一步节点处理人选择映射（nodeCode → handlerId）
     */
    private Map<String, String> nextHandlerMap;

    /** 加签用户列表 */
    private List<String> addHandlers;

    /** 减签用户列表 */
    private List<String> reductionHandlers;

    private String message;

    private Map<String, Object> variables;
}
