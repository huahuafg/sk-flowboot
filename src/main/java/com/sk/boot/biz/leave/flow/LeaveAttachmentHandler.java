package com.sk.boot.biz.leave.flow;

import com.sk.boot.biz.leave.mapper.LeaveRequestMapper;
import com.sk.boot.biz.leave.model.entity.LeaveRequest;
import com.sk.boot.framework.security.util.SecurityUtils;
import com.sk.boot.support.file.spi.BizAttachmentHandler;
import com.sk.boot.system.model.entity.SysUser;
import com.sk.boot.system.service.UserService;
import lombok.RequiredArgsConstructor;
import org.dromara.warm.flow.core.FlowEngine;
import org.dromara.warm.flow.core.entity.HisTask;
import org.dromara.warm.flow.core.entity.Task;
import org.dromara.warm.flow.core.entity.User;
import org.dromara.warm.flow.core.enums.UserType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * 请假业务附件权限 SPI 适配器（bizType = "leave"）
 *
 * <p>权限矩阵：
 * <ul>
 *   <li>管理员（ROOT / ADMIN）：全量读写。</li>
 *   <li>读权限（canRead）：请假申请人、当前/历史审批参与人、同部门主管可读。</li>
 *   <li>写/编辑权限（canWrite / canEdit）：仅在非终态（草稿/审批中）允许申请人或当前待办办理人操作。</li>
 * </ul>
 *
 * @author sk
 */
@Component
@RequiredArgsConstructor
public class LeaveAttachmentHandler implements BizAttachmentHandler {

    private static final Set<String> LEAVE_ALLOWED_EXTS = Set.of(
            "jpg", "jpeg", "png", "gif", "bmp", "webp",
            "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx",
            "odt", "ods", "odp", "txt", "md", "csv", "zip"
    );

    private final LeaveRequestMapper leaveRequestMapper;
    private final UserService userService;

    @Override
    public String getBizType() {
        return "leave";
    }

    @Override
    public Set<String> getAllowedExtensions() {
        return LEAVE_ALLOWED_EXTS;
    }

    @Override
    public boolean canRead(Long bizId, Long userId) {
        if (SecurityUtils.isRoot() || SecurityUtils.isSystemAdmin()) {
            return true;
        }
        if (bizId == null || userId == null) {
            return false;
        }
        LeaveRequest leave = leaveRequestMapper.selectById(bizId);
        if (leave == null) {
            return false;
        }
        if (isApplicant(leave, userId)) {
            return true;
        }
        if (isDeptManagerOfLeave(leave)) {
            return true;
        }
        if (leave.getFlowInstanceId() != null) {
            if (isCurrentTaskHandler(leave.getFlowInstanceId(), userId)) {
                return true;
            }
            if (isHistoricalParticipant(leave.getFlowInstanceId(), userId)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean canWrite(Long bizId, Long userId) {
        if (SecurityUtils.isRoot() || SecurityUtils.isSystemAdmin()) {
            return true;
        }
        if (bizId == null || userId == null) {
            return false;
        }
        LeaveRequest leave = leaveRequestMapper.selectById(bizId);
        if (leave == null || isTerminalStatus(leave.getStatus())) {
            return false;
        }
        if (isApplicant(leave, userId)) {
            return true;
        }
        return leave.getFlowInstanceId() != null
                && isCurrentTaskHandler(leave.getFlowInstanceId(), userId);
    }

    @Override
    public boolean canEdit(Long bizId, Long userId) {
        return canWrite(bizId, userId);
    }

    private boolean isTerminalStatus(Integer status) {
        // 0=草稿, 1=审批中；2=已通过, 3=已驳回, 4=已撤销, 5=已终止
        return status != null && status >= 2;
    }

    private boolean isApplicant(LeaveRequest leave, Long userId) {
        if (String.valueOf(userId).equals(leave.getCreateBy())) {
            return true;
        }
        if (!StringUtils.hasText(leave.getApplicant())) {
            return false;
        }
        SysUser user = userService.getById(userId);
        return user != null && leave.getApplicant().equals(user.getUsername());
    }

    private boolean isDeptManagerOfLeave(LeaveRequest leave) {
        Long deptId = SecurityUtils.getDeptId();
        return deptId != null
                && Objects.equals(deptId, leave.getDeptId())
                && SecurityUtils.getRoles().contains("DEPT_MANAGER");
    }

    private boolean isCurrentTaskHandler(Long instanceId, Long userId) {
        try {
            List<Task> tasks = FlowEngine.taskService().getByInsId(instanceId);
            if (tasks == null || tasks.isEmpty()) {
                return false;
            }
            String userKey = "user:" + userId;
            String rawId = String.valueOf(userId);
            for (Task task : tasks) {
                List<User> users = FlowEngine.userService().list(
                        FlowEngine.newUser().setAssociated(task.getId()).setType(UserType.APPROVAL.getKey()));
                if (users == null) {
                    continue;
                }
                for (User u : users) {
                    if (userKey.equals(u.getProcessedBy()) || rawId.equals(u.getProcessedBy())) {
                        return true;
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    private boolean isHistoricalParticipant(Long instanceId, Long userId) {
        try {
            List<HisTask> hisTasks = FlowEngine.hisTaskService().getByInsId(instanceId);
            if (hisTasks == null || hisTasks.isEmpty()) {
                return false;
            }
            String userKey = "user:" + userId;
            String rawId = String.valueOf(userId);
            for (HisTask ht : hisTasks) {
                if (rawId.equals(ht.getApprover()) || userKey.equals(ht.getApprover())) {
                    return true;
                }
            }
        } catch (Exception ignored) {
        }
        return false;
    }
}
