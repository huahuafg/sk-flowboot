<template>
  <div v-loading="loading" class="flow-chart-viewer">
    <!-- 顶部工具栏与图例 -->
    <div class="chart-toolbar">
      <div class="chart-legend">
        <span class="legend-item">
          <span class="legend-dot legend-dot--done" />
          已走过步骤
        </span>
        <span class="legend-item">
          <span class="legend-dot legend-dot--current" />
          当前所在步骤
        </span>
        <span class="legend-item">
          <span class="legend-dot legend-dot--pending" />
          未走步骤
        </span>
        <span class="legend-tip">（鼠标悬停节点可查看完整处理人、审批意见与处理时间）</span>
      </div>
      <div class="chart-controls">
        <el-button-group size="small">
          <el-button @click="zoomBy(-0.15)">缩小</el-button>
          <el-button @click="fitToView">自适应</el-button>
          <el-button @click="zoomBy(0.15)">放大</el-button>
          <el-button @click="loadChart">刷新</el-button>
        </el-button-group>
        <span class="zoom-label">{{ Math.round(scale * 100) }}%</span>
      </div>
    </div>

    <!-- 画布容器：HTML 节点卡片层 + SVG 连线层，彻底杜绝 SVG 缩放字体失真与文字溢出重叠 -->
    <div
      ref="canvasWrapRef"
      class="chart-canvas-wrap"
      :class="{ 'is-dragging': dragging }"
      @mousedown="onPointerDown"
      @mousemove="onPointerMove"
      @mouseup="onPointerUp"
      @mouseleave="onCanvasLeave"
      @wheel.prevent="onWheel"
    >
      <div
        v-if="renderNodes.length > 0"
        class="chart-stage"
        :style="stageStyle"
      >
        <!-- 底层 SVG：仅绘制连线与箭头（无 SVG text，不触发浏览器最小字号放大 bug） -->
        <svg
          class="edges-svg"
          :width="stageWidth"
          :height="stageHeight"
          :viewBox="`0 0 ${stageWidth} ${stageHeight}`"
        >
          <defs>
            <marker
              id="wf-arrow-done"
              viewBox="0 0 10 10"
              refX="8"
              refY="5"
              markerWidth="6"
              markerHeight="6"
              orient="auto-start-reverse"
            >
              <path d="M 0 1.5 L 9 5 L 0 8.5 z" fill="#10b981" />
            </marker>
            <marker
              id="wf-arrow-pending"
              viewBox="0 0 10 10"
              refX="8"
              refY="5"
              markerWidth="6"
              markerHeight="6"
              orient="auto-start-reverse"
            >
              <path d="M 0 1.5 L 9 5 L 0 8.5 z" fill="#94a3b8" />
            </marker>
          </defs>

          <path
            v-for="(edge, idx) in renderEdges"
            :key="`edge-${edge.source}-${edge.target}-${idx}`"
            :d="edge.pathD"
            fill="none"
            :stroke="edge.runtimeStatus === 'DONE' ? '#10b981' : '#94a3b8'"
            :stroke-width="edge.runtimeStatus === 'DONE' ? 2.2 : 1.5"
            :stroke-dasharray="edge.runtimeStatus === 'DONE' ? undefined : '5,4'"
            :marker-end="edge.runtimeStatus === 'DONE' ? 'url(#wf-arrow-done)' : 'url(#wf-arrow-pending)'"
          />
        </svg>

        <!-- 连线文字标签层（HTML 小胶囊，精确定位不重叠） -->
        <div
          v-for="(edge, idx) in labeledEdges"
          :key="`label-${edge.source}-${edge.target}-${idx}`"
          class="edge-label-pill"
          :class="`edge-label-pill--${edge.runtimeStatus.toLowerCase()}`"
          :style="{
            left: `${edge.labelX}px`,
            top: `${edge.labelY}px`,
          }"
        >
          {{ edge.skipName }}
        </div>

        <!-- 顶层 HTML 节点层：节点主信息正常显示，操作/处理人作为小号辅助信息并自动省略 -->
        <div
          v-for="node in renderNodes"
          :key="node.nodeCode"
          class="node-anchor"
          :style="{ left: `${node.x}px`, top: `${node.y}px` }"
          @mouseenter="(e) => onNodeEnter(node, e)"
          @mousemove="(e) => onNodeMove(node, e)"
          @mouseleave="onNodeLeave"
        >
          <!-- 开始 / 结束节点 -->
          <div
            v-if="node.nodeType === 0 || node.nodeType === 2"
            class="node-circle"
            :class="`is-${node.runtimeStatus.toLowerCase()}`"
          >
            <div class="node-circle__title">{{ node.nodeName || (node.nodeType === 0 ? "开始" : "结束") }}</div>
            <div class="node-circle__sub">{{ node.statusLabel }}</div>
            <div
              v-if="node.nodeType === 0 && node.handlers.length > 0"
              class="node-circle__caption"
            >
              {{ formatAuxiliaryText(node) }}
            </div>
          </div>

          <!-- 网关节点 (3=互斥, 4=并行, 5=包容) -->
          <div
            v-else-if="node.nodeType === 3 || node.nodeType === 4 || node.nodeType === 5"
            class="node-gateway"
            :class="`is-${node.runtimeStatus.toLowerCase()}`"
          >
            <div class="node-gateway__diamond">
              <span class="node-gateway__symbol">
                {{ node.nodeType === 4 ? "+" : node.nodeType === 5 ? "○" : "×" }}
              </span>
            </div>
            <div v-if="node.nodeName" class="node-gateway__label">
              {{ node.nodeName }}
            </div>
          </div>

          <!-- 审批 / 业务节点卡片 -->
          <div
            v-else
            class="node-card"
            :class="`is-${node.runtimeStatus.toLowerCase()}`"
            :style="{ width: `${CARD_W}px`, height: `${CARD_H}px` }"
          >
            <div class="node-card__bar" />
            <div class="node-card__body">
              <div class="node-card__head">
                <span class="node-card__title">{{ node.nodeName || node.nodeCode }}</span>
                <span class="node-card__badge">{{ shortStatusLabel(node) }}</span>
              </div>
              <div class="node-card__aux">
                {{ formatAuxiliaryText(node) }}
              </div>
            </div>
          </div>
        </div>
      </div>

      <el-empty v-else-if="!loading" description="暂无流程图数据" :image-size="72" />

      <!-- 悬浮完整信息 Tooltip -->
      <transition name="fade">
        <div
          v-if="hoveredNode"
          class="node-tooltip"
          :style="tooltipStyle"
        >
          <div class="node-tooltip__head">
            <span class="node-tooltip__title">{{ hoveredNode.nodeName || hoveredNode.nodeCode }}</span>
            <el-tag size="small" :type="statusTagType(hoveredNode.runtimeStatus)" effect="light">
              {{ hoveredNode.statusLabel }}
            </el-tag>
          </div>

          <div v-if="hoveredNode.handlers.length > 0" class="node-tooltip__row">
            <span class="node-tooltip__label">
              {{ hoveredNode.nodeType === 0 ? "发起人" : "处理人" }}：
            </span>
            <span class="node-tooltip__val">{{ hoveredNode.handlers.join("、") }}</span>
          </div>

          <div v-if="hoveredNode.records.length > 0" class="node-tooltip__records">
            <div class="node-tooltip__section-title">操作记录</div>
            <div
              v-for="(rec, idx) in hoveredNode.records"
              :key="rec.id || idx"
              class="node-tooltip__record"
            >
              <div class="node-tooltip__record-head">
                <span class="record-approver">{{ rec.approverName || "-" }}</span>
                <el-tag size="small" :type="recordTagType(rec)" effect="plain">
                  {{ rec.statusLabel }}
                </el-tag>
                <span class="record-time">{{ fmtTime(rec.time) }}</span>
              </div>
              <div v-if="rec.message" class="node-tooltip__record-msg">
                意见：{{ rec.message }}
              </div>
            </div>
          </div>

          <div v-else-if="hoveredNode.runtimeStatus === 'PENDING'" class="node-tooltip__empty">
            该步骤尚未到达，等待前置环节流转
          </div>
          <div v-else-if="hoveredNode.runtimeStatus === 'CURRENT'" class="node-tooltip__empty">
            正在等待当前处理人办理
          </div>
        </div>
      </transition>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onMounted, ref, watch } from "vue";
