package com.sk.boot.flowengine.designer.service.impl;

import com.sk.boot.flowengine.designer.ListenerListService;
import com.sk.boot.flowengine.designer.vo.ListenerVo;
import com.sk.boot.flowengine.spi.BizFlowHandlerRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 流程设计器-监听器列表 业务实现
 *
 * <p>注册引擎内置全局监听器，并动态聚合各业务模块通过 {@code BizFlowHandler} 注册的节点监听器，
 * 不在流程引擎中硬编码具体业务监听器。
 *
 * @author sk
 */
@Service
@RequiredArgsConstructor
public class ListenerListServiceImpl implements ListenerListService {

    private final BizFlowHandlerRegistry bizFlowHandlerRegistry;

    @Override
    public List<ListenerVo> listenerList() {
        List<ListenerVo> list = new ArrayList<>();

        // 1. 引擎内置全局监听器 — 任务分配时触发（抄送、通用状态同步等）
        list.add(new ListenerVo(
                "assignment",
                "com.sk.boot.flowengine.listener.FlowGlobalListener",
                "全局监听器（任务分配时触发抄送等逻辑）"
        ));

        // 2. 各业务模块通过 BizFlowHandler SPI 动态注册的节点级监听器
        list.addAll(bizFlowHandlerRegistry.collectNodeListeners());

        return list;
    }
}
