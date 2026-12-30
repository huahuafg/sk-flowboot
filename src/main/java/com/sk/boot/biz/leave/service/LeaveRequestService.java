package com.sk.boot.biz.leave.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.sk.boot.biz.leave.mapper.LeaveRequestMapper;
import com.sk.boot.biz.leave.model.entity.LeaveRequest;
import com.sk.boot.common.exception.BusinessException;
import com.sk.boot.flowengine.model.dto.FlowStartDTO;
import com.sk.boot.flowengine.service.AbstractBizFlowService;
import com.sk.boot.flowengine.service.FlowBizSyncService;
import com.sk.boot.flowengine.service.FlowTaskFacade;
import com.sk.boot.framework.security.util.SecurityUtils;
import com.sk.boot.support.sse.SseService;
import com.sk.boot.system.model.entity.Dept;
import com.sk.boot.system.model.entity.SysUser;
import com.sk.boot.system.service.DeptService;
import com.sk.boot.system.service.UserService;
import lombok.extern.slf4j.Slf4j;
import org.dromara.warm.flow.core.entity.Instance;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * 请假申请业务服务（独立业务模块，通过公共父类与流程门面解耦接入）
 *
 * @author sk
 */
@Slf4j
@Service
public class LeaveRequestService extends AbstractBizFlowService<LeaveRequest> {

    private final LeaveRequestMapper leaveRequestMapper;

    public LeaveRequestService(LeaveRequestMapper leaveRequestMapper,
                               FlowTaskFacade flowTaskFacade,
                               FlowBizSyncService flowBizSyncService,
                               UserService userService,
                               DeptService deptService,
                               SseService sseService) {
        super(flowTaskFacade, flowBizSyncService, sseService, userService, deptService);
        this.leaveRequestMapper = leaveRequestMapper;
    }

    @Override
    protected String buildBusinessLabel(Long bizId) {
        return "请假单 #" + bizId;
    }

    @Override
    protected LeaveRequest getBizByFlowInstanceId(Long flowInstanceId) {
        LeaveRequest req = leaveRequestMapper.selectOne(new LambdaQueryWrapper<LeaveRequest>()
                .eq(LeaveRequest::getFlowInstanceId, flowInstanceId)
                .last("LIMIT 1"));
        backfillApplicantName(req);
        return req;
    }

    @Override
    protected LeaveRequest getBizById(Long bizId) {
        LeaveRequest req = leaveRequestMapper.selectById(bizId);
        backfillApplicantName(req);
        return req;
    }

    @Override
    protected Long extractFlowInstanceId(LeaveRequest biz) {
        return biz == null ? null : biz.getFlowInstanceId();
    }

    @Override
    protected String extractOwnerUsername(LeaveRequest biz) {
        return biz == null ? null : biz.getApplicant();
    }

    @Override
    protected void updateBizStatus(Long bizId, int status, String message) {
        LeaveRequest request = leaveRequestMapper.selectById(bizId);
        if (request != null) {
            request.setStatus(status);
            request.setResultMessage(message);
            leaveRequestMapper.updateById(request);
            log.info("[leave] 更新状态 leaveId={} → status={}, message={}", bizId, status, message);
        }
    }

    @Override
    protected String getFlowCode() {
        return "leave";
    }

    @Override
    protected String getBizMainTable() {
        return "biz_leave_request";
    }

    private void fillApplicantInfo(LeaveRequest request) {
        try {
            String username = SecurityUtils.getUsername();
            request.setApplicant(username);
            String name = username;
            Long userId = SecurityUtils.getUserId();
            if (userId != null && userService != null) {
                SysUser user = userService.getById(userId);
                if (user != null) {
                    name = StringUtils.hasText(user.getNickname()) ? user.getNickname() : user.getUsername();
                    fillDeptInfo(request, user);
                }
            }
            request.setApplicantName(name);
        } catch (Exception e) {
            log.warn("填充申请人信息失败", e);
            request.setApplicantName(request.getApplicant());
        }
    }

    private void fillDeptInfo(LeaveRequest request, SysUser user) {
        if (user.getDeptId() == null) return;
        request.setDeptId(user.getDeptId());
        Dept dept = deptService.getById(user.getDeptId());
        if (dept != null && StringUtils.hasText(dept.getName())) {
            request.setDeptName(dept.getName());
        }
    }

    /**
     * 保存请假单（草稿）
     */
    public LeaveRequest saveDraft(LeaveRequest request) {
        request.setId(null);
        request.setFlowInstanceId(null);
        request.setStatus(STATUS_DRAFT);
        fillApplicantInfo(request);
        leaveRequestMapper.insert(request);
        log.info("[请假] 保存草稿 id={} applicant={}", request.getId(), request.getApplicant());
        return request;
    }

