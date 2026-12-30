package com.sk.boot.support.print.spi;

import lombok.Builder;
import lombok.Data;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * 打印套打业务数据源 SPI
 *
 * <p>各业务模块实现本接口并注册为 Spring Bean，打印引擎按 {@code bizType} 动态发现并加载主表与明细数据。
 *
 * @author sk
 */
public interface PrintDataProvider {

    /**
     * 支持的业务类型（如 {@code leave}、{@code purchase}、{@code contract}）
     */
    String getBizType();

    /**
     * 校验指定用户是否有权打印/归档该业务单据（默认拒绝，业务模块按自身权限规则覆写；
     * 若同 {@code bizType} 已注册 {@code BizAttachmentHandler}，引擎亦可回退校验其 {@code canRead}）。
     */
    default boolean canPrint(Long bizId, Long userId) {
        return false;
    }

    /**
     * 加载指定业务单据的打印数据
     */
    PrintDataResult loadPrintData(Long bizId);

    @Data
    @Builder
    class PrintDataResult {
        /** 主表字段 */
        private Map<String, Object> main;
        /** 明细行列表 */
        @Builder.Default
        private List<Map<String, Object>> details = Collections.emptyList();
        /** 建议输出文件名（不含后缀） */
        private String title;
    }
}
