import { SidebarColor, ThemeMode } from "@/enums";
import type { LayoutMode, TagsViewStyle } from "@/enums";
import {
  applyTheme,
  generateThemeColors,
  resolveThemeMode,
  toggleDarkMode,
  toggleSidebarColor,
  watchSystemTheme,
} from "@/utils/theme";
import { STORAGE_KEYS } from "@/constants";
import { defaults, themePalettePresets } from "@/settings";
import type { ThemeColorMap, ThemeColorName } from "@/settings";
import ConfigAPI from "@/api/system/config";

const CUSTOM_THEME_PALETTE = "custom";
const HEX_COLOR_RE = /^#[0-9a-f]{6}$/i;

export const useSettingsStore = defineStore("setting", () => {
  // 界面显示
  const settingsVisible = ref(false);
  const showTagsView = useStorage(STORAGE_KEYS.SHOW_TAGS_VIEW, defaults.showTagsView);
  const tagsViewStyle = useStorage<TagsViewStyle>(
    STORAGE_KEYS.TAGS_VIEW_STYLE,
    defaults.tagsViewStyle
  );
  const showAppLogo = useStorage(STORAGE_KEYS.SHOW_APP_LOGO, defaults.showAppLogo);
  const showWatermark = useStorage(STORAGE_KEYS.SHOW_WATERMARK, defaults.showWatermark);
  const watermarkContent = ref<string>(defaults.watermarkContent);
  const pageSwitchingAnimation = useStorage(
    STORAGE_KEYS.PAGE_SWITCHING_ANIMATION,
    defaults.pageSwitchingAnimation
  );

  // 布局
  const layout = useStorage<LayoutMode>(STORAGE_KEYS.LAYOUT, defaults.layout as LayoutMode);
  const sidebarColorScheme = useStorage(
    STORAGE_KEYS.SIDEBAR_COLOR_SCHEME,
    defaults.sidebarColorScheme
  );

  // 主题
  const theme = useStorage<ThemeMode>(STORAGE_KEYS.THEME, defaults.theme);
  const themePalette = useStorage<string>(STORAGE_KEYS.THEME_PALETTE, defaults.themePalette);
  const themeColors = useStorage<ThemeColorMap>(STORAGE_KEYS.THEME_COLORS, {
    ...defaults.themeColors,
  });

  // 一次性迁移：默认色板升级为与登录页及 Logo 同源的枢流深蓝（#1E4B8F + 协调湖蓝辅色）。
  // 仅首次迁移旧默认（teal / arco / 旧版 indigo #3B3F9C），不影响用户自定义或其他预设。
  const PALETTE_MIGRATION_V2_KEY = "sk-theme-palette-migrated-deepblue-v2";
  if (localStorage.getItem(PALETTE_MIGRATION_V2_KEY) !== "1") {
    const isOldDefaultIndigo =
      themePalette.value === "indigo" &&
      themeColors.value.primary?.toUpperCase() === "#3B3F9C";
    if (themePalette.value === "teal" || themePalette.value === "arco" || isOldDefaultIndigo) {
      themePalette.value = defaults.themePalette;
      themeColors.value = { ...defaults.themeColors };
    }
    localStorage.setItem(PALETTE_MIGRATION_V2_KEY, "1");
  }

  const activeThemePalette = computed(
    () => themePalettePresets.find((item) => item.id === themePalette.value) || null
  );

  const resolvedTheme = ref<ThemeMode>(resolveThemeMode(theme.value));

  // 特殊模式
  const grayMode = useStorage(STORAGE_KEYS.GRAY_MODE, false);
  const colorWeak = useStorage(STORAGE_KEYS.COLOR_WEAK, false);

  // 主题变化监听
  let stopWatchingSystemTheme: (() => void) | undefined;

  watch(
    theme,
    (value) => {
      stopWatchingSystemTheme?.();
      resolvedTheme.value = resolveThemeMode(value);

      if (value === ThemeMode.AUTO) {
        stopWatchingSystemTheme = watchSystemTheme((systemTheme) => {
          resolvedTheme.value = systemTheme;
        });
      } else {
        stopWatchingSystemTheme = undefined;
      }
    },
    { immediate: true }
  );

  watch(
    [resolvedTheme, themeColors, themePalette],
    ([t, colors, paletteId]) => {
      toggleDarkMode(t === ThemeMode.DARK);
      const preset = themePalettePresets.find((item) => item.id === paletteId);
      applyTheme(generateThemeColors(colors, t, preset?.accent));
    },
    { immediate: true, deep: true }
  );

  watch(sidebarColorScheme, (v) => toggleSidebarColor(v === SidebarColor.CLASSIC_BLUE), {
    immediate: true,
  });

  // 灰色模式监听
  watch(
    grayMode,
    (v) => {
      document.documentElement.style.filter = v ? "grayscale(100%)" : "";
    },
    { immediate: true }
  );

  // 色弱模式监听
  watch(
    colorWeak,
    (v) => {
      document.documentElement.classList.toggle("color-weak", v);
    },
    { immediate: true }
  );

  function applyThemePalette(id: string) {
    const preset = themePalettePresets.find((item) => item.id === id);
    if (!preset) return;

    themePalette.value = preset.id;
    themeColors.value = { ...preset.colors };
  }

  function updateThemeColor(name: ThemeColorName, color: string) {
    if (!HEX_COLOR_RE.test(color)) return;

    themePalette.value = CUSTOM_THEME_PALETTE;
    themeColors.value = {
      ...themeColors.value,
      [name]: color,
    };
  }

  function resetSettings() {
    showTagsView.value = defaults.showTagsView;
    tagsViewStyle.value = defaults.tagsViewStyle;
    showAppLogo.value = defaults.showAppLogo;
    showWatermark.value = defaults.showWatermark;
    watermarkContent.value = defaults.watermarkContent;
    pageSwitchingAnimation.value = defaults.pageSwitchingAnimation;
    grayMode.value = false;
    colorWeak.value = false;
    sidebarColorScheme.value = defaults.sidebarColorScheme;
    layout.value = defaults.layout as LayoutMode;
    themePalette.value = defaults.themePalette;
    themeColors.value = { ...defaults.themeColors };
    theme.value = defaults.theme;
  }

  /** 从后端系统配置（sys_config）同步水印开关与文案 */
  async function loadSystemWatermarkConfig(): Promise<void> {
    try {
      const cfg = await ConfigAPI.getPublicConfigs();
      if (!cfg) return;
      const enabledRaw = cfg["sys.watermark.enabled"];
      if (enabledRaw !== undefined && enabledRaw !== null) {
        const normalized = String(enabledRaw).trim().toLowerCase();
        showWatermark.value =
          normalized === "true" || normalized === "1" || normalized === "yes" || normalized === "on";
      }
      const contentRaw = cfg["sys.watermark.content"];
      if (typeof contentRaw === "string" && contentRaw.trim()) {
        watermarkContent.value = contentRaw.trim();
      } else {
        watermarkContent.value = defaults.watermarkContent;
      }
    } catch {
      // 静默兜底，保留当前默认水印状态
    }
  }

  return {
    settingsVisible,
    showTagsView,
    tagsViewStyle,
    showAppLogo,
    showWatermark,
    watermarkContent,
    pageSwitchingAnimation,
    grayMode,
    colorWeak,
    sidebarColorScheme,
    layout,
    themePalette,
    themeColors,
    theme,
    resolvedTheme,
    activeThemePalette,
    applyThemePalette,
    updateThemeColor,
    loadSystemWatermarkConfig,
    resetSettings,
  };
});
