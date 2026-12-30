<template>
  <div class="dash">
    <section class="dash-header">
      <div class="dash-header__card">
        <div class="dash-header__start">
          <div class="dash-avatar">
            <el-icon :size="22"><UserFilled /></el-icon>
          </div>
          <div class="dash-header__text">
            <h1 class="dash-header__greeting">{{ greetings }}</h1>
            <p class="dash-header__date">{{ currentDateStr }}</p>
          </div>
        </div>
        <div class="dash-header__end">
          <button type="button" class="quick-link" @click="router.push('/approval/todo')">
            <el-icon><Clock /></el-icon>
            <span>我的待办 ({{ summary.todoCount }})</span>
          </button>
          <button type="button" class="quick-link" @click="router.push('/biz/leave/list')">
            <el-icon><Document /></el-icon>
            <span>请假申请</span>
          </button>
          <button type="button" class="quick-link quick-link--primary" @click="router.push('/approval/start')">
            <el-icon><CirclePlus /></el-icon>
            <span>发起流程</span>
          </button>
        </div>
      </div>
    </section>

    <section class="dash-stats">
      <div class="stat-card stat-card--clickable" @click="router.push('/approval/todo')">
        <div class="stat-card__icon stat-card__icon--todo">
          <el-icon :size="18"><Clock /></el-icon>
        </div>
        <div class="stat-card__body">
          <span class="stat-card__label">我的待办</span>
          <span class="stat-card__num">{{ summary.todoCount }}</span>
        </div>
        <span
          :class="[
            'stat-card__badge',
            summary.todayNewTodoCount > 0 ? 'stat-card__badge--warn' : 'stat-card__badge--off',
          ]"
        >
          今日 +{{ summary.todayNewTodoCount }}
        </span>
      </div>

      <div class="stat-card stat-card--clickable" @click="router.push('/approval/done')">
        <div class="stat-card__icon stat-card__icon--done">
          <el-icon :size="18"><CircleCheck /></el-icon>
        </div>
        <div class="stat-card__body">
          <span class="stat-card__label">我的已办</span>
          <span class="stat-card__num">{{ summary.doneCount }}</span>
        </div>
        <span
          :class="[
            'stat-card__badge',
            summary.todayDoneCount > 0 ? 'stat-card__badge--success' : 'stat-card__badge--off',
          ]"
        >
          今日 {{ summary.todayDoneCount }}
        </span>
      </div>

      <div class="stat-card">
        <div class="stat-card__icon stat-card__icon--online">
          <el-icon :size="18"><Connection /></el-icon>
        </div>
        <div class="stat-card__body">
          <span class="stat-card__label">在线用户</span>
          <span class="stat-card__num">{{ onlineUserCount }}</span>
        </div>
        <span
          :class="[
            'stat-card__badge',
            isConnected ? 'stat-card__badge--success' : 'stat-card__badge--off',
          ]"
        >
          <span v-if="isConnected" class="stat-card__status-dot" />
          {{ isConnected ? "实时" : "离线" }}
        </span>
      </div>

      <div v-if="hasLogAnalyticsPerm" class="stat-card">
        <div class="stat-card__icon stat-card__icon--account">
          <el-icon :size="18"><User /></el-icon>
        </div>
        <div class="stat-card__body">
          <span class="stat-card__label">系统用户 / 今日访客</span>
          <span class="stat-card__num">
            {{ summary.userCount }}
            <span class="stat-card__sub">/ {{ displayTransitionUvCount }}</span>
          </span>
        </div>
        <span
          v-if="showUvTrend"
          :class="['stat-card__trend', `stat-card__trend--${uvTrendTone}`]"
        >
          <el-icon :size="12">
            <ArrowUp v-if="uvIsUp" />
            <ArrowDown v-else />
          </el-icon>
          {{ uvGrowthText }}
        </span>
        <span v-else class="stat-card__badge stat-card__badge--off">较昨日持平</span>
      </div>

      <div v-else class="stat-card stat-card--clickable" @click="router.push('/approval/copyto')">
        <div class="stat-card__icon stat-card__icon--account">
          <el-icon :size="18"><Message /></el-icon>
        </div>
        <div class="stat-card__body">
          <span class="stat-card__label">抄送给我</span>
          <span class="stat-card__num">{{ summary.ccCount }}</span>
        </div>
        <span class="stat-card__badge stat-card__badge--off">
          未读消息 {{ summary.unreadMessageCount }}
        </span>
      </div>
    </section>

    <section class="dash-chart">
      <div class="card dash-chart__trend">
        <div class="card__head">
          <h3 class="card__title">{{ hasLogAnalyticsPerm ? "访问趋势" : "个人办公概览" }}</h3>
          <el-radio-group v-if="hasLogAnalyticsPerm" v-model="visitTrendDateRange" size="small">
            <el-radio-button label="近7天" :value="7" />
            <el-radio-button label="近30天" :value="30" />
          </el-radio-group>
        </div>
        <div class="card__body card__body--chart">
          <ECharts v-if="hasLogAnalyticsPerm" :options="visitTrendChartOptions" height="260px" />
          <div v-else class="personal-summary-grid">
            <div class="personal-metric" @click="router.push('/approval/todo')">
              <span class="personal-metric__label">当前待办</span>
              <strong class="personal-metric__value">{{ summary.todoCount }}</strong>
            </div>
            <div class="personal-metric" @click="router.push('/approval/done')">
              <span class="personal-metric__label">累计已办</span>
              <strong class="personal-metric__value">{{ summary.doneCount }}</strong>
            </div>
            <div class="personal-metric" @click="router.push('/approval/copyto')">
              <span class="personal-metric__label">抄送给我</span>
              <strong class="personal-metric__value">{{ summary.ccCount }}</strong>
            </div>
            <div class="personal-metric" @click="router.push('/system/message-center')">
              <span class="personal-metric__label">未读消息</span>
              <strong class="personal-metric__value">{{ summary.unreadMessageCount }}</strong>
            </div>
          </div>
        </div>
      </div>

      <div class="card dash-chart__overview">
        <div class="card__head">
          <h3 class="card__title">待办概览</h3>
          <el-tag :type="summary.todoCount > 0 ? 'primary' : 'success'" size="small" effect="plain">
            {{ summary.todoCount > 0 ? `${summary.todoCount} 项待处理` : "全部已处理" }}
          </el-tag>
        </div>
        <div class="card__body overview-card">
          <div class="overview-summary">
            <div
              v-for="item in todoSummaryItems"
              :key="item.label"
              :class="['overview-summary__item', { 'is-alert': item.alert }]"
            >
              <span class="overview-summary__label">{{ item.label }}</span>
              <strong class="overview-summary__value">{{ item.value }}</strong>
            </div>
          </div>
          <div v-if="todoOverviewItems.length > 0" class="overview-bars">
            <div
              v-for="(item, idx) in todoOverviewItems"
              :key="item.label"
              class="overview-bars__item"
              :style="{
                '--overview-percent': `${item.percent}%`,
                '--overview-color': `var(--sk-chart-${(idx % 4) + 1})`,
              }"
            >
              <div class="overview-bars__meta">
                <span class="overview-bars__label">
                  <span class="overview-bars__dot" />
                  {{ item.label }}
                </span>
                <span class="overview-bars__value">{{ item.value }} 项</span>
              </div>
              <span class="overview-bars__track">
                <span class="overview-bars__bar" />
              </span>
            </div>
          </div>
          <el-empty v-else description="当前暂无待办分布" :image-size="48" />
        </div>
      </div>
    </section>

    <section class="dash-bottom">
      <div class="card">
        <div class="card__head">
          <div class="card__head-left">
            <h3 class="card__title">我的待办</h3>
            <el-tag size="small" round class="ml-8">{{ summary.todoCount }} 项</el-tag>
          </div>
          <el-link type="primary" underline="never" @click="router.push('/approval/todo')">
            <span class="text-xs">全部待办</span>
          </el-link>
        </div>
        <div v-loading="summaryLoading" class="card__body">
          <template v-if="summary.todoList.length > 0">
            <div
              v-for="todo in summary.todoList"
              :key="todo.id"
              class="todo-row todo-row--clickable"
              @click="goFlowDetail(todo.instanceId)"
            >
              <el-icon :size="16" class="todo-row__icon--pending">
                <Clock />
              </el-icon>
              <div class="todo-row__main">
                <span class="todo-row__title">{{ todo.bizTitle || todo.flowName || "待办事项" }}</span>
              </div>
              <el-tag
                v-if="todo.flowName && todo.bizTitle && todo.flowName !== todo.bizTitle"
                type="info"
                size="small"
                effect="plain"
                class="todo-row__tag"
              >
                {{ todo.flowName }}
              </el-tag>
              <el-tag v-if="todo.nodeName" type="warning" size="small" effect="plain" class="todo-row__tag">
                {{ todo.nodeName }}
              </el-tag>
              <span class="todo-row__time">{{ fmtTime(todo.createTime) }}</span>
            </div>
          </template>
          <el-empty v-else description="暂无待办事项" :image-size="56" />
        </div>
      </div>

      <div class="card">
        <div class="card__head">
          <h3 class="card__title">{{ hasLogAnalyticsPerm ? "系统动态" : "最近动态" }}</h3>
        </div>
        <div v-loading="summaryLoading" class="card__body card__body--scroll">
          <div v-if="summary.activities.length > 0" class="feed">
            <div
              v-for="item in summary.activities"
              :key="item.id"
              :class="['feed__item', { 'feed__item--clickable': !!item.instanceId }]"
              @click="item.instanceId && goFlowDetail(item.instanceId)"
            >
              <span class="feed__dot" />
              <span class="feed__text">{{ item.content }}</span>
              <span class="feed__time">{{ item.time }}</span>
            </div>
          </div>
          <el-empty v-else description="暂无动态记录" :image-size="56" />
        </div>
      </div>
    </section>
  </div>
