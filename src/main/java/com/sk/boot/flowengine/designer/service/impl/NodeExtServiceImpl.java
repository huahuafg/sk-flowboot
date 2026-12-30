package com.sk.boot.flowengine.designer.service.impl;

import com.sk.boot.flowengine.designer.registry.FlowFieldPermissionRegistry;
import com.sk.boot.flowengine.designer.service.NodeExtService;
import com.sk.boot.flowengine.designer.vo.NodeExt;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 流程设计器-节点扩展属性 业务实现
 *
 * <p>设计器本身不提供扩展属性数据，需要业务系统实现 {@link NodeExtService} 接口，
 * 设计器通过 {@code FrameInvoker.getBean(NodeExtService.class)} 获取本实现并返回给前端渲染。
 * 未实现该接口时，设计器节点扩展属性面板为空。
 *
 * <p>前端约定（{@code between.vue}）：
 * <ul>
 *     <li>{@code type=1}：基础设置分组，{@code childs} 合并到基础设置折叠区（baseList）</li>
 *     <li>{@code type=2}：自动新增一个 tab，{@code name} 为 tab 标题，{@code code} 为 tab 唯一名</li>
 * </ul>
 *
 * <p>前端渲染约定（{@code nodeExtList.vue}）：
 * <pre>
 *   type=1 单行输入      type=2 多行 textarea（脚本）
 *   type=3 select（multiple 即下拉选-多选）   type=4 radio/checkbox（multiple 即复选框）
 *   type=5 选人   type=6 数字   type=7 日期/时间（dateType：date/datetime/datetimerange/timepicker/timepickerrange）
 * </pre>
 *
 * <p>分组结构与文案严格对齐 Warm-Flow 官方 demo（hh-vue NodeExtServiceImpl）：
 * <pre>
 *   base(基础设置, type=1) / new_tabs(按钮权限, type=2) / users(服务, type=2) / field_perm(字段权限, type=2)
 * </pre>
 *
 * @author sk
 */
@Service
@RequiredArgsConstructor
public class NodeExtServiceImpl implements NodeExtService {

    /** 字段权限注册表：所有业务流程的字段定义在这里集中管理 */
    private final FlowFieldPermissionRegistry fieldPermissionRegistry;

    @Override
    public List<NodeExt> getNodeExt() {
        List<NodeExt> nodeExts = new ArrayList<>();
        nodeExts.add(buildButtonPermGroup());  // 按钮权限（type=2，独立 tab）
        nodeExts.add(buildServiceGroup());     // 服务（type=2，独立 tab）
        nodeExts.add(buildFieldPermGroup());   // 字段权限（type=2，独立 tab）
        return nodeExts;
    }

    /**
     * 按钮权限分组（type=2，自动生成 tab）：复选框 7 项 + 审批动作定制（下拉选-多选）
     */
    private NodeExt buildButtonPermGroup() {
        NodeExt group = new NodeExt();
        group.setCode("new_tabs");
        group.setName("按钮权限");
        group.setDesc("按钮权限设置");
        group.setType(2);

        List<NodeExt.ChildNode> childs = new ArrayList<>();

        // 复选框（6 项）：控制审批操作区按钮显隐，前端 useButtonPermission 消费
        // 默认始终显示（不可配置）：审批通过 / 驳回 / 驳回至指定节点
        // 已删除「是否弹窗选人」：无任何消费代码的幽灵配置（下一步处理人选择由详情页根据节点人数自动内嵌展示）
        // 已删除「是否显示退回」：驳回/驳回至指定节点已改为默认操作，无需配置
        NodeExt.ChildNode checkBox = new NodeExt.ChildNode();
        checkBox.setCode("new_tabs1");
        checkBox.setLabel("审批操作按钮");
        checkBox.setDesc("勾选后在审批操作区显示对应按钮，不勾选则不显示；审批通过/驳回/驳回至指定节点为默认操作始终显示。终止流程属敏感操作，默认隐藏，仅在明确授权的节点勾选");
        checkBox.setType(4);
        checkBox.setMust(false);
        checkBox.setMultiple(true);
        checkBox.setDict(List.of(
                dict("是否能委托", "2"),
                dict("是否能转办", "3", true),
                dict("是否能抄送", "4", true),
                dict("是否能加签", "6"),
                dict("是否能减签", "7"),
                dict("是否能终止流程", "8")
        ));
        childs.add(checkBox);
        // 已删除幽灵配置 new_tabs2（审批动作定制-下拉多选）：
        //   该字段仅用于 UI 渲染，后端审批逻辑无任何消费代码，属于"只展示无实现"的配置，予以清除。

        group.setChilds(childs);
        return group;
    }