import { getInstanceChart } from "@/api/workflow";

interface ChartRecord {
  id?: string;
  approverName?: string;
  statusLabel?: string;
  flowStatus?: string;
  skipType?: string;
  message?: string;
  time?: any;
}

interface ChartNodeItem {
  nodeCode: string;
  nodeName: string;
  nodeType: number;
  coordinate?: string;
  runtimeStatus: "DONE" | "CURRENT" | "PENDING";
  statusLabel: string;
  handlers: string[];
  records: ChartRecord[];
  x: number;
  y: number;
}

interface ChartEdgeItem {
  source: string;
  target: string;
  skipName?: string;
  skipType?: string;
  coordinate?: string;
  runtimeStatus: "DONE" | "PENDING";
  pathD: string;
  labelX: number;
  labelY: number;
}

const props = defineProps<{
  instanceId: string;
  active?: boolean;
}>();

const CARD_W = 192;
const CARD_H = 74;
const COORD_SCALE_X = 1.75;
const COORD_SCALE_Y = 1.55;

const loading = ref(false);
const loaded = ref(false);
const renderNodes = ref<ChartNodeItem[]>([]);
const renderEdges = ref<ChartEdgeItem[]>([]);
const stageWidth = ref(1200);
const stageHeight = ref(600);

const canvasWrapRef = ref<HTMLElement | null>(null);
const scale = ref(1);
const panX = ref(40);
const panY = ref(40);
const dragging = ref(false);
let dragStartX = 0;
let dragStartY = 0;
let dragOriginPanX = 0;
let dragOriginPanY = 0;

