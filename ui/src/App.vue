<template>
  <el-config-provider :locale="locale" :size="size">
    <el-watermark
      :font="{ color: fontColor }"
      :content="showWatermark ? watermarkContent : ''"
      :z-index="9999"
      class="wh-full"
    >
      <router-view />
    </el-watermark>
  </el-config-provider>
</template>

<script setup lang="ts">
import { useAppStore, useSettingsStore, useUserStore } from "@/stores";
import { ThemeMode, ComponentSize } from "@/enums";
import { useFlowNotification } from "@/composables/workflow/useFlowNotification";

const appStore = useAppStore();
const settingsStore = useSettingsStore();
const userStore = useUserStore();

// 全局订阅流程 SSE 通知（流程终态 + 新待办到达弹窗）
useFlowNotification();

const locale = computed(() => appStore.locale);
const size = computed(() => appStore.size as ComponentSize);

// 「大/中/小」档位同步到根节点类名，驱动全局字号变量（element-plus-overrides.scss）
const SIZE_CLASS_MAP: Record<string, string> = {
  large: "app-size-large",
  default: "app-size-default",
  small: "app-size-small",
};
watch(
  () => appStore.size,
  (val) => {
    const rootCls = document.documentElement.classList;
    rootCls.remove("app-size-large", "app-size-default", "app-size-small");
    rootCls.add(SIZE_CLASS_MAP[val] || "app-size-default");
  },
  { immediate: true }
);
const showWatermark = computed(() => settingsStore.showWatermark);
const watermarkContent = computed(() => {
  const raw = settingsStore.watermarkContent || "SK-FlowBoot";
  const username = userStore.userInfo?.username || "";
  const nickname = userStore.userInfo?.nickname || "";
  const resolved = raw
    .replaceAll("{username}", username)
    .replaceAll("{nickname}", nickname)
    .replace(/\s+/g, " ")
    .trim();
  return resolved || "SK-FlowBoot";
});

onMounted(() => {
  void settingsStore.loadSystemWatermarkConfig();
});

// 明亮/暗黑主题水印字体颜色适配
const fontColor = computed(() => {
  return settingsStore.resolvedTheme === ThemeMode.DARK
    ? "rgba(255, 255, 255, .15)"
    : "rgba(0, 0, 0, .15)";
});
</script>
