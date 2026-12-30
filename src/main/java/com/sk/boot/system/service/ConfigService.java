package com.sk.boot.system.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.extension.service.IService;
import com.sk.boot.system.model.entity.Config;
import com.sk.boot.system.model.form.ConfigForm;
import com.sk.boot.system.model.query.ConfigQuery;
import com.sk.boot.system.model.vo.ConfigVO;

/**
 * 系统配置Service接口
 *
 * @author Theo
 * @since 2024-07-29 11:17:26
 */
public interface ConfigService extends IService<Config> {

    /**
     * 分页查询系统配置
     * @param sysConfigPageQuery 查询参数
     * @return 系统配置分页列表
     */
    IPage<ConfigVO> page(ConfigQuery sysConfigPageQuery);

    /**
     * 保存系统配置
     * @param sysConfigForm 系统配置表单
     * @return 是否保存成功
     */
    boolean save(ConfigForm sysConfigForm);

    /**
     * 获取系统配置表单数据
     *
     * @param id 系统配置ID
     * @return 系统配置表单数据
     */
    ConfigForm getConfigFormData(Long id);

    /**
     * 编辑系统配置
     * @param id  系统配置ID
     * @param sysConfigForm 系统配置表单
     * @return 是否编辑成功
     */
    boolean edit(Long id, ConfigForm sysConfigForm);

    /**
     * 删除系统配置
     * @param ids 系统配置ID
     * @return 是否删除成功
     */
    boolean delete(Long ids);

    /**
     * 刷新系统配置缓存
     * @return 是否刷新成功
     */
    boolean refreshCache();

    /**
     * 按配置键读取系统配置值（优先缓存，回退数据库）
     */
    String getConfigValue(String configKey, String defaultValue);

    /**
     * 按配置键读取布尔类型系统配置（true/1/yes/on 视为 true）
     */
    boolean getBooleanConfig(String configKey, boolean defaultValue);

    /**
     * 新增或更新指定系统配置项并刷新缓存
     */
    boolean upsertConfig(String configKey, String configName, String configValue, String remark);

}