    /**
     * 服务分组（type=2，自动生成 tab）：抄送人 / 超时自动审批 / 超时后动作
     */
    private NodeExt buildServiceGroup() {
        NodeExt group = new NodeExt();
        group.setCode("users");
        group.setName("服务");
        group.setDesc("服务");
        group.setType(2);

        List<NodeExt.ChildNode> childs = new ArrayList<>();

        // 抄送人
        NodeExt.ChildNode users1 = new NodeExt.ChildNode();
        users1.setCode("users1");
        users1.setLabel("抄送人");
        users1.setDesc("抄送人");
        users1.setType(5);
        users1.setMust(false);
        childs.add(users1);

        // 注：已删除原「下个节点办理人 users2」幽灵配置 —— 该字段仅用于 UI 渲染，
        //     后端 FlowEngine 与前端审批流程均不消费；各节点处理人统一由「办理人设置 permissionFlag」控制。
        //     保留在此为删除依据，避免误复用。
        // 超时自动审批（数字，单位小时）
        NodeExt.ChildNode autoApproval = new NodeExt.ChildNode();
        autoApproval.setCode("autoApproval");
        autoApproval.setLabel("超时自动审批");
        autoApproval.setDesc("请输入超时时间，单位为小时");
        autoApproval.setType(6);
        autoApproval.setMust(false);
        autoApproval.setPrecision(2);
        autoApproval.setStep("0.01");
        autoApproval.setMin("0");
        childs.add(autoApproval);

        // 超时自动审批后动作（单选）
        NodeExt.ChildNode autoApprovalSkip = new NodeExt.ChildNode();
        autoApprovalSkip.setCode("autoApproval_skipType");
        autoApprovalSkip.setLabel("超时自动审批后动作");
        autoApprovalSkip.setDesc("通过还是退回，退回需要画退回线或者设置驳回到指定节点");
        autoApprovalSkip.setType(4);
        autoApprovalSkip.setMust(false);
        autoApprovalSkip.setDict(List.of(
                dict("审批通过", "PASS"),
                dict("审批退回", "REJECT")
        ));
        childs.add(autoApprovalSkip);

        // 注：已删除无消费者幽灵配置：
        //   time1~time5（5 个日期/时间选择器）— 仅 UI 渲染，无任何后端/前端逻辑消费；
        //   httpUrl（远程访问）— 仅占位显示，后端无执行器；
        //   script（脚本）— 仅占位显示，后端无脚本引擎。
        //   三者均属"只展示无实现"，予以清除。

        group.setChilds(childs);
        return group;
    }

    /* ---------------------- 构造工具 ---------------------- */

    /**
     * 字段权限分组（type=2）：从 {@link FlowFieldPermissionRegistry} 动态读取已注册业务字段。
     * 每个字段对应下拉选项（readonly / edit / hidden），存入节点 ext 驱动审批详情页表单控制。
     */
    private NodeExt buildFieldPermGroup() {
        NodeExt group = new NodeExt();
        group.setCode("field_perm");
        group.setName("字段权限");
        group.setDesc("节点级别字段编辑权限配置（支持 edit/readonly/hidden，按 flowCode 动态注册）");
        group.setType(2);
        // 从注册表取所有已注册业务流程的字段并集
        group.setChilds(fieldPermissionRegistry.buildAllPermChilds());
        return group;
    }

    private NodeExt.DictItem dict(String label, String value) {
        NodeExt.DictItem item = new NodeExt.DictItem();
        item.setLabel(label);
        item.setValue(value);
        return item;
    }

    private NodeExt.DictItem dict(String label, String value, boolean checked) {
        NodeExt.DictItem item = new NodeExt.DictItem();
        item.setLabel(label);
        item.setValue(value);
        item.setSelected(checked);
        return item;
    }
}