package com.sk.boot.flowengine.spi;

import com.sk.boot.flowengine.designer.vo.ListenerVo;
import org.dromara.warm.flow.core.dto.Tree;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.*;

/**
 * 业务流程 SPI 注册中心
 *
 * <p>通过 {@link ObjectProvider} 延迟发现 Spring 容器中所有 {@link BizFlowHandler} 实现，
 * 既能自动聚合任意新增业务模块，又从根源避免「业务 Service → 引擎 → Registry → 业务 Handler → 业务 Service」循环依赖。
 *
 * @author sk
 */
@Component
public class BizFlowHandlerRegistry {

    private final ObjectProvider<BizFlowHandler> handlerProvider;
    private final List<BizFlowHandler> staticHandlers;

    @Autowired
    public BizFlowHandlerRegistry(ObjectProvider<BizFlowHandler> handlerProvider) {
        this.handlerProvider = handlerProvider;
        this.staticHandlers = null;
    }

    /** 供单元测试直接构造 */
    public BizFlowHandlerRegistry(List<BizFlowHandler> handlers) {
        this.handlerProvider = null;
        this.staticHandlers = handlers == null ? Collections.emptyList() : List.copyOf(handlers);
    }

    private List<BizFlowHandler> getHandlers() {
        if (staticHandlers != null) {
            return staticHandlers;
        }
        return handlerProvider == null ? Collections.emptyList() : handlerProvider.orderedStream().toList();
    }

    /**
     * 按业务主表名查找处理器
     */
    public Optional<BizFlowHandler> findByMainTable(String mainTable) {
        if (!StringUtils.hasText(mainTable)) {
            return Optional.empty();
        }
        String target = mainTable.trim();
        return getHandlers().stream()
                .filter(h -> target.equalsIgnoreCase(h.getMainTable()))
                .findFirst();
    }

    /**
     * 按业务编码查找处理器
     */
    public Optional<BizFlowHandler> findByBizCode(String bizCode) {
        if (!StringUtils.hasText(bizCode)) {
            return Optional.empty();
        }
        String target = bizCode.trim();
        return getHandlers().stream()
                .filter(h -> target.equalsIgnoreCase(h.getBizCode()))
                .findFirst();
    }

    /**
     * 依次询问已注册的业务处理器构造单据展示标签；均未命中时回退 {@code 业务单 #businessId}。
     */
    public String resolveBusinessLabel(Long instanceId, String businessId) {
        for (BizFlowHandler handler : getHandlers()) {
            try {
                String label = handler.buildBusinessLabel(instanceId, businessId);
                if (StringUtils.hasText(label)) {
                    return label;
                }
            } catch (Exception ignored) {
                // 单个业务处理器异常不影响主流程展示
            }
        }
        return StringUtils.hasText(businessId) ? "业务单 #" + businessId : null;
    }

    /**
     * 依次询问已注册的业务处理器构造语义化事项标题（如「张三年假请假单」）；均未命中时返回 {@code null} 由调用方兜底。
     */
    public String resolveBizTitle(Long instanceId, String businessId) {
        for (BizFlowHandler handler : getHandlers()) {
            try {
                String title = handler.buildBizTitle(instanceId, businessId);
                if (StringUtils.hasText(title)) {
                    return title;
                }
            } catch (Exception ignored) {
                // 单个业务处理器异常不影响主流程展示
            }
        }
        return null;
    }

    /**
     * 汇总所有业务模块注册的表单路径树节点（按 id 去重保序）
     */
    public List<Tree> collectFormPathTrees() {
        Map<String, Tree> dedup = new LinkedHashMap<>();
        for (BizFlowHandler handler : getHandlers()) {
            List<Tree> trees = handler.getFormPathTrees();
            if (trees != null) {
                for (Tree t : trees) {
                    if (t != null && StringUtils.hasText(t.getId())) {
                        dedup.putIfAbsent(t.getId(), t);
                    }
                }
            }
        }
        return new ArrayList<>(dedup.values());
    }

    /**
     * 汇总所有业务模块注册的节点级监听器
     */
    public List<ListenerVo> collectNodeListeners() {
        List<ListenerVo> result = new ArrayList<>();
        for (BizFlowHandler handler : getHandlers()) {
            List<ListenerVo> list = handler.getNodeListeners();
            if (list != null) {
                result.addAll(list);
            }
        }
        return result;
    }
}
