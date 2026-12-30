package com.sk.boot.flowengine.designer.service.impl;

import com.sk.boot.flowengine.designer.FormPathService;
import com.sk.boot.flowengine.spi.BizFlowHandlerRegistry;
import lombok.RequiredArgsConstructor;
import org.dromara.warm.flow.core.dto.Tree;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 流程设计器-自定义表单路径 业务实现
 *
 * <p>内置流程引擎通用页面，并动态聚合各业务模块通过 {@code BizFlowHandler} 注册的表单路径，
 * 不在流程引擎中硬编码具体业务页面。
 *
 * @author sk
 */
@Service
@RequiredArgsConstructor
public class FormPathServiceImpl implements FormPathService {

    private final BizFlowHandlerRegistry bizFlowHandlerRegistry;

    @Override
    public List<Tree> queryFormPath() {
        List<Tree> roots = new ArrayList<>();

        // ===== 分组1：流程引擎内置页面 =====
        Tree flowGroup = new Tree();
        flowGroup.setId("flow");
        flowGroup.setName("流程引擎");
        flowGroup.setParentId("0");
        roots.add(flowGroup);

        Tree startForm = new Tree();
        startForm.setId("flow_start");
        startForm.setName("发起流程（通用表单）");
        startForm.setParentId("flow");
        roots.add(startForm);

        Tree detailForm = new Tree();
        detailForm.setId("flow_detail");
        detailForm.setName("审批详情页");
        detailForm.setParentId("flow");
        roots.add(detailForm);

        // ===== 分组2+：各业务模块通过 BizFlowHandler SPI 动态注册 =====
        roots.addAll(bizFlowHandlerRegistry.collectFormPathTrees());

        return roots;
    }
}
