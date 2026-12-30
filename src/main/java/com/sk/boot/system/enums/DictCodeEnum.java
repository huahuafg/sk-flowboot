package com.sk.boot.system.enums;

import com.sk.boot.common.base.IBaseEnum;
import lombok.Getter;

/**
 * 字典编码枚举
 *
 * @author Ray.Hao
 * @since 2024/10/30
 */
@Getter
public enum DictCodeEnum implements IBaseEnum<String> {

    GENDER("gender", "性别"),
    NOTICE_TYPE("notice_type", "通知类型"),
    NOTICE_LEVEL("notice_level", "通知级别"),
    FLOW_CATEGORY("flow_category", "流程类别");

    private final String value;

    private final String label;

    DictCodeEnum(String value, String label) {
        this.value = value;
        this.label = label;
    }

}