</template>

<script setup lang="ts">
defineOptions({ name: "Dashboard", inheritAttrs: false });

import { computed, onBeforeUnmount, onMounted, ref, watch } from "vue";
import { useRouter } from "vue-router";
import { dayjs } from "element-plus";
import LogAPI from "@/api/system/log";
import type { VisitOverviewDetail, VisitTrendDetail } from "@/api/system/log";
import DashboardAPI, { type DashboardSummaryVO } from "@/api/dashboard";
import { useUserStore } from "@/stores/user";
import { useSettingsStore } from "@/stores/settings";
import { formatGrowthRate } from "@/utils";
import { useTransition } from "@vueuse/core";
import {
  User,
  UserFilled,
  Connection,
  ArrowUp,
  ArrowDown,
  Clock,
  CircleCheck,
  CirclePlus,
  Document,
  Message,
} from "@element-plus/icons-vue";
import { useOnlineUsers, useSse, SseTopics } from "@/composables";

const router = useRouter();
const userStore = useUserStore();
const settingsStore = useSettingsStore();
const { onlineUserCount, isConnected } = useOnlineUsers();
const { on } = useSse();

const hours = new Date().getHours();
const greetings = computed(() => {
  const n = userStore.userInfo.nickname || userStore.userInfo.username || "";
  if (hours >= 6 && hours < 8) return `早安，${n}`;
  if (hours >= 8 && hours < 12) return `上午好，${n}`;
  if (hours >= 12 && hours < 18) return `下午好，${n}`;
  if (hours >= 18 && hours < 24) return `晚上好，${n}`;
  return `夜深了，${n}`;
});

