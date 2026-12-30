package com.sk.boot.codegen.service.impl;

import cn.hutool.core.collection.CollectionUtil;
import cn.hutool.core.date.DateUtil;
import cn.hutool.core.io.file.FileNameUtil;
import cn.hutool.core.map.MapUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.extra.template.Template;
import cn.hutool.extra.template.TemplateConfig;
import cn.hutool.extra.template.TemplateEngine;
import cn.hutool.extra.template.TemplateUtil;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.sk.boot.codegen.enums.JavaTypeEnum;
import com.sk.boot.codegen.config.CodegenProperties;
import com.sk.boot.codegen.service.GenTableService;
import com.sk.boot.codegen.service.GenTableColumnService;
import com.sk.boot.codegen.service.CodegenService;
import com.sk.boot.common.exception.BusinessException;
import com.sk.boot.codegen.mapper.DatabaseMapper;
import com.sk.boot.codegen.model.entity.GenTable;
import com.sk.boot.codegen.model.entity.GenTableColumn;
import com.sk.boot.codegen.model.query.TableQuery;
import com.sk.boot.codegen.model.vo.CodegenPreviewVO;
import com.sk.boot.codegen.model.vo.TablePageVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
/**
 * 代码生成服务实现类。
 *
 * <p>
 * 根据代码生成配置（{@link CodegenProperties}）与表/字段元数据，渲染模板并提供预览与下载能力。
 * </p>
 *
 * @author Ray
 * @since 2.10.0
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class CodegenServiceImpl implements CodegenService {

    private final DatabaseMapper databaseMapper;
    private final CodegenProperties codegenProperties;
    private final GenTableService genTableService;
    private final GenTableColumnService genTableColumnService;

    /**
     * 数据表分页列表
     *
     * @param queryParams 查询参数
     * @return 分页结果
     */
    public Page<TablePageVO> getTablePage(TableQuery queryParams) {
        Page<TablePageVO> page = new Page<>(queryParams.getPageNum(), queryParams.getPageSize());
        // 设置排除的表
        List<String> excludeTables = codegenProperties.getExcludeTables();
        queryParams.setExcludeTables(excludeTables);

        return databaseMapper.getTablePage(page, queryParams);
    }

    /**
     * 解析前端模板路径
     *
     * @param templateName 模板标识
     * @param templateConfig 模板配置
     * @param frontendType 前端类型
     * @return 模板路径
     */
    private String resolveFrontendTemplatePath(String templateName,
                                               CodegenProperties.TemplateConfig templateConfig,
                                               String frontendType) {
        if (!"js".equals(frontendType)) {
            return templateConfig.getTemplatePath();
        }
        if ("API".equals(templateName)) {
            return "codegen/frontend/js/api.js.vm";
        }
        if ("VIEW".equals(templateName)) {
            return "codegen/frontend/js/index.js.vue.vm";
        }
        return templateConfig.getTemplatePath();
    }

    /**
     * 解析前端文件后缀
     *
     * @param templateName 模板标识
     * @param templateConfig 模板配置
     * @param frontendType 前端类型
     * @return 文件后缀
     */
    private String resolveFrontendExtension(String templateName,
                                            CodegenProperties.TemplateConfig templateConfig,
                                            String frontendType) {
        if (!"js".equals(frontendType)) {
            return templateConfig.getExtension();
        }
        if ("API".equals(templateName) || "API_TYPES".equals(templateName)) {
            return ".js";
        }
        return templateConfig.getExtension();
    }

    /**
     * 统一解析文件后缀（flow 模式直接取模板配置的扩展名）
     */
    private String resolveExtension(String templateName,
                                    CodegenProperties.TemplateConfig templateConfig,
                                    String frontendType,
                                    boolean isFlow) {
        if (isFlow) {
            return templateConfig.getExtension();
        }
        return resolveFrontendExtension(templateName, templateConfig, frontendType);
    }

    /**
     * 流程业务（flow）模式的文件清单与模板配置。
     *
     * <p>参考 workflow/leave 只生成 4 个后端文件（Entity/Mapper/Service/Controller），
     * 不生成 Form/Query/VO/Converter/MapperXml；前端生成列表页、BizCard 与注册片段。
     */
    private Map<String, CodegenProperties.TemplateConfig> getFlowTemplateConfigs() {
        Map<String, CodegenProperties.TemplateConfig> map = MapUtil.newHashMap(true);

        map.put("Entity", flowConfig("codegen/backend/bizflow/entity.bizflow.vm",
                "model.entity", FileNameUtil.EXT_JAVA));
        map.put("Mapper", flowConfig("codegen/backend/bizflow/mapper.bizflow.vm",
                "mapper", FileNameUtil.EXT_JAVA));
        map.put("Service", flowConfig("codegen/backend/bizflow/service.bizflow.vm",
                "service", FileNameUtil.EXT_JAVA));
        map.put("Controller", flowConfig("codegen/backend/bizflow/controller.bizflow.vm",
                "controller", FileNameUtil.EXT_JAVA));

        // 前端：列表页 + 业务卡片组件 + 注册片段（snippet 手动复制，不自动合并）
        map.put("VIEW", flowConfig("codegen/frontend/ts/bizflow/index.vue.vm",
                "views", ".vue"));
        map.put("BIZ_CARD", flowConfig("codegen/frontend/ts/bizflow/bizcard.vue.vm",
                "components", ".vue"));
        map.put("API", flowConfig("codegen/frontend/ts/bizflow/api.snippet.ts.vm",
                "snippets", ".ts"));
        map.put("REGISTRY", flowConfig("codegen/frontend/ts/bizflow/bizcard-registry.snippet.ts.vm",
                "snippets", ".ts"));
        map.put("APPROVAL", flowConfig("codegen/frontend/ts/bizflow/bizapproval-registry.snippet.ts.vm",
                "snippets", ".ts"));
        map.put("SQL", flowConfig("codegen/frontend/ts/bizflow/menu.sql.vm",
                "sql", ".sql"));

        return map;
    }

    private CodegenProperties.TemplateConfig flowConfig(String templatePath, String subpackageName, String extension) {
        CodegenProperties.TemplateConfig config = new CodegenProperties.TemplateConfig();
        config.setTemplatePath(templatePath);
        config.setSubpackageName(subpackageName);
        config.setExtension(extension);
        return config;
    }

    /**
     * 获取预览生成代码
     *
     * @param tableName 表名
     * @return 预览数据
     */
    @Override
    public List<CodegenPreviewVO> getCodegenPreviewData(String tableName, String pageType, String type) {

        List<CodegenPreviewVO> list = new ArrayList<>();

        GenTable genTable = genTableService.getOne(new LambdaQueryWrapper<GenTable>()
                .eq(GenTable::getTableName, tableName)
        );
        if (genTable == null) {
            throw new BusinessException("未找到表生成配置");
        }

        List<GenTableColumn> fieldConfigs = genTableColumnService.list(new LambdaQueryWrapper<GenTableColumn>()
                .eq(GenTableColumn::getTableId, genTable.getId())
                .orderByAsc(GenTableColumn::getFieldSort)

        );
        if (CollectionUtil.isEmpty(fieldConfigs)) {
            throw new BusinessException("未找到字段生成配置");
        }

        // 遍历模板配置
        String genType = StrUtil.blankToDefault(genTable.getGenType(), "crud");
        boolean isFlow = "flow".equals(genType);
        Map<String, CodegenProperties.TemplateConfig> templateConfigs =
                isFlow ? getFlowTemplateConfigs() : codegenProperties.getTemplateConfigs();

        String frontendType = StrUtil.blankToDefault(type, "ts").toLowerCase();
        for (Map.Entry<String, CodegenProperties.TemplateConfig> templateConfigEntry : templateConfigs.entrySet()) {
            CodegenPreviewVO previewVo = new CodegenPreviewVO();

            CodegenProperties.TemplateConfig templateConfig = templateConfigEntry.getValue();

            String templateName = templateConfigEntry.getKey();
            if ("js".equals(frontendType) && "API_TYPES".equals(templateName)) {
                continue;
            }

            String effectiveTemplatePath;
            if (isFlow) {
                effectiveTemplatePath = templateConfig.getTemplatePath();
            } else {
                effectiveTemplatePath = resolveFrontendTemplatePath(templateName, templateConfig, frontendType);
            }
            String extension = resolveExtension(templateName, templateConfig, frontendType, isFlow);

            /* 1. 生成文件名 UserController */
            // User Role Menu Dept
            String entityName = genTable.getEntityName();
            // Controller Service Mapper Entity
            // .java .ts .vue

            // 文件名 UserController.java
            String fileName = getFileName(entityName, templateName, extension, isFlow);
            previewVo.setFileName(fileName);
            previewVo.setScope(resolveScope(templateName, isFlow));
            previewVo.setLanguage(resolveLanguage(fileName));

            /* 2. 生成文件路径 */
            // 包名：com.sk.boot
            String packageName = genTable.getPackageName();
            // 模块名：system（流程业务固定落到 flowengine 模块）
            String moduleName = isFlow ? "flowengine" : genTable.getModuleName();
            // 子包名：controller
            String subpackageName = templateConfig.getSubpackageName();
            // 组合成文件路径：src/main/java/com/sk/boot/system/controller
            String filePath = getFilePath(templateName, moduleName, packageName, subpackageName, entityName, isFlow);
            previewVo.setPath(filePath);

            /* 3. 生成文件内容 */
            // 将模板文件中的变量替换为具体的值 生成代码内容
            // 优先使用保存的 ui，没有则使用请求参数
            String finalType = StrUtil.blankToDefault(genTable.getPageType(), pageType);
            String content = getCodeContent(
                    effectiveTemplatePath,
                    templateConfig.getSubpackageName(),
                    genTable,
                    fieldConfigs,
                    finalType,
                    isFlow
            );
            previewVo.setContent(content);

            list.add(previewVo);
        }
        return list;
    }

    private String resolveScope(String templateName, boolean isFlow) {
        if (isFlow) {
            // flow 模式：API/注册片段/BizCard/ListPage 属于前端；Java 后端与 SQL 属于后端
            return switch (templateName) {
                case "API", "REGISTRY", "APPROVAL", "BIZ_CARD", "VIEW" -> "frontend";
                default -> "backend";
            };
        }
        return switch (templateName) {
            case "API", "API_TYPES", "VIEW" -> "frontend";
            default -> "backend";
        };
    }

    private String resolveLanguage(String fileName) {
        return FileNameUtil.extName(fileName).toLowerCase();
    }

    /**
     * 生成文件名。
     *
     * <p>部分模板需要使用约定的命名规则（例如前端 API 文件）。</p>
     *
     * @param entityName   实体名（例如 User）
     * @param templateName 模板名（例如 Entity、Controller、API）
     * @param extension    文件后缀（例如 .java、.ts）
     * @param isFlow       是否为流程业务模式（flowengine 模块）
     * @return 文件名
     */
    private String getFileName(String entityName, String templateName, String extension, boolean isFlow) {
        if (isFlow) {
            // flow 模式：Controller 生成 {EntityName}Controller.java，Service 生成 {EntityName}Service.java
            return switch (templateName) {
                case "Controller" -> entityName + "Controller" + extension;
                case "Service" -> entityName + "Service" + extension;
                case "VIEW" -> "index.vue";
                case "BIZ_CARD" -> entityName + "BizCard.vue";
                case "API" -> entityKebabSnippet(entityName, extension);
                case "REGISTRY" -> entityKebabSnippet(entityName, ".bizcard-registry.snippet.ts");
                case "APPROVAL" -> entityKebabSnippet(entityName, ".bizapproval-registry.snippet.ts");
                case "SQL" -> entityKebabSnippet(entityName, "-menu.sql");
                default -> entityName + extension;
            };
        }
        if ("Entity".equals(templateName)) {
            return entityName + extension;
        } else if ("MapperXml".equals(templateName)) {
            return entityName + "Mapper" + extension;
        } else if ("API".equals(templateName)) {
            return "index" + extension;
        } else if ("API_TYPES".equals(templateName)) {
            return "types" + extension;
        } else if ("VIEW".equals(templateName)) {
            return "index.vue";
        }
        return entityName + templateName + extension;
    }

    /** flow 模式 API 片段文件名：{entityKebab}.snippet.ts，避免与业务 index.ts 冲突 */
    private String entityKebabSnippet(String entityName, String extension) {
        return StrUtil.toSymbolCase(entityName, '-') + ".snippet" + extension;
    }

    /**
     * 生成文件路径。
     *
     * @param templateName   模板名
     * @param moduleName     模块名（例如 system）
     * @param packageName    包名（例如 com.sk.boot）
     * @param subPackageName 子包名（例如 controller、service.impl、api、views）
     * @param entityName     实体名（例如 User）
     * @return 生成文件路径
     */
    private String getFilePath(String templateName, String moduleName, String packageName, String subPackageName, String entityName, boolean isFlow) {
        String path;
        if (isFlow) {
            // flow 模式：Java 后端文件统一落到 flowengine 模块；前端列表页/BizCard/片段分别落位
            if ("VIEW".equals(templateName)) {
                // views/workflow/{entityKebab}/index.vue
                path = codegenProperties.getFrontendAppName()
                        + File.separator + "src"
                        + File.separator + "views"
                        + File.separator + "workflow"
                        + File.separator + StrUtil.toSymbolCase(entityName, '-');
            } else if ("BIZ_CARD".equals(templateName)) {
                // views/workflow/detail/components/{EntityName}BizCard.vue
                path = codegenProperties.getFrontendAppName()
                        + File.separator + "src"
                        + File.separator + "views"
                        + File.separator + "workflow"
                        + File.separator + "detail"
                        + File.separator + "components";
            } else if ("API".equals(templateName)
                    || "REGISTRY".equals(templateName)
                    || "APPROVAL".equals(templateName)) {
                // api/workflow/detail/snippets → .snippet.ts（提示手动复制到 workflow/index.ts / registry）
                path = codegenProperties.getFrontendAppName()
                        + File.separator + "src"
                        + File.separator + "api"
                        + File.separator + "workflow"
                        + File.separator + "detail"
                        + File.separator + "snippets";
            } else if ("SQL".equals(templateName)) {
                // 菜单 SQL 片段 → 项目根 db 目录
                path = codegenProperties.getBackendAppName()
                        + File.separator + "sql";
            } else {
                // 后端 Java：com/sk/boot/flowengine/{subpackage}
                path = codegenProperties.getBackendAppName()
                        + File.separator
                        + "src" + File.separator + "main" + File.separator + "java"
                        + File.separator + packageName
                        + File.separator + "flowengine"
                        + File.separator + subPackageName;
            }
        } else if ("MapperXml".equals(templateName)) {
            path = (codegenProperties.getBackendAppName()
                    + File.separator
                    + "src" + File.separator + "main" + File.separator + "resources"
                    + File.separator + subPackageName
                    + File.separator + moduleName
            );
        } else if ("API".equals(templateName)) {
            path = (codegenProperties.getFrontendAppName()
                    + File.separator + "src"
                    + File.separator + "api"
                    + File.separator + moduleName
                    + File.separator + StrUtil.toSymbolCase(entityName, '-')
            );
        } else if ("API_TYPES".equals(templateName)) {
            path = (codegenProperties.getFrontendAppName()
                    + File.separator + "src"
                    + File.separator + "api"
                    + File.separator + moduleName
                    + File.separator + StrUtil.toSymbolCase(entityName, '-')
            );
        } else if ("VIEW".equals(templateName)) {
            // path = "src/views/system/user";
            path = (codegenProperties.getFrontendAppName()
                    + File.separator + "src"
                    + File.separator + subPackageName
                    + File.separator + moduleName
                    + File.separator + StrUtil.toSymbolCase(entityName, '-')
            );
        } else {
            path = (codegenProperties.getBackendAppName()
                    + File.separator
                    + "src" + File.separator + "main" + File.separator + "java"
                    + File.separator + packageName
                    + File.separator + moduleName
                    + File.separator + subPackageName
            );
        }

        // subPackageName = model.entity => model/entity
        path = path.replace(".", File.separator);

        return path;
    }

    /**
     * 渲染模板，生成代码内容。
     *
     * @param templateConfig 模板配置
     * @param genTable       表生成配置
     * @param fieldConfigs   字段配置
     * @param pageType       前端页面类型
     * @return 渲染后的代码内容
     */
    private String getCodeContent(String templatePath,
                                  String subpackageName,
                                  GenTable genTable,
                                  List<GenTableColumn> fieldConfigs,
                                  String pageType,
                                  boolean isFlow) {

        Map<String, Object> bindMap = new HashMap<>();

        String entityName = genTable.getEntityName();

        bindMap.put("packageName", genTable.getPackageName());
        bindMap.put("moduleName", genTable.getModuleName());
        bindMap.put("subpackageName", subpackageName);
        bindMap.put("date", DateUtil.format(new Date(), "yyyy-MM-dd HH:mm"));
        bindMap.put("entityName", entityName);
        bindMap.put("tableName", genTable.getTableName());
        bindMap.put("author", genTable.getAuthor());
        String entityLowerCamel = StrUtil.lowerFirst(entityName);
        String entityKebab = StrUtil.toSymbolCase(entityName, '-');
        String entityUpperSnake = StrUtil.toSymbolCase(entityName, '_').toUpperCase();
        bindMap.put("entityLowerCamel", entityLowerCamel);
        bindMap.put("entityKebab", entityKebab);
        bindMap.put("entityUpperSnake", entityUpperSnake);
        bindMap.put("businessName", genTable.getBusinessName());
        bindMap.put("entityComment", genTable.getBusinessName());
        bindMap.put("fieldConfigs", fieldConfigs);

        // flow 模式：注入流程业务专属变量（默认值由 entity/table/business 推导）
        if (isFlow) {
            String flowCode = entityKebab;
            String bizMainTable = StrUtil.blankToDefault(genTable.getTableName(), "");
            String cardTitle = StrUtil.blankToDefault(genTable.getBusinessName(), entityName) + "单";
            bindMap.put("flowCode", flowCode);
            bindMap.put("bizMainTable", bizMainTable);
            bindMap.put("cardTitle", cardTitle);
            bindMap.put("startFormKind", entityLowerCamel);
            bindMap.put("listRoute", "/workflow/" + flowCode);
        }

        boolean hasLocalDateTime = false;
        boolean hasLocalDate = false;
        boolean hasBigDecimal = false;
        boolean hasRequiredField = false;
        boolean hasIsDeleted = false;

        for (GenTableColumn fieldConfig : fieldConfigs) {

            if (StrUtil.isBlank(fieldConfig.getFieldType())) {
                fieldConfig.setFieldType(JavaTypeEnum.getJavaTypeByColumnType(fieldConfig.getColumnType()));
            }

            if ("LocalDateTime".equals(fieldConfig.getFieldType())) {
                hasLocalDateTime = true;
            }
            if ("LocalDate".equals(fieldConfig.getFieldType())) {
                hasLocalDate = true;
            }
            if ("BigDecimal".equals(fieldConfig.getFieldType())) {
                hasBigDecimal = true;
            }
            if (ObjectUtil.equals(fieldConfig.getIsRequired(), 1)) {
                hasRequiredField = true;
            }
            if ("isDeleted".equals(fieldConfig.getFieldName())) {
                hasIsDeleted = true;
            }
            fieldConfig.setTsType(JavaTypeEnum.getTsTypeByJavaType(fieldConfig.getFieldType()));
        }

        bindMap.put("hasLocalDateTime", hasLocalDateTime);
        bindMap.put("hasLocalDate", hasLocalDate);
        bindMap.put("hasBigDecimal", hasBigDecimal);
        bindMap.put("hasRequiredField", hasRequiredField);
        bindMap.put("hasIsDeleted", hasIsDeleted);

        TemplateEngine templateEngine = TemplateUtil.createEngine(new TemplateConfig("templates", TemplateConfig.ResourceMode.CLASSPATH));
        // 根据 ui 选择不同的前端页面模板：默认 index.vue.vm；封装版使用 index.curd.vue.vm
        String path = templatePath;
        if ("curd".equalsIgnoreCase(pageType)) {
            if (path.endsWith("index.js.vue.vm")) {
                path = path.replace("index.js.vue.vm", "index.curd.js.vue.vm");
            } else if (path.endsWith("index.vue.vm")) {
                path = path.replace("index.vue.vm", "index.curd.vue.vm");
            }
        }
        Template template = templateEngine.getTemplate(path);

        return template.render(bindMap);
    }

    /**
     * 下载代码。
     *
     * @param tableNames 表名数组，支持多张表
     * @param ui         页面类型
     * @return zip 压缩文件字节数组
     */
    @Override
    public byte[] downloadCode(String[] tableNames, String ui, String type) {
        try (ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
             ZipOutputStream zip = new ZipOutputStream(outputStream)) {

            // 遍历每个表名，生成对应的代码并压缩到 zip 文件中
            for (String tableName : tableNames) {
                generateAndZipCode(tableName, zip, ui, type);
            }
            // 确保所有压缩数据写入输出流，避免数据残留在内存缓冲区引发的数据不完整
            zip.finish();
            return outputStream.toByteArray();

        } catch (IOException e) {
            log.error("Error while generating zip for code download", e);
            throw new RuntimeException("Failed to generate code zip file1", e);
        }
    }

    /**
     * 根据表名生成代码并压缩到 zip 文件中。
     *
     * @param tableName 表名
     * @param zip       压缩文件输出流
     * @param ui        页面类型
     */
    private void generateAndZipCode(String tableName, ZipOutputStream zip, String ui, String type) {
        List<CodegenPreviewVO> codePreviewList = getCodegenPreviewData(tableName, ui, type);

        for (CodegenPreviewVO codePreview : codePreviewList) {
            String fileName = codePreview.getFileName();
            String content = codePreview.getContent();
            String path = codePreview.getPath();

            try {
                // 创建压缩条目
                ZipEntry zipEntry = new ZipEntry(path + File.separator + fileName);
                zip.putNextEntry(zipEntry);

                // 写入文件内容
                zip.write(content.getBytes(StandardCharsets.UTF_8));

                // 关闭当前压缩条目
                zip.closeEntry();

            } catch (IOException e) {
                log.error("Error while adding file1 {} to zip", fileName, e);
            }
        }
    }

}
