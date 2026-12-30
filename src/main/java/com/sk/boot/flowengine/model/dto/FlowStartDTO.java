package com.sk.boot.flowengine.model.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.Data;

import java.io.Serializable;
import java.util.Map;

/**
 * 启动流程 DTO
 *
 * @author sk
 */
@Data
public class FlowStartDTO implements Serializable {

    @NotBlank(message = "业务ID不能为空")
    private String businessId;

    @NotBlank(message = "流程定义编码不能为空")
    private String flowCode;

    private String handler;

    private Map<String, Object> variables;

    private String message;

    /** 下一步处理人（逗号分隔，如 "user:1,user:2"，用于覆盖默认分配） */
    private String nextHandler;
}