const currentDateStr = computed(() => {
  const d = new Date();
  const w = ["日", "一", "二", "三", "四", "五", "六"];
  return `${d.getFullYear()}年${d.getMonth() + 1}月${d.getDate()}日 星期${w[d.getDay()]}`;
});

const summaryLoading = ref(false);
const summary = ref<DashboardSummaryVO>({
  userCount: 0,
  todoCount: 0,
  doneCount: 0,
  ccCount: 0,
  unreadMessageCount: 0,
  todayNewTodoCount: 0,
  overdueTodoCount: 0,
  todayDoneCount: 0,
  todoCategoryStats: [],
  todoList: [],
  activities: [],
});

const todoSummaryItems = computed(() => [
  { label: "今日新增", value: String(summary.value.todayNewTodoCount), alert: false },
  {
    label: "超24h待办",
    value: String(summary.value.overdueTodoCount),
    alert: summary.value.overdueTodoCount > 0,
  },
  { label: "今日已办", value: String(summary.value.todayDoneCount), alert: false },
]);

const todoOverviewItems = computed(() => summary.value.todoCategoryStats || []);

async function fetchDashboardSummary() {
  summaryLoading.value = true;
  try {
    const data = await DashboardAPI.getSummary();
    if (data) {
      summary.value = data;
    }
  } catch {
    // 静默兜底，保持空态展示
  } finally {
    summaryLoading.value = false;
  }
}

