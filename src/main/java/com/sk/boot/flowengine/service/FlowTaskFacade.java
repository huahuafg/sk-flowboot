package com.sk.boot.flowengine.service;

import com.sk.boot.flowengine.model.dto.FlowActionDTO;
import com.sk.boot.flowengine.model.dto.FlowApproveDTO;
import com.sk.boot.flowengine.model.dto.FlowStartDTO;
import com.sk.boot.trail.service.AuditOperationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 流程任务门面（业务统一入口）
 * <p>
 * 聚合：流程引擎动作 + 审计哈希链埋点。对外屏蔽 warm-flow 名称，
 * 所有审批动作均在此完成"执行 + 存证"。
 * </p>
 *
 * @author sk
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FlowTaskFacade {

    private static final String BIZ_TYPE = "workflow";

    private final FlowEngineService flowEngineService;
    private final AuditOperationService auditOperationService;

    @Transactional(rollbackFor = Exception.class)
    public Object start(FlowStartDTO dto) {
        Object result = flowEngineService.startFlow(dto);
        auditOperationService.record(BIZ_TYPE, dto.getBusinessId(), "start", dto);
        return result;
    }

    @Transactional(rollbackFor = Exception.class)
    public Object approve(FlowApproveDTO dto) {
        Object result = flowEngineService.approve(dto);
        auditOperationService.record(BIZ_TYPE, String.valueOf(dto.getTaskId()), "approve", dto);
        return result;
    }

    @Transactional(rollbackFor = Exception.class)
    public Object revoke(FlowActionDTO dto) {
        Object result = flowEngineService.revoke(dto.getInstanceId(), dto);
        auditOperationService.record(BIZ_TYPE, String.valueOf(dto.getInstanceId()), "revoke", dto);
        return result;
    }

    @Transactional(rollbackFor = Exception.class)
    public Object transfer(FlowApproveDTO dto) {
        Object result = flowEngineService.transfer(dto);
        auditOperationService.record(BIZ_TYPE, String.valueOf(dto.getTaskId()), "transfer", dto);
        return result;
    }

    @Transactional(rollbackFor = Exception.class)
    public Object depute(FlowApproveDTO dto) {
        Object result = flowEngineService.depute(dto);
        auditOperationService.record(BIZ_TYPE, String.valueOf(dto.getTaskId()), "depute", dto);
        return result;
    }

    @Transactional(rollbackFor = Exception.class)
    public Object addSign(FlowApproveDTO dto) {
        Object result = flowEngineService.addSign(dto);
        auditOperationService.record(BIZ_TYPE, String.valueOf(dto.getTaskId()), "addSign", dto);
        return result;
    }

    @Transactional(rollbackFor = Exception.class)
    public Object reduction(FlowApproveDTO dto) {
        Object result = flowEngineService.reduction(dto);
        auditOperationService.record(BIZ_TYPE, String.valueOf(dto.getTaskId()), "reduction", dto);
        return result;
    }

    @Transactional(rollbackFor = Exception.class)
    public boolean terminate(FlowActionDTO dto) {
        boolean result = flowEngineService.terminate(dto);
        auditOperationService.record(BIZ_TYPE, String.valueOf(dto.getInstanceId()), "terminate", dto);
        return result;
    }
}