const hoveredNode = ref<ChartNodeItem | null>(null);
const tooltipPos = ref({ x: 0, y: 0 });

const labeledEdges = computed(() =>
  renderEdges.value.filter((e) => e.skipName && e.skipName.trim().length > 0)
);

const stageStyle = computed(() => ({
  width: `${stageWidth.value}px`,
  height: `${stageHeight.value}px`,
  transform: `translate(${panX.value}px, ${panY.value}px) scale(${scale.value})`,
}));

const tooltipStyle = computed(() => {
  const wrap = canvasWrapRef.value;
  const maxW = wrap ? wrap.clientWidth : 800;
  const maxH = wrap ? wrap.clientHeight : 500;
  const tipW = 340;
  const tipH = 240;
  let left = tooltipPos.value.x + 16;
  let top = tooltipPos.value.y + 14;
  if (left + tipW > maxW - 12) {
    left = Math.max(12, tooltipPos.value.x - tipW - 16);
  }
  if (top + tipH > maxH - 12) {
    top = Math.max(12, maxH - tipH - 12);
  }
  return {
    left: `${left}px`,
    top: `${top}px`,
  };
});

function parseNodeCoord(coord?: string): { x: number; y: number } | null {
  if (!coord) return null;
  const first = coord.split("|")[0];
  const parts = first.split(",");
  if (parts.length < 2) return null;
  const x = Number(parts[0]);
  const y = Number(parts[1]);
  if (!Number.isFinite(x) || !Number.isFinite(y)) return null;
  return { x, y };
}

function parseEdgePoints(coord?: string): { x: number; y: number }[] {
  if (!coord) return [];
  const first = coord.split("|")[0];
  const pts: { x: number; y: number }[] = [];
  for (const seg of first.split(";")) {
    const [xs, ys] = seg.split(",");
    const x = Number(xs);
    const y = Number(ys);
    if (Number.isFinite(x) && Number.isFinite(y)) {
      pts.push({ x, y });
    }
  }
  return pts;
}

function getNodeHalfSize(nodeType: number): { hw: number; hh: number } {
  if (nodeType === 0 || nodeType === 2) {
    return { hw: 34, hh: 34 };
  }
  if (nodeType === 3 || nodeType === 4 || nodeType === 5) {
    return { hw: 28, hh: 28 };
  }
  return { hw: CARD_W / 2 + 4, hh: CARD_H / 2 + 4 };
}

function clipLineToBorder(
  src: { x: number; y: number; nodeType: number },
  dst: { x: number; y: number; nodeType: number }
) {
  const dx = dst.x - src.x;
  const dy = dst.y - src.y;
  const dist = Math.hypot(dx, dy) || 1;
  const ux = dx / dist;
  const uy = dy / dist;

  const sHalf = getNodeHalfSize(src.nodeType);
  const dHalf = getNodeHalfSize(dst.nodeType);

  const sScale = Math.min(
    Math.abs(ux) > 0.001 ? sHalf.hw / Math.abs(ux) : 1e6,
    Math.abs(uy) > 0.001 ? sHalf.hh / Math.abs(uy) : 1e6
  );
  const dScale = Math.min(
    Math.abs(ux) > 0.001 ? dHalf.hw / Math.abs(ux) : 1e6,
    Math.abs(uy) > 0.001 ? dHalf.hh / Math.abs(uy) : 1e6
  );

  return {
    sx: src.x + ux * sScale,
    sy: src.y + uy * sScale,
    ex: dst.x - ux * dScale,
    ey: dst.y - uy * dScale,
  };
}

