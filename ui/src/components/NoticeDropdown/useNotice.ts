import { computed, onBeforeUnmount, onMounted, ref } from "vue";
import type { NoticeDetail, NoticeItem, NoticeQueryParams } from "@/api/system/notice";
import NoticeAPI from "@/api/system/notice";
import { MessageCenterAPI, type SysMessage } from "@/api/message";
import { useSse, SseTopics } from "@/composables";
import router from "@/router";

/** 下拉面板每页展示条数 */
const PAGE_SIZE = 10;

/** 通知读取状态：0=未读，1=已读 */
type NoticeStatus = 0 | 1;

/** 统一消息条目（合并系统公告 sys_notice 与统一消息中心 sys_message） */
export interface UnifiedNoticeItem {
  uid: string;
  source: "notice" | "message";
  id: string;
  title: string;
  content?: string;
  type?: number;
  sourceLabel: string;
  senderName?: string;
  bizType?: string;
  bizId?: string;
  publishTime?: string | Date;
  isRead: number;
  timestamp: number;
}

/** 统一详情弹窗数据 */
export interface UnifiedNoticeDetail {
  title: string;
  publisherName?: string;
  publishTime?: string | Date;
  content: string;
  isHtml: boolean;
  bizType?: string;
  bizId?: string;
}

/** SSE 推送的新通知消息体 */
interface NoticeMessage {
  id: string;
  title: string;
  type: number;
  publishTime?: Date;
}

/** SSE 推送的通知撤回消息体 */
interface NoticeRevokeMessage {
  id: string;
}

interface CenterSsePayload {
  title?: string;
  content?: string;
}

function parseTimeMs(val?: string | Date): number {
  if (!val) return 0;
  const d = val instanceof Date ? val : new Date(String(val).replace(" ", "T"));
  const t = d.getTime();
  return Number.isNaN(t) ? 0 : t;
}

function formatDateTimeText(val?: string | Date): string {
  if (!val) return "";
  if (typeof val === "string") return val;
  const pad = (n: number) => (n < 10 ? "0" + n : String(n));
  return `${val.getFullYear()}-${pad(val.getMonth() + 1)}-${pad(val.getDate())} ${pad(val.getHours())}:${pad(val.getMinutes())}`;
}

function mapNoticeToUnified(item: NoticeItem): UnifiedNoticeItem {
  return {
    uid: `notice:${item.id}`,
    source: "notice",
    id: String(item.id),
    title: item.title,
    content: item.content,
    type: item.type,
    sourceLabel: "公告",
    publishTime: formatDateTimeText(item.publishTime),
    isRead: item.isRead ?? 0,
    timestamp: parseTimeMs(item.publishTime),
  };
}

function mapMessageToUnified(item: SysMessage): UnifiedNoticeItem {
  const sourceLabel =
    item.bizType === "workflow"
      ? "流程"
      : item.bizType === "file"
        ? "文档"
        : "消息";
  return {
    uid: `message:${item.id}`,
    source: "message",
    id: String(item.id),
    title: item.title,
    content: item.content,
    sourceLabel,
    senderName: item.senderName || "系统通知",
    bizType: item.bizType,
    bizId: item.bizId,
    publishTime: item.createTime,
    isRead: item.isRead ?? 0,
    timestamp: parseTimeMs(item.createTime),
  };
}

/**
 * 通知下拉面板的响应式数据与业务逻辑
 * 统一合并系统公告（sys_notice）与统一消息中心（sys_message），确保未读角标数量与下拉列表完全一致
 */
