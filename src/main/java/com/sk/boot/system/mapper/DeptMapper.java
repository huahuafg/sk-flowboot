package com.sk.boot.system.mapper;

import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Constants;
import com.sk.boot.common.annotation.DataPermission;
import com.sk.boot.system.model.entity.Dept;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;


@Mapper
public interface DeptMapper extends BaseMapper<Dept> {

    @DataPermission(deptIdColumnName = "id")
    @Override
    List<Dept> selectList(@Param(Constants.WRAPPER) Wrapper<Dept> queryWrapper);

    /**
     * 内部组织架构全量启用部门查询（供工作流引擎动态解析上级/总经办等系统内部路由使用，不受个人数据权限裁剪）
     */
    @Select("SELECT id, name, code, parent_id, tree_path, sort, status, is_deleted, create_time, update_time FROM sys_dept WHERE is_deleted = 0 AND status = 1 ORDER BY sort ASC, id ASC")
    List<Dept> selectAllActiveDeptsRaw();
}