function goFlowDetail(instanceId?: string) {
  if (instanceId) {
    router.push(`/workflow/detail/${String(instanceId)}`);
  }
}

function fmtTime(t?: string): string {
  if (!t) return "-";
  try {
    const d = new Date(t);
    if (Number.isNaN(d.getTime())) return String(t);
    const pad = (n: number) => (n < 10 ? "0" + n : String(n));
    return `${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`;
  } catch {
    return String(t);
  }
}

const visitOverviewData = ref<VisitOverviewDetail>({
  todayUvCount: 0,
  uvGrowthRate: 0,
  totalUvCount: 0,
  todayPvCount: 0,
  pvGrowthRate: 0,
  totalPvCount: 0,
});

const uvGrowthText = computed(() => {
  const r = visitOverviewData.value.uvGrowthRate;
  return r == null ? "--" : formatGrowthRate(r);
});
const showUvTrend = computed(() => {
  const r = visitOverviewData.value.uvGrowthRate;
  const text = uvGrowthText.value.trim();
  return r != null && r !== 0 && text !== "" && text !== "--" && text !== "-";
});
const uvIsUp = computed(() => (visitOverviewData.value.uvGrowthRate || 0) > 0);
const uvTrendTone = computed(() => (uvIsUp.value ? "up" : "down"));

const tUv = useTransition(
  computed(() => visitOverviewData.value.todayUvCount),
  {
    duration: 800,
    transition: [0.25, 0.1, 0.25, 1.0],
  }
);
const displayTransitionUvCount = computed(() => Math.round(Number(tUv.value)));

const visitTrendDateRange = ref(7);
const visitTrendData = ref<VisitTrendDetail>();
const visitTrendChartOptions = ref({});

function getCssVar(name: string, fallback: string) {
  if (typeof window === "undefined") return fallback;

  return getComputedStyle(document.documentElement).getPropertyValue(name).trim() || fallback;
}

function colorWithAlpha(color: string, alpha: number) {
  const value = color.trim();

  if (value.startsWith("#")) {
    const hex =
      value.length === 4
        ? `#${value[1]}${value[1]}${value[2]}${value[2]}${value[3]}${value[3]}`
        : value;
    const rgb = Number.parseInt(hex.slice(1), 16);
    const r = (rgb >> 16) & 255;
    const g = (rgb >> 8) & 255;
    const b = rgb & 255;

    return `rgba(${r}, ${g}, ${b}, ${alpha})`;
  }

  const parts = value.match(/\d+(\.\d+)?/g);
  if (parts && parts.length >= 3) {
    return `rgba(${parts[0]}, ${parts[1]}, ${parts[2]}, ${alpha})`;
  }

  return value;
}

const hasLogAnalyticsPerm = computed(() => {
  const roles = userStore.userInfo?.roles ?? [];
  const perms = userStore.userInfo?.perms ?? [];
  return roles.includes("ROOT") || perms.includes("sys:log:list");
});

function fetchVisitOverviewData() {
  if (!hasLogAnalyticsPerm.value) return;
  LogAPI.getVisitOverview().then((d) => {
    visitOverviewData.value = d;
  });
}

function fetchVisitTrendData() {
  if (!hasLogAnalyticsPerm.value) return;
  const s = dayjs()
    .subtract(visitTrendDateRange.value - 1, "day")
    .toDate();
  LogAPI.getVisitTrend({
    startDate: dayjs(s).format("YYYY-MM-DD"),
    endDate: dayjs(new Date()).format("YYYY-MM-DD"),
  }).then((d) => {
    visitTrendData.value = d;
    updateVisitTrendChartOptions(d);
  });
}

