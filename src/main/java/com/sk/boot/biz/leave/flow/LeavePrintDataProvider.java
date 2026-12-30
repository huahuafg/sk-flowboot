package com.sk.boot.biz.leave.flow;

import cn.hutool.core.date.DateUtil;
import cn.hutool.core.date.LocalDateTimeUtil;
import com.sk.boot.biz.leave.mapper.LeaveRequestMapper;
import com.sk.boot.biz.leave.model.entity.LeaveRequest;
import com.sk.boot.common.exception.BusinessException;
import com.sk.boot.common.result.ResultCode;
import com.sk.boot.support.print.spi.PrintDataProvider;
import com.sk.boot.system.model.entity.Dept;
import com.sk.boot.system.model.entity.SysUser;
import com.sk.boot.system.service.DeptService;
import com.sk.boot.system.service.UserService;
import lombok.RequiredArgsConstructor;
import org.dromara.warm.flow.core.FlowEngine;
import org.dromara.warm.flow.core.entity.HisTask;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.*;

/**
 * 请假业务统一打印套打数据源 SPI 适配器（bizType = "leave"）
 *
 * @author sk
 */
@Component
@RequiredArgsConstructor
public class LeavePrintDataProvider implements PrintDataProvider {

    private final LeaveRequestMapper leaveRequestMapper;
    private final LeaveAttachmentHandler leaveAttachmentHandler;
    private final UserService userService;
    private final DeptService deptService;

    @Override
    public String getBizType() {
        return "leave";
    }

    @Override
    public boolean canPrint(Long bizId, Long userId) {
        return leaveAttachmentHandler.canRead(bizId, userId);
    }

    @Override
    public PrintDataResult loadPrintData(Long bizId) {
        LeaveRequest leave = leaveRequestMapper.selectById(bizId);
        if (leave == null) {
            throw new BusinessException(ResultCode.USER_REQUEST_PARAMETER_ERROR, "请假单不存在: " + bizId);
        }

        String applicantName = resolveApplicantDisplay(leave);
        Map<String, Object> main = new LinkedHashMap<>();
        main.put("id", leave.getId());
        main.put("flowInstanceId", leave.getFlowInstanceId() != null ? String.valueOf(leave.getFlowInstanceId()) : "-");
        main.put("applicant", leave.getApplicant());
        main.put("applicantName", applicantName);
        main.put("deptName", StringUtils.hasText(leave.getDeptName()) ? leave.getDeptName() : "-");
        main.put("leaveType", leave.getLeaveType());
        main.put("leaveTypeLabel", resolveLeaveTypeLabel(leave.getLeaveType()));
        main.put("startDate", leave.getStartDate() != null ? leave.getStartDate().toString() : "-");
        main.put("endDate", leave.getEndDate() != null ? leave.getEndDate().toString() : "-");
        main.put("days", leave.getDays() != null ? leave.getDays().stripTrailingZeros().toPlainString() : "0");
        main.put("reason", StringUtils.hasText(leave.getReason()) ? leave.getReason() : "-");
        main.put("statusLabel", resolveBizStatusLabel(leave.getStatus()));
        main.put("resultMessage", StringUtils.hasText(leave.getResultMessage()) ? leave.getResultMessage() : "-");
        main.put("createTime", leave.getCreateTime() != null ? LocalDateTimeUtil.formatNormal(leave.getCreateTime()) : "-");

        List<Map<String, Object>> details = loadApprovalDetails(leave.getFlowInstanceId());
        return PrintDataResult.builder()
                .title("请假审批单_" + leave.getId())
                .main(main)
                .details(details)
                .build();
    }

    private List<Map<String, Object>> loadApprovalDetails(Long flowInstanceId) {
        if (flowInstanceId == null) {
            return Collections.emptyList();
        }
        try {
            List<HisTask> hisTasks = FlowEngine.hisTaskService().getByInsId(flowInstanceId);
            if (hisTasks == null || hisTasks.isEmpty()) {
                return Collections.emptyList();
            }
            List<Map<String, Object>> list = new ArrayList<>();
            hisTasks.stream()
                    .filter(ht -> !"1".equals(ht.getFlowStatus()) && !"10".equals(ht.getFlowStatus()))
                    .sorted(Comparator.comparing(HisTask::getCreateTime, Comparator.nullsLast(Comparator.naturalOrder())))
                    .forEach(ht -> {
                        Map<String, Object> row = new LinkedHashMap<>();
                        row.put("nodeName", StringUtils.hasText(ht.getNodeName()) ? ht.getNodeName() : "-");
                        row.put("approverName", resolveUserDeptName(ht.getApprover()));
                        row.put("actionLabel", resolveFlowStatusLabel(ht.getFlowStatus(), ht.getNodeType()));
                        row.put("message", StringUtils.hasText(ht.getMessage()) ? ht.getMessage() : "-");
                        row.put("createTime", ht.getCreateTime() != null ? DateUtil.formatDateTime(ht.getCreateTime()) : "-");
                        list.add(row);
                    });
            return list;
        } catch (Exception e) {
            return Collections.emptyList();
        }
    }

    private String resolveApplicantDisplay(LeaveRequest leave) {
        if (StringUtils.hasText(leave.getApplicantName())) {
            return leave.getApplicantName();
        }
        return resolveUserDeptName(leave.getApplicant());
    }

    private String resolveUserDeptName(String userRef) {
        if (!StringUtils.hasText(userRef)) {
            return "-";
        }
        String raw = userRef.trim();
        if (raw.startsWith("user:")) {
            raw = raw.substring("user:".length());
        }
        SysUser user = null;
        try {
            user = userService.getById(Long.parseLong(raw));
        } catch (NumberFormatException ignored) {
            user = userService.lambdaQuery().eq(SysUser::getUsername, raw).one();
        }
        if (user == null) {
            return raw;
        }
        String name = StringUtils.hasText(user.getNickname()) ? user.getNickname() : user.getUsername();
        if (user.getDeptId() != null) {
            Dept dept = deptService.getById(user.getDeptId());
            if (dept != null && StringUtils.hasText(dept.getName())) {
                return dept.getName() + "-" + name;
            }
        }
        return name;
    }

    private String resolveLeaveTypeLabel(String type) {
        if (type == null) return "-";
        return switch (type) {
            case "annual" -> "年假";
            case "personal" -> "事假";
            case "sick" -> "病假";
            case "marriage" -> "婚假";
            case "maternity" -> "产假";
            case "compensatory" -> "调休";
            default -> type;
        };
    }

    private String resolveBizStatusLabel(Integer status) {
        if (status == null) return "-";
        return switch (status) {
            case 0 -> "草稿";
            case 1 -> "审批中";
            case 2 -> "已通过";
            case 3 -> "已驳回";
            case 4 -> "已撤销";
            case 5 -> "已终止";
            default -> String.valueOf(status);
        };
    }

    private String resolveFlowStatusLabel(String flowStatus, Integer nodeType) {
        if (Integer.valueOf(0).equals(nodeType)) {
            if ("9".equals(flowStatus)) return "已退回";
            if ("10".equals(flowStatus)) return "已失效";
            return "已提交";
        }
        if (flowStatus == null) return "处理";
        return switch (flowStatus) {
            case "2", "8" -> "通过";
            case "3", "9" -> "驳回";
            case "4" -> "终止";
            case "5" -> "作废";
            case "6" -> "撤销";
            default -> flowStatus;
        };
    }
}
