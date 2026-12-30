package com.sk.boot.biz.leave.flow;

import com.sk.boot.biz.leave.listener.LeaveNodeListener;
import com.sk.boot.biz.leave.model.entity.LeaveRequest;
import com.sk.boot.biz.leave.service.LeaveRequestService;
import com.sk.boot.flowengine.designer.vo.ListenerVo;
import com.sk.boot.flowengine.spi.BizFlowHandler;
import lombok.RequiredArgsConstructor;
import org.dromara.warm.flow.core.dto.Tree;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.List;

/**
 * 请假业务流程 SPI 适配器
 *
 * <p>向流程引擎公共层注册请假单的摘要展示、终态同步回调、设计器表单路径及节点监听器，
 * 使 {@code com.sk.boot.flowengine} 无需硬编码或依赖请假业务类。
 *
 * @author sk
 */
@Component
@RequiredArgsConstructor
public class LeaveBizFlowHandler implements BizFlowHandler {

    private final LeaveRequestService leaveRequestService;

    @Override
    public String getMainTable() {
        return "biz_leave_request";
    }

    @Override
    public String getBizCode() {
        return "leave";
    }

    @Override
    public String buildBusinessLabel(Long instanceId, String businessId) {
        LeaveRequest leave = findLeave(instanceId, businessId);
        if (leave != null && leave.getId() != null) {
            return "请假单 #" + leave.getId();
        }
        return null;
    }

    @Override
    public String buildBizTitle(Long instanceId, String businessId) {
        LeaveRequest leave = findLeave(instanceId, businessId);
        if (leave != null) {
            return leaveRequestService.buildSemanticTitle(leave);
        }
        return null;
    }

    private LeaveRequest findLeave(Long instanceId, String businessId) {
        if (instanceId != null) {
            LeaveRequest leave = leaveRequestService.getByInstanceId(instanceId);
            if (leave != null) {
                return leave;
            }
        }
        if (StringUtils.hasText(businessId) && businessId.trim().matches("\\d+")) {
            return leaveRequestService.getById(Long.valueOf(businessId.trim()));
        }
        return null;
    }

    @Override
    public void onFlowStatusChanged(Long instanceId, String businessId, int flowStatus, String message) {
        Long bizId = null;
        if (StringUtils.hasText(businessId)) {
            try {
                bizId = Long.valueOf(businessId.trim());
            } catch (NumberFormatException ignored) {
            }
        }
        if (bizId == null && instanceId != null) {
            LeaveRequest leave = leaveRequestService.getByInstanceId(instanceId);
            if (leave != null) {
                bizId = leave.getId();
            }
        }
        if (bizId != null) {
            leaveRequestService.syncStatusFromFlowStatus(bizId, instanceId, flowStatus, message);
        }
    }

    @Override
    public List<Tree> getFormPathTrees() {
        Tree oaGroup = new Tree();
        oaGroup.setId("oa");
        oaGroup.setName("OA办公");
        oaGroup.setParentId("0");

        Tree leaveForm = new Tree();
        leaveForm.setId("oa_leave");
        leaveForm.setName("请假申请");
        leaveForm.setParentId("oa");

        return List.of(oaGroup, leaveForm);
    }

    @Override
    public List<ListenerVo> getNodeListeners() {
        String className = LeaveNodeListener.class.getName();
        return List.of(
                new ListenerVo("assignment", className, "请假流程节点监听器（任务分配/完成日志）"),
                new ListenerVo("finish", className, "请假流程节点监听器（任务分配/完成日志）")
        );
    }
}
