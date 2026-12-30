package com.sk.boot.flowengine.designer.service;

import com.sk.boot.system.enums.DictCodeEnum;
import com.sk.boot.system.model.vo.DictItemOptionVO;
import com.sk.boot.system.service.DictItemService;
import lombok.RequiredArgsConstructor;
import org.dromara.warm.flow.core.dto.Tree;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Objects;

/**
 * 流程类别实现（设计器-流程定义分类下拉数据源）
 *
 * <p>数据源对接本系统字典管理：字典编码 {@link DictCodeEnum#FLOW_CATEGORY}，
 * 在「系统管理-字典管理」中维护后，设计器类别下拉实时联动，无需改代码。</p>
 */
@Service
@RequiredArgsConstructor
public class FlowCategoryServiceImpl implements CategoryService {

    private final DictItemService dictItemService;

    @Override
    public List<Tree> queryCategory() {
        List<DictItemOptionVO> items = dictItemService.getDictItems(DictCodeEnum.FLOW_CATEGORY.getValue());
        return items.stream()
                .map(item -> new Tree()
                        .setId(Objects.toString(item.getValue(), ""))
                        .setName(item.getLabel())
                        .setParentId("0"))
                .toList();
    }
}
