import { ThemeMode } from "@/enums";
import { themeColorNames } from "@/settings";
import type { ThemeColorMap, ThemeColorName } from "@/settings";

const SYSTEM_DARK_MEDIA = "(prefers-color-scheme: dark)";

function hexToRgb(hex: string): [number, number, number] {
  const bigint = parseInt(hex.slice(1), 16);
  return [(bigint >> 16) & 255, (bigint >> 8) & 255, bigint & 255];
}

function rgbToHex(r: number, g: number, b: number): string {
  return `#${((1 << 24) + (r << 16) + (g << 8) + b).toString(16).slice(1)}`;
}

/**
 * 加深颜色值
 * @param {String} color 颜色值字符串
 * @param {Number} level 加深的程度，限0-1之间
 * @returns {String} 返回处理后的颜色值
 */
export function getDarkColor(color: string, level: number): string {
  const rgb = hexToRgb(color);
  for (let i = 0; i < 3; i++) rgb[i] = Math.round(20.5 * level + rgb[i] * (1 - level));
  return rgbToHex(rgb[0], rgb[1], rgb[2]);
}

/**
 * 变浅颜色值
 * @param {String} color 颜色值字符串
 * @param {Number} level 变浅的程度，限0-1之间
 * @returns {String} 返回处理后的颜色值
 */
export const getLightColor = (color: string, level: number): string => {
  const rgb = hexToRgb(color);
  for (let i = 0; i < 3; i++) rgb[i] = Math.round(255 * level + rgb[i] * (1 - level));
  return rgbToHex(rgb[0], rgb[1], rgb[2]);
};

function rgbToHsl(r: number, g: number, b: number): [number, number, number] {
  const rn = r / 255;
  const gn = g / 255;
  const bn = b / 255;
  const max = Math.max(rn, gn, bn);
  const min = Math.min(rn, gn, bn);
  const l = (max + min) / 2;
  if (max === min) return [0, 0, l];
  const d = max - min;
  const s = l > 0.5 ? d / (2 - max - min) : d / (max + min);
  let h = 0;
  if (max === rn) h = (gn - bn) / d + (gn < bn ? 6 : 0);
  else if (max === gn) h = (bn - rn) / d + 2;
  else h = (rn - gn) / d + 4;
  return [h * 60, s, l];
}

function hslToRgb(h: number, s: number, l: number): [number, number, number] {
  const hn = ((h % 360) + 360) % 360;
  if (s === 0) {
    const v = Math.round(l * 255);
    return [v, v, v];
  }
  const c = (1 - Math.abs(2 * l - 1)) * s;
  const x = c * (1 - Math.abs(((hn / 60) % 2) - 1));
  const m = l - c / 2;
  let r1 = 0,
    g1 = 0,
    b1 = 0;
  if (hn < 60) [r1, g1, b1] = [c, x, 0];
  else if (hn < 120) [r1, g1, b1] = [x, c, 0];
  else if (hn < 180) [r1, g1, b1] = [0, c, x];
  else if (hn < 240) [r1, g1, b1] = [0, x, c];
  else if (hn < 300) [r1, g1, b1] = [x, 0, c];
  else [r1, g1, b1] = [c, 0, x];
  return [Math.round((r1 + m) * 255), Math.round((g1 + m) * 255), Math.round((b1 + m) * 255)];
}

/**
 * 基于主色自动推导协调辅色（色相偏移 -24°，兼顾明度与饱和度平衡），
 * 用于自定义配色场景下保证第二曲线/辅色层次和谐。
 */
export function deriveAccentColor(primaryHex: string): string {
  const [r, g, b] = hexToRgb(primaryHex);
  const [h, s, l] = rgbToHsl(r, g, b);
  const nextS = Math.min(0.88, Math.max(0.45, s * 1.05));
  const nextL = Math.min(0.54, Math.max(0.38, l + 0.08));
  const [nr, ng, nb] = hslToRgb(h - 24, nextS, nextL);
  return rgbToHex(nr, ng, nb);
}