/** 从「部门-职务-姓名」提取精简姓名用于卡片内辅助显示（完整信息在悬停弹窗展示） */
function extractShortPersonName(full: string): string {
  if (!full) return "";
  const trimmed = full.trim();
  if (trimmed.includes("-")) {
    const tail = trimmed.slice(trimmed.lastIndexOf("-") + 1).trim();
    if (tail) return tail;
  }
  return trimmed;
}

/** 节点内辅助信息（小字单行，溢出省略；严格对齐当前节点状态，历史全量记录在悬停弹窗展示） */
function formatAuxiliaryText(node: ChartNodeItem): string {
  const shortHandlers = (node.handlers || []).map(extractShortPersonName).filter(Boolean);

  // 1. 当前待办节点：明确展示当前待办理人（防止被退回重办时误展示上一轮的「审批通过」）
  if (node.runtimeStatus === "CURRENT") {
    const isReturned = (node.statusLabel || "").includes("退回");
    const prefix = isReturned ? "退回待办：" : "待办理：";
    return shortHandlers.length > 0 ? `${prefix}${shortHandlers.join("、")}` : (isReturned ? "退回待重办" : "待办理");
  }

  // 2. 已走过节点：展示最新一条有效通过/提交记录
  if (node.runtimeStatus === "DONE") {
    if (node.records && node.records.length > 0) {
      const validPass = node.records.filter(
        (r) => String(r.flowStatus ?? "") !== "10" && String(r.flowStatus ?? "") !== "9" && r.skipType !== "REJECT"
      );
      const targetRec = validPass.length > 0 ? validPass[validPass.length - 1] : node.records[node.records.length - 1];
      const who = extractShortPersonName(targetRec.approverName || "");
      const action = targetRec.statusLabel || "";
      if (who && action) return `${who} · ${action}`;
      if (who) return who;
    }
    if (shortHandlers.length > 0) {
      return node.nodeType === 0 ? `${shortHandlers[0]} · 已提交` : `${shortHandlers.join("、")} · 已完成`;
    }
    return "已完成";
  }

  // 3. 未走 / 退回后待重走节点：展示配置处理人（若历史上发生过退回，附轻提示，悬停看详情）
  const hadReject = (node.records || []).some(
    (r) => String(r.flowStatus ?? "") === "9" || r.skipType === "REJECT"
  );
  if (shortHandlers.length > 0) {
    return hadReject ? `处理人：${shortHandlers.join("、")}（曾退回）` : `处理人：${shortHandlers.join("、")}`;
  }
  return hadReject ? "曾退回 · 待重走" : "等待流转";
}

