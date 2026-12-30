package com.sk.boot.flowengine.model.dto;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.io.Serializable;
import java.util.Map;

/**
 * 流程动作 DTO（终止/挂起/撤销/驳回至指定节点等操作）
 *
 * @author sk
 */
@Data
public class FlowActionDTO implements Serializable {

    @NotNull(message = "实例ID不能为空")
    private Long instanceId;

    /**
     * 操作人，为空时使用当前登录用户
     */
    private String handler;

    /**
     * 驳回至指定节点时传入目标节点编码
     */
    private String nodeCode;

    private String message;

    private Map<String, Object> variables;
}