function updateVisitTrendChartOptions(d: VisitTrendDetail) {
  const chartPrimary = getCssVar("--sk-chart-1", getCssVar("--el-color-primary", "#1e4b8f"));
  const chartAccent = getCssVar("--sk-chart-2", getCssVar("--sk-color-accent", "#0284c7"));
  const textSecondary = getCssVar("--el-text-color-secondary", "#64748b");
  const borderLighter = getCssVar("--el-border-color-lighter", "#ebeef5");
  const gridLine = colorWithAlpha(borderLighter, 0.72);

  visitTrendChartOptions.value = {
    tooltip: {
      trigger: "axis",
      borderWidth: 0,
      padding: [8, 12],
      extraCssText: "box-shadow: var(--el-box-shadow-light); border-radius: 6px;",
    },
    legend: {
      data: ["浏览量", "访客量"],
      bottom: 0,
      textStyle: { fontSize: 12, color: textSecondary },
      itemWidth: 10,
      itemHeight: 8,
      itemGap: 24,
    },
    grid: { left: "0%", right: "3%", bottom: "14%", top: "5%", containLabel: true },
    xAxis: {
      type: "category",
      data: d.dates,
      axisTick: { show: false },
      axisLine: { lineStyle: { color: colorWithAlpha(borderLighter, 0.82) } },
      axisLabel: { fontSize: 11, color: textSecondary },
      splitLine: { show: false },
    },
    yAxis: {
      type: "value",
      axisLine: { show: false },
      axisTick: { show: false },
      splitLine: { lineStyle: { type: "dashed", color: gridLine, width: 1 } },
      axisLabel: { fontSize: 11, color: textSecondary },
    },
    series: [
      {
        name: "浏览量",
        type: "line",
        data: d.pvList,
        smooth: true,
        symbol: "circle",
        symbolSize: 5,
        showSymbol: false,
        lineStyle: { color: chartPrimary, width: 2.2 },
        itemStyle: { color: chartPrimary },
        areaStyle: {
          opacity: 1,
          color: {
            type: "linear",
            x: 0,
            y: 0,
            x2: 0,
            y2: 1,
            colorStops: [
              { offset: 0, color: colorWithAlpha(chartPrimary, 0.2) },
              { offset: 0.55, color: colorWithAlpha(chartPrimary, 0.08) },
              { offset: 1, color: colorWithAlpha(chartPrimary, 0.01) },
            ],
          },
        },
      },
      {
        name: "访客量",
        type: "line",
        data: d.uvList,
        smooth: true,
        symbol: "circle",
        symbolSize: 5,
        showSymbol: false,
        lineStyle: { color: chartAccent, width: 2, opacity: 0.92 },
        itemStyle: { color: chartAccent },
        areaStyle: {
          color: {
            type: "linear",
            x: 0,
            y: 0,
            x2: 0,
            y2: 1,
            colorStops: [
              { offset: 0, color: colorWithAlpha(chartAccent, 0.14) },
              { offset: 1, color: colorWithAlpha(chartAccent, 0.01) },
            ],
          },
        },
      },
    ],
  };
}

watch(
  () => visitTrendDateRange.value,
  () => fetchVisitTrendData(),
  { immediate: true }
);
watch(
  () => [settingsStore.resolvedTheme, settingsStore.themeColors],
  () => {
    if (!visitTrendData.value) return;

    requestAnimationFrame(() => {
      if (visitTrendData.value) updateVisitTrendChartOptions(visitTrendData.value);
    });
  },
  { deep: true }
);

let stopSseRefresh: (() => void) | null = null;

onMounted(() => {
  fetchDashboardSummary();
  fetchVisitOverviewData();
  const stopTodo = on(SseTopics.FLOW_TODO_ARRIVED, () => fetchDashboardSummary());
  const stopDone = on(SseTopics.FLOW_COMPLETED, () => fetchDashboardSummary());
  stopSseRefresh = () => {
    stopTodo();
    stopDone();
  };
});

onBeforeUnmount(() => {
  if (stopSseRefresh) {
    stopSseRefresh();
    stopSseRefresh = null;
  }
});
</script>

<style lang="scss" scoped>
$gap: 12px;
$pad: 10px;
%card {
  overflow: hidden;
  background: var(--el-bg-color-overlay);
  border: 1px solid var(--card-border);
  border-radius: var(--card-radius);
  box-shadow: var(--card-shadow);
}

.dash {
  display: flex;
  flex-direction: column;
  gap: $gap;
  padding: $pad;
  background: var(--page-bg);
}