async function loadChart() {
  if (!props.instanceId) return;
  loading.value = true;
  try {
    const res = (await getInstanceChart(props.instanceId)) as any;
    const rawNodes: any[] = res?.nodes || [];
    const rawEdges: any[] = res?.edges || [];

    const parsedCoords = rawNodes.map((n) => parseNodeCoord(n.coordinate));
    const hasCoords = parsedCoords.some((c) => c !== null);

    let minX = Infinity;
    let minY = Infinity;
    const nodes: ChartNodeItem[] = rawNodes.map((n, idx) => {
      const c = parsedCoords[idx];
      const x = hasCoords && c ? Math.round(c.x * COORD_SCALE_X) : 140 + idx * 280;
      const y = hasCoords && c ? Math.round(c.y * COORD_SCALE_Y) : 180;
      if (x < minX) minX = x;
      if (y < minY) minY = y;
      return {
        nodeCode: n.nodeCode,
        nodeName: n.nodeName || n.nodeCode,
        nodeType: Number(n.nodeType ?? 1),
        coordinate: n.coordinate,
        runtimeStatus: (n.runtimeStatus || "PENDING") as "DONE" | "CURRENT" | "PENDING",
        statusLabel: n.statusLabel || "未到达",
        handlers: Array.isArray(n.handlers) ? n.handlers.filter(Boolean) : [],
        records: Array.isArray(n.records) ? n.records : [],
        x,
        y,
      };
    });

    const offsetX = Number.isFinite(minX) ? 150 - minX : 0;
    const offsetY = Number.isFinite(minY) ? 110 - minY : 0;
    const nodeMap = new Map<string, ChartNodeItem>();
    let maxX = 400;
    let maxY = 300;
    for (const n of nodes) {
      n.x += offsetX;
      n.y += offsetY;
      nodeMap.set(n.nodeCode, n);
      maxX = Math.max(maxX, n.x + CARD_W);
      maxY = Math.max(maxY, n.y + CARD_H + 60);
    }

    const edges: ChartEdgeItem[] = [];
    for (const e of rawEdges) {
      const src = nodeMap.get(e.source);
      const dst = nodeMap.get(e.target);
      if (!src || !dst) continue;

      const rawPts = parseEdgePoints(e.coordinate);
      let pathD = "";
      let labelX = (src.x + dst.x) / 2;
      let labelY = (src.y + dst.y) / 2;

      if (rawPts.length >= 3) {
        const scaled = rawPts.map((p) => ({
          x: Math.round(p.x * COORD_SCALE_X) + offsetX,
          y: Math.round(p.y * COORD_SCALE_Y) + offsetY,
        }));
        const firstAnchor = clipLineToBorder(src, { ...scaled[1], nodeType: 0 });
        const lastAnchor = clipLineToBorder({ ...scaled[scaled.length - 2], nodeType: 0 }, dst);
        scaled[0] = { x: firstAnchor.sx, y: firstAnchor.sy };
        scaled[scaled.length - 1] = { x: lastAnchor.ex, y: lastAnchor.ey };
        pathD = scaled.map((p, i) => `${i === 0 ? "M" : "L"} ${p.x} ${p.y}`).join(" ");

        // 取最长线段的中点放置连线标签，避免紧贴节点边缘
        let bestLen = -1;
        for (let i = 0; i < scaled.length - 1; i++) {
          const segLen = Math.hypot(scaled[i + 1].x - scaled[i].x, scaled[i + 1].y - scaled[i].y);
          if (segLen > bestLen) {
            bestLen = segLen;
            labelX = (scaled[i].x + scaled[i + 1].x) / 2;
            labelY = (scaled[i].y + scaled[i + 1].y) / 2;
          }
        }
        for (const p of scaled) {
          maxX = Math.max(maxX, p.x + 80);
          maxY = Math.max(maxY, p.y + 80);
        }
      } else {
        const { sx, sy, ex, ey } = clipLineToBorder(src, dst);
        if (Math.abs(ey - sy) < 16 || Math.abs(ex - sx) < 16) {
          pathD = `M ${sx} ${sy} L ${ex} ${ey}`;
        } else {
          const midX = (sx + ex) / 2;
          pathD = `M ${sx} ${sy} C ${midX} ${sy}, ${midX} ${ey}, ${ex} ${ey}`;
        }
        labelX = (sx + ex) / 2;
        labelY = (sy + ey) / 2;
      }

      edges.push({
        source: e.source,
        target: e.target,
        skipName: e.skipName,
        skipType: e.skipType,
        coordinate: e.coordinate,
        runtimeStatus: e.runtimeStatus === "DONE" ? "DONE" : "PENDING",
        pathD,
        labelX,
        labelY,
      });
    }

    stageWidth.value = Math.ceil(maxX + 120);
    stageHeight.value = Math.ceil(maxY + 100);
    renderNodes.value = nodes;
    renderEdges.value = edges;
    loaded.value = true;
    await nextTick();
    fitToView();
  } catch {
    renderNodes.value = [];
    renderEdges.value = [];
  } finally {
    loading.value = false;
  }
}

