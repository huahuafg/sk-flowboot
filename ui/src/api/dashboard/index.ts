import request from "@/utils/request";

export interface DashboardTodoItem {
  id: string;
  instanceId: string;
  bizTitle?: string;
  flowName?: string;
  nodeName?: string;
  businessLabel?: string;
  createTime?: string;
}

export interface DashboardCategoryStat {
  label: string;
  value: number;
  percent: number;
}

export interface DashboardActivityItem {
  id: string;
  content: string;
  time: string;
  type?: string;
  instanceId?: string;
}

export interface DashboardSummaryVO {
  userCount: number;
  todoCount: number;
  doneCount: number;
  ccCount: number;
  unreadMessageCount: number;
  todayNewTodoCount: number;
  overdueTodoCount: number;
  todayDoneCount: number;
  todoCategoryStats: DashboardCategoryStat[];
  todoList: DashboardTodoItem[];
  activities: DashboardActivityItem[];
}

const DashboardAPI = {
  getSummary() {
    return request<unknown, DashboardSummaryVO>({
      url: "/api/v1/dashboard/summary",
      method: "get",
    });
  },
};

export default DashboardAPI;
