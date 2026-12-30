/*
 *    Copyright 2024-2025, Warm-Flow (290631660@qq.com).
 *
 *    Licensed under the Apache License, Version 2.0 (the "License");
 *    you may not use this file except in compliance with the License.
 *    You may obtain a copy of the License at
 *
 *       https://www.apache.org/licenses/LICENSE-2.0
 *
 *    Unless required by applicable law or agreed to in writing, software
 *    distributed under the License is distributed on an "AS IS" BASIS,
 *    WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *    See the License for the specific language governing permissions and
 *    limitations under the License.
 */
package com.sk.boot.flowengine.designer.controller;

import com.sk.boot.flowengine.designer.dto.HandlerFeedBackDto;
import com.sk.boot.flowengine.designer.dto.HandlerQuery;
import com.sk.boot.flowengine.designer.service.WarmFlowService;
import com.sk.boot.flowengine.designer.vo.*;
import com.sk.boot.flowengine.service.FlowEngineService;
import lombok.RequiredArgsConstructor;
import org.dromara.warm.flow.core.FlowEngine;
import org.dromara.warm.flow.core.dto.ApiResult;
import org.dromara.warm.flow.core.dto.DefJson;
import org.dromara.warm.flow.core.dto.FlowDto;
import org.dromara.warm.flow.core.entity.Form;
import org.dromara.warm.flow.core.entity.HisTask;
import org.dromara.warm.flow.core.entity.Instance;
import org.dromara.warm.flow.core.entity.Task;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 设计器 Controller（已收口访问权限：设计态仅限流程管理员/系统管理员，运行态校验实例/任务权限）
 *
 * @author warm
 */
@RestController
@RequestMapping("/warm-flow")
@RequiredArgsConstructor
public class WarmFlowController {

    private final FlowEngineService flowEngineService;

    @PostMapping("/save-json")
    @PreAuthorize("@ss.hasPerm('flow:design:edit')")
    @Transactional(rollbackFor = Exception.class)
    public ApiResult<Void> saveJson(@RequestBody DefJson defJson,
                                    @RequestHeader(value = "onlyNodeSkip", required = false) Boolean onlyNodeSkip) throws Exception {
        return WarmFlowService.saveJson(defJson, onlyNodeSkip != null && onlyNodeSkip);
    }

    @GetMapping(value = {"/query-def", "/query-def/{id}"})
    @PreAuthorize("@ss.hasAnyPerm('flow:design:edit', 'flow:def:list')")
    public ApiResult<DefJson> queryDef(@PathVariable(value = "id", required = false) Long id) {
        return WarmFlowService.queryDef(id);
    }

    @GetMapping("/query-flow-chart/{id}")
    public ApiResult<DefJson> queryFlowChart(@PathVariable("id") Long id) {
        if (!flowEngineService.checkInstanceReadPermission(id)) {
            return ApiResult.fail("无权查看该流程实例流程图");
        }
        return WarmFlowService.queryFlowChart(id);
    }

    @GetMapping("/handler-type")
    @PreAuthorize("@ss.hasAnyPerm('flow:design:edit', 'flow:def:list')")
    public ApiResult<List<String>> handlerType() {
        return WarmFlowService.handlerType();
    }

    @GetMapping("/handler-result")
    @PreAuthorize("@ss.hasAnyPerm('flow:design:edit', 'flow:def:list')")
    public ApiResult<HandlerSelectVo> handlerResult(HandlerQuery query) {
        return WarmFlowService.handlerResult(query);
    }

    @GetMapping("/handler-feedback")
    @PreAuthorize("@ss.hasAnyPerm('flow:design:edit', 'flow:def:list')")
    public ApiResult<List<HandlerFeedBackVo>> handlerFeedback(HandlerFeedBackDto handlerFeedBackDto) {
        return WarmFlowService.handlerFeedback(handlerFeedBackDto);
    }

    @GetMapping("/handler-dict")
    @PreAuthorize("@ss.hasAnyPerm('flow:design:edit', 'flow:def:list')")
    public ApiResult<List<Dict>> handlerDict() {
        return WarmFlowService.handlerDict();
    }

    @Transactional(rollbackFor = Exception.class)
    @GetMapping("/published-form")
    @PreAuthorize("@ss.hasAnyPerm('flow:design:edit', 'flow:def:list')")
    public ApiResult<List<Form>> publishedForm() {
        return WarmFlowService.publishedForm();
    }

    @GetMapping("/form-content/{id}")
    @PreAuthorize("@ss.hasAnyPerm('flow:design:edit', 'flow:def:list')")
    public ApiResult<String> getFormContent(@PathVariable("id") Long id) {
        return WarmFlowService.getFormContent(id);
    }

    @Transactional(rollbackFor = Exception.class)
    @PostMapping("/form-content")
    @PreAuthorize("@ss.hasPerm('flow:design:edit')")
    public ApiResult<Void> saveFormContent(@RequestBody FlowDto flowDto) {
        return WarmFlowService.saveFormContent(flowDto);
    }

    @GetMapping(value = "/execute/load/{taskId}")
    public ApiResult<FlowDto> load(@PathVariable("taskId") Long taskId) {
        Task task = FlowEngine.taskService().getById(taskId);
        if (task == null || !flowEngineService.checkInstanceReadPermission(task.getInstanceId())) {
            return ApiResult.fail("无权查看该待办任务表单");
        }
        return WarmFlowService.load(taskId);
    }

    @GetMapping(value = "/execute/hisLoad/{taskId}")
    public ApiResult<FlowDto> hisLoad(@PathVariable("taskId") Long hisTaskId) {
        HisTask hisTask = FlowEngine.hisTaskService().getById(hisTaskId);
        if (hisTask == null || !flowEngineService.checkInstanceReadPermission(hisTask.getInstanceId())) {
            return ApiResult.fail("无权查看该已办任务表单");
        }
        return WarmFlowService.hisLoad(hisTaskId);
    }

    @Transactional(rollbackFor = Exception.class)
    @PostMapping(value = "/execute/handle")
    @PreAuthorize("isAuthenticated()")
    public ApiResult<Instance> handle(@RequestBody Map<String, Object> formData, @RequestParam("taskId") Long taskId
        , @RequestParam("skipType") String skipType, @RequestParam("message") String message
        , @RequestParam(value = "nodeCode", required = false) String nodeCode) {
        if (!flowEngineService.checkTaskHandlerPermission(taskId, null)) {
            return ApiResult.fail("您不是当前任务的办理人，无法执行审批操作");
        }
        return WarmFlowService.handle(formData, taskId, skipType, message, nodeCode);
    }

    @GetMapping("/node-ext")
    @PreAuthorize("@ss.hasAnyPerm('flow:design:edit', 'flow:def:list')")
    public ApiResult<List<NodeExt>> nodeExt() {
        return WarmFlowService.nodeExt();
    }

    @GetMapping("/listener-list")
    @PreAuthorize("@ss.hasAnyPerm('flow:design:edit', 'flow:def:list')")
    public ApiResult<List<ListenerVo>> listenerList() {
        return WarmFlowService.listenerList();
    }
}
