package com.sk.boot.flowengine.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.sk.boot.flowengine.mapper.FlowFieldPermissionMapper;
import com.sk.boot.flowengine.model.entity.FlowFieldPermission;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.dromara.warm.flow.core.FlowEngine;
import org.dromara.warm.flow.core.entity.Definition;
import org.dromara.warm.flow.core.entity.Node;
import org.dromara.warm.flow.core.utils.StringUtils;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * 流程节点字段权限配置服务
 *
 * <p>支持两种读取方式：
 * <ol>
 *     <li>从 {@code flw_field_permission} 表读取（旧方式）</li>
 *     <li>从流程定义节点 {@code ext} 字段读取（新方式，设计器「字段权限」Tab 配置的值）</li>
 * </ol>
 *
 * <p>新方式优先：节点 ext 中以 {@code fp_} 为前缀的 key 会被解析为字段权限。
 * 例如 {@code fp_applicantName=readonly} 表示「申请人」字段在当前节点为只读。
 *
 * @author sk
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FlowFieldPermissionService {

    private final FlowFieldPermissionMapper flowFieldPermissionMapper;

    /**
     * 从流程定义节点 ext 字段读取字段权限
     *
     * @param flowCode 流程编码
     * @param nodeCode 节点编码
     * @return Map&lt;fieldKey, permission&gt; 如 {applicantName: "readonly", leaveType: "edit"}
     */
    public Map<String, String> getPermissionsByFlowAndNode(String flowCode, String nodeCode) {
        Map<String, String> result = new HashMap<>();

        if (StringUtils.isEmpty(flowCode) || StringUtils.isEmpty(nodeCode)) {
            return result;
        }

        try {
            // 1. 查找已发布的流程定义
            Definition def = FlowEngine.defService().getPublishByFlowCode(flowCode);
            if (def == null) {
                log.warn("[字段权限] 未找到已发布的流程定义 flowCode={}", flowCode);
                return result;
            }

            // 2. 查找目标节点
            Node query = FlowEngine.newNode();
            query.setDefinitionId(def.getId());
            query.setNodeCode(nodeCode);
            List<Node> nodes = FlowEngine.nodeService().list(query);
            if (nodes == null || nodes.isEmpty()) {
                log.warn("[字段权限] 未找到节点 flowCode={} nodeCode={}", flowCode, nodeCode);
                return result;
            }

            Node node = nodes.get(0);
            if (StringUtils.isEmpty(node.getExt())) {
                log.debug("[字段权限] 节点 ext 为空 flowCode={} nodeCode={}", flowCode, nodeCode);
                return result;
            }

            // 3. 解析 ext JSON 为 Map
            Map<String, String> extMap = FlowEngine.nodeService().getExt(node);
            if (extMap == null || extMap.isEmpty()) {
                return result;
            }

            // 4. 提取 fp_ 前缀的 key，去掉前缀作为 fieldKey
            for (Map.Entry<String, String> entry : extMap.entrySet()) {
                String key = entry.getKey();
                if (key != null && key.startsWith("fp_")) {
                    String fieldKey = key.substring(3); // 去掉 fp_ 前缀
                    String value = entry.getValue();
                    if (value != null && (value.equals("readonly") || value.equals("edit") || value.equals("hidden"))) {
                        result.put(fieldKey, value);
                    }
                }
            }
        } catch (Exception e) {
            log.error("[字段权限] 读取节点 ext 字段权限异常", e);
        }

        return result;
    }

    /**
     * （旧方式）从 flw_field_permission 表查询
     */
    public List<FlowFieldPermission> listByFlowAndNode(String flowCode, String nodeCode) {
        return flowFieldPermissionMapper.selectList(new LambdaQueryWrapper<FlowFieldPermission>()
                .eq(FlowFieldPermission::getFlowCode, flowCode)
                .eq(FlowFieldPermission::getNodeCode, nodeCode));
    }
}