function fitToView() {
  const wrap = canvasWrapRef.value;
  if (!wrap || renderNodes.value.length === 0) return;
  const wrapW = wrap.clientWidth || 960;
  const wrapH = wrap.clientHeight || 520;

  let minX = Infinity;
  let maxX = -Infinity;
  let minY = Infinity;
  let maxY = -Infinity;
  for (const n of renderNodes.value) {
    const { hw, hh } = getNodeHalfSize(n.nodeType);
    minX = Math.min(minX, n.x - hw);
    maxX = Math.max(maxX, n.x + hw);
    minY = Math.min(minY, n.y - hh);
    maxY = Math.max(maxY, n.y + hh + 28);
  }
  const contentW = Math.max(240, maxX - minX);
  const contentH = Math.max(140, maxY - minY);
  const pad = 44;
  const nextScale = Math.min(
    1.05,
    Math.max(0.45, Math.min((wrapW - pad * 2) / contentW, (wrapH - pad * 2) / contentH))
  );
  scale.value = nextScale;
  panX.value = Math.round((wrapW - contentW * nextScale) / 2 - minX * nextScale);
  panY.value = Math.round((wrapH - contentH * nextScale) / 2 - minY * nextScale);
}

function zoomBy(delta: number) {
  scale.value = Math.min(2, Math.max(0.35, Number((scale.value + delta).toFixed(2))));
}

function onWheel(e: WheelEvent) {
  const delta = e.deltaY < 0 ? 0.1 : -0.1;
  zoomBy(delta);
}

function onPointerDown(e: MouseEvent) {
  if (e.button !== 0) return;
  dragging.value = true;
  dragStartX = e.clientX;
  dragStartY = e.clientY;
  dragOriginPanX = panX.value;
  dragOriginPanY = panY.value;
}

function onPointerMove(e: MouseEvent) {
  if (!dragging.value) return;
  panX.value = dragOriginPanX + (e.clientX - dragStartX);
  panY.value = dragOriginPanY + (e.clientY - dragStartY);
}

function onPointerUp() {
  dragging.value = false;
}

function onCanvasLeave() {
  dragging.value = false;
  hoveredNode.value = null;
}

function onNodeEnter(node: ChartNodeItem, e: MouseEvent) {
  hoveredNode.value = node;
  updateTooltipPos(e);
}

function onNodeMove(node: ChartNodeItem, e: MouseEvent) {
  hoveredNode.value = node;
  updateTooltipPos(e);
}

function onNodeLeave() {
  hoveredNode.value = null;
}

function updateTooltipPos(e: MouseEvent) {
  const wrap = canvasWrapRef.value;
  if (!wrap) return;
  const rect = wrap.getBoundingClientRect();
  tooltipPos.value = {
    x: e.clientX - rect.left,
    y: e.clientY - rect.top,
  };
}

function shortStatusLabel(node: ChartNodeItem): string {
  if (node.runtimeStatus === "DONE") return "已走过";
  if (node.runtimeStatus === "CURRENT") return "当前";
  return "未走";
}

function statusTagType(status: "DONE" | "CURRENT" | "PENDING"): "success" | "primary" | "info" {
  if (status === "DONE") return "success";
  if (status === "CURRENT") return "primary";
  return "info";
}

function recordTagType(rec: ChartRecord): "success" | "danger" | "info" | "primary" {
  const st = String(rec.flowStatus ?? "");
  if (st === "10") return "info";
  if (st === "9") return "danger";
  if (st === "1") return "primary";
  return "success";
}