    /**
     * 发起请假流程（统一走 FlowTaskFacade.start 保证审计哈希链存证）
     */
    @Transactional(rollbackFor = Exception.class)
    public LeaveRequest startFlow(LeaveRequest request) {
        String currentUsername = SecurityUtils.getUsername();
        // 1. 保存业务单据（有主键时严格校验归属人与草稿状态，防止越权覆盖他人或已提交单据）
        if (request.getId() != null) {
            LeaveRequest exist = leaveRequestMapper.selectById(request.getId());
            if (exist == null) {
                throw new BusinessException("请假单不存在");
            }
            if (!StringUtils.hasText(currentUsername) || !currentUsername.equals(exist.getApplicant())) {
                throw new BusinessException("无权操作他人的请假单");
            }
            if (!Integer.valueOf(STATUS_DRAFT).equals(exist.getStatus())) {
                throw new BusinessException("仅草稿状态的请假单允许重新发起流程");
            }
            exist.setDays(request.getDays());
            exist.setReason(request.getReason());
            if (request.getStartDate() != null) exist.setStartDate(request.getStartDate());
            if (request.getEndDate() != null) exist.setEndDate(request.getEndDate());
            if (request.getLeaveType() != null) exist.setLeaveType(request.getLeaveType());
            leaveRequestMapper.updateById(exist);
            request = exist;
        } else {
            request.setFlowInstanceId(null);
            request.setStatus(STATUS_DRAFT);
            fillApplicantInfo(request);
            leaveRequestMapper.insert(request);
        }

        // 2. 通过公共门面 FlowTaskFacade 发起流程（自动执行发起权限校验 + 审计哈希链存证）
        FlowStartDTO startDTO = new FlowStartDTO();
        startDTO.setFlowCode(resolveFlowCode(request));
        startDTO.setBusinessId(String.valueOf(request.getId()));
        startDTO.setHandler(String.valueOf(SecurityUtils.getUserId()));
        if (request.getDays() != null) {
            startDTO.setVariables(java.util.Map.of("days", request.getDays().doubleValue()));
        }

        Instance instance = (Instance) flowTaskFacade.start(startDTO);

        // 3. 回写流程实例ID + 状态
        request.setFlowInstanceId(instance.getId());
        request.setStatus(STATUS_APPROVING);
        leaveRequestMapper.updateById(request);

        log.info("[请假] 发起流程 leaveId={} instanceId={}", request.getId(), instance.getId());
        return request;
    }

    public Page<LeaveRequest> pageMyList(int pageNum, int pageSize) {
        String username = SecurityUtils.getUsername();
        Page<LeaveRequest> page = leaveRequestMapper.selectPage(new Page<>(pageNum, pageSize),
                new LambdaQueryWrapper<LeaveRequest>()
                        .eq(LeaveRequest::getApplicant, username)
                        .orderByDesc(LeaveRequest::getCreateTime));
        if (page.getRecords() != null) {
            page.getRecords().forEach(this::backfillApplicantName);
        }
        return page;
    }

    /**
     * 生成请假单语义化事项标题，例如「张三年假请假单-20261010」
     */
    public String buildSemanticTitle(LeaveRequest leave) {
        if (leave == null) {
            return null;
        }
        String name = StringUtils.hasText(leave.getApplicantName())
                ? leave.getApplicantName().trim()
                : (StringUtils.hasText(leave.getApplicant()) ? leave.getApplicant().trim() : "");
        if (name.contains("-")) {
            name = name.substring(name.lastIndexOf('-') + 1).trim();
        }
        String typeLabel = resolveLeaveTypeLabel(leave.getLeaveType());
        String base;
        if (StringUtils.hasText(name) && StringUtils.hasText(typeLabel)) {
            base = name + typeLabel + "请假单";
        } else if (StringUtils.hasText(name)) {
            base = name + "请假单";
        } else if (StringUtils.hasText(typeLabel)) {
            base = typeLabel + "请假单";
        } else {
            base = "请假单";
        }
        String dateSuffix = formatLeaveDateSuffix(leave);
        return StringUtils.hasText(dateSuffix) ? base + "-" + dateSuffix : base;
    }

    private String formatLeaveDateSuffix(LeaveRequest leave) {
        java.time.format.DateTimeFormatter fmt = java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd");
        if (leave.getCreateTime() != null) {
            return leave.getCreateTime().format(fmt);
        }
        if (leave.getStartDate() != null) {
            return leave.getStartDate().format(fmt);
        }
        return null;
    }

    private String resolveLeaveTypeLabel(String type) {
        if (!StringUtils.hasText(type)) {
            return "";
        }
        return switch (type.trim()) {
            case "annual" -> "年假";
            case "personal" -> "事假";
            case "sick" -> "病假";
            case "marriage" -> "婚假";
            case "maternity" -> "产假";
            case "compensatory" -> "调休";
            default -> type.trim();
        };
    }

    private void backfillApplicantName(LeaveRequest request) {
        if (request == null) return;
        // 始终以 sys_user 中最新昵称/姓名为准（兼容历史库里存了「总经理」「部门主管」等旧职务名的记录）
        if (userService != null && StringUtils.hasText(request.getApplicant())) {
            try {
                SysUser user = userService.lambdaQuery()
                        .eq(SysUser::getUsername, request.getApplicant())
                        .one();
                if (user != null) {
                    String nick = StringUtils.hasText(user.getNickname()) ? user.getNickname().trim() : user.getUsername();
                    request.setApplicantName(nick);
                    if (!StringUtils.hasText(request.getDeptName())) {
                        fillDeptInfo(request, user);
                    }
                }
            } catch (Exception e) {
                log.warn("[backfillApplicantName] 回填失败: id={}, applicant={}", request.getId(), request.getApplicant(), e);
            }
        }
        request.setTitle(buildSemanticTitle(request));
    }
}