export function useNotice() {
  const { on } = useSse();

  /** 当前 Tab 下的合并消息列表 */
  const list = ref<UnifiedNoticeItem[]>([]);
  /** 公告未读数 */
  const noticeUnread = ref(0);
  /** 统一消息中心（sys_message）未读数 */
  const centerUnread = ref(0);
  /** 合并未读总数（供顶部铃铛角标与未读 Tab 展示） */
  const unreadTotal = computed(() => noticeUnread.value + centerUnread.value);
  /** 当前激活的 Tab：0=未读，1=已读 */
  const activeStatus = ref<NoticeStatus>(0);
  /** 查看详情时加载的完整通知数据 */
  const detail = ref<UnifiedNoticeDetail | null>(null);
  /** 详情弹窗可见性 */
  const dialogVisible = ref(false);
  /** 列表为空时的占位文案，根据当前 Tab 切换 */
  const emptyText = computed(() => (activeStatus.value === 0 ? "暂无未读消息" : "暂无已读消息"));

  /** SSE 订阅的取消函数集合，用于组件卸载时解绑 */
  let stopSubscriptions: (() => void) | null = null;

  async function fetchCenterUnread() {
    try {
      const res = await MessageCenterAPI.unreadCount();
      centerUnread.value = Number(res?.count) || 0;
    } catch {
      // 未启用或静默异常不影响原有公告面板
    }
  }

  /**
   * 同步拉取公告列表与统一消息中心列表，合并排序，确保列表数据与未读计数同源一致
   */
  async function fetchList(params?: Partial<NoticeQueryParams>) {
    const targetReadStatus = params?.isRead ?? activeStatus.value;
    const noticeQuery: NoticeQueryParams = {
      pageNum: 1,
      pageSize: PAGE_SIZE,
      isRead: targetReadStatus,
      ...params,
    };

    const [noticeRes, centerRes] = await Promise.allSettled([
      NoticeAPI.getMyNoticePage(noticeQuery),
      MessageCenterAPI.listMessages({
        current: 1,
        size: PAGE_SIZE,
        isRead: targetReadStatus,
      }),
    ]);

    const merged: UnifiedNoticeItem[] = [];

    if (noticeRes.status === "fulfilled" && noticeRes.value) {
      const nList = noticeRes.value.list || [];
      merged.push(...nList.map(mapNoticeToUnified));
      if (targetReadStatus === 0) {
        noticeUnread.value = Number(noticeRes.value.total) || 0;
      }
    }

    if (centerRes.status === "fulfilled" && centerRes.value) {
      const mList = centerRes.value.records || [];
      merged.push(...mList.map(mapMessageToUnified));
      if (targetReadStatus === 0) {
        centerUnread.value = Number(centerRes.value.total) || 0;
      }
    }

    merged.sort((a, b) => b.timestamp - a.timestamp);
    list.value = merged.slice(0, PAGE_SIZE);
  }

  /** 仅查询未读总数（不更新列表），用于切换到已读 Tab 后刷新角标 */
  async function fetchUnreadTotal() {
    const [noticeRes] = await Promise.allSettled([
      NoticeAPI.getMyNoticePage({
        pageNum: 1,
        pageSize: 1,
        isRead: 0,
      }),
      fetchCenterUnread(),
    ]);
    if (noticeRes.status === "fulfilled" && noticeRes.value) {
      noticeUnread.value = Number(noticeRes.value.total) || 0;
    }
  }

  /**
   * 切换未读/已读 Tab
   * 同一 Tab 重复点击不重复请求
   */
  async function switchStatus(status: NoticeStatus) {
    if (activeStatus.value === status) return;

    activeStatus.value = status;
    await fetchList();
  }

  /**
   * 刷新数据
   */
  async function refresh() {
    await Promise.all([
      fetchList(),
      activeStatus.value === 0 ? Promise.resolve() : fetchUnreadTotal(),
    ]);
  }

  /**
   * 点击单条消息/通知：标记已读并展示详情或直达流程审批详情
   */
  async function read(item: UnifiedNoticeItem) {
    const wasUnread = item.isRead !== 1;

    if (item.source === "notice") {
      const noticeDetail: NoticeDetail = await NoticeAPI.getDetail(item.id);
      detail.value = {
        title: noticeDetail.title || item.title || "通知详情",
        publisherName: noticeDetail.publisherName,
        publishTime: noticeDetail.publishTime,
        content: noticeDetail.content || "",
        isHtml: true,
      };
      dialogVisible.value = true;

      if (wasUnread && noticeUnread.value > 0) noticeUnread.value -= 1;
      await refresh();
      return;
    }

    // 统一消息中心（sys_message）
    if (wasUnread) {
      try {
        await MessageCenterAPI.markRead([item.id]);
        if (centerUnread.value > 0) centerUnread.value -= 1;
        window.dispatchEvent(new CustomEvent("sk:message-unread-changed"));
      } catch {
        // 标记异常不阻断查看
      }
    }

    // 流程类消息支持点击直达审批详情页
    if (item.bizType === "workflow" && item.bizId && /^\d+$/.test(String(item.bizId))) {
      await refresh();
      router.push(`/workflow/detail/${String(item.bizId)}`);
      return;
    }

    detail.value = {
      title: item.title,
      publisherName: item.senderName || "系统通知",
      publishTime: item.publishTime,
      content: item.content || "",
      isHtml: false,
      bizType: item.bizType,
      bizId: item.bizId,
    };
    dialogVisible.value = true;
    await refresh();
  }

  /** 全部标为已读：同时清空公告通知与统一消息中心未读 */
  async function readAll() {
    if (unreadTotal.value <= 0) return;

    await Promise.all([
      noticeUnread.value > 0 ? NoticeAPI.readAll() : Promise.resolve(),
      centerUnread.value > 0 ? MessageCenterAPI.markAllRead().catch(() => false) : Promise.resolve(),
    ]);
    noticeUnread.value = 0;
    centerUnread.value = 0;
    window.dispatchEvent(new CustomEvent("sk:message-unread-changed"));
    if (activeStatus.value === 0) {
      list.value = [];
    } else {
      await fetchList();
    }
    ElMessage.success("已全部标记为已读");
  }

  /** 跳转到消息中心/通知列表页 */
  function goMore() {
    if (centerUnread.value > 0 || list.value.some((i) => i.source === "message")) {
      router.push("/system/message-center");
    } else {
      router.push({ name: "MyNotice" });
    }
  }

  function onExternalUnreadChange() {
    refresh();
  }

  /**
   * 建立 SSE 实时推送订阅（包含系统公告与统一消息中心多事件联动）
   */
  function setupSubscription() {
    if (stopSubscriptions) return;

    const stopNotice = on<NoticeMessage>(SseTopics.NOTICE, (data) => {
      try {
        if (!data.id) return;

        noticeUnread.value += 1;
        if (activeStatus.value === 0) {
          const uid = `notice:${data.id}`;
          if (!list.value.some((item) => item.uid === uid)) {
            list.value.unshift({
              uid,
              source: "notice",
              id: String(data.id),
              title: data.title,
              content: "",
              type: data.type,
              sourceLabel: "公告",
              publishTime: formatDateTimeText(data.publishTime),
              isRead: 0,
              timestamp: parseTimeMs(data.publishTime) || Date.now(),
            });
            if (list.value.length > PAGE_SIZE) {
              list.value.length = PAGE_SIZE;
            }
          }
        }

        ElNotification({
          title: "您收到一条新的通知消息！",
          message: data.title,
          type: "success",
          position: "bottom-right",
        });
      } catch (e) {
        console.error("解析通知消息失败", e);
      }
    });

    const stopRevoke = on<NoticeRevokeMessage>(SseTopics.NOTICE_REVOKE, (data) => {
      try {
        if (!data.id) return;

        const uid = `notice:${data.id}`;
        const index = list.value.findIndex((item) => item.uid === uid);
        if (index >= 0) {
          const wasUnread = list.value[index].isRead !== 1;
          list.value.splice(index, 1);
          if (wasUnread && noticeUnread.value > 0) noticeUnread.value -= 1;
        }
      } catch (e) {
        console.error("处理撤回通知失败", e);
      }
    });

    const handleCenterPush = (data: CenterSsePayload) => {
      refresh();
      if (data?.title) {
        ElNotification({
          title: data.title,
          message: data.content || "",
          type: "info",
          position: "bottom-right",
        });
      }
    };

    const stopSystemMsg = on<CenterSsePayload>(SseTopics.SYSTEM_MESSAGE, handleCenterPush);
    const stopFileUpdated = on<CenterSsePayload>(SseTopics.FILE_VERSION_UPDATED, handleCenterPush);
    const stopFlowCompleted = on<CenterSsePayload>(SseTopics.FLOW_COMPLETED, handleCenterPush);
    const stopFlowTodo = on<CenterSsePayload>(SseTopics.FLOW_TODO_ARRIVED, () => {
      // 流程待办通知已有全局 useFlowNotification 弹窗，此处仅静默刷新角标与下拉列表
      setTimeout(() => refresh(), 300);
    });

    window.addEventListener("sk:message-unread-changed", onExternalUnreadChange);

    stopSubscriptions = () => {
      stopNotice();
      stopRevoke();
      stopSystemMsg();
      stopFileUpdated();
      stopFlowCompleted();
      stopFlowTodo();
      window.removeEventListener("sk:message-unread-changed", onExternalUnreadChange);
    };
  }

  onMounted(() => {
    refresh();
    setupSubscription();
  });

  onBeforeUnmount(() => {
    if (stopSubscriptions) {
      stopSubscriptions();
      stopSubscriptions = null;
    }
  });

  return {
    list,
    unreadTotal,
    activeStatus,
    emptyText,
    detail,
    dialogVisible,
    fetchList,
    switchStatus,
    refresh,
    read,
    readAll,
    goMore,
  };
}
