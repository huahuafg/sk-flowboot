package com.sk.boot.flowengine.designer.service.impl;

import com.sk.boot.flowengine.designer.HandlerDictService;
import com.sk.boot.flowengine.designer.vo.Dict;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 流程设计器-办理人选择项 业务实现
 *
 * <p>设计器在节点属性面板的「办理人权限」配置区域中，
 * 有一个下拉框让用户选择办理人表达式的类型。
 * 本实现通过 {@code FrameInvoker.getBean(HandlerDictService.class)} 被调用，
 * 返回可选的办理人表达式类型列表。
 *
 * <p>支持的表达式类型：
 * <ul>
 *     <li>{@code ${handler}} — 直接指定用户标识（默认方式）</li>
 *     <li>{@code #{spel}} — SpEL 表达式，支持从流程变量中动态计算办理人</li>
 *     <li>{@code 角色} — 按角色分派，由 HandlerSelectService 提供角色列表</li>
 *     <li>{@code 部门} — 按部门分派（部门负责人 / 部门全员）</li>
 *     <li>{@code 发起人} — 动态获取流程发起人</li>
 *     <li>{@code 发起人主管} — 动态获取发起人的上级</li>
 * </ul>
 *
 * @author sk
 */
@Service
public class HandlerDictServiceImpl implements HandlerDictService {

    @Override
    public List<Dict> getHandlerDict() {
        List<Dict> list = new ArrayList<>();

        // 1. 发起人本部门领导（支持多部门隔离与向上级部门查找）
        list.add(new Dict("发起人本部门领导（无则向上查找）", "dyn:STARTER_DEPT_LEADER"));

        // 2. 发起人上级部门领导
        list.add(new Dict("发起人上级部门领导", "dyn:STARTER_PARENT_DEPT_LEADER"));

        // 3. 流程发起人本人
        list.add(new Dict("流程发起人本人", "dyn:STARTER"));

        // 4. 发起人本部门全员
        list.add(new Dict("发起人本部门全员", "dyn:STARTER_DEPT_MEMBERS"));

        // 5. 全部人员（开始节点发起权限）
        list.add(new Dict("全部人员（允许所有角色发起）", "all:ALL"));

        // 6. 默认变量表达式
        list.add(new Dict("流程变量表达式", "${handler}"));

        return list;
    }
}
