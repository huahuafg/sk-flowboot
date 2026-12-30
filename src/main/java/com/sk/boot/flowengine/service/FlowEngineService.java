package com.sk.boot.flowengine.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.sk.boot.flowengine.handler.DynamicHandlerResolver;
import com.sk.boot.flowengine.model.dto.FlowActionDTO;
import com.sk.boot.flowengine.model.dto.FlowApproveDTO;
import com.sk.boot.flowengine.model.dto.FlowStartDTO;
import com.sk.boot.flowengine.model.entity.FlowCarbonCopy;
import com.sk.boot.flowengine.spi.BizFlowHandlerRegistry;
import com.sk.boot.framework.security.service.PermissionService;
import com.sk.boot.framework.security.util.SecurityUtils;
import com.sk.boot.system.model.entity.Dept;
import com.sk.boot.system.model.entity.Role;
import com.sk.boot.system.model.entity.SysUser;
import com.sk.boot.system.service.DeptService;
import com.sk.boot.system.service.RoleService;
import com.sk.boot.system.service.UserService;
import lombok.RequiredArgsConstructor;
import org.dromara.warm.flow.core.FlowEngine;
import org.dromara.warm.flow.core.dto.DefJson;
import org.dromara.warm.flow.core.dto.FlowParams;
import org.dromara.warm.flow.core.entity.Definition;
import org.dromara.warm.flow.core.entity.HisTask;
import org.dromara.warm.flow.core.entity.Instance;
import org.dromara.warm.flow.core.entity.Node;
import org.dromara.warm.flow.core.entity.Task;
import org.dromara.warm.flow.core.enums.SkipType;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import org.dromara.warm.flow.core.entity.User;
import org.dromara.warm.flow.core.enums.UserType;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 工作流引擎服务（封装 Warm-Flow 1.8.9 API）
 *
 * @author sk
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FlowEngineService {

    private final DeptService deptService;
    private final RoleService roleService;
    private final UserService userService;
    private final FlowMessageService flowMessageService;
    private final FlowBizSyncService flowBizSyncService;
    private final BizFlowHandlerRegistry bizFlowHandlerRegistry;
    private final CarbonCopyService carbonCopyService;
    private final PermissionService permissionService;
    private final DynamicHandlerResolver dynamicHandlerResolver;

    /**
     * 启动流程实例
     */
    public Instance startFlow(FlowStartDTO dto) {
        // 检查发起权限
        Definition definition = getPublishedByCode(dto.getFlowCode());
        if (definition == null) {
            throw new RuntimeException("流程定义[" + dto.getFlowCode() + "]未发布或不存在");
        }
        checkStartPermission(definition);

        // 注入发起人上下文变量（持久化至 flow_instance.variable，供全流程动态办理人解析使用）
        Map<String, Object> startVariables = enrichStarterContext(buildVariables(dto.getVariables()));

        // 前置校验：目标节点必须有办理人（防流程静默卡死）
        assertNextNodesHaveHandlers(dto.getFlowCode(), null, startVariables, null, "发起流程");

        FlowParams flowParams = new FlowParams()
                .flowCode(dto.getFlowCode())
                .handler(dto.getHandler())
                .variable(startVariables)
                .message(dto.getMessage());
        // 注意：不再使用全局 nextHandler 参数，并行场景会导致处理人串给所有后续节点
        // 各节点处理人统一通过节点 permissionFlag 由 DynamicHandlerStrategy + FlowPermissionHandler 自动解析
        return FlowEngine.insService().start(dto.getBusinessId(), flowParams);
    }

    /**
     * 检查用户是否有权限发起该流程
     *
     * @param definition 流程定义
     */
    public void checkStartPermission(Definition definition) {
        List<String> startPermissionFlags = getStartPermissionFlag(definition);
        if (dynamicHandlerResolver.isAllowAll(startPermissionFlags)) {
            return; // 未配置发起权限或配置了 all:ALL，允许所有角色/用户发起
        }
        List<String> userPerms = FlowEngine.permissionHandler().permissions();
        boolean hasPermission = dynamicHandlerResolver.matchesStartPermission(
                startPermissionFlags, userPerms, SecurityUtils.getDeptId());
        if (!hasPermission) {
            throw new RuntimeException("您没有权限发起该流程");
        }
    }

    /**
     * 从开始节点或定义 ext 提取发起权限标识集合（优先以设计器实时维护的开始节点 permissionFlag 为准，兼容 ext 兜底）
     */
    private List<String> getStartPermissionFlag(Definition definition) {
        if (definition == null) {
            return Collections.emptyList();
        }
        try {
            if (definition.getId() != null) {
                Node startNode = FlowEngine.nodeService().list(
                        FlowEngine.newNode().setDefinitionId(definition.getId()).setNodeType(0))
                        .stream().findFirst().orElse(null);
                if (startNode != null && StringUtils.hasText(startNode.getPermissionFlag())) {
                    return dynamicHandlerResolver.splitPermissionFlags(startNode.getPermissionFlag());
                }
            }
        } catch (Exception e) {
            log.debug("读取开始节点发起权限失败，回退 ext 解析: defId={}", definition.getId(), e);
        }
        return parseStartPermissionFlagsFromExt(definition.getExt());
    }

    private List<String> parseStartPermissionFlagsFromExt(String ext) {
        if (!StringUtils.hasText(ext)) {
            return Collections.emptyList();
        }
        try {
            if (JSONUtil.isTypeJSON(ext)) {
                JSONObject extObj = JSONUtil.parseObj(ext);
                Object flag = extObj.get("startPermissionFlag");
                List<String> result = new ArrayList<>();
                if (flag instanceof JSONArray arr) {
                    for (String item : arr.toList(String.class)) {
                        result.addAll(dynamicHandlerResolver.splitPermissionFlags(item));
                    }
                } else if (flag instanceof String s) {
                    result.addAll(dynamicHandlerResolver.splitPermissionFlags(s));
                }
                return result.stream().distinct().toList();
            }
        } catch (Exception e) {
            log.warn("解析流程定义ext失败: {}", ext, e);
        }
        return Collections.emptyList();
    }

    /**
     * 审批跳转前校验：审批通过时目标节点必须配置了有效办理人（防流程静默卡死）。
     * <p>仅对"通过(PASS)"做前向校验；驳回/其他流转不涉及产生新的审批待办，跳过。
     */
    private void validateNextNodeBeforeJump(FlowApproveDTO dto, SkipType skipType) {
        if (skipType != SkipType.PASS) {
            return;
        }
        try {
            Task task = FlowEngine.taskService().getById(dto.getTaskId());
            if (task == null || task.getInstanceId() == null) {
                return;
            }
            Instance inst = FlowEngine.insService().getById(task.getInstanceId());
            if (inst == null || inst.getDefinitionId() == null) {
                return;
            }
            Definition def = FlowEngine.defService().getById(inst.getDefinitionId());
            if (def == null || !StringUtils.hasText(def.getFlowCode())) {
                return;
            }
            assertNextNodesHaveHandlers(def.getFlowCode(), task.getNodeCode(), dto.getVariables(), inst.getId(), "审批");
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            log.warn("[approve] 目标节点办理人前置校验异常(放行): taskId={}, msg={}", dto.getTaskId(), e.getMessage());
        }
    }

    /**
     * 校验 {@link #previewNextNodes} 返回的下一节点均存在办理人。
     * <p>结束节点(nodeType=2)不需要办理人，跳过；任一非结束节点无办理人则抛错拦截。
     *
     * @param flowCode   流程编码
     * @param nodeCode   当前节点编码（null 表示从开始节点预览）
     * @param variables  流程变量（网关条件与动态办理人上下文）
     * @param instanceId 流程实例ID（审批流转时传入，用于沿用原发起人上下文）
     * @param actionDesc 触发场景描述（用于错误提示）
     */
    private void assertNextNodesHaveHandlers(String flowCode, String nodeCode,
                                             Map<String, Object> variables, Long instanceId, String actionDesc) {
        List<Map<String, Object>> nextNodes = previewNextNodes(flowCode, nodeCode, variables, instanceId);
        List<String> emptyNodes = new ArrayList<>();
        for (Map<String, Object> node : nextNodes) {
            Object typeObj = node.get("nodeType");
            if (typeObj instanceof Number n && n.intValue() == 2) {
                continue; // 结束节点无需办理人
            }
            @SuppressWarnings("unchecked")
            List<Map<String, String>> handlers = (List<Map<String, String>>) node.get("handlers");
            if (handlers == null || handlers.isEmpty()) {
                String nodeName = String.valueOf(node.get("nodeName"));
                String pf = String.valueOf(node.getOrDefault("permissionFlag", ""));
                if (pf.contains(DynamicHandlerResolver.DYN_STARTER_DEPT_LEADER)
                        || pf.contains(DynamicHandlerResolver.DYN_STARTER_PARENT_DEPT_LEADER)) {
                    emptyNodes.add(nodeName + "（发起人所在部门及其上级部门未找到部门主管角色人员）");
                } else {
                    emptyNodes.add(nodeName);
                }
            }
        }
        if (!emptyNodes.isEmpty()) {
            throw new RuntimeException(actionDesc + "失败：下一节点[" + String.join("、", emptyNodes)
                    + "]未匹配到有效办理人，请检查组织架构人员/角色配置或流程节点办理人设置");
        }
    }

    /**
     * 审批（通过 / 驳回统一入口）
     */
    public Instance approve(FlowApproveDTO dto) {
        // 兜底：如果传过来的taskId无效（任务不存在或无权限），尝试通过instanceId重新查找
        Long validTaskId = resolveValidTaskId(dto.getTaskId(), dto.getInstanceId());
        if (validTaskId != null && !validTaskId.equals(dto.getTaskId())) {
            log.info("[approve] taskId={} 无效，自动替换为正确的taskId={}", dto.getTaskId(), validTaskId);
            dto.setTaskId(validTaskId);
        }
        log.info("[approve] 审批请求: taskId={}, instanceId={}, handler={}, skipType={}, message={}, nextHandlerMap={}",
                dto.getTaskId(), dto.getInstanceId(), dto.getHandler(), dto.getSkipType(), dto.getMessage(), dto.getNextHandlerMap());
        SkipType skipType = dto.getSkipType() == null ? SkipType.PASS : dto.getSkipType();
        // 前置校验：审批通过时目标节点必须有办理人（防流程静默卡死）
        validateNextNodeBeforeJump(dto, skipType);
        Instance currentIns = resolveInstanceByTaskOrId(validTaskId, dto.getInstanceId());
        Map<String, Object> mergedVars = currentIns != null
                ? dynamicHandlerResolver.enrichInstanceVariables(currentIns, buildVariables(dto.getVariables()))
                : buildVariables(dto.getVariables());
        FlowParams flowParams = new FlowParams()
                .handler(dto.getHandler())
                .skipType(String.valueOf(skipType.getKey()))
                .variable(mergedVars)
                .message(dto.getMessage());
        // 注意：不再使用全局 nextHandler 参数
        // 原因：flowParams.nextHandler 是无差别应用到所有后续节点的全局参数
        // 并行/包容网关场景下会导致多个后续节点的处理人被覆盖成同一个列表，产生串人问题
        // （例：部门经理审批后，财务审批和直属领导审批都被分配给同一个用户，财务专员收不到待办）
        // 各节点处理人统一通过节点 permissionFlag，由 FlowPermissionHandler.convertPermissions 自动解析分配
        // 驳回（退回上一任务）必须走 rejectLast：按历史任务解析前置节点后跳转。
        // 不能直接 skip(REJECT)——正向线条 skipType 均为 PASS，引擎按出线匹配不到 REJECT 目标，
        // 会抛"未找到跳转类型匹配的目标节点"异常（设计器画线时正向线固定写 PASS，驳回线仅在画反向线时出现）
        Instance instance;
        if (skipType == SkipType.REJECT) {
            instance = FlowEngine.taskService().rejectLast(validTaskId, flowParams);
        } else {
            instance = FlowEngine.taskService().skip(validTaskId, flowParams);
        }
        // 审批通过后：为下一节点全部待办处理人（含并行分支）推送站内消息 + SSE 通知
        flowMessageService.notifyTodoArrived(instance, dto.getHandler(), skipType);
        return instance;
    }

    /**
     * 驳回预览：解析退回目标节点（与 rejectLast 同逻辑）+ 一票否决影响范围。
     * <p>供前端在用户点击提交前明确提示：
     * 退回到哪个节点、哪些进行中的待办将因一票否决被作废（其他并行分支待办、会签同节点其他人待办）。
     */
    public Map<String, Object> previewReject(long instanceId, Long taskId) {
        Map<String, Object> result = new LinkedHashMap<>();
        try {
            Task task = null;
            if (taskId != null) {
                task = FlowEngine.taskService().getById(taskId);
            }
            if (task == null) {
                Long curTaskId = getCurrentUserTaskId(instanceId);
                if (curTaskId != null) {
                    task = FlowEngine.taskService().getById(curTaskId);
                }
            }
            if (task == null) {
                result.put("rejectable", false);
                result.put("reason", "未找到当前待办任务");
                return result;
            }
            String nodeCode = task.getNodeCode();

            // 与 rejectLast 相同的前置节点解析：最近一条 PASS 且目标节点回指当前节点的历史任务
            List<HisTask> hisTaskList = FlowEngine.hisTaskService().getByInsId(instanceId);
            HisTask last = hisTaskList.stream()
                    .filter(h -> StringUtils.hasText(h.getTargetNodeCode()))
                    .filter(h -> SkipType.isPass(h.getSkipType()))
                    .filter(h -> {
                        String t = h.getTargetNodeCode();
                        return t.contains(",") ? Arrays.asList(t.split(",")).contains(nodeCode)
                                : t.equals(nodeCode);
                    })
                    .max(Comparator.comparingLong(HisTask::getId))
                    .orElse(null);
            if (last == null) {
                result.put("rejectable", false);
                result.put("reason", "当前节点无已办理的前置节点，无法驳回");
                return result;
            }
            result.put("rejectable", true);
            result.put("targetNodeCode", last.getNodeCode());
            result.put("targetNodeName", last.getNodeName());

            // 一票否决影响范围：除当前任务外，实例内其他进行中的待办（其他并行分支、会签同节点其他人）
            List<Map<String, Object>> invalidateTasks = new ArrayList<>();
            try {
                List<Task> allTasks = FlowEngine.taskService().getByInsId(instanceId);
                if (allTasks != null) {
                    for (Task t : allTasks) {
                        if (t.getId() != null && t.getId().equals(task.getId())) continue;
                        Map<String, Object> item = new LinkedHashMap<>();
                        item.put("nodeCode", t.getNodeCode());
                        item.put("nodeName", t.getNodeName());
                        // 是否与当前节点同节点（区分"会签/票签其余办理人"与"并行分支待办"两种作废场景，供前端动态措辞）
                        item.put("sameNode", t.getNodeCode() != null && t.getNodeCode().equals(nodeCode));
                        List<String> handlerNames = new ArrayList<>();
                        try {
                            List<User> users = FlowEngine.userService().listByAssociatedAndTypes(t.getId());
                            if (users != null) {
                                for (User u : users) {
                                    handlerNames.add(resolveUserDisplayName(u.getProcessedBy()));
                                }
                            }
                        } catch (Exception ignore) {
                            // 处理人解析失败不影响主预览
                        }
                        item.put("handlers", handlerNames);
                        invalidateTasks.add(item);
                    }
                }
            } catch (Exception e) {
                log.warn("[previewReject] 解析一票否决影响范围失败: instanceId={}", instanceId, e);
            }
            result.put("invalidateTasks", invalidateTasks);
            return result;
        } catch (Exception e) {
            log.warn("[previewReject] 驳回预览失败: instanceId={}", instanceId, e);
            result.put("rejectable", false);
            result.put("reason", "驳回预览失败");
            return result;
        }
    }

    /**
     * 驳回到任意节点
     */
    public Instance revoke(long instanceId, FlowActionDTO dto) {
        Instance currentIns = FlowEngine.insService().getById(instanceId);
        Map<String, Object> mergedVars = currentIns != null
                ? dynamicHandlerResolver.enrichInstanceVariables(currentIns, buildVariables(dto.getVariables()))
                : buildVariables(dto.getVariables());
        FlowParams flowParams = new FlowParams()
                .handler(dto.getHandler())
                .skipType(String.valueOf(SkipType.REJECT.getKey()))
                .nodeCode(dto.getNodeCode())
                .variable(mergedVars)
                .message(dto.getMessage());
        return FlowEngine.taskService().skipByInsId(instanceId, flowParams);
    }

    private Instance resolveInstanceByTaskOrId(Long taskId, Long instanceId) {
        if (instanceId != null) {
            Instance ins = FlowEngine.insService().getById(instanceId);
            if (ins != null) {
                return ins;
            }
        }
        if (taskId != null) {
            Task t = FlowEngine.taskService().getById(taskId);
            if (t != null && t.getInstanceId() != null) {
                return FlowEngine.insService().getById(t.getInstanceId());
            }
        }
        return null;
    }

    /**
     * 转办
     */
    public boolean transfer(FlowApproveDTO dto) {
        FlowParams flowParams = new FlowParams()
                .handler(dto.getHandler())
                .nextHandler(new String[]{dto.getNextHandler()})
                .message(dto.getMessage());
        return FlowEngine.taskService().transfer(dto.getTaskId(), flowParams);
    }

    /**
     * 委派
     */
    public boolean depute(FlowApproveDTO dto) {
        FlowParams flowParams = new FlowParams()
                .handler(dto.getHandler())
                .nextHandler(new String[]{dto.getNextHandler()})
                .message(dto.getMessage());
        return FlowEngine.taskService().depute(dto.getTaskId(), flowParams);
    }

    /**
     * 加签
     */
    public boolean addSign(FlowApproveDTO dto) {
        FlowParams flowParams = new FlowParams()
                .handler(dto.getHandler())
                .addHandlers(dto.getAddHandlers())
                .message(dto.getMessage());
        return FlowEngine.taskService().addSignature(dto.getTaskId(), flowParams);
    }

    /**
     * 减签
     */
    public boolean reduction(FlowApproveDTO dto) {
        FlowParams flowParams = new FlowParams()
                .handler(dto.getHandler())
                .reductionHandlers(dto.getReductionHandlers())
                .message(dto.getMessage());
        return FlowEngine.taskService().reductionSignature(dto.getTaskId(), flowParams);
    }

    /**
     * 挂起流程（warm-flow 1.8.9 没有显式 terminate，挂起后不可流转）
     */
    public boolean terminate(FlowActionDTO dto) {
        return FlowEngine.insService().unActive(dto.getInstanceId());
    }

    /**
     * 待办（查询 flow_user 表获取分配给当前用户的任务）
     * <p>
     * 返回元素已增强：
     * <ul>
     *   <li>{@code approverName} — 当前处理人显示名称（部门-姓名）</li>
     *   <li>{@code businessLabel} — 业务单号（如"请假单 #12"），替代空 businessId</li>
     * </ul>
     */
    public List<Map<String, Object>> listTodoByHandler(String handler) {
        if (handler == null) {
            return List.of();
        }
        // 获取当前用户的所有权限标识，如 ["user:3", "role:4", "dept:2"]
        List<String> userPerms = FlowEngine.permissionHandler().permissions();
        if (userPerms == null || userPerms.isEmpty()) {
            return List.of();
        }
        Set<String> userPermSet = new HashSet<>(userPerms);
        // 查询 flow_user 表，找到所有 type=1（待办）的记录
        List<User> allUsers = FlowEngine.userService().list(
                FlowEngine.newUser().setType(UserType.APPROVAL.getKey()));
        if (allUsers == null || allUsers.isEmpty()) {
            return List.of();
        }
        // 过滤出 processedBy 匹配当前用户权限的任务ID
        List<Long> taskIds = allUsers.stream()
                .filter(u -> u.getAssociated() != null && userPermSet.contains(u.getProcessedBy()))
                .map(User::getAssociated)
                .distinct()
                .toList();
        if (taskIds.isEmpty()) {
            return List.of();
        }
        // 逐个用 getById 验证任务真实存在（未被逻辑删除），getByIds 可能不过滤 del_flag
        List<Task> validTasks = new ArrayList<>();
        for (Long tid : taskIds) {
            Task t = FlowEngine.taskService().getById(tid);
            if (t != null) {
                validTasks.add(t);
            } else {
                log.warn("[listTodoByHandler] 任务id={} 在flow_task中不存在(getById返回null), 已从待办中过滤", tid);
            }
        }
        // 默认按任务创建时间倒序排列（最新待办置顶，时间相同按雪花ID倒序）
        validTasks.sort(Comparator
                .comparing(Task::getCreateTime, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(Task::getId, Comparator.nullsLast(Comparator.reverseOrder())));

        // 补充 flowName（flow_task 表不存储该字段，需要从定义中获取），并缓存定义以便取版本号
        Map<Long, org.dromara.warm.flow.core.entity.Definition> defCache = new HashMap<>();
        for (Task task : validTasks) {
            Long defId = task.getDefinitionId();
            if (defId != null && !defCache.containsKey(defId)) {
                defCache.put(defId, FlowEngine.defService().getById(defId));
            }
            if (task.getFlowName() == null) {
                org.dromara.warm.flow.core.entity.Definition d = defCache.get(defId);
                if (d != null) {
                    task.setFlowName(d.getFlowName());
                }
            }
        }
        // 转换为带显示字段的 Map，便于前端直接渲染（不再依赖前端二次解析ID→姓名）
        String currentHandlerName = resolveUserDisplayName(handler);
        Map<Long, Instance> insCache = new HashMap<>();
        List<Map<String, Object>> result = new ArrayList<>(validTasks.size());
        for (Task task : validTasks) {
            Instance ins = task.getInstanceId() != null
                    ? insCache.computeIfAbsent(task.getInstanceId(), FlowEngine.insService()::getById)
                    : null;
            String starterRef = (ins != null && StringUtils.hasText(ins.getCreateBy()))
                    ? ins.getCreateBy() : task.getCreateBy();
            String starterShortName = resolveUserShortName(starterRef);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", String.valueOf(task.getId()));
            item.put("nodeCode", task.getNodeCode());
            item.put("nodeName", task.getNodeName());
            item.put("flowName", task.getFlowName());
            item.put("version", resolveDefVersion(task.getDefinitionId(), defCache));
            item.put("definitionId", task.getDefinitionId() != null ? String.valueOf(task.getDefinitionId()) : null);
            item.put("instanceId", task.getInstanceId() != null ? String.valueOf(task.getInstanceId()) : null);
            item.put("createTime", task.getCreateTime());
            item.put("updateTime", task.getUpdateTime());
            item.put("flowStatus", task.getFlowStatus());
            item.put("createBy", starterRef);
            item.put("createByName", StringUtils.hasText(starterShortName) ? starterShortName : resolveUserDisplayName(starterRef));
            item.put("approver", handler);
            item.put("approverName", currentHandlerName); // 待办的处理人就是当前用户
            // 业务单号与语义化事项标题（如「张三年假请假单-20261010」）
            item.put("businessId", task.getBusinessId() != null ? String.valueOf(task.getBusinessId()) : null);
            item.put("businessLabel", buildBusinessLabel(task.getInstanceId(), task.getBusinessId()));
            item.put("bizTitle", buildBizTitle(task.getInstanceId(), task.getBusinessId(), task.getFlowName(), starterRef));
            result.add(item);
        }
        return result;
    }

    /**
     * 已办（查询 flow_his_task 表的 approver 字段）
     * <p>
     * 返回元素额外带 {@code approverName}、{@code createByName}（发起人）、{@code flowName}（流程类型名）与 {@code bizTitle}（语义化标题）
     */
    public List<Map<String, Object>> listDoneByHandler(String handler) {
        if (handler == null) {
            return List.of();
        }
        // approver 字段存储的是纯用户ID字符串，与 flowParams.handler 对齐
        HisTask query = FlowEngine.newHisTask();
        query.setApprover(handler);
        List<HisTask> list = FlowEngine.hisTaskService().list(query);
        if (list == null || list.isEmpty()) {
            return List.of();
        }
        list.sort(Comparator
                .comparing((HisTask h) -> h.getUpdateTime() != null ? h.getUpdateTime() : h.getCreateTime(),
                        Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(HisTask::getId, Comparator.nullsLast(Comparator.reverseOrder())));
        String approverName = resolveUserDisplayName(handler);
        Map<Long, org.dromara.warm.flow.core.entity.Definition> defCache = new HashMap<>();
        Map<Long, Instance> insCache = new HashMap<>();
        Map<Long, String> bizTitleCache = new HashMap<>();
        Map<Long, String> bizLabelCache = new HashMap<>();
        List<Map<String, Object>> result = new ArrayList<>(list.size());
        for (HisTask ht : list) {
            // 排除未实际办理的记录：审批中(1)与被驳回作废(10)。
            // 作废任务是驳回时被强制转历史的，并非本人操作，出现在"我的已办"会误导用户并虚增参与次数
            String fs = ht.getFlowStatus();
            if ("1".equals(fs) || "10".equals(fs)) continue;
            org.dromara.warm.flow.core.entity.Definition def = ht.getDefinitionId() != null
                    ? defCache.computeIfAbsent(ht.getDefinitionId(), FlowEngine.defService()::getById)
                    : null;
            String resolvedFlowName = StringUtils.hasText(ht.getFlowName())
                    ? ht.getFlowName()
                    : (def != null ? def.getFlowName() : null);
            Long insId = ht.getInstanceId();
            Instance ins = insId != null
                    ? insCache.computeIfAbsent(insId, FlowEngine.insService()::getById)
                    : null;
            String starterRef = ins != null ? ins.getCreateBy() : null;
            String starterShortName = resolveUserShortName(starterRef);

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", String.valueOf(ht.getId()));
            item.put("taskId", ht.getTaskId() != null ? String.valueOf(ht.getTaskId()) : null);
            item.put("nodeCode", ht.getNodeCode());
            item.put("nodeName", ht.getNodeName());
            item.put("nodeType", ht.getNodeType());
            item.put("flowName", resolvedFlowName);
            item.put("version", def != null ? def.getVersion() : null);
            item.put("definitionId", ht.getDefinitionId() != null ? String.valueOf(ht.getDefinitionId()) : null);
            item.put("instanceId", insId != null ? String.valueOf(insId) : null);
            item.put("createTime", ht.getCreateTime());
            item.put("updateTime", ht.getUpdateTime());
            item.put("flowStatus", ht.getFlowStatus());
            item.put("skipType", ht.getSkipType());
            String skipTypeName = null;
            if (Integer.valueOf(0).equals(ht.getNodeType())) {
                skipTypeName = "已提交";
            } else if (StringUtils.hasText(ht.getSkipType())) {
                try {
                    skipTypeName = org.dromara.warm.flow.core.enums.SkipType.getValueByKey(ht.getSkipType());
                } catch (Exception ignore) { }
            }
            if (!StringUtils.hasText(skipTypeName)) skipTypeName = ht.getSkipType();
            item.put("skipTypeName", skipTypeName);
            item.put("message", ht.getMessage());
            item.put("cooperateType", ht.getCooperateType());
            item.put("targetNodeCode", ht.getTargetNodeCode());
            item.put("targetNodeName", ht.getTargetNodeName());
            item.put("createBy", starterRef);
            item.put("createByName", StringUtils.hasText(starterShortName) ? starterShortName : resolveUserDisplayName(starterRef));
            item.put("approver", ht.getApprover());
            item.put("approverName", approverName); // 已办处理人就是当前用户
            String bizLabel = insId != null
                    ? bizLabelCache.computeIfAbsent(insId, k -> buildBusinessLabel(k, ht.getBusinessId()))
                    : buildBusinessLabel(null, ht.getBusinessId());
            String bizTitle = insId != null
                    ? bizTitleCache.computeIfAbsent(insId, k -> buildBizTitle(k, ht.getBusinessId(), resolvedFlowName, starterRef))
                    : buildBizTitle(null, ht.getBusinessId(), resolvedFlowName, starterRef);
            item.put("businessLabel", bizLabel);
            item.put("bizTitle", bizTitle);
            result.add(item);
        }
        return result;
    }

    /**
     * 根据 instanceId 或 businessId 获取业务单号显示（委托 BizFlowHandlerRegistry SPI 动态解析，引擎不硬编码具体业务）
     */
    public String buildBusinessLabel(Long instanceId, String businessId) {
        try {
            return bizFlowHandlerRegistry.resolveBusinessLabel(instanceId, businessId);
        } catch (Exception e) {
            log.debug("[buildBusinessLabel] 解析业务单号失败, instanceId={}", instanceId, e);
            return StringUtils.hasText(businessId) ? "业务单 #".concat(businessId) : null;
        }
    }

    /**
     * 通用、可扩展的业务事项标题（语义化标题）生成方法：
     * 1. 优先由业务模块 SPI（BizFlowHandler#buildBizTitle）生成，如「张三年假请假单-20261010」；
     * 2. 次优读取流程实例变量中的自定义 title 字段（适用于通用表单/低代码流程），自动补齐 -YYYYMMDD 日期后缀；
     * 3. 通用兜底为「发起人姓名 + 流程名称 + -YYYYMMDD」（如「张三采购申请-20261010」），适配未来任意多流程场景。
     */
    public String buildBizTitle(Long instanceId, String businessId, String fallbackFlowName, String createBy) {
        Instance inst = null;
        if (instanceId != null) {
            try {
                inst = FlowEngine.insService().getById(instanceId);
            } catch (Exception ignored) {
            }
        }
        String dateSuffix = formatInstanceDateSuffix(inst);

        try {
            String spiTitle = bizFlowHandlerRegistry.resolveBizTitle(instanceId, businessId);
            if (StringUtils.hasText(spiTitle)) {
                return appendDateSuffixIfMissing(spiTitle.trim(), dateSuffix);
            }
        } catch (Exception e) {
            log.debug("[buildBizTitle] SPI 解析事项名称失败, instanceId={}", instanceId, e);
        }

        // 通用表单变量中带有 title 时直接使用
        if (inst != null && StringUtils.hasText(inst.getVariable()) && JSONUtil.isTypeJSONObject(inst.getVariable())) {
            try {
                String varTitle = JSONUtil.parseObj(inst.getVariable()).getStr("title");
                if (StringUtils.hasText(varTitle)) {
                    return appendDateSuffixIfMissing(varTitle.trim(), dateSuffix);
                }
            } catch (Exception ignored) {
            }
        }

        String flowName = fallbackFlowName;
        if (!StringUtils.hasText(flowName) && inst != null) {
            enrichInstanceWithFlowName(inst);
            flowName = inst.getFlowName();
        }
        // 优先取流程实例的真实发起人，避免调用方传入审批人导致标题归属错乱
        String starterRef = (inst != null && StringUtils.hasText(inst.getCreateBy())) ? inst.getCreateBy() : createBy;
        String starterShortName = resolveUserShortName(starterRef);
        if (StringUtils.hasText(starterShortName) && StringUtils.hasText(flowName)) {
            return appendDateSuffixIfMissing(starterShortName + flowName, dateSuffix);
        }
        if (StringUtils.hasText(flowName)) {
            return appendDateSuffixIfMissing(flowName, dateSuffix);
        }
        return buildBusinessLabel(instanceId, businessId);
    }

    private String formatInstanceDateSuffix(Instance inst) {
        if (inst == null || inst.getCreateTime() == null) {
            return null;
        }
        return new java.text.SimpleDateFormat("yyyyMMdd").format(inst.getCreateTime());
    }

    private String appendDateSuffixIfMissing(String title, String dateSuffix) {
        if (!StringUtils.hasText(title) || !StringUtils.hasText(dateSuffix)) {
            return title;
        }
        if (title.matches(".*-\\d{8}$")) {
            return title;
        }
        return title + "-" + dateSuffix;
    }

    /**
     * 解析用户纯中文姓名/昵称（剥离「部门-职务-」前缀，如「总经理-陈大山」→「陈大山」）
     */
    public String resolveUserShortName(String userId) {
        if (!StringUtils.hasText(userId)) {
            return null;
        }
        String raw = userId.trim();
        if (raw.startsWith("user:")) {
            raw = raw.substring("user:".length());
        }
        try {
            SysUser user = raw.matches("\\d+")
                    ? userService.getById(Long.parseLong(raw))
                    : userService.lambdaQuery().eq(SysUser::getUsername, raw).one();
            if (user != null) {
                String name = StringUtils.hasText(user.getNickname()) ? user.getNickname().trim() : user.getUsername();
                if (name != null && name.contains("-")) {
                    String tail = name.substring(name.lastIndexOf('-') + 1).trim();
                    if (StringUtils.hasText(tail)) {
                        return tail;
                    }
                }
                return name;
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    /**
     * 根据流程定义ID解析版本号（带缓存，避免重复查询）
     */
    private String resolveDefVersion(Long definitionId, Map<Long, org.dromara.warm.flow.core.entity.Definition> cache) {
        if (definitionId == null) {
            return null;
        }
        org.dromara.warm.flow.core.entity.Definition d = cache.computeIfAbsent(definitionId, FlowEngine.defService()::getById);
        return d == null ? null : d.getVersion();
    }

    /**
     * 根据流程实例ID解析其实际使用的流程版本号（抄送等无 definitionId 的场景使用）
     */
    public String resolveInstanceVersion(Long instanceId) {
        if (instanceId == null) {
            return null;
        }
        Instance ins = FlowEngine.insService().getById(instanceId);
        if (ins == null || ins.getDefinitionId() == null) {
            return null;
        }
        return resolveDefVersion(ins.getDefinitionId(), new HashMap<>());
    }

    /**
     * [管理员] 全量流程实例列表（含流程名、版本、状态、发起人等展示信息）
     */
    public List<Map<String, Object>> listInstancesForAdmin() {
        List<Instance> all = FlowEngine.insService().list(FlowEngine.newIns());
        if (all == null || all.isEmpty()) {
            return List.of();
        }
        all.sort(Comparator
                .comparing(Instance::getCreateTime, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(Instance::getId, Comparator.nullsLast(Comparator.reverseOrder())));
        Map<Long, org.dromara.warm.flow.core.entity.Definition> defCache = new HashMap<>();
        List<Map<String, Object>> result = new ArrayList<>(all.size());
        for (Instance ins : all) {
            enrichInstanceWithFlowName(ins);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", String.valueOf(ins.getId()));
            item.put("definitionId", ins.getDefinitionId() != null ? String.valueOf(ins.getDefinitionId()) : null);
            item.put("flowName", ins.getFlowName());
            item.put("version", resolveDefVersion(ins.getDefinitionId(), defCache));
            item.put("businessId", ins.getBusinessId() != null ? String.valueOf(ins.getBusinessId()) : null);
            item.put("businessLabel", buildBusinessLabel(ins.getId(), ins.getBusinessId()));
            item.put("bizTitle", buildBizTitle(ins.getId(), ins.getBusinessId(), ins.getFlowName(), ins.getCreateBy()));
            item.put("nodeName", ins.getNodeName());
            item.put("flowStatus", ins.getFlowStatus());
            item.put("flowStatusText", flowStatusText(ins.getFlowStatus()));
            item.put("activityStatus", ins.getActivityStatus());
            item.put("activityStatusText", Integer.valueOf(1).equals(ins.getActivityStatus()) ? "激活" : "挂起");
            item.put("createBy", ins.getCreateBy());
            item.put("createByName", resolveUserDisplayName(ins.getCreateBy()));
            item.put("createTime", ins.getCreateTime());
            result.add(item);
        }
        return result;
    }

    /**
     * [管理员] 重置流程实例：删除所有流程数据（flow_instance/task/his_task/user），
     * 业务表单数据保留，但按绑定配置通用回滚业务表的流程关联字段
     * （实例ID清空、状态重置为初始值、审批结果清空；未配置则跳过），用户可重新编辑提交。
     * 所有状态的流程均可重置（运行中、已完成、已终止等）。
     */
    public boolean resetInstanceForAdmin(Long instanceId) {
        Instance ins = FlowEngine.insService().getById(instanceId);
        if (ins == null) {
            return false;
        }
        // 删除流程数据前，先按绑定配置通用重置业务表数据（需读取实例上的 businessId/定义信息）
        try {
            Definition def = FlowEngine.defService().getById(ins.getDefinitionId());
            String flowCode = def != null ? def.getFlowCode() : null;
            flowBizSyncService.resetBizOnFlowReset(flowCode, ins);
        } catch (Exception e) {
            log.warn("[重置流程] 实例 {} 业务数据重置失败（忽略）: {}", instanceId, e.getMessage());
        }
        // 同步清理抄送记录与待办消息，避免重置后「抄送给我的」/消息中心残留死链导致详情加载失败
        try {
            carbonCopyService.deleteByInstanceId(instanceId);
            flowMessageService.deleteByInstanceId(instanceId);
        } catch (Exception e) {
            log.warn("[重置流程] 实例 {} 清理抄送/消息记录失败（忽略）: {}", instanceId, e.getMessage());
        }
        // warm-flow 的 remove() 内部级联删除：flow_user → flow_task → flow_his_task → flow_instance
        return FlowEngine.insService().remove(java.util.Collections.singletonList(instanceId));
    }

    /**
     * 是否运行中（激活 + 处于待提交/审批中状态）
     */
    private boolean isRunning(Instance ins) {
        return Integer.valueOf(1).equals(ins.getActivityStatus())
                && ("0".equals(ins.getFlowStatus()) || "1".equals(ins.getFlowStatus()));
    }

    /**
     * 流程状态中文文案（0待提交 1审批中 2审批通过 4终止 5作废 6撤销 8已完成 9已退回 10失效 11拿回）
     */
    private String flowStatusText(String flowStatus) {
        if (flowStatus == null) {
            return null;
        }
        switch (flowStatus) {
            case "0": return "待提交";
            case "1": return "审批中";
            case "2": return "审批通过";
            case "4": return "终止";
            case "5": return "作废";
            case "6": return "撤销";
            case "8": return "已完成";
            case "9": return "已退回";
            case "10": return "失效";
            case "11": return "拿回";
            default: return flowStatus;
        }
    }

    private static <T> T safeBean(Class<T> beanClass) {
        try {
            return org.dromara.warm.flow.core.invoker.FrameInvoker.getBean(beanClass);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 当前实例
     */
    public List<Instance> listInstance() {
        return FlowEngine.insService().list(FlowEngine.newIns());
    }

    /**
     * 已发布流程定义列表
     */
    public List<Definition> listDefinitions() {
        // 查询所有定义后过滤已发布的，避免 queryByCodeList 传空列表生成 IN () 非法SQL
        // 注意 isPublish 是 Integer 类型（0未发布 1已发布 9已失效）
        List<Definition> all = listAllDefinitions();
        return all.stream()
                .filter(d -> Integer.valueOf(1).equals(d.getIsPublish()))
                .toList();
    }

    /**
     * 通过 flowCode 获取已发布定义
     */
    public Definition getPublishedByCode(String flowCode) {
        List<Definition> defs = FlowEngine.defService().queryByCodeList(Collections.singletonList(flowCode));
        if (defs == null || defs.isEmpty()) return null;
        Definition d = defs.get(0);
        return d == null ? null : FlowEngine.defService().getById(d.getId());
    }

    /**
     * 流程实例详情（含流程名称，从关联定义中获取）
     */
    public Instance getInstance(long instanceId) {
        Instance instance = FlowEngine.insService().getById(instanceId);
        if (instance != null) {
            enrichInstanceWithFlowName(instance);
        }
        return instance;
    }

    /**
     * 补充流程实例的 flowName（因 flow_instance 表不存储 flowName 字段）
     */
    private void enrichInstanceWithFlowName(Instance instance) {
        if (instance.getFlowName() == null && instance.getDefinitionId() != null) {
            Definition def = FlowEngine.defService().getById(instance.getDefinitionId());
            if (def != null) {
                instance.setFlowName(def.getFlowName());
            }
        }
    }

    /**
     * 历史任务轨迹
     */
    public List<HisTask> listHisByInstance(long instanceId) {
        return FlowEngine.hisTaskService().getByInsId(instanceId);
    }

    /**
     * 获取审批通过后下一步节点信息（含网关穿透）
     *
     * @param instanceId 流程实例ID
     * @param nodeCode   当前节点编码
     * @param variables  流程变量（用于网关条件判断）
     * @return 下一步节点列表 [{nodeName, nodeCode, permissionFlag, permissionLabel}]
     */
    public List<Map<String, String>> getNextNodeInfo(long instanceId, String nodeCode, Map<String, Object> variables) {
        Instance instance = FlowEngine.insService().getById(instanceId);
        if (instance == null) return Collections.emptyList();

        Map<String, Object> mergedVars = dynamicHandlerResolver.enrichInstanceVariables(instance, variables);
        String effectiveNodeCode = StringUtils.hasText(nodeCode) ? nodeCode : instance.getNodeCode();
        List<Node> nextNodes = queryNextNodesSupportingParallel(instance.getDefinitionId(), effectiveNodeCode, mergedVars, instanceId);

        if (nextNodes == null || nextNodes.isEmpty()) return Collections.emptyList();

        return nextNodes.stream()
                .filter(n -> n.getNodeType() != null && n.getNodeType() == 1) // 只返回审批节点
                .map(n -> {
                    String pf = n.getPermissionFlag() == null ? "" : n.getPermissionFlag();
                    List<Map<String, String>> handlers = resolveHandlers(pf, mergedVars);
                    String label = !handlers.isEmpty()
                            ? handlers.stream().map(h -> h.get("name")).filter(StringUtils::hasText).collect(Collectors.joining("、"))
                            : resolvePermissionLabel(pf);
                    return Map.of(
                            "nodeName", n.getNodeName() == null ? "" : n.getNodeName(),
                            "nodeCode", n.getNodeCode() == null ? "" : n.getNodeCode(),
                            "permissionFlag", pf,
                            "permissionLabel", label
                    );
                })
                .toList();
    }

    /**
     * 将 permissionFlag（支持 @@ / , 多选及 dyn:/dept_role:/dept:/role:/user:）解析为可读名称
     */
    private String resolvePermissionLabel(String permissionFlag) {
        if (!StringUtils.hasText(permissionFlag)) return "";
        List<String> parts = dynamicHandlerResolver.splitPermissionFlags(permissionFlag);
        if (parts.isEmpty()) return "";
        return parts.stream()
                .map(this::resolveSinglePermissionLabel)
                .filter(StringUtils::hasText)
                .collect(Collectors.joining("、"));
    }

    private String resolveSinglePermissionLabel(String permissionFlag) {
        if (!StringUtils.hasText(permissionFlag)) return "";
        String dynLabel = dynamicHandlerResolver.resolveLabel(permissionFlag);
        if (dynLabel != null) {
            return dynLabel;
        }
        try {
            if (permissionFlag.startsWith("dept:")) {
                Long id = Long.parseLong(permissionFlag.substring("dept:".length()));
                Dept dept = deptService.getById(id);
                return dept != null ? dept.getName() : permissionFlag;
            }
            if (permissionFlag.startsWith("role:")) {
                Long id = Long.parseLong(permissionFlag.substring("role:".length()));
                Role role = roleService.getById(id);
                return role != null ? role.getName() : permissionFlag;
            }
            if (permissionFlag.startsWith("user:")) {
                Long id = Long.parseLong(permissionFlag.substring("user:".length()));
                SysUser user = userService.getById(id);
                return user != null
                        ? (StringUtils.hasText(user.getNickname()) ? user.getNickname() : user.getUsername())
                        : permissionFlag;
            }
        } catch (Exception e) {
            log.warn("解析 permissionFlag 失败: {}", permissionFlag, e);
        }
        return permissionFlag;
    }

    /**
     * 将权限标识解析为处理人列表（通用方法，供 previewNextNodes 使用；支持 @@ 多选、dyn: 动态规则、dept_role: 组合规则）
     */
    private List<Map<String, String>> resolveHandlers(String permissionFlag, Map<String, Object> variables) {
        List<Map<String, String>> handlers = new ArrayList<>();
        List<String> permList = dynamicHandlerResolver.splitPermissionFlags(permissionFlag);
        if (permList.isEmpty()) {
            return handlers;
        }
        List<String> expanded = new ArrayList<>();
        for (String perm : permList) {
            if (dynamicHandlerResolver.isDynamicOrComposite(perm)) {
                expanded.addAll(dynamicHandlerResolver.resolveExpression(perm, variables));
            } else {
                expanded.add(perm);
            }
        }
        List<String> resolvedPerms = FlowEngine.permissionHandler().convertPermissions(expanded);
        resolvedPerms = resolvedPerms.stream().distinct().toList();
        for (String perm : resolvedPerms) {
            String name = resolveSinglePermissionLabel(perm);
            Map<String, String> handler = new LinkedHashMap<>();
            handler.put("id", perm);
            handler.put("name", name);
            handlers.add(handler);
        }
        return handlers;
    }

    /**
     * 预览下一步节点及处理人（通用方法，任何节点均可调用）
     */
    public List<Map<String, Object>> previewNextNodes(String flowCode, String nodeCode, Map<String, Object> variables) {
        return previewNextNodes(flowCode, nodeCode, variables, null);
    }

    /**
     * 预览下一步节点及处理人（支持传入 instanceId 沿用原流程实例的发起人上下文，精准解析动态办理人）
     *
     * @param flowCode   流程定义编码
     * @param nodeCode   当前节点编码（null 则默认从开始节点预览）
     * @param variables  流程变量（用于网关条件判断，如 days）
     * @param instanceId 流程实例ID（可选；运行中预览时传入以沿用原发起人部门/ID）
     * @return 下一步节点列表 [{nodeCode, nodeName, nodeType, permissionFlag, handlers: [{id, name}]}]
     */
    public List<Map<String, Object>> previewNextNodes(String flowCode, String nodeCode,
                                                      Map<String, Object> variables, Long instanceId) {
        // 1. 获取已发布的流程定义
        Definition def = FlowEngine.defService().getPublishByFlowCode(flowCode);
        if (def == null) {
            log.warn("[previewNextNodes] 流程定义不存在: flowCode={}", flowCode);
            return List.of();
        }

        // 2. 确定当前节点编码
        String currentNodeCode = nodeCode;
        if (currentNodeCode == null || currentNodeCode.isBlank()) {
            // 获取开始节点（nodeType=0）
            Node startNode = FlowEngine.nodeService().list(
                    FlowEngine.newNode().setDefinitionId(def.getId()).setNodeType(0))
                    .stream().findFirst().orElse(null);
            if (startNode == null) {
                log.warn("[previewNextNodes] 开始节点不存在: flowCode={}", flowCode);
                return List.of();
            }
            currentNodeCode = startNode.getNodeCode();
        }

        // 3. 合并流程实例变量与发起人上下文（保证预览与运行期动态解析 100% 一致）
        Map<String, Object> vars;
        if (instanceId != null) {
            Instance inst = FlowEngine.insService().getById(instanceId);
            vars = dynamicHandlerResolver.enrichInstanceVariables(inst, variables);
        } else {
            vars = enrichStarterContext(variables);
        }

        // 4. 调用 warm-flow 的 getNextNodeList 穿透网关（兼容并行分支逗号拼接 nodeCode）
        List<Node> nextNodes = queryNextNodesSupportingParallel(def.getId(), currentNodeCode, vars, instanceId);

        if (nextNodes == null || nextNodes.isEmpty()) {
            log.warn("[previewNextNodes] 无下一步节点: flowCode={}, nodeCode={}", flowCode, currentNodeCode);
            return List.of();
        }

        // 5. 构建结果（跳过网关，保留审批节点和结束节点）
        List<Map<String, Object>> result = new ArrayList<>();
        for (Node node : nextNodes) {
            if (node.getNodeType() == null) continue;
            // 跳过网关节点(3,4,5)，getNextNodeList 已穿透网关
            if (node.getNodeType() == 3 || node.getNodeType() == 4 || node.getNodeType() == 5) continue;

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("nodeCode", node.getNodeCode() == null ? "" : node.getNodeCode());
            item.put("nodeName", node.getNodeName() == null ? "" : node.getNodeName());
            item.put("nodeType", node.getNodeType());
            item.put("permissionFlag", node.getPermissionFlag() == null ? "" : node.getPermissionFlag());

            // 解析处理人（传入含发起人上下文的 vars）
            List<Map<String, String>> handlers = resolveHandlers(node.getPermissionFlag(), vars);
            item.put("handlers", handlers);

            result.add(item);
        }
        return result;
    }

    /**
     * 查询下一跳节点列表（兼容并行分支下 {@code currentNodeCode} 为逗号拼接多编码的场景）
     */
    private List<Node> queryNextNodesSupportingParallel(Long definitionId, String currentNodeCode,
                                                        Map<String, Object> vars, Long instanceId) {
        if (definitionId == null || !StringUtils.hasText(currentNodeCode)) {
            return List.of();
        }
        List<String> candidateCodes = new ArrayList<>();
        if (currentNodeCode.contains(",")) {
            if (instanceId != null) {
                String myTaskNodeCode = getCurrentUserTaskNodeCode(instanceId);
                if (StringUtils.hasText(myTaskNodeCode)) {
                    candidateCodes.add(myTaskNodeCode);
                }
            }
            if (candidateCodes.isEmpty()) {
                for (String part : currentNodeCode.split(",")) {
                    if (StringUtils.hasText(part)) {
                        candidateCodes.add(part.trim());
                    }
                }
            }
        } else {
            candidateCodes.add(currentNodeCode.trim());
        }

        Map<String, Node> deduped = new LinkedHashMap<>();
        for (String code : candidateCodes) {
            try {
                List<Node> sub = FlowEngine.nodeService().getNextNodeList(definitionId, code, null, "PASS", vars);
                if (sub != null) {
                    for (Node n : sub) {
                        if (n != null && StringUtils.hasText(n.getNodeCode())) {
                            deduped.putIfAbsent(n.getNodeCode(), n);
                        }
                    }
                }
            } catch (org.dromara.warm.flow.core.exception.FlowException fe) {
                log.info("[queryNextNodesSupportingParallel] 无有效下一跳: defId={}, nodeCode={}, msg={}",
                        definitionId, code, fe.getMessage());
            } catch (Exception e) {
                log.warn("[queryNextNodesSupportingParallel] 查询下一跳异常: defId={}, nodeCode={}", definitionId, code, e);
            }
        }
        return new ArrayList<>(deduped.values());
    }

    /**
     * 获取当前用户在指定流程实例下待办任务对应的节点编码
     */
    public String getCurrentUserTaskNodeCode(Long instanceId) {
        Long taskId = getCurrentUserTaskId(instanceId);
        if (taskId == null) {
            return null;
        }
        Task task = FlowEngine.taskService().getById(taskId);
        return task != null ? task.getNodeCode() : null;
    }

    private Map<String, Object> enrichStarterContext(Map<String, Object> variables) {
        Map<String, Object> enriched = new LinkedHashMap<>();
        if (variables != null) {
            enriched.putAll(variables);
        }
        Long userId = SecurityUtils.getUserId();
        if (userId != null && !enriched.containsKey(DynamicHandlerResolver.VAR_STARTER_ID)) {
            enriched.put(DynamicHandlerResolver.VAR_STARTER_ID, userId);
        }
        Long deptId = SecurityUtils.getDeptId();
        if (deptId == null && userId != null) {
            SysUser user = userService.getById(userId);
            if (user != null) {
                deptId = user.getDeptId();
            }
        }
        if (deptId != null && !enriched.containsKey(DynamicHandlerResolver.VAR_STARTER_DEPT_ID)) {
            enriched.put(DynamicHandlerResolver.VAR_STARTER_DEPT_ID, deptId);
        }
        return enriched;
    }

    /**
     * 当前待办
     */
    public List<Task> listTaskByInstance(long instanceId) {
        return FlowEngine.taskService().getByInsId(instanceId);
    }

    /**
     * 获取当前节点处理人信息（供流程信息面板展示）
     *
     * @param instanceId 流程实例ID
     * @return [{id, name}] 处理人列表
     */
    public List<Map<String, String>> getCurrentNodeHandlers(Long instanceId) {
        List<Map<String, String>> handlers = new ArrayList<>();
        try {
            Instance instance = FlowEngine.insService().getById(instanceId);
            if (instance == null) return handlers;
            String currentNodeCode = instance.getNodeCode();
            if (!StringUtils.hasText(currentNodeCode)) return handlers;
            Set<String> activeCodes = Arrays.stream(currentNodeCode.split(","))
                    .map(String::trim)
                    .filter(StringUtils::hasText)
                    .collect(Collectors.toSet());

            List<Task> tasks = FlowEngine.taskService().getByInsId(instanceId);
            if (tasks == null) return handlers;

            Set<String> seenKeys = new LinkedHashSet<>();
            for (Task task : tasks) {
                if (!activeCodes.contains(task.getNodeCode())) continue;
                // 查询 flow_user 表获取该任务的审批人
                List<User> users = FlowEngine.userService().list(
                        FlowEngine.newUser().setAssociated(task.getId()).setType(UserType.APPROVAL.getKey()));
                if (users != null) {
                    for (User user : users) {
                        String processedBy = user.getProcessedBy();
                        if (!StringUtils.hasText(processedBy) || !seenKeys.add(processedBy)) continue;
                        String displayName;
                        if (processedBy.startsWith("user:")) {
                            String userId = processedBy.substring("user:".length());
                            displayName = resolveUserDisplayName(userId);
                        } else {
                            displayName = resolvePermissionLabel(processedBy);
                        }
                        if (!StringUtils.hasText(displayName)) continue;
                        Map<String, String> handler = new LinkedHashMap<>();
                        handler.put("id", processedBy);
                        handler.put("name", displayName);
                        handlers.add(handler);
                    }
                }
            }
        } catch (Exception e) {
            log.warn("[getCurrentNodeHandlers] 获取当前节点处理人失败: instanceId={}", instanceId, e);
        }
        return handlers;
    }

    /**
     * 获取流程实例可视化流程图数据（包含完整节点、连线、已走/当前/未走状态、处理人及历史审批意见/时间）
     */
    public Map<String, Object> getInstanceFlowChart(Long instanceId) {
        Instance instance = getInstance(instanceId);
        if (instance == null) {
            return null;
        }

        DefJson defJson = null;
        if (StringUtils.hasText(instance.getDefJson())) {
            try {
                defJson = FlowEngine.jsonConvert.strToBean(instance.getDefJson(), DefJson.class);
            } catch (Exception e) {
                log.warn("[getInstanceFlowChart] 反序列化 instance.defJson 失败，回退定义设计数据: instanceId={}", instanceId, e);
            }
        }
        if (defJson == null || defJson.getNodeList() == null || defJson.getNodeList().isEmpty()) {
            defJson = FlowEngine.defService().queryDesign(instance.getDefinitionId());
        }
        if (defJson == null) {
            return null;
        }

        // 1. 当前活跃任务 -> 按 nodeCode 收集实时处理人
        List<Task> activeTasks = FlowEngine.taskService().getByInsId(instanceId);
        Map<String, LinkedHashSet<String>> activeHandlersByNode = new HashMap<>();
        if (activeTasks != null) {
            for (Task task : activeTasks) {
                if (task == null || !StringUtils.hasText(task.getNodeCode())) continue;
                LinkedHashSet<String> set = activeHandlersByNode.computeIfAbsent(task.getNodeCode(), k -> new LinkedHashSet<>());
                List<User> users = FlowEngine.userService().list(
                        FlowEngine.newUser().setAssociated(task.getId()).setType(UserType.APPROVAL.getKey()));
                if (users != null) {
                    for (User u : users) {
                        String pb = u.getProcessedBy();
                        if (!StringUtils.hasText(pb)) continue;
                        String name = pb.startsWith("user:")
                                ? resolveUserDisplayName(pb.substring("user:".length()))
                                : resolvePermissionLabel(pb);
                        if (StringUtils.hasText(name)) {
                            set.add(name);
                        }
                    }
                }
            }
        }

        // 2. 历史任务 -> 按 nodeCode 收集已办理记录与办理人
        List<HisTask> hisTasks = FlowEngine.hisTaskService().getByInsId(instanceId);
        if (hisTasks != null) {
            hisTasks.sort(Comparator.comparingLong(HisTask::getId));
        }
        Map<String, List<Map<String, Object>>> recordsByNode = new HashMap<>();
        Map<String, LinkedHashSet<String>> doneHandlersByNode = new HashMap<>();
        Set<String> doneNodeCodesFromHis = new HashSet<>();
        if (hisTasks != null) {
            for (HisTask ht : hisTasks) {
                if (ht == null || !StringUtils.hasText(ht.getNodeCode())) continue;
                String rawApprover = ht.getApprover();
                boolean isSystemApprover = rawApprover != null && (
                        rawApprover.toUpperCase(Locale.ROOT).startsWith("SYSTEM")
                                || "AUTO".equalsIgnoreCase(rawApprover.trim()));
                String approverName = isSystemApprover ? "系统自动处理" : resolveUserDisplayName(rawApprover);
                String statusLabel = formatHisStatusLabel(ht.getFlowStatus(), ht.getNodeType(), ht.getSkipType());
                Map<String, Object> rec = new LinkedHashMap<>();
                rec.put("id", ht.getId() != null ? String.valueOf(ht.getId()) : null);
                rec.put("approverName", StringUtils.hasText(approverName) ? approverName : "-");
                rec.put("statusLabel", statusLabel);
                rec.put("flowStatus", ht.getFlowStatus());
                rec.put("skipType", ht.getSkipType());
                rec.put("message", ht.getMessage());
                rec.put("time", ht.getUpdateTime() != null ? ht.getUpdateTime() : ht.getCreateTime());
                recordsByNode.computeIfAbsent(ht.getNodeCode(), k -> new ArrayList<>()).add(rec);

                boolean isRejectedOrInvalid = "9".equals(ht.getFlowStatus())
                        || "10".equals(ht.getFlowStatus())
                        || "REJECT".equalsIgnoreCase(ht.getSkipType());
                if (!isRejectedOrInvalid) {
                    doneNodeCodesFromHis.add(ht.getNodeCode());
                    if (!isSystemApprover && StringUtils.hasText(approverName)) {
                        doneHandlersByNode.computeIfAbsent(ht.getNodeCode(), k -> new LinkedHashSet<>()).add(approverName);
                    }
                }
            }
        }

        Map<String, Object> instanceVars = dynamicHandlerResolver.enrichInstanceVariables(instance, null);
        boolean instanceEnded = "2".equals(instance.getFlowStatus()) || "8".equals(instance.getFlowStatus());

        // 3. 装配节点与边（含 runtimeStatus: DONE | CURRENT | PENDING 与完整处理人/审批记录）
        List<Map<String, Object>> nodesOut = new ArrayList<>();
        List<Map<String, Object>> edgesOut = new ArrayList<>();

        if (defJson.getNodeList() != null) {
            boolean hasDefChartStatus = defJson.getNodeList().stream()
                    .anyMatch(n -> n.getStatus() != null && n.getStatus() > 0);
            boolean isInstanceRejected = "9".equals(instance.getFlowStatus());

            for (org.dromara.warm.flow.core.dto.NodeJson nj : defJson.getNodeList()) {
                String nodeCode = nj.getNodeCode();
                Integer nodeType = nj.getNodeType();
                Integer chartStatus = nj.getStatus();

                // 优先以 Warm-Flow 运行期 defJson 的 chartStatus 为准（驳回/退回时引擎已同步回滚下游节点与连线状态），
                // 避免历史上曾经走过但已被退回作废的下游节点仍误标为绿色「已走过」，造成连线虚线与节点绿色矛盾。
                String runtimeStatus;
                if (activeHandlersByNode.containsKey(nodeCode)) {
                    runtimeStatus = "CURRENT";
                } else if (Integer.valueOf(2).equals(nodeType) && instanceEnded) {
                    runtimeStatus = "DONE";
                } else if (Integer.valueOf(2).equals(chartStatus)) {
                    runtimeStatus = "DONE";
                } else if (Integer.valueOf(1).equals(chartStatus) && !instanceEnded) {
                    runtimeStatus = "CURRENT";
                } else if (!hasDefChartStatus && doneNodeCodesFromHis.contains(nodeCode)) {
                    runtimeStatus = "DONE";
                } else {
                    runtimeStatus = "PENDING";
                }

                String statusLabel;
                if (Integer.valueOf(0).equals(nodeType)) {
                    statusLabel = "DONE".equals(runtimeStatus) ? "已提交"
                            : ("CURRENT".equals(runtimeStatus) ? "待重新提交" : "未开始");
                } else if (Integer.valueOf(2).equals(nodeType)) {
                    statusLabel = "DONE".equals(runtimeStatus) ? "已结束" : "未到达";
                } else if (nodeType != null && (nodeType == 3 || nodeType == 4 || nodeType == 5)) {
                    statusLabel = "DONE".equals(runtimeStatus) ? "已通过"
                            : ("CURRENT".equals(runtimeStatus) ? "流转中" : "未到达");
                } else {
                    statusLabel = "DONE".equals(runtimeStatus) ? "已完成"
                            : ("CURRENT".equals(runtimeStatus)
                                    ? (isInstanceRejected ? "退回待重办" : "当前审批中")
                                    : "未到达");
                }

                // 解析节点处理人展示名列表
                LinkedHashSet<String> nodeHandlers = new LinkedHashSet<>();
                if (Integer.valueOf(0).equals(nodeType)) {
                    String starterName = resolveUserDisplayName(instance.getCreateBy());
                    if (StringUtils.hasText(starterName)) {
                        nodeHandlers.add(starterName);
                    }
                } else if ("CURRENT".equals(runtimeStatus) && activeHandlersByNode.containsKey(nodeCode)) {
                    nodeHandlers.addAll(activeHandlersByNode.get(nodeCode));
                } else if ("DONE".equals(runtimeStatus) && doneHandlersByNode.containsKey(nodeCode)) {
                    nodeHandlers.addAll(doneHandlersByNode.get(nodeCode));
                }
                if (nodeHandlers.isEmpty() && Integer.valueOf(1).equals(nodeType) && StringUtils.hasText(nj.getPermissionFlag())) {
                    List<Map<String, String>> resolved = resolveHandlers(nj.getPermissionFlag(), instanceVars);
                    for (Map<String, String> h : resolved) {
                        String hid = h.get("id");
                        String hname = (hid != null && hid.startsWith("user:"))
                                ? resolveUserDisplayName(hid.substring("user:".length()))
                                : h.get("name");
                        if (StringUtils.hasText(hname)) {
                            nodeHandlers.add(hname);
                        }
                    }
                    if (nodeHandlers.isEmpty()) {
                        String permLabel = resolvePermissionLabel(nj.getPermissionFlag());
                        if (StringUtils.hasText(permLabel)) {
                            nodeHandlers.add(permLabel);
                        }
                    }
                }

                Map<String, Object> nodeMap = new LinkedHashMap<>();
                nodeMap.put("nodeCode", nodeCode);
                nodeMap.put("nodeName", nj.getNodeName());
                nodeMap.put("nodeType", nodeType);
                nodeMap.put("coordinate", nj.getCoordinate());
                nodeMap.put("runtimeStatus", runtimeStatus);
                nodeMap.put("statusLabel", statusLabel);
                nodeMap.put("handlers", new ArrayList<>(nodeHandlers));
                nodeMap.put("records", recordsByNode.getOrDefault(nodeCode, Collections.emptyList()));
                nodesOut.add(nodeMap);

                if (nj.getSkipList() != null) {
                    for (org.dromara.warm.flow.core.dto.SkipJson sj : nj.getSkipList()) {
                        Map<String, Object> edgeMap = new LinkedHashMap<>();
                        edgeMap.put("source", sj.getNowNodeCode());
                        edgeMap.put("target", sj.getNextNodeCode());
                        edgeMap.put("skipName", sj.getSkipName());
                        edgeMap.put("skipType", sj.getSkipType());
                        edgeMap.put("coordinate", sj.getCoordinate());
                        edgeMap.put("runtimeStatus", Integer.valueOf(2).equals(sj.getStatus()) ? "DONE" : "PENDING");
                        edgesOut.add(edgeMap);
                    }
                }
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("instanceId", String.valueOf(instanceId));
        result.put("flowName", instance.getFlowName());
        result.put("bizTitle", buildBizTitle(instanceId, instance.getBusinessId(), instance.getFlowName(), instance.getCreateBy()));
        result.put("flowStatus", instance.getFlowStatus());
        result.put("modelValue", defJson.getModelValue());
        result.put("nodes", nodesOut);
        result.put("edges", edgesOut);
        return result;
    }

    /** 统一历史任务状态中文文案（开始节点统一展示「已提交」，避免出现「审批通过」） */
    public String formatHisStatusLabel(String flowStatus, Integer nodeType, String skipType) {
        if (Integer.valueOf(0).equals(nodeType)) {
            if ("10".equals(flowStatus)) return "已失效";
            if ("9".equals(flowStatus)) return "已退回";
            if ("1".equals(flowStatus)) return "待提交";
            return "已提交";
        }
        if (flowStatus == null) {
            if ("PASS".equalsIgnoreCase(skipType)) return "审批通过";
            if ("REJECT".equalsIgnoreCase(skipType)) return "已退回";
            return "处理中";
        }
        return switch (flowStatus) {
            case "1" -> "审批中";
            case "2" -> "审批通过";
            case "8" -> "已完成";
            case "9" -> "已退回";
            case "10" -> "已失效";
            default -> flowStatus;
        };
    }

    /**
     * 将用户ID解析为"部门名称-人员姓名"格式的显示名称
     * <p>
     * 为兼容历史脏数据，同时接受多种输入格式：
     * <ul>
     *   <li>纯用户ID数字字符串，如 "4"</li>
     *   <li>带 user: 前缀的权限标识，如 "user:4"</li>
     *   <li>带 role: 前缀，转换为角色名称</li>
     *   <li>带 dept: 前缀，转换为部门名称</li>
     * </ul>
     *
     * @param userId 用户ID或权限标识（如 "4"/"user:4"/"role:4"/"dept:3"）
     * @return "部门名称-人员姓名" 或 原值（解析失败时）
     */
    public String resolveUserDisplayName(String userId) {
        if (!StringUtils.hasText(userId)) return userId;
        String idText = userId.trim();
        try {
            // 1. 带 user: 前缀（兼容上一轮坏代码写出的脏数据）
            if (idText.startsWith("user:")) {
                idText = idText.substring("user:".length());
            } else if (idText.startsWith("role:")) {
                // 走角色解析分支
                Long roleId = Long.parseLong(idText.substring("role:".length()));
                Role role = roleService.getById(roleId);
                return role != null && StringUtils.hasText(role.getName()) ? role.getName() : userId;
            } else if (idText.startsWith("dept:")) {
                // 走部门解析分支
                Long deptId = Long.parseLong(idText.substring("dept:".length()));
                Dept dept = deptService.getById(deptId);
                return dept != null && StringUtils.hasText(dept.getName()) ? dept.getName() : userId;
            }

            // 2. 纯用户ID数字解析
            Long id = Long.parseLong(idText);
            SysUser user = userService.getById(id);
            if (user != null) {
                String name = StringUtils.hasText(user.getNickname()) ? user.getNickname() : user.getUsername();
                if (user.getDeptId() != null) {
                    Dept dept = deptService.getById(user.getDeptId());
                    if (dept != null && StringUtils.hasText(dept.getName())) {
                        return dept.getName() + "-" + name;
                    }
                }
                return name;
            }
        } catch (Exception e) {
            log.warn("[resolveUserDisplayName] 解析用户显示名称失败: userId={}", userId, e);
        }
        return userId;
    }

    /**
     * 获取当前用户在指定流程实例下的待办任务ID
     *
     * @param instanceId 流程实例ID
     * @return 待办任务ID，无则返回null
     */
    public Long getCurrentUserTaskId(Long instanceId) {
        try {
            List<Task> tasks = FlowEngine.taskService().getByInsId(instanceId);
            log.info("[getCurrentUserTaskId] instanceId={}, getByInsId返回任务数={}",
                    instanceId, tasks == null ? 0 : tasks.size());
            if (tasks == null || tasks.isEmpty()) {
                // getByInsId查不到时，用list兜底
                List<Task> allTasks = FlowEngine.taskService().list(
                        FlowEngine.newTask().setInstanceId(instanceId));
                log.info("[getCurrentUserTaskId] list(instanceId)返回任务数={}", allTasks == null ? 0 : allTasks.size());
                if (allTasks != null && !allTasks.isEmpty()) {
                    tasks = allTasks;
                } else {
                    return null;
                }
            }
            List<String> currentUserPerms = FlowEngine.permissionHandler().permissions();
            log.info("[getCurrentUserTaskId] 当前用户权限: {}", currentUserPerms);
            if (currentUserPerms == null || currentUserPerms.isEmpty()) return null;
            Set<String> userPermSet = new HashSet<>(currentUserPerms);
            for (Task task : tasks) {
                Task existingTask = FlowEngine.taskService().getById(task.getId());
                if (existingTask == null) {
                    log.info("[getCurrentUserTaskId] 任务id={} 在flow_task中不存在(getById返回null), 跳过", task.getId());
                    continue;
                }
                List<User> userRecords = FlowEngine.userService().list(
                        FlowEngine.newUser().setAssociated(task.getId()).setType(UserType.APPROVAL.getKey()));
                log.info("[getCurrentUserTaskId] 验证任务id={}, nodeCode={}, nodeName={}, flow_user记录={}",
                        task.getId(), task.getNodeCode(), task.getNodeName(),
                        userRecords == null ? "[]" : userRecords.stream().map(u -> "processedBy=" + u.getProcessedBy() + ",type=" + u.getType()).toList());
                if (userRecords != null && userRecords.stream().anyMatch(u -> userPermSet.contains(u.getProcessedBy()))) {
                    log.info("[getCurrentUserTaskId] 匹配成功: taskId={}", task.getId());
                    return task.getId();
                }
            }
        } catch (Exception e) {
            log.warn("[getCurrentUserTaskId] 获取当前用户任务ID失败: instanceId={}", instanceId, e);
        }
        log.warn("[getCurrentUserTaskId] 未找到匹配任务: instanceId={}", instanceId);
        return null;
    }

    /**
     * 检查当前用户是否为任务的处理人
     *
     * @param taskId 任务ID
     * @return true 表示有权限操作
     */
    public boolean checkTaskHandlerPermission(Long taskId) {
        return checkTaskHandlerPermission(taskId, null);
    }

    /**
     * 检查当前用户是否为任务的处理人（支持instanceId兜底查找正确任务）
     */
    public boolean checkTaskHandlerPermission(Long taskId, Long instanceId) {
        // 兜底：如果taskId无效，尝试通过instanceId查找当前用户的待办任务
        Long validTaskId = resolveValidTaskId(taskId, instanceId);
        if (validTaskId == null) {
            log.warn("[checkTaskHandlerPermission] 任务不存在且无法通过instanceId兜底: taskId={}, instanceId={}", taskId, instanceId);
            return false;
        }
        Task task = FlowEngine.taskService().getById(validTaskId);
        if (task == null) {
            log.warn("[checkTaskHandlerPermission] 任务不存在: taskId={}", validTaskId);
            return false;
        }
        // 获取当前用户权限标识
        List<String> currentUserPerms = FlowEngine.permissionHandler().permissions();
        if (currentUserPerms == null || currentUserPerms.isEmpty()) {
            log.warn("[checkTaskHandlerPermission] 当前用户无权限标识: taskId={}", validTaskId);
            return false;
        }
        Set<String> userPermSet = new HashSet<>(currentUserPerms);
        // 查询 flow_user 表，此任务的审批人
        List<User> userRecords = FlowEngine.userService().list(
                FlowEngine.newUser().setAssociated(validTaskId).setType(UserType.APPROVAL.getKey()));
        boolean matched = userRecords.stream().anyMatch(u -> userPermSet.contains(u.getProcessedBy()));
        if (!matched) {
            log.warn("[checkTaskHandlerPermission] 权限不匹配: taskId={}, 当前用户权限={}, flow_user记录={}",
                    validTaskId, currentUserPerms,
                    userRecords.stream().map(u -> "processedBy=" + u.getProcessedBy()).toList());
        }
        return matched;
    }

    /**
     * 兜底查找有效任务ID：如果传入的taskId有效则直接返回；
     * 如果无效且传了instanceId，则通过instanceId查找当前用户有权限的待办任务ID。
     */
    private Long resolveValidTaskId(Long taskId, Long instanceId) {
        // 先验证传入的taskId是否真实存在
        if (taskId != null) {
            Task t = FlowEngine.taskService().getById(taskId);
            if (t != null) {
                return taskId;
            }
            log.warn("[resolveValidTaskId] 传入的taskId={} 无效(getById返回null)", taskId);
        }
        // 通过instanceId兜底查找
        if (instanceId != null) {
            Long found = getCurrentUserTaskId(instanceId);
            if (found != null) {
                log.info("[resolveValidTaskId] 通过instanceId={} 找到有效taskId={}", instanceId, found);
                return found;
            }
        }
        return null;
    }

    /**
     * 检查当前用户是否为流程实例的处理人
     *
     * @param instanceId 流程实例ID
     * @return true 表示有权限操作
     */
    public boolean checkInstanceHandlerPermission(Long instanceId) {
        // 查询该实例的所有待办任务
        List<Task> tasks = FlowEngine.taskService().getByInsId(instanceId);
        if (tasks == null || tasks.isEmpty()) {
            return false;
        }
        List<String> currentUserPerms = FlowEngine.permissionHandler().permissions();
        if (currentUserPerms == null || currentUserPerms.isEmpty()) {
            return false;
        }
        Set<String> userPermSet = new HashSet<>(currentUserPerms);
        for (Task task : tasks) {
            List<User> userRecords = FlowEngine.userService().list(
                    FlowEngine.newUser().setAssociated(task.getId()).setType(UserType.APPROVAL.getKey()));
            if (userRecords.stream().anyMatch(u -> userPermSet.contains(u.getProcessedBy()))) {
                return true;
            }
        }
        return false;
    }

    /**
     * 判断当前用户是否拥有流程实例管理权限（菜单权限码 flow:instance:admin 驱动，ROOT 超管自动放行，不写死角色名）
     */
    public boolean isFlowAdmin() {
        return permissionService.hasPerm("flow:instance:admin");
    }

    /**
     * 校验当前用户是否有权查看指定流程实例（防水平越权 IDOR）：
     * 仅允许流程管理员、发起人、当前待办人、历史已办人、或该实例抄送接收人查看。
     */
    public boolean checkInstanceReadPermission(Long instanceId) {
        if (instanceId == null) {
            return false;
        }
        if (isFlowAdmin()) {
            return true;
        }
        Long userId = SecurityUtils.getUserId();
        String username = SecurityUtils.getUsername();
        if (userId == null && !StringUtils.hasText(username)) {
            return false;
        }
        Instance inst = FlowEngine.insService().getById(instanceId);
        if (inst == null) {
            return false;
        }
        String userIdStr = userId != null ? String.valueOf(userId) : null;
        // 1. 发起人可见（兼容 createBy 存用户ID或用户名）
        if (StringUtils.hasText(inst.getCreateBy())) {
            if (inst.getCreateBy().equals(userIdStr) || inst.getCreateBy().equals(username)) {
                return true;
            }
        }
        // 2. 当前待办办理人可见
        if (checkInstanceHandlerPermission(instanceId)) {
            return true;
        }
        // 3. 历史已办人可见
        if (userIdStr != null) {
            List<HisTask> hisTasks = FlowEngine.hisTaskService().getByInsId(instanceId);
            if (hisTasks != null && hisTasks.stream().anyMatch(h -> userIdStr.equals(h.getApprover()))) {
                return true;
            }
            // 4. 抄送接收人可见
            List<FlowCarbonCopy> ccList = carbonCopyService.listByUser("user:" + userIdStr);
            if (ccList != null && ccList.stream().anyMatch(c -> instanceId.equals(c.getInstanceId()))) {
                return true;
            }
        }
        return false;
    }

    /**
     * 后端强制校验节点按钮权限（对应设计器 new_tabs1：2=委派, 3=转办, 6=加签, 7=减签, 8=终止）。
     * <p>防止前端隐藏按钮被直接调接口绕过。若节点未配置 new_tabs1 字段则按历史兼容默认放行。
     */
    public boolean checkNodeActionPermission(Long taskId, Long instanceId, String buttonCode) {
        if (!StringUtils.hasText(buttonCode)) {
            return true;
        }
        if (isFlowAdmin()) {
            return true;
        }
        Long validTaskId = resolveValidTaskId(taskId, instanceId);
        if (validTaskId == null) {
            return false;
        }
        Task task = FlowEngine.taskService().getById(validTaskId);
        if (task == null || task.getDefinitionId() == null || !StringUtils.hasText(task.getNodeCode())) {
            return false;
        }
        List<Node> nodes = FlowEngine.nodeService().list(
                FlowEngine.newNode().setDefinitionId(task.getDefinitionId()));
        if (nodes == null) {
            return true;
        }
        for (Node node : nodes) {
            if (task.getNodeCode().equals(node.getNodeCode())) {
                if (!StringUtils.hasText(node.getExt())) {
                    return true;
                }
                Map<String, String> extMap = FlowEngine.nodeService().getExt(node);
                if (extMap == null || !extMap.containsKey("new_tabs1")) {
                    return true;
                }
                String configured = extMap.get("new_tabs1");
                if (!StringUtils.hasText(configured)) {
                    return false;
                }
                for (String code : configured.split(",")) {
                    if (buttonCode.equals(code.trim())) {
                        return true;
                    }
                }
                log.warn("[checkNodeActionPermission] 节点 {} 未授权按钮动作 buttonCode={}, new_tabs1={}",
                        task.getNodeCode(), buttonCode, configured);
                return false;
            }
        }
        return true;
    }

    /**
     * 查询当前用户是否有权限发起指定流程
     *
     * @param flowCode 流程编码
     * @return true 表示有权限发起
     */
    public boolean hasStartPermission(String flowCode) {
        Definition definition = getPublishedByCode(flowCode);
        if (definition == null) {
            return false;
        }
        List<String> startPermissionFlags = getStartPermissionFlag(definition);
        if (dynamicHandlerResolver.isAllowAll(startPermissionFlags)) {
            return true;
        }
        List<String> userPerms = FlowEngine.permissionHandler().permissions();
        return dynamicHandlerResolver.matchesStartPermission(
                startPermissionFlags, userPerms, SecurityUtils.getDeptId());
    }

    // ==================== 流程定义管理（列表/发布/删除/复制等） ====================

    /**
     * 查询所有流程定义列表（含未发布）
     */
    public List<Definition> listAllDefinitions() {
        Definition query = FlowEngine.newDef();
        List<Definition> list = FlowEngine.defService().list(query);
        return list == null ? Collections.emptyList() : list;
    }

    /**
     * 按流程名称模糊查询（内存过滤，warm-flow 不提供 SQL 级模糊查询）
     */
    public List<Definition> listDefinitionsByKeyword(String keyword) {
        List<Definition> all = listAllDefinitions();
        if (keyword == null || keyword.isBlank()) return all;
        String kw = keyword.toLowerCase();
        return all.stream()
                .filter(d -> {
                    String name = d.getFlowName();
                    String code = d.getFlowCode();
                    return (name != null && name.toLowerCase().contains(kw))
                            || (code != null && code.toLowerCase().contains(kw));
                })
                .toList();
    }

    /**
     * 发布流程定义（强制校验所有审批节点均已配置办理人）
     */
    public boolean publishDef(Long definitionId) {
        Definition definition = FlowEngine.defService().getById(definitionId);
        if (definition != null) {
            validateApprovalNodesHavePermission(definition);
        }
        return FlowEngine.defService().publish(definitionId);
    }

    /**
     * 查询指定流程定义下运行中的实例数量
     * 运行中状态：待提交(0)、审批中(1)、取回(7)、已退回(9)、拿回(11)、重启(12)、暂存(13)
     * 终止状态：审批通过(2)、自动完成(3)、终止(4)、作废(5)、撤销(6)、已完成(8)、失效(10)
     */
    public long countRunningInstances(Long definitionId) {
        try {
            List<Instance> all = FlowEngine.insService().list(
                    FlowEngine.newIns().setDefinitionId(definitionId));
            if (all == null) return 0;
            Set<String> finishedStatus = Set.of("2", "3", "4", "5", "6", "8", "10");
            return all.stream()
                    .filter(i -> i.getFlowStatus() != null && !finishedStatus.contains(i.getFlowStatus()))
                    .count();
        } catch (Exception e) {
            log.warn("[countRunningInstances] 查询运行中实例数失败: definitionId={}", definitionId, e);
            return 0;
        }
    }

    /**
     * 取消发布流程定义
     */
    public boolean unPublishDef(Long definitionId) {
        return FlowEngine.defService().unPublish(definitionId);
    }

    /**
     * 激活流程定义
     */
    public boolean activeDef(Long definitionId) {
        return FlowEngine.defService().active(definitionId);
    }

    /**
     * 挂起流程定义
     */
    public boolean unActiveDef(Long definitionId) {
        return FlowEngine.defService().unActive(definitionId);
    }

    /**
     * 复制流程定义
     */
    public boolean copyDef(Long definitionId) {
        return FlowEngine.defService().copyDef(definitionId);
    }

    /**
     * 删除流程定义
     */
    public boolean removeDef(Long definitionId) {
        return FlowEngine.defService().removeDef(Collections.singletonList(definitionId));
    }

    /**
     * 导出流程定义 JSON
     */
    public String exportDefJson(Long definitionId) {
        return FlowEngine.defService().exportJson(definitionId);
    }

    /**
     * 根据ID获取流程定义详情
     */
    public Definition getDefinitionById(Long definitionId) {
        return FlowEngine.defService().getById(definitionId);
    }

    // ==================== 流程定义设计（设计器后端接口支撑） ====================

    /**
     * 保存流程定义（设计器 save-json）
     *
     * @param jsonString warm-flow 定义 JSON 字符串
     * @return 保存是否成功
     */
    public boolean saveDefinitionJson(String jsonString) {
        Definition definition = FlowEngine.defService().importJson(jsonString);
        validateApprovalNodesHavePermission(definition);
        return FlowEngine.defService().checkAndSave(definition);
    }

    /**
     * 查询流程定义设计数据（设计器 query-def）
     */
    public DefJson queryDesign(Long definitionId) {
        return FlowEngine.defService().queryDesign(definitionId);
    }

    /**
     * 导出流程定义 JSON（设计器/只读回显）
     */
    public String exportDefinitionJson(Long definitionId) {
        return FlowEngine.defService().exportJson(definitionId);
    }

    /**
     * 发布流程定义
     */
    public boolean publish(Long definitionId) {
        Definition definition = FlowEngine.defService().getById(definitionId);
        if (definition != null) {
            validateApprovalNodesHavePermission(definition);
        }
        return FlowEngine.defService().publish(definitionId);
    }

    /**
     * 校验流程定义中所有审批节点(nodeType=1)均已配置办理人(permissionFlag)。
     * <p>防止发布出"审批节点无办理人 → 流转后无人收待办 → 流程静默卡死"的定义。
     */
    private void validateApprovalNodesHavePermission(Definition definition) {
        if (definition == null || definition.getId() == null) {
            return;
        }
        List<Node> nodes = FlowEngine.nodeService().list(
                FlowEngine.newNode().setDefinitionId(definition.getId()));
        List<String> emptyNodes = new ArrayList<>();
        for (Node node : nodes) {
            if (node.getNodeType() == null || node.getNodeType() != 1) {
                continue; // 仅校验审批节点
            }
            if (!StringUtils.hasText(node.getPermissionFlag())) {
                emptyNodes.add(node.getNodeName());
            }
        }
        if (!emptyNodes.isEmpty()) {
            throw new RuntimeException("审批节点[" + String.join("、", emptyNodes)
                    + "]未设置办理人，无法保存/发布，请先为该节点配置办理人");
        }
    }

    /**
     * 取消发布流程定义
     */
    public boolean unPublish(Long definitionId) {
        return FlowEngine.defService().unPublish(definitionId);
    }

    private Map<String, Object> buildVariables(Map<String, Object> variables) {
        return variables == null ? Collections.emptyMap() : variables;
    }
}