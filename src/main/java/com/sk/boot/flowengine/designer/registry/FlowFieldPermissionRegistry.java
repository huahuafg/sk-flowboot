package com.sk.boot.flowengine.designer.registry;

import com.sk.boot.flowengine.designer.vo.NodeExt;
import com.sk.boot.flowengine.service.FlowFormConfigService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * 流程字段权限注册源（表驱动：读取 {@code workflow_form / workflow_form_field}）。
 *
 * <p>键约定：配置项 code = {@code fp_ + 字段key(表.列)}，运行态按 {@code fp_} 前缀解析。
 * 新业务在设计器「绑定表单」中配置主表与字段即可，无需改 Java 代码。
 *
 * @author sk
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FlowFieldPermissionRegistry {

    private final FlowFormConfigService flowFormConfigService;

    /**
     * 获取「字段权限」分组的所有字段并集（nodeExt 无状态接口的默认来源）。
     *
     * @return NodeExt.ChildNode 列表，用于直接放入 NodeExt 的 childs
     */
    public List<NodeExt.ChildNode> buildAllPermChilds() {
        List<NodeExt.ChildNode> result = new ArrayList<>();
        for (FlowFormConfigService.FieldItem field : flowFormConfigService.listAllFieldsForPermission()) {
            result.add(buildFieldPermChild(field.fieldKey(), field.label(), field.defaultPerm()));
        }
        return result;
    }

    /**
     * 按 flowCode 获取该流程绑定的字段权限子节点（单 flow，前端精确覆写用）。
     */
    public List<NodeExt.ChildNode> getPermChildsByFlowCode(String flowCode) {
        if (flowCode == null || flowCode.isBlank()) return Collections.emptyList();
        List<NodeExt.ChildNode> result = new ArrayList<>();
        for (FlowFormConfigService.FieldItem field : flowFormConfigService.listFieldsForPermission(flowCode)) {
            result.add(buildFieldPermChild(field.fieldKey(), field.label(), field.defaultPerm()));
        }
        return result;
    }

    /* ==================== 构造工具 ==================== */

    private NodeExt.ChildNode buildFieldPermChild(String fieldKey, String label, String defaultPerm) {
        String code = "fp_" + fieldKey; // fp_ + 表.列，运行态截取前缀得到字段key
        NodeExt.ChildNode node = new NodeExt.ChildNode();
        node.setCode(code);
        node.setLabel(label);
        node.setDesc("配置「" + label + "」（" + fieldKey + "）字段在当前节点的权限");
        node.setType(3);
        node.setMust(false);
        String def = (defaultPerm == null) ? "readonly" : defaultPerm;
        node.setDict(List.of(
                dict("只读", "readonly", "readonly".equals(def)),
                dict("编辑", "edit",     "edit".equals(def)),
                dict("隐藏", "hidden",   "hidden".equals(def))
        ));
        return node;
    }

    private NodeExt.DictItem dict(String label, String value, boolean checked) {
        NodeExt.DictItem item = new NodeExt.DictItem();
        item.setLabel(label);
        item.setValue(value);
        item.setSelected(checked);
        return item;
    }
}