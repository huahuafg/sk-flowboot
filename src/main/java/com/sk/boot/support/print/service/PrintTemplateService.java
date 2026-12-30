package com.sk.boot.support.print.service;

import cn.hutool.core.util.StrUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.sk.boot.common.exception.BusinessException;
import com.sk.boot.common.result.ResultCode;
import com.sk.boot.framework.security.util.SecurityUtils;
import com.sk.boot.support.common.SupportCacheInvalidationBroadcaster;
import com.sk.boot.support.print.mapper.SysPrintTemplateMapper;
import com.sk.boot.support.print.model.dto.PrintTemplateSaveDTO;
import com.sk.boot.support.print.model.entity.SysPrintTemplate;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.time.Duration;

/**
 * 打印模板管理服务（含 Caffeine 本地缓存与多节点 Redis Pub/Sub 失效广播）
 *
 * @author sk
 */
@Service
@RequiredArgsConstructor
public class PrintTemplateService {

    private static final String CACHE_NAMESPACE = "print_tpl";

    private final SysPrintTemplateMapper templateMapper;
    private final ObjectProvider<SupportCacheInvalidationBroadcaster> broadcasterProvider;

    private final Cache<String, SysPrintTemplate> templateCache = Caffeine.newBuilder()
            .maximumSize(200)
            .expireAfterWrite(Duration.ofMinutes(15))
            .build();

    @PostConstruct
    public void initCacheSubscriber() {
        SupportCacheInvalidationBroadcaster broadcaster = broadcasterProvider.getIfAvailable();
        if (broadcaster != null) {
            broadcaster.registerHandler(CACHE_NAMESPACE, templateCache::invalidate);
        }
    }

    public Page<SysPrintTemplate> page(String keyword, String bizType, long current, long size) {
        LambdaQueryWrapper<SysPrintTemplate> wrapper = new LambdaQueryWrapper<SysPrintTemplate>()
                .orderByDesc(SysPrintTemplate::getUpdateTime);
        if (StrUtil.isNotBlank(keyword)) {
            wrapper.and(w -> w.like(SysPrintTemplate::getTemplateName, keyword.trim())
                    .or().like(SysPrintTemplate::getTemplateCode, keyword.trim()));
        }
        if (StrUtil.isNotBlank(bizType)) {
            wrapper.eq(SysPrintTemplate::getBizType, bizType.trim());
        }
        return templateMapper.selectPage(new Page<>(current, size), wrapper);
    }

    public SysPrintTemplate getByCode(String templateCode) {
        if (StrUtil.isBlank(templateCode)) {
            throw new BusinessException(ResultCode.USER_REQUEST_PARAMETER_ERROR, "模板编码不能为空");
        }
        String code = templateCode.trim();
        SysPrintTemplate cached = templateCache.getIfPresent(code);
        if (cached != null) {
            return cached;
        }
        SysPrintTemplate entity = templateMapper.selectOne(new LambdaQueryWrapper<SysPrintTemplate>()
                .eq(SysPrintTemplate::getTemplateCode, code)
                .eq(SysPrintTemplate::getStatus, 1)
                .last("LIMIT 1"));
        if (entity == null) {
            throw new BusinessException(ResultCode.USER_REQUEST_PARAMETER_ERROR, "未找到启用的打印模板: " + code);
        }
        templateCache.put(code, entity);
        return entity;
    }

    public SysPrintTemplate saveOrUpdate(PrintTemplateSaveDTO dto) {
        String code = dto.getTemplateCode().trim();
        if ("CUSTOM".equalsIgnoreCase(dto.getPaperSize())
                && (dto.getPaperWidthMm() == null || dto.getPaperHeightMm() == null)) {
            throw new BusinessException(ResultCode.USER_REQUEST_PARAMETER_ERROR, "自定义纸张规格必须填写宽度和高度(mm)");
        }

        // 校验未删除记录中 templateCode 唯一性（避免 MySQL 二值 is_deleted 联合唯一索引删除冲突）
        LambdaQueryWrapper<SysPrintTemplate> dupQuery = new LambdaQueryWrapper<SysPrintTemplate>()
                .eq(SysPrintTemplate::getTemplateCode, code);
        if (dto.getId() != null) {
            dupQuery.ne(SysPrintTemplate::getId, dto.getId());
        }
        if (templateMapper.selectCount(dupQuery) > 0) {
            throw new BusinessException(ResultCode.USER_REQUEST_PARAMETER_ERROR, "打印模板编码已存在: " + code);
        }

        String oldCode = null;
        SysPrintTemplate entity;
        if (dto.getId() == null) {
            entity = new SysPrintTemplate();
            entity.setCreateBy(SecurityUtils.getUserId());
        } else {
            entity = templateMapper.selectById(dto.getId());
            if (entity == null) {
                throw new BusinessException(ResultCode.USER_REQUEST_PARAMETER_ERROR, "打印模板不存在");
            }
            oldCode = entity.getTemplateCode();
        }

        entity.setTemplateCode(code);
        entity.setTemplateName(dto.getTemplateName().trim());
        entity.setBizType(StrUtil.blankToDefault(dto.getBizType(), "").trim());
        entity.setEngineType(dto.getEngineType().trim().toUpperCase());
        entity.setPaperSize(dto.getPaperSize().trim().toUpperCase());
        entity.setPaperWidthMm(dto.getPaperWidthMm());
        entity.setPaperHeightMm(dto.getPaperHeightMm());
        entity.setOrientation(dto.getOrientation().trim().toUpperCase());
        entity.setTemplateContent(dto.getTemplateContent());
        entity.setExcelFileGroupId(dto.getExcelFileGroupId());
        entity.setWatermarkRule(StrUtil.blankToDefault(dto.getWatermarkRule(), ""));
        entity.setQrCodeRule(StrUtil.blankToDefault(dto.getQrCodeRule(), ""));
        entity.setStatus(dto.getStatus() != null ? dto.getStatus() : 1);

        if (dto.getId() == null) {
            templateMapper.insert(entity);
        } else {
            templateMapper.updateById(entity);
        }

        // 清理旧编码与新编码本机缓存，并广播失效至集群其余节点
        invalidateAndBroadcast(oldCode);
        invalidateAndBroadcast(code);
        return entity;
    }

    public boolean delete(Long id) {
        SysPrintTemplate existing = templateMapper.selectById(id);
        if (existing == null) {
            return false;
        }
        boolean ok = templateMapper.deleteById(id) > 0;
        if (ok) {
            invalidateAndBroadcast(existing.getTemplateCode());
        }
        return ok;
    }

    private void invalidateAndBroadcast(String templateCode) {
        if (StrUtil.isBlank(templateCode)) {
            return;
        }
        String key = templateCode.trim();
        templateCache.invalidate(key);
        SupportCacheInvalidationBroadcaster broadcaster = broadcasterProvider.getIfAvailable();
        if (broadcaster != null) {
            broadcaster.publish(CACHE_NAMESPACE, key);
        }
    }
}