.dash-header {
  &__card {
    display: flex;
    flex-direction: row;
    flex-wrap: wrap;
    gap: 18px;
    align-items: center;
    justify-content: space-between;
    min-height: 82px;
    padding: 18px 22px;
    @extend %card;
    background: linear-gradient(
      115deg,
      color-mix(in srgb, var(--el-color-primary) 6%, var(--el-bg-color-overlay)) 0%,
      var(--el-bg-color-overlay) 55%
    );
  }

  &__start {
    display: flex;
    flex: 1;
    gap: 12px;
    align-items: center;
    justify-content: flex-start;
    min-width: 240px;
    text-align: left;
  }

  &__text {
    display: flex;
    flex-direction: column;
    gap: 3px;
  }

  &__greeting {
    margin: 0;
    font-size: 18px;
    font-weight: 500;
    line-height: 1.3;
    color: var(--el-text-color-primary);
  }

  &__date {
    margin: 0;
    font-size: 12px;
    color: var(--el-text-color-secondary);
  }

  &__end {
    display: flex;
    flex-wrap: wrap;
    gap: 8px;
    align-items: center;
    justify-content: flex-end;
  }
}

.dash-avatar {
  display: flex;
  flex-shrink: 0;
  align-items: center;
  justify-content: center;
  width: 44px;
  height: 44px;
  overflow: hidden;
  color: #fff;
  background: linear-gradient(
    135deg,
    var(--el-color-primary) 0%,
    var(--sk-color-accent, var(--el-color-primary-light-3)) 100%
  );
  border-radius: 50%;
  box-shadow: 0 6px 14px color-mix(in srgb, var(--el-color-primary) 22%, transparent);
}

.quick-link {
  display: inline-flex;
  gap: 6px;
  align-items: center;
  justify-content: center;
  height: 32px;
  padding: 0 14px;
  font-size: 12px;
  font-weight: 500;
  color: var(--el-text-color-regular);
  cursor: pointer;
  background: var(--el-bg-color-overlay);
  border: 1px solid var(--el-border-color);
  border-radius: 7px;
  transition:
    color 0.15s,
    background-color 0.15s,
    border-color 0.15s,
    box-shadow 0.15s;

  &:hover {
    color: var(--el-color-primary);
    background: color-mix(in srgb, var(--el-color-primary) 6%, var(--el-bg-color-overlay));
    border-color: color-mix(in srgb, var(--el-color-primary) 28%, var(--el-border-color));
  }

  &--primary {
    color: #fff;
    background: var(--el-color-primary);
    border-color: var(--el-color-primary);
    box-shadow: 0 4px 10px color-mix(in srgb, var(--el-color-primary) 22%, transparent);

    &:hover {
      color: #fff;
      background: var(--el-color-primary-dark-2);
      border-color: var(--el-color-primary-dark-2);
      box-shadow: 0 6px 14px color-mix(in srgb, var(--el-color-primary) 28%, transparent);
    }
  }
}

.dash-stats {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: $gap;
}

