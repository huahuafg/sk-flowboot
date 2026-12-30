package com.sk.boot.flowengine.designer.service.impl;

import com.sk.boot.flowengine.designer.ChartExtService;
import com.sk.boot.flowengine.designer.service.HandlerSelectService;
import com.sk.boot.flowengine.designer.vo.HandlerFeedBackVo;
import com.sk.boot.flowengine.handler.DynamicHandlerResolver;
import lombok.RequiredArgsConstructor;
import org.dromara.warm.flow.core.dto.DefJson;
import org.dromara.warm.flow.core.dto.PromptContent;
import org.dromara.warm.flow.core.enums.NodeType;
import org.dromara.warm.flow.core.utils.MapUtil;
import org.dromara.warm.flow.core.utils.StringUtils;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 流程图提示信息扩展 业务实现
 *
 * <p>在流程图（{@code queryFlowChart}）渲染时，
 * 通过 {@code FrameInvoker.getBean(ChartExtService.class)} 获取本实现，
 * 对每个节点的悬浮提示框追加业务维度的信息。
 *
 * <p>默认 {@code initPromptContent} 已展示节点名称；
 * 本实现额外追加以下信息（从节点 {@code ext} 扩展属性中读取）：
 * <ul>
 *     <li>办理人类型与标识（permissionFlag）</li>
 *     <li>超时自动审批时长（autoApproval）</li>
 *     <li>超时后动作（autoApproval_skipType）</li>
 *     <li>抄送人（users1）</li>
 *     <li>按钮权限配置（new_tabs1）</li>
 * </ul>
 *
 * <p><b>保留字段说明：</b>节点扩展属性中的 {@code script}（脚本）与 {@code httpUrl}（远程访问）
 * 目前仅为设计器占位展示，后端尚无脚本执行器 / 远程调用执行器，本类也不会在流程图提示中解析展示，
 * 避免误导为可用的业务能力。
 *
 * @author sk
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChartExtServiceImpl implements ChartExtService {

    private final DynamicHandlerResolver dynamicHandlerResolver;
    private final HandlerSelectService handlerSelectService;

    @Override
    public void execute(DefJson defJson) {
        if (defJson == null || defJson.getNodeList() == null) {
            return;
        }

        defJson.getNodeList().forEach(nodeJson -> {
            // 网关节点不追加业务提示
            if (NodeType.isGateWay(nodeJson.getNodeType())) {
                return;
            }

            try {
                // 获取节点的扩展属性（NodeJson 自带 extMap，开始节点或纯办理人节点可能为空）
                Map<String, Object> ext = nodeJson.getExtMap();
                String permFlag = nodeJson.getPermissionFlag();
                if ((ext == null || ext.isEmpty()) && StringUtils.isEmpty(permFlag)) {
                    return;
                }

                // 获取已有的 PromptContent（initPromptContent 已初始化）
                PromptContent promptContent = nodeJson.getPromptContent();
                if (promptContent == null) {
                    promptContent = new PromptContent();
                    promptContent.setDialogStyle(MapUtil.mergeAll(
                            "position", "absolute",
                            "backgroundColor", "#fff",
                            "border", "1px solid #ccc",
                            "borderRadius", "4px",
                            "boxShadow", "0 2px 8px rgba(0, 0, 0, 0.15)",
                            "padding", "8px 12px",
                            "fontSize", "14px",
                            "zIndex", 1000,
                            "maxWidth", "500px",
                            "color", "#333"
                    ));
                    promptContent.setInfo(new ArrayList<>());
                    nodeJson.setPromptContent(promptContent);
                }

                List<PromptContent.InfoItem> infoList = promptContent.getInfo();
                if (infoList == null) {
                    infoList = new ArrayList<>();
                    promptContent.setInfo(infoList);
                }

                // 追加：办理人/发起权限标识（优先展示可读中文名称）
                if (StringUtils.isNotEmpty(permFlag)) {
                    String displayPerm = formatPermissionForChart(permFlag);
                    String labelPrefix = NodeType.isStart(nodeJson.getNodeType()) ? "发起权限: " : "办理人: ";
                    infoList.add(buildInfoItem(labelPrefix, displayPerm, "#e8f5e9", "#c8e6c9"));
                }

                if (ext == null || ext.isEmpty()) {
                    return;
                }

                // 追加：超时自动审批
                Object autoApprovalObj = ext.get("autoApproval");
                String autoApproval = autoApprovalObj != null ? String.valueOf(autoApprovalObj) : null;
                if (StringUtils.isNotEmpty(autoApproval)) {
                    Object skipTypeObj = ext.get("autoApproval_skipType");
                    String skipType = skipTypeObj != null ? String.valueOf(skipTypeObj) : "PASS";
                    String skipLabel = "PASS".equalsIgnoreCase(skipType) ? "自动通过" : "自动退回";
                    infoList.add(buildInfoItem(
                            "超时审批: ",
                            autoApproval + "小时后" + skipLabel,
                            "#fff3e0", "#ffe0b2"
                    ));
                }

                // 追加：抄送人（解析可读名称）
                Object ccUsersObj = ext.get("users1");
                String ccUsers = ccUsersObj != null ? String.valueOf(ccUsersObj) : null;
                if (StringUtils.isNotEmpty(ccUsers)) {
                    infoList.add(buildInfoItem("抄送人: ", formatPermissionForChart(ccUsers), "#e3f2fd", "#bbdefb"));
                }

                // 追加：按钮权限
                Object btnPermObj = ext.get("new_tabs1");
                String btnPerm = btnPermObj != null ? String.valueOf(btnPermObj) : null;
                if (StringUtils.isNotEmpty(btnPerm)) {
                    infoList.add(buildInfoItem("按钮权限: ", btnPerm, "#f3e5f5", "#e1bee7"));
                }

            } catch (Exception e) {
                log.debug("[ChartExt] 节点={} 追加提示信息异常", nodeJson.getNodeCode(), e);
            }
        });
    }

    /**
     * 构建一条提示信息条目
     */
    private PromptContent.InfoItem buildInfoItem(String prefix, String content,
                                                  String bgColor, String borderColor) {
        return new PromptContent.InfoItem()
                .setPrefix(prefix)
                .setContent(content)
                .setContentStyle(MapUtil.mergeAll(
                        "border", "1px solid " + borderColor,
                        "backgroundColor", bgColor,
                        "padding", "3px 6px",
                        "borderRadius", "3px",
                        "fontSize", "12px"
                ))
                .setRowStyle(MapUtil.mergeAll(
                        "margin", "0 0 4px 0",
                        "padding", "0"
                ));
    }

    private String formatPermissionForChart(String permFlag) {
        try {
            List<String> storageIds = dynamicHandlerResolver.splitPermissionFlags(permFlag);
            if (storageIds.isEmpty()) {
                return permFlag;
            }
            List<HandlerFeedBackVo> feedback = handlerSelectService.handlerFeedback(storageIds);
            String joined = feedback.stream()
                    .map(vo -> StringUtils.isNotEmpty(vo.getHandlerName()) ? vo.getHandlerName() : vo.getStorageId())
                    .collect(Collectors.joining("、"));
            return StringUtils.isNotEmpty(joined) ? joined : permFlag;
        } catch (Exception e) {
            return permFlag;
        }
    }
}