/**
 * Element Plus 运行时需要 base、light-1..9 和 dark-2。
 * 同时生成 --sk-color-accent* 与 --sk-chart-1..4 语义色阶供全站图表与分层视觉使用。
 */
export function generateThemeColors(
  palette: ThemeColorMap,
  theme: ThemeMode,
  accentHex?: string
) {
  const resolvedTheme = resolveThemeMode(theme);
  const colors: Record<string, string> = {};

  themeColorNames.forEach((name: ThemeColorName) => {
    const base = palette[name];
    colors[`--el-color-${name}`] = base;

    for (let i = 1; i <= 9; i++) {
      colors[`--el-color-${name}-light-${i}`] =
        resolvedTheme === ThemeMode.LIGHT
          ? `${getLightColor(base, i / 10)}`
          : `${getDarkColor(base, i / 10)}`;
    }
    colors[`--el-color-${name}-dark-2`] =
      resolvedTheme === ThemeMode.LIGHT
        ? `${getDarkColor(base, 0.2)}`
        : `${getDarkColor(base, 0.3)}`;
  });

  const accent = accentHex || deriveAccentColor(palette.primary);
  colors["--sk-color-accent"] = accent;
  colors["--sk-color-accent-light-7"] =
    resolvedTheme === ThemeMode.LIGHT ? getLightColor(accent, 0.7) : getDarkColor(accent, 0.7);
  colors["--sk-color-accent-light-9"] =
    resolvedTheme === ThemeMode.LIGHT ? getLightColor(accent, 0.9) : getDarkColor(accent, 0.85);

  colors["--sk-chart-1"] = palette.primary;
  colors["--sk-chart-2"] = accent;
  colors["--sk-chart-3"] = palette.success;
  colors["--sk-chart-4"] = palette.warning;

  return colors;
}

export function getSystemTheme() {
  return window.matchMedia(SYSTEM_DARK_MEDIA).matches ? ThemeMode.DARK : ThemeMode.LIGHT;
}

export function resolveThemeMode(theme: ThemeMode) {
  return theme === ThemeMode.AUTO ? getSystemTheme() : theme;
}

export function watchSystemTheme(callback: (theme: ThemeMode) => void) {
  const mediaQuery = window.matchMedia(SYSTEM_DARK_MEDIA);
  const handler = () => callback(mediaQuery.matches ? ThemeMode.DARK : ThemeMode.LIGHT);

  mediaQuery.addEventListener("change", handler);

  return () => {
    mediaQuery.removeEventListener("change", handler);
  };
}

export function applyTheme(colors: Record<string, string>) {
  const el = document.documentElement;

  Object.entries(colors).forEach(([key, value]) => {
    const varName = key.startsWith("--") ? key : `--el-color-${key}`;
    el.style.setProperty(varName, value);
  });

  requestAnimationFrame(() => {
    // 给依赖 CSS 变量的组件一次明确的样式刷新信号。
    el.style.setProperty("--theme-update-trigger", Date.now().toString());
  });
}

/**
 * 切换暗黑模式
 *
 * @param isDark 是否启用暗黑模式
 */
export function toggleDarkMode(isDark: boolean) {
  if (isDark) {
    document.documentElement.classList.add(ThemeMode.DARK);
  } else {
    document.documentElement.classList.remove(ThemeMode.DARK);
  }
}

/**
 * 切换浅色主题下的侧边栏颜色方案
 *
 * @param isBlue 布尔值，表示是否开启深蓝色侧边栏颜色方案
 */
export function toggleSidebarColor(isBlueSidebar: boolean) {
  if (isBlueSidebar) {
    document.documentElement.classList.add("sidebar-color-blue");
  } else {
    document.documentElement.classList.remove("sidebar-color-blue");
  }
}