.stat-card {
  display: flex;
  gap: 14px;
  align-items: center;
  min-height: 84px;
  padding: 18px;
  @extend %card;

  &--clickable {
    cursor: pointer;
    transition:
      border-color 0.16s,
      box-shadow 0.16s,
      transform 0.16s;

    &:hover {
      border-color: var(--el-color-primary-light-5);
      box-shadow: var(--card-shadow-hover);
      transform: translateY(-1px);
    }
  }

  &__icon {
    display: flex;
    flex-shrink: 0;
    align-items: center;
    justify-content: center;
    width: 44px;
    height: 44px;
    border: 1px solid transparent;
    border-radius: 11px;

    &--todo {
      color: var(--el-color-warning);
      background: color-mix(in srgb, var(--el-color-warning) 11%, var(--el-bg-color-overlay));
      border-color: color-mix(in srgb, var(--el-color-warning) 18%, transparent);
    }
    &--done {
      color: var(--el-color-success);
      background: color-mix(in srgb, var(--el-color-success) 11%, var(--el-bg-color-overlay));
      border-color: color-mix(in srgb, var(--el-color-success) 18%, transparent);
    }
    &--online {
      color: var(--el-color-primary);
      background: color-mix(in srgb, var(--el-color-primary) 11%, var(--el-bg-color-overlay));
      border-color: color-mix(in srgb, var(--el-color-primary) 18%, transparent);
    }
    &--account {
      color: var(--sk-color-accent, var(--el-color-primary));
      background: color-mix(
        in srgb,
        var(--sk-color-accent, var(--el-color-primary)) 11%,
        var(--el-bg-color-overlay)
      );
      border-color: color-mix(
        in srgb,
        var(--sk-color-accent, var(--el-color-primary)) 18%,
        transparent
      );
    }
  }

  &__body {
    display: flex;
    flex: 1;
    flex-direction: column;
    min-width: 0;
  }

  &__num {
    font-size: 24px;
    font-weight: 600;
    line-height: 1.15;
    color: var(--el-text-color-primary);
    font-variant-numeric: tabular-nums;
  }

  &__sub {
    font-size: 14px;
    font-weight: 400;
    color: var(--el-text-color-secondary);
  }

  &__label {
    margin-bottom: 3px;
    font-size: 13px;
    color: var(--el-text-color-secondary);
  }

  &__badge {
    display: inline-flex;
    flex-shrink: 0;
    gap: 5px;
    align-items: center;
    padding: 2px 8px;
    font-size: 11px;
    font-weight: 500;
    line-height: 1.4;
    border: 1px solid transparent;
    border-radius: 999px;

    &--warn {
      color: var(--el-color-warning);
      background: color-mix(in srgb, var(--el-color-warning) 9%, var(--el-bg-color-overlay));
      border-color: color-mix(in srgb, var(--el-color-warning) 18%, transparent);
    }
    &--success {
      color: var(--el-color-success);
      background: color-mix(in srgb, var(--el-color-success) 9%, var(--el-bg-color-overlay));
      border-color: color-mix(in srgb, var(--el-color-success) 18%, transparent);
    }
    &--off {
      color: var(--el-text-color-secondary);
      background: var(--el-fill-color-light);
      border-color: var(--el-border-color-lighter);
    }
  }

  &__status-dot {
    width: 6px;
    height: 6px;
    background: var(--el-color-success);
    border-radius: 50%;
    box-shadow: 0 0 0 2px color-mix(in srgb, var(--el-color-success) 25%, transparent);
  }

  &__trend {
    display: inline-flex;
    flex-shrink: 0;
    gap: 3px;
    align-items: center;
    padding: 2px 8px;
    font-size: 11px;
    font-weight: 600;
    line-height: 1.4;
    border: 1px solid transparent;
    border-radius: 999px;

    &--up {
      color: var(--el-color-success);
      background: color-mix(in srgb, var(--el-color-success) 9%, var(--el-bg-color-overlay));
      border-color: color-mix(in srgb, var(--el-color-success) 18%, transparent);
    }

    &--down {
      color: var(--el-color-danger);
      background: color-mix(in srgb, var(--el-color-danger) 8%, var(--el-bg-color-overlay));
      border-color: color-mix(in srgb, var(--el-color-danger) 16%, transparent);
    }
  }
}

.card {
  display: flex;
  flex-direction: column;
  @extend %card;

  &__head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    min-height: 48px;
    padding: 13px 18px;
    border-bottom: 1px solid var(--card-border);
  }

  &__head-left {
    display: flex;
    align-items: center;
  }

  &__title {
    margin: 0;
    font-size: 14px;
    font-weight: 600;
    color: var(--el-text-color-primary);
  }

  &__body {
    padding: 16px 18px 18px;

    &--chart {
      padding: 14px 18px 16px;
    }

    &--scroll {
      flex: 1;
      padding: 0;
      overflow-y: auto;
    }
  }
}

.ml-8 {
  margin-left: 8px;
}

.dash-chart {
  display: grid;
  grid-template-columns: minmax(0, 1.5fr) minmax(0, 1fr);
  gap: $gap;
}

.personal-summary-grid {
  display: grid;
  grid-template-columns: repeat(2, 1fr);
  gap: 12px;
  padding: 16px 0;
}

.personal-metric {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 20px;
  cursor: pointer;
  background: var(--el-fill-color-extra-light);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
  transition: border-color 0.15s;

  &:hover {
    border-color: var(--el-color-primary-light-5);
  }

  &__label {
    font-size: 13px;
    color: var(--el-text-color-secondary);
  }

  &__value {
    font-size: 28px;
    font-weight: 600;
    color: var(--el-text-color-primary);
  }
}

