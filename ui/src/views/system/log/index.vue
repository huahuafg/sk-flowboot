<template>
  <div class="page-container">
    <el-card class="page-search" shadow="never">
      <el-form ref="queryFormRef" :model="params" :inline="true" label-width="auto">
        <el-form-item prop="keywords" label="关键字">
          <el-input
            v-model="params.keywords"
            placeholder="IP/操作人"
            clearable
            @keyup.enter="handleQuery"
          />
        </el-form-item>

        <el-form-item prop="createTime" label="操作时间">
          <el-date-picker
            v-model="params.createTime"
            :editable="false"
            type="daterange"
            range-separator="~"
            start-placeholder="开始时间"
            end-placeholder="截止时间"
            value-format="YYYY-MM-DD"
            style="width: 260px"
          />
        </el-form-item>

        <el-form-item>
          <el-button type="primary" @click="handleQuery">搜索</el-button>
          <el-button @click="handleResetQuery">重置</el-button>
        </el-form-item>
      </el-form>
    </el-card>

    <el-card ref="tableWrapperRef" class="page-content" :class="{ 'page-content--empty': !list.length }" shadow="never">
      <div class="page-toolbar">
        <div class="page-toolbar__right" style="margin-left: auto">
          <el-tooltip content="刷新" placement="top">
            <el-button class="page-icon-btn" @click="fetchData">
              <el-icon><Refresh /></el-icon>
            </el-button>
          </el-tooltip>
          <el-tooltip content="全屏" placement="top">
            <el-button class="page-icon-btn" @click="toggleFullscreen">
              <el-icon><FullScreen /></el-icon>
            </el-button>
          </el-tooltip>
        </div>
      </div>
      <div class="page-table-wrapper">
        <el-table
          v-loading="loading"
          class="page-table"
          :data="list"
          max-height="100%"
          highlight-current-row
          border
        >
          <el-table-column label="操作标题" prop="title" min-width="180" show-overflow-tooltip />
          <el-table-column label="状态" prop="status" width="80" align="center">
            <template #default="{ row }">
              <el-tag :type="row.status === LOG_STATUS_SUCCESS ? 'success' : 'danger'" size="small">
                {{ row.status === LOG_STATUS_SUCCESS ? "成功" : "失败" }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="IP地址" prop="ip" width="140" />
          <el-table-column
            label="请求路径"
            prop="requestUri"
            min-width="180"
            show-overflow-tooltip
          />
          <el-table-column label="请求方法" prop="requestMethod" width="100" align="center">
            <template #default="{ row }">
              <el-tag :type="getMethodTagType(row.requestMethod)" size="small" effect="plain">
                {{ row.requestMethod }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="执行时间(ms)" prop="executionTime" width="120" align="center" />
          <el-table-column label="操作人" prop="operatorName" width="120" />
          <el-table-column label="操作时间" prop="createTime" width="180" />
          <el-table-column label="操作" width="80" align="center" fixed="right">
            <template #default="{ row }">
              <el-button type="primary" size="small" class="ta-btn" @click="handleDetail(row as LogItem)">
                详情
              </el-button>
            </template>
          </el-table-column>
        </el-table>
      </div>

      <pagination
        v-model:total="total"
        v-model:page="params.pageNum"
        v-model:limit="params.pageSize"
        @pagination="fetchData"
      />
    </el-card>

    <!-- 详情弹窗 -->
    <el-dialog v-model="detailVisible" title="日志详情" width="720px">
      <el-form :model="detailData" label-width="100px" class="flow-form">
        <el-row :gutter="16">
          <el-col :span="24">
            <el-form-item label="操作标题">
              <el-input :model-value="detailData.title" disabled />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="状态">
              <el-tag
                :type="detailData.status === LOG_STATUS_SUCCESS ? 'success' : 'danger'"
                size="small"
              >
                {{ detailData.status === LOG_STATUS_SUCCESS ? "成功" : "失败" }}
              </el-tag>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="执行时间">
              <el-input :model-value="detailData.executionTime + ' ms'" disabled />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="操作人">
              <el-input :model-value="detailData.operatorName" disabled />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="操作时间">
              <el-input :model-value="detailData.createTime" disabled />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="IP地址">
              <el-input :model-value="detailData.ip" disabled />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="请求方法">
              <el-input :model-value="detailData.requestMethod" disabled />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="请求路径">
              <el-input :model-value="detailData.requestUri" disabled />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="浏览器">
              <el-input :model-value="detailData.browser" disabled />
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="操作系统">
              <el-input :model-value="detailData.os" disabled />
            </el-form-item>
          </el-col>
          <el-col :span="24">
            <el-form-item label="自定义内容">
              <el-input
                :model-value="detailData.content || '无'"
                type="textarea"
                :rows="3"
                disabled
              />
            </el-form-item>
          </el-col>
          <el-col v-if="detailData.errorMsg" :span="24">
            <el-form-item label="错误信息">
              <el-input :model-value="detailData.errorMsg" type="textarea" :rows="2" disabled />
            </el-form-item>
          </el-col>
        </el-row>
      </el-form>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { useFullscreen } from "@vueuse/core";
import { type FormInstance, type TagProps } from "element-plus";
import { FullScreen, Refresh } from "@element-plus/icons-vue";

import LogAPI from "@/api/system/log";
import type { LogItem, LogQueryParams } from "@/api/system/log";
import { usePageTable } from "@/composables";

defineOptions({
  name: "Log",
  inheritAttrs: false,
});

const tableWrapperRef = ref<HTMLElement | null>(null);
const { toggle: toggleFullscreen } = useFullscreen(tableWrapperRef);

const queryFormRef = ref<FormInstance>();

// 日志状态：1=成功，0=失败。
const LOG_STATUS_SUCCESS = 1;

/** 分页表格数据管理 */
const { loading, list, total, params, fetchData, handleQuery, handleResetQuery } = usePageTable<
  LogItem,
  LogQueryParams
>({
  initialParams: {
    pageNum: 1,
    pageSize: 10,
    keywords: "",
    createTime: undefined,
  },
  request: LogAPI.getPage,
  onBeforeReset: () => queryFormRef.value?.resetFields(),
});

const detailVisible = ref(false);
const detailData = ref<Partial<LogItem>>({});

/**
 * 请求方法 → el-tag 类型映射。
 *
 * @param method HTTP 方法（GET/POST/PUT/DELETE/PATCH 等）
 */
function getMethodTagType(method: string): TagProps["type"] {
  const map: Record<string, TagProps["type"]> = {
    GET: undefined,
    POST: "success",
    PUT: "warning",
    DELETE: "danger",
    PATCH: "info",
  };
  return map[method?.toUpperCase()] ?? "info";
}

/**
 * 打开日志详情弹窗。
 *
 * @param row 当前日志行
 */
function handleDetail(row: LogItem): void {
  detailData.value = row;
  detailVisible.value = true;
}

onMounted(() => {
  handleQuery();
});
</script>