function fmtTime(t: any): string {
  if (!t) return "-";
  try {
    const d = new Date(t);
    if (Number.isNaN(d.getTime())) return String(t);
    const pad = (n: number) => (n < 10 ? "0" + n : String(n));
    return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`;
  } catch {
    return String(t);
  }
}

watch(
  () => props.active,
  (isActive) => {
    if (isActive) {
      if (!loaded.value) {
        loadChart();
      } else {
        nextTick(() => fitToView());
      }
    }
  }
);

watch(
  () => props.instanceId,
  () => {
    loaded.value = false;
    if (props.active !== false) {
      loadChart();
    }
  }
);

onMounted(() => {
  if (props.active !== false) {
    loadChart();
  }
});

defineExpose({
  reload: loadChart,
  fitToView,
});
</script>

<style scoped lang="scss">
.flow-chart-viewer {
  display: flex;
  flex-direction: column;
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 8px;
  overflow: hidden;
}

.chart-toolbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 10px 16px;
  border-bottom: 1px solid var(--el-border-color-lighter);
  background: var(--el-fill-color-extra-light);
}

.chart-legend {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 14px;
  font-size: 12px;
  color: var(--el-text-color-regular);
}

.legend-item {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.legend-dot {
  width: 10px;
  height: 10px;
  border-radius: 50%;

  &--done {
    background: #10b981;
  }

  &--current {
    background: #3b82f6;
    box-shadow: 0 0 0 3px rgba(59, 130, 246, 0.25);
  }

  &--pending {
    background: #cbd5e1;
  }
}

.legend-tip {
  color: var(--el-text-color-secondary);
}

.chart-controls {
  display: flex;
  align-items: center;
  gap: 8px;
}

.zoom-label {
  min-width: 40px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
  text-align: right;
}

.chart-canvas-wrap {
  position: relative;
  width: 100%;
  height: 540px;
  overflow: hidden;
  cursor: grab;
  user-select: none;
  background-color: var(--el-bg-color);
  background-image: radial-gradient(var(--el-border-color-lighter) 1px, transparent 1px);
  background-size: 20px 20px;

  &.is-dragging {
    cursor: grabbing;
  }
}

.chart-stage {
  position: absolute;
  top: 0;
  left: 0;
  transform-origin: 0 0;
}

.edges-svg {
  position: absolute;
  top: 0;
  left: 0;
  overflow: visible;
  pointer-events: none;
}

.edge-label-pill {
  position: absolute;
  z-index: 2;
  transform: translate(-50%, -50%);
  max-width: 112px;
  padding: 2px 7px;
  border-radius: 4px;
  font-size: 11px;
  line-height: 1.3;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  pointer-events: none;
  background: rgba(255, 255, 255, 0.94);

  &--done {
    color: #047857;
    border: 1px solid #a7f3d0;
  }

  &--pending {
    color: #64748b;
    border: 1px solid #e2e8f0;
  }
}

.node-anchor {
  position: absolute;
  z-index: 5;
  transform: translate(-50%, -50%);
  cursor: pointer;
}

/* 审批/业务节点卡片 */
.node-card {
  display: flex;
  flex-direction: column;
  overflow: hidden;
  border-radius: 8px;
  box-shadow: 0 2px 8px rgba(15, 23, 42, 0.08);
  transition: box-shadow 0.15s ease, transform 0.15s ease;

  &:hover {
    box-shadow: 0 6px 16px rgba(15, 23, 42, 0.14);
  }

  &__bar {
    height: 4px;
    flex-shrink: 0;
  }

  &__body {
    flex: 1;
    display: flex;
    flex-direction: column;
    justify-content: center;
    gap: 6px;
    padding: 8px 12px;
    min-width: 0;
  }

  &__head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 8px;
    min-width: 0;
  }

  &__title {
    flex: 1;
    min-width: 0;
    font-size: 13px;
    font-weight: 600;
    line-height: 1.3;
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
  }

  &__badge {
    flex-shrink: 0;
    padding: 1px 7px;
    border-radius: 10px;
    font-size: 10px;
    font-weight: 600;
    line-height: 16px;
  }

  &__aux {
    font-size: 11px;
    line-height: 1.35;
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
  }

  &.is-done {
    background: #ecfdf5;
    border: 1.5px solid #10b981;

    .node-card__bar {
      background: #10b981;
    }
    .node-card__title {
      color: #065f46;
    }
    .node-card__badge {
      background: #d1fae5;
      color: #047857;
    }
    .node-card__aux {
      color: #047857;
    }
  }

  &.is-current {
    background: #eff6ff;
    border: 2px solid #3b82f6;
    box-shadow: 0 0 0 4px rgba(59, 130, 246, 0.18), 0 4px 12px rgba(59, 130, 246, 0.22);

    .node-card__bar {
      background: #3b82f6;
    }
    .node-card__title {
      color: #1e3a8a;
    }
    .node-card__badge {
      background: #dbeafe;
      color: #1d4ed8;
    }
    .node-card__aux {
      color: #1d4ed8;
    }
  }

  &.is-pending {
    background: #f8fafc;
    border: 1.5px dashed #cbd5e1;

    .node-card__bar {
      background: #cbd5e1;
    }
    .node-card__title {
      color: #334155;
    }
    .node-card__badge {
      background: #f1f5f9;
      color: #64748b;
    }
    .node-card__aux {
      color: #94a3b8;
    }
  }
}

/* 开始 / 结束圆形节点 */
.node-circle {
  position: relative;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  width: 64px;
  height: 64px;
  border-radius: 50%;
  box-shadow: 0 2px 8px rgba(15, 23, 42, 0.08);

  &__title {
    font-size: 13px;
    font-weight: 600;
    line-height: 1.2;
  }

  &__sub {
    margin-top: 2px;
    font-size: 10px;
    line-height: 1.2;
  }

  &__caption {
    position: absolute;
    top: calc(100% + 6px);
    left: 50%;
    transform: translateX(-50%);
    max-width: 130px;
    padding: 1px 6px;
    border-radius: 4px;
    background: rgba(255, 255, 255, 0.9);
    font-size: 11px;
    color: #475569;
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
  }

  &.is-done {
    background: #ecfdf5;
    border: 2px solid #10b981;
    color: #065f46;
  }

  &.is-current {
    background: #eff6ff;
    border: 2.5px solid #3b82f6;
    color: #1e3a8a;
    box-shadow: 0 0 0 4px rgba(59, 130, 246, 0.2);
  }

  &.is-pending {
    background: #f8fafc;
    border: 1.5px dashed #cbd5e1;
    color: #64748b;
  }
}

/* 网关菱形节点 */
.node-gateway {
  position: relative;
  display: flex;
  flex-direction: column;
  align-items: center;

  &__diamond {
    display: flex;
    align-items: center;
    justify-content: center;
    width: 42px;
    height: 42px;
    border-radius: 6px;
    transform: rotate(45deg);
    box-shadow: 0 2px 6px rgba(15, 23, 42, 0.08);
  }

  &__symbol {
    transform: rotate(-45deg);
    font-size: 18px;
    font-weight: 700;
    line-height: 1;
  }

  &__label {
    position: absolute;
    top: calc(100% + 10px);
    left: 50%;
    transform: translateX(-50%);
    max-width: 120px;
    padding: 1px 6px;
    border-radius: 4px;
    background: rgba(255, 255, 255, 0.92);
    font-size: 11px;
    color: #475569;
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
  }

  &.is-done .node-gateway__diamond {
    background: #ecfdf5;
    border: 2px solid #10b981;
    color: #10b981;
  }

  &.is-current .node-gateway__diamond {
    background: #eff6ff;
    border: 2px solid #3b82f6;
    color: #3b82f6;
  }

  &.is-pending .node-gateway__diamond {
    background: #f8fafc;
    border: 1.5px dashed #cbd5e1;
    color: #94a3b8;
  }
}

/* 悬浮完整信息 Tooltip */
.node-tooltip {
  position: absolute;
  z-index: 30;
  width: 336px;
  max-width: calc(100% - 24px);
  padding: 12px 14px;
  pointer-events: none;
  background: var(--el-bg-color-overlay);
  border: 1px solid var(--el-border-color);
  border-radius: 8px;
  box-shadow: 0 8px 24px rgba(15, 23, 42, 0.14);
  font-size: 12px;
  color: var(--el-text-color-primary);

  &__head {
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 8px;
    padding-bottom: 8px;
    margin-bottom: 8px;
    border-bottom: 1px solid var(--el-border-color-lighter);
  }

  &__title {
    font-size: 13px;
    font-weight: 600;
  }

  &__row {
    display: flex;
    gap: 4px;
    line-height: 1.55;
    margin-bottom: 8px;
  }

  &__label {
    flex-shrink: 0;
    color: var(--el-text-color-secondary);
  }

  &__val {
    color: var(--el-text-color-primary);
    word-break: break-all;
  }

  &__section-title {
    font-weight: 600;
    color: var(--el-text-color-secondary);
    margin-bottom: 6px;
  }

  &__records {
    display: flex;
    flex-direction: column;
    gap: 6px;
    max-height: 220px;
    overflow-y: auto;
  }

  &__record {
    padding: 6px 8px;
    background: var(--el-fill-color-extra-light);
    border-radius: 6px;
    border: 1px solid var(--el-border-color-lighter);
  }

  &__record-head {
    display: flex;
    align-items: center;
    gap: 6px;
    flex-wrap: wrap;
  }

  &__record-msg {
    margin-top: 4px;
    color: var(--el-text-color-regular);
    line-height: 1.5;
    word-break: break-word;
  }

  &__empty {
    color: var(--el-text-color-secondary);
    font-style: italic;
  }
}

.record-approver {
  font-weight: 600;
  color: var(--el-text-color-primary);
}

.record-time {
  margin-left: auto;
  font-size: 11px;
  color: var(--el-text-color-secondary);
}

.fade-enter-active,
.fade-leave-active {
  transition: opacity 0.14s ease;
}

.fade-enter-from,
.fade-leave-to {
  opacity: 0;
}
</style>