.overview-card {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.overview-summary {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 10px;

  &__item {
    display: flex;
    flex-direction: column;
    gap: 4px;
    padding: 12px;
    background: var(--surface-subtle, var(--el-fill-color-extra-light));
    border: 1px solid var(--el-border-color-lighter);
    border-radius: 8px;

    &.is-alert {
      background: color-mix(in srgb, var(--el-color-warning) 6%, var(--el-bg-color-overlay));
      border-color: color-mix(in srgb, var(--el-color-warning) 24%, transparent);

      .overview-summary__value {
        color: var(--el-color-warning);
      }
    }
  }

  &__label {
    font-size: 12px;
    color: var(--el-text-color-secondary);
  }

  &__value {
    font-size: 20px;
    font-weight: 600;
    color: var(--el-text-color-primary);
    font-variant-numeric: tabular-nums;
  }
}

.overview-bars {
  display: flex;
  flex-direction: column;
  gap: 12px;

  &__item {
    display: flex;
    flex-direction: column;
    gap: 6px;
  }

  &__meta {
    display: flex;
    align-items: center;
    justify-content: space-between;
    font-size: 12px;
  }

  &__label {
    display: inline-flex;
    gap: 6px;
    align-items: center;
    color: var(--el-text-color-regular);
  }

  &__dot {
    width: 6px;
    height: 6px;
    background: var(--overview-color, var(--el-color-primary));
    border-radius: 50%;
  }

  &__value {
    font-weight: 500;
    color: var(--el-text-color-secondary);
    font-variant-numeric: tabular-nums;
  }

  &__track {
    position: relative;
    display: block;
    width: 100%;
    height: 6px;
    overflow: hidden;
    background: var(--el-fill-color-light);
    border-radius: 999px;
  }

  &__bar {
    position: absolute;
    inset: 0 auto 0 0;
    width: var(--overview-percent, 0%);
    background: var(--overview-color, var(--el-color-primary));
    border-radius: inherit;
    transition: width 0.35s ease;
  }
}

.dash-bottom {
  display: grid;
  grid-template-columns: minmax(0, 1.25fr) minmax(0, 1fr);
  gap: $gap;
}

.todo-row {
  display: flex;
  gap: 10px;
  align-items: center;
  padding: 11px 6px;
  border-bottom: 1px solid var(--el-border-color-lighter);
  transition: background-color 0.15s;

  &:last-child {
    border-bottom: none;
  }

  &--clickable {
    cursor: pointer;
    border-radius: 6px;

    &:hover {
      background: var(--el-fill-color-light);
    }
  }

  &__icon--pending {
    flex-shrink: 0;
    color: var(--el-color-warning);
  }

  &__main {
    display: flex;
    flex: 1;
    gap: 8px;
    align-items: baseline;
    min-width: 0;
  }

  &__title {
    overflow: hidden;
    font-size: 13px;
    font-weight: 500;
    color: var(--el-text-color-primary);
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  &__sub {
    flex-shrink: 0;
    font-size: 12px;
    color: var(--el-text-color-secondary);
  }

  &__tag {
    flex-shrink: 0;
  }

  &__time {
    flex-shrink: 0;
    font-size: 12px;
    color: var(--el-text-color-secondary);
    white-space: nowrap;
  }
}

.feed {
  padding: 4px 18px;

  &__item {
    display: flex;
    gap: 10px;
    align-items: center;
    padding: 11px 4px;
    border-bottom: 1px solid var(--el-border-color-lighter);

    &:last-child {
      border-bottom: none;
    }

    &--clickable {
      cursor: pointer;
      border-radius: 6px;

      &:hover {
        background: var(--el-fill-color-light);
      }
    }
  }

  &__dot {
    flex-shrink: 0;
    width: 6px;
    height: 6px;
    background: var(--el-color-primary);
    border-radius: 50%;
  }

  &__text {
    flex: 1;
    min-width: 0;
    overflow: hidden;
    font-size: 13px;
    color: var(--el-text-color-regular);
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  &__time {
    flex-shrink: 0;
    font-size: 12px;
    color: var(--el-text-color-secondary);
    white-space: nowrap;
  }
}

@media (max-width: 1200px) {
  .dash-stats {
    grid-template-columns: repeat(2, 1fr);
  }

  .dash-chart,
  .dash-bottom {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 768px) {
  .dash-header__end {
    justify-content: flex-start;
  }
}

@media (max-width: 640px) {
  .dash-stats {
    grid-template-columns: 1fr;
  }
}
</style>
