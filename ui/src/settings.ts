/**
 * 应用配置
 */

import {
  LayoutMode,
  ComponentSize,
  SidebarColor,
  ThemeMode,
  LanguageEnum,
  TagsViewStyle,
} from "@/enums";

const env = import.meta.env;
const { pkg } = __APP_INFO__;
const prefersDark = window.matchMedia("(prefers-color-scheme: dark)").matches;

export const themeColorNames = ["primary", "success", "warning", "danger", "info"] as const;

export type ThemeColorName = (typeof themeColorNames)[number];

export type ThemeColorMap = Record<ThemeColorName, string>;

export interface ThemePalettePreset {
  id: string;
  name: string;
  description: string;
  /** 与主色同族或互补的协调辅色（用于图表第二序列、次级强调与 KPI 分层） */
  accent: string;
  colors: ThemeColorMap;
}

export const themePalettePresets = [
  {
    id: "indigo",
    name: "枢流深蓝",
    description: "与登录页及 Logo 同源，沉稳克制，适合企业级工作流与审计中后台",
    accent: "#0284C7",
    colors: {
      primary: "#1E4B8F",
      success: "#0F9D7A",
      warning: "#D97706",
      danger: "#DC2626",
      info: "#64748B",
    },
  },
  {
    id: "arco",
    name: "深海藏青",
    description: "深海藏青主色，冷峻庄重，适合政企审批系统",
    accent: "#0EA5E9",
    colors: {
      primary: "#1E3A8A",
      success: "#0F9D7A",
      warning: "#D97706",
      danger: "#DC2626",
      info: "#64748B",
    },
  },
  {
    id: "ant-design",
    name: "商务钴蓝",
    description: "规范稳重，适合标准业务系统",
    accent: "#6366F1",
    colors: {
      primary: "#1677FF",
      success: "#10B981",
      warning: "#F59E0B",
      danger: "#EF4444",
      info: "#64748B",
    },
  },
  {
    id: "element-plus",
    name: "晴空蓝",
    description: "贴近组件默认色识别",
    accent: "#06B6D4",
    colors: {
      primary: "#409EFF",
      success: "#10B981",
      warning: "#E6A23C",
      danger: "#F56C6C",
      info: "#64748B",
    },
  },
  {
    id: "teal",
    name: "青绿",
    description: "青绿主色，清爽专业",
    accent: "#0284C7",
    colors: {
      primary: "#009688",
      success: "#059669",
      warning: "#D97706",
      danger: "#E11D48",
      info: "#64748B",
    },
  },
] as const satisfies readonly ThemePalettePreset[];

export const defaultThemePalette = themePalettePresets[0];

export const appConfig = {
  name: pkg.name as string,
  version: pkg.version as string,
  title: (env.VITE_APP_TITLE as string) || pkg.name,

  // 功能开关
  tenantEnabled: env.VITE_APP_TENANT_ENABLED === "true",
} as const;

export const defaults = {
  theme: prefersDark ? ThemeMode.DARK : ThemeMode.LIGHT,
  themePalette: defaultThemePalette.id,
  themeColors: { ...defaultThemePalette.colors },
  sidebarColorScheme: SidebarColor.MINIMAL_WHITE,
  layout: LayoutMode.LEFT,
  size: ComponentSize.DEFAULT,
  language: LanguageEnum.ZH_CN,
  showTagsView: true,
  tagsViewStyle: TagsViewStyle.CARD,
  showAppLogo: true,
  showWatermark: false,
  pageSwitchingAnimation: "fade-slide",
  showSettings: true,
  watermarkContent: "SK-FlowBoot",
} as const;
