package com.sk.boot.biz.leave.controller;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.sk.boot.biz.leave.model.entity.LeaveRequest;
import com.sk.boot.biz.leave.service.LeaveRequestService;
import com.sk.boot.common.result.Result;
import com.sk.boot.flowengine.controller.AbstractBizFlowController;
import com.sk.boot.flowengine.service.AbstractBizFlowService;
import com.sk.boot.flowengine.service.FlowEngineService;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 请假申请业务接口（独立业务模块，通过公共父类接入流程能力）
 *
 * @author sk
 */
@Tag(name = "请假申请")
@RestController
@RequestMapping("/api/v1/leave")
@RequiredArgsConstructor
public class LeaveRequestController extends AbstractBizFlowController<LeaveRequest> {

    private final LeaveRequestService leaveRequestService;
    private final FlowEngineService flowEngineService;

    @Override
    protected AbstractBizFlowService<LeaveRequest> getBizService() {
        return leaveRequestService;
    }

    @Override
    protected FlowEngineService getFlowEngineService() {
        return flowEngineService;
    }

    @Override
    protected LeaveRequest doSaveDraft(LeaveRequest request) {
        return leaveRequestService.saveDraft(request);
    }

    @Override
    protected LeaveRequest doStartFlow(LeaveRequest request) {
        return leaveRequestService.startFlow(request);
    }

    @GetMapping("/my-list")
    public Result<Page<LeaveRequest>> myList(
            @RequestParam(defaultValue = "1") int pageNum,
            @RequestParam(defaultValue = "10") int pageSize) {
        return Result.success(leaveRequestService.pageMyList(pageNum, pageSize));
    }
}
