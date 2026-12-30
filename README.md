<div align="center">
  <img src="docs/images/logo/logo.png" width="84" height="84" alt="SK-FlowBoot Logo" />
  <h1>SK-FlowBoot（枢流快速开发平台）</h1>
  <p><a href="README.en.md">English</a> | 简体中文</p>
  <p>
    <a href="https://github.com/huahuafg/sk-flowboot/actions/workflows/ci.yml"><img src="https://img.shields.io/github/actions/workflow/status/huahuafg/sk-flowboot/ci.yml?branch=main&style=flat-square&label=CI" alt="CI" /></a>
    <a href="https://github.com/huahuafg/sk-flowboot/releases"><img src="https://img.shields.io/github/v/release/huahuafg/sk-flowboot?include_prereleases&style=flat-square&label=Release" alt="Release" /></a>
    <a href="https://github.com/huahuafg/sk-flowboot/stargazers"><img src="https://img.shields.io/github/stars/huahuafg/sk-flowboot?style=flat-square&label=Stars" alt="Stars" /></a>
    <img src="https://img.shields.io/badge/Java-17-orange?style=flat-square&logo=openjdk" alt="Java 17" />
    <img src="https://img.shields.io/badge/Spring%20Boot-4.0.10-6DB33F?style=flat-square&logo=springboot" alt="Spring Boot 4.0.10" />
    <img src="https://img.shields.io/badge/Vue-3.5-4FC08D?style=flat-square&logo=vuedotjs" alt="Vue 3.5" />
    <img src="https://img.shields.io/badge/Element%20Plus-2.14-409EFF?style=flat-square&logo=element" alt="Element Plus 2.14" />
    <img src="https://img.shields.io/badge/Warm--Flow-1.8.9-blue?style=flat-square" alt="Warm-Flow 1.8.9" />
    <img src="https://img.shields.io/badge/License-Apache--2.0%20%2F%20MIT-green?style=flat-square" alt="License" />
  </p>
</div>

> **`SK-FlowBoot`**（`SK` = **Secure & Keel**，安全稳固的研发龙骨；中文名：**枢流快速开发平台**）—— 面向审计、风控、OA 与内控场景的企业级轻量工作流与可信审计开发底座。

---

## 一、项目来源与开源致谢

本项目并非凭空造轮子，而是在成熟开源项目基础上，围绕**工作流深度集成、Spring Boot 4 升级适配、防篡改审计与企业级文件底座**进行的工程化重构与增强：

| 模块 | 上游来源 | 开源协议 | 继承与演进说明 |
| --- | --- | --- | --- |
| **后端工程骨架** | [youlai-boot](https://github.com/youlaitech/youlai-boot) | Apache-2.0 | 保留基础 RBAC 体系，包名重构为 `com.sk.boot`，升级至 **Spring Boot 4.0.10 + Spring Security + MyBatis-Plus 3.5.15**，移除 GPLv3 的 `xxl-job` 改用 Spring `@Scheduled` |
| **前端工程（`ui/`）** | [vue3-element-admin](https://gitee.com/youlaiorg/vue3-element-admin) | MIT | 保留 `ui/LICENSE` 声明，升级至 **Vue 3.5 + Vite 8 + Element Plus 2.14 + Pinia 4**，重构统一中后台视觉规范与工作流交互页 |
| **流程引擎内核** | [Dromara Warm-Flow 1.8.9](https://gitee.com/dromara/warm-flow) | Apache-2.0 | 源码级内置 `org.dromara.warm.**` 与 `ui/src/views/workflow/designer/**`，完成 Spring Boot 4 / Jackson 3 适配，并在外层封装 `flowengine` 业务门面 |

详细上游署名与第三方组件说明请见根目录 [NOTICE](NOTICE)。

---

## 二、系统架构

```mermaid
flowchart TB
    subgraph FE["前端展示与交互层 (ui/ · Vue 3.5 + Vite 8 + Element Plus)"]
        UI_SYS["系统与权限管理<br/>用户 / 角色 / 菜单 / 部门 / 字典"]
        UI_FLOW["工作流中心<br/>流程设计器 · 发起 · 待办/已办 · 抄送 · 详情与实时流程图"]
        UI_SUP["基础底座中心<br/>文件中心 · 在线文档 · 打印模板 · 消息中心"]
    end

    subgraph SEC["认证与五级权限层"]
        AUTH["Spring Security + 多端认证 (账号 / 短信 / 扫码 / 小程序)"]
        RBAC["五级 RBAC：数据权限 · 菜单 · 按钮 · 接口 · 表单字段权限"]
    end

    subgraph CORE["核心业务与引擎门面层 (com.sk.boot)"]
        FE_FACADE["flowengine 门面层<br/>FlowController · AbstractBizFlowService · BizFlowHandler SPI<br/>动态办理人 (dyn:) · 字段权限 · 抄送 · 驳回预览 · 超时自动审批"]
        WF_KERNEL["Warm-Flow 1.8.9 内核 (org.dromara.warm.**)<br/>Jackson 3 适配 · cooperate 三态匹配 · LogicFlow 双向设计器"]
        TRAIL["trail 防篡改审计轨迹<br/>flw_audit_operation 只追加 SHA-256 哈希链校验"]
        SUP["support 企业级基础底座<br/>文件中心 (CAS/分片/多版本) · DocOnline 在线预览<br/>打印套打 SPI · 多通道消息中心 · SSE 实时推送"]
    end

    subgraph INFRA["基础设施与存储层"]
        DB[("MySQL 8.0<br/>40 张业务与引擎表")]
        CACHE[("Redis + Redisson<br/>缓存 / 分布式锁 / 会话")]
        OSS[("对象与本地存储<br/>Local / MinIO / 阿里云 OSS")]
    end

    FE --> SEC --> CORE
    FE_FACADE --> WF_KERNEL
    FE_FACADE --> TRAIL
    CORE --> INFRA
```

---

## 三、核心特性与深度改造

### 1. 工作流全生命周期与深度表单集成（`flowengine` + `ui/views/workflow`）

针对传统流程引擎「只管流转、难贴合业务表单」的痛点，本项目在前端与门面层做了大量工程化落地：

- **表单与流程双向集成**：基于业务主表名（`mainTable`）动态解析关联流程与表单配置，提供 `AbstractBizFlowController` / `AbstractBizFlowService` 与 `BizFlowHandler` SPI，业务模块（如 `biz` 请假示例）只需少量代码即可接入完整审批流。
- **实时可视化流程图（`FlowChartViewer`）**：在审批详情页直接内嵌流程图查看器，采用 **HTML 节点卡片 + SVG 连线分层渲染**（缩放不失真、支持拖拽与自适应视图）：
  - 三态高亮清晰呈现：**已走过步骤**、**当前所在步骤**、**未走步骤**；
  - 鼠标悬停节点即可查看完整处理人、审批意见与处理时间。
- **历史步骤与下一步预判**：
  - 完整展示审批历史处理步骤（`trace`）；
  - 支持发起或审批前实时预判下一步候选节点与办理人（`next-nodes` / `preview-next-nodes`）；
  - 支持**驳回至指定节点与影响范围预览**（`reject-preview`），避免误驳回破坏分支状态。
- **完整审批动作表单化实现**：覆盖发起、同意、驳回、**转办**（`transfer`）、**委派**（`delegate`）、**加签 / 减签**（`add-sign` / `reduction`）、**撤回**（`revoke`）、**终止**（`terminate`）、**抄送**（`cc`）及流程实例管理/重置。
- **节点级表单字段权限**：支持在流程设计器中按节点配置业务字段的**可编辑 / 只读 / 隐藏**状态，运行时由前端 `useFieldPermission` 自动联动控制。

### 2. 流程引擎后台深度改造与适配

- **Spring Boot 4 / Jackson 3 源码级适配**：内置 Warm-Flow 1.8.9 核心源码，仅保留 Jackson 3 适配器，解决 Spring Boot 4 与 MyBatis-Plus 3.5.15 下的装配与序列化兼容问题。
- **会签与动态办理人增强**：修复并增强 `TaskServiceImpl` 中 `cooperate` 三态兼容匹配；扩展 `DynamicHandlerStrategy`（`dyn:` 前缀），支持按组织架构、角色、发起人上级等动态解析办理人。
- **无 GPL 定时调度**：移除 `xxl-job` 依赖，统一基于 Spring `@Scheduled` 实现流程超时自动审批（`FlowTimeoutAutoApproveTask`）与消息重试，企业商用无协议顾虑。

### 3. 防篡改审计轨迹（`trail`）

- 所有关键审批操作只追加写入 `flw_audit_operation`，通过 `AuditHashUtil` 构建 **SHA-256 链式哈希**，每条记录绑定上一条哈希摘要，支持全链路防篡改校验，满足审计、风控与内控留痕要求。

### 4. 企业级文件中心与在线文档（`support/file`）

- **大文件分片上传与断点续传**：基于 `SysFileChunkSession` 管理分片上传会话，支持大文件分片并发、断点续传与秒传。
- **SHA-256 内容寻址去重（CAS）与多版本**：相同内容物理文件只存一份；支持文件多版本管理、版本对比与一键回滚（`SysFileVersion`）。
- **安全与权限防护**：内置文件魔数校验（`FileSecurityValidator`）与业务附件权限校验（`FilePermissionService` + `BizAttachment`）。
- **多存储 SPI 与在线文档**：通过 `StorageProvider` 统一路由 **本地存储 / MinIO / 阿里云 OSS**（支持跨存储迁移）；集成 `DocOnlineClient` 实现 Word / Excel / PPT 等文档的**在线查看与协同编辑回调**。

### 5. 打印套打、多通道消息与实时推送

- **打印套打（`support/print`）**：内置打印模板管理与 `PrintDataProvider` 数据扩展 SPI，支持业务单据一键套打。
- **消息中心与 SSE（`support/message`、`support/sse`）**：支持站内信、**SSE 实时推送**（待办到达实时提醒）、邮件通道分发及失败自动重试。

### 6. 多方式登录认证（账号 / 手机号短信 / 微信扫码）

登录页原生内置三种身份认证方式（并保留微信小程序认证后端接口），均由 Spring Security 统一签发 JWT 令牌：

- **账号密码 + 图形验证码**：支持 `circle` / `line` / `shear` / `gif` 四种验证码模式，Redis 一次性消费校验。
- **手机号 + 短信验证码登录（`SmsAuthController`）**：
  - 接口：`POST /api/v1/auth/sms/code?mobile=...`（发送验证码）、`POST /api/v1/auth/sms/login?mobile=...&code=...`（登录）；
  - 安全机制：限流 + 60s 冷却时间，先校验并原子消费短信验证码再查询用户，避免枚举手机号与并发重放；
  - 本地测试模式：当 `sms.aliyun.*` 未配置（仍为占位符 `your-*`）时自动进入测试模式，接口返回测试验证码 `1234`，配置真实阿里云短信参数后切换为 6 位随机短信下发。
- **微信开放平台网站应用扫码登录（`WxOpenAuthController`）**：
  - 完整 OAuth2（`snsapi_login`）流程：获取二维码授权地址（`GET /api/v1/auth/wechat-open/authorize-url`）→ 微信回调（`GET /api/v1/auth/wechat-open/callback`）→ 已绑定用户通过一次性 `ticket` 换取令牌（`POST /api/v1/auth/wechat-open/exchange`）；未绑定用户跳转 `#/social-bind`，通过 `send-code` + `bind` 验证手机号后绑定已有系统账号并登录；
  - 安全机制：`state` / `ticket` / `bindKey` 全部由 Redis 一次性凭据保护，令牌不出现在 302 重定向 URL 中；
  - 前端页面：登录页 `微信扫码` 页签（[QrCodeLogin.vue](ui/src/views/login/components/QrCodeLogin.vue)）、回调页 [callback.vue](ui/src/views/social/callback.vue)、账号绑定页 [bind.vue](ui/src/views/social/bind.vue)。

> 微信开放平台与短信登录配置位于 [application-dev.yml](src/main/resources/application-dev.yml) / [application-prod.yml](src/main/resources/application-prod.yml)：
>
> | 配置前缀 | 关键项 | 说明 |
> | --- | --- | --- |
> | `sms.aliyun` | `accessKeyId` / `accessKeySecret` / `signName` / `templates.login` | 支持环境变量 `ALIYUN_SMS_*` 覆盖；占位符状态下自动启用本地测试验证码 `1234` |
> | `wx.open` | `appid` / `secret` / `redirect-uri` / `frontend-callback-url` / `frontend-bind-url` / `frontend-login-url` | 网站应用参数，不可与小程序 `wx.miniapp` 混用；`redirect-uri` 域名需与开放平台「授权回调域名」一致 |

---

## 四、技术栈

### 后端核心技术栈

| 领域 | 技术选型 | 版本 | 核心用途 |
| --- | --- | --- | --- |
| 基础框架 | Java + Spring Boot | `17` / `4.0.10` | 核心运行时与自动装配基线 |
| 认证与安全 | Spring Security | Spring Boot 4 内置 | 账号、短信、扫码、小程序多端认证与接口级鉴权 |
| 数据持久层 | MyBatis-Plus + Druid | `3.5.15` / `1.2.28` | ORM、动态 SQL、数据权限拦截器与连接池监控 |
| 缓存与分布式锁 | Redis + Redisson | `4.1.0` | 会话缓存、分片上传锁、工作流编号并发锁 |
| 存储与文档 | MinIO SDK + Aliyun OSS + DocOnline | `8.5.10` / `3.16.3` | 统一 `StorageProvider` 路由、CAS 去重与文档在线预览编辑 |
| 接口文档与映射 | Knife4j + MapStruct + Hutool | `4.5.0` / `1.6.3` / `5.8.48` | OpenAPI 3 在线文档（`/doc.html`）与对象高效转换 |
| 定时调度 | Spring `@Scheduled` | Spring 内置 | 流程超时自动审批、消息重试与临时文件清理（零 GPL 依赖） |

### 前端核心技术栈

| 领域 | 技术选型 | 版本 | 核心用途 |
| --- | --- | --- | --- |
| 核心框架 | Vue + Vite + TypeScript | `3.5` / `8.2.6` / `6.0` | SPA 研发框架与极速 HMR 构建 |
| UI 与样式 | Element Plus + UnoCSS + SCSS | `2.14.4` / `66.7.5` | 统一中后台视觉规范、暗黑模式与原子化样式 |
| 状态与路由 | Pinia + Vue Router | `4.0.2` / `5.2.0` | 动态权限路由、标签页缓存与全局状态管理 |
| 流程设计与图表 | LogicFlow + ECharts | `2.1.11` / `6.1.0` | 可视化流程设计器、HTML+SVG 实时流程图与工作台看板 |

### 工作流与可信审计核心组件

- **流程引擎**：源码内置 **Dromara Warm-Flow 1.8.9**（适配 Jackson 3 / Spring Boot 4），外层封装 `com.sk.boot.flowengine` 门面。
- **防篡改审计**：基于 `SHA-256` 链式摘要的只追加审计日志（`com.sk.boot.trail`）。
- **实时通信**：基于标准 **SSE（Server-Sent Events）** 的待办到达与站内消息实时推送。

---

## 五、极速接入指南：新业务表 5 分钟接入工作流

通过**业务主表名（`mainTable`）动态解析 + 公共抽象父类 + SPI 注册表**，新增任意业务（报销、采购、合同、立项等）时，**流程引擎层与前端通用审批页（待办 / 已办 / 抄送 / 详情页 / 实时流程图）零侵入、零改动**。

- 支持 **一表一流程**：注册表 `key` 直接使用主表名（如 `biz_expense`）。
- 支持 **一表多流程**：设计器绑定表单时填写业务类型标识 `bizType`，注册表 `key` 使用 `主表名::bizType`（如 `biz_expense::major`）。

### Step 1：建表与流程设计器绑定

1. 新建业务表（如 `biz_expense`），预留两个流程字段：
   - `flow_instance_id`（`bigint`，关联流程实例 ID）
   - `status`（`tinyint`，标准状态：`0 草稿 / 1 审批中 / 2 已通过 / 3 已驳回 / 4 已撤销 / 5 已终止`）
2. 进入「流程定义管理 → 流程设计器」绘制流程，绑定主表 `biz_expense`，按节点配置**表单字段权限**（`edit` / `readonly` / `hidden`）与**审批按钮权限**并发布。

### Step 2：后端接入（仅需 3 个薄类）

1. **`ExpenseService extends AbstractBizFlowService<BizExpense>`**
   - 继承 [AbstractBizFlowService.java](src/main/java/com/sk/boot/flowengine/service/AbstractBizFlowService.java) 并实现 5 个抽象方法，即可自动获得**同意 / 驳回 / 转办 / 委派 / 加签 / 减签 / 撤回 / 终止**全套语义、终态状态回写、SHA-256 审计哈希链与 SSE 实时推送。
2. **`ExpenseController extends AbstractBizFlowController<BizExpense>`**（约 50 行）
   - 继承 [AbstractBizFlowController.java](src/main/java/com/sk/boot/flowengine/controller/AbstractBizFlowController.java)，自动暴露草稿、发起、详情与全部 7 个审批端点，并内置**强制当前登录人覆写、单据与任务归属校验、节点按钮权限校验、水平越权（IDOR）防护与 `@RepeatSubmit` 防重**。

```java
@RestController
@RequestMapping("/api/v1/expense")
@RequiredArgsConstructor
public class ExpenseController extends AbstractBizFlowController<BizExpense> {
    private final ExpenseService expenseService;
    private final FlowEngineService flowEngineService;

    @Override protected AbstractBizFlowService<BizExpense> getBizService() { return expenseService; }
    @Override protected FlowEngineService getFlowEngineService() { return flowEngineService; }
    @Override protected BizExpense doSaveDraft(BizExpense req) { return expenseService.saveDraft(req); }
    @Override protected BizExpense doStartFlow(BizExpense req) { return expenseService.startFlow(req); }
}
```

3. **`ExpenseBizFlowHandler implements BizFlowHandler`**（加 `@Component` 自动发现）
   - 实现 [BizFlowHandler.java](src/main/java/com/sk/boot/flowengine/spi/BizFlowHandler.java)，注册 `getMainTable()`、待办/首页语义化标题 `buildBizTitle()`、超时自动审批/通用入口状态回调 `onFlowStatusChanged()`，以及可选的表单路径树与节点监听器。

### Step 3：前端接入（1 个业务卡片组件 + 2 处注册）

1. 在 `ui/src/views/workflow/detail/components/` 下新增 `ExpenseBizCard.vue`（约定接收 `props: { bizData, fieldPermissions }`，联动 `useFieldPermission` 自动控制字段读写与显隐）。
2. 在 [bizCardRegistry.ts](ui/src/views/workflow/detail/bizCardRegistry.ts) 注册表单卡片与状态映射：

```ts
biz_expense: {
  mainTable: "biz_expense",
  title: "报销申请单",
  fetchByInstanceId: getExpenseByInstanceId,
  component: () => import("./components/ExpenseBizCard.vue"),
},
```

3. 在 [bizApprovalRegistry.ts](ui/src/views/workflow/detail/bizApprovalRegistry.ts) 注册 7 个业务审批 API（确保审批时同步回写业务表状态）：

```ts
biz_expense: {
  approve: approveExpense, revoke: revokeExpense, terminate: terminateExpense,
  transfer: transferExpense, delegate: delegateExpense, addSign: addSignExpense, reduction: reductionExpense,
},
```

完成后，通用的发起页、我的待办、我的已办、抄送列表、审批详情页与实时流程图均**自动适配该业务**。

### Step 4：可选底座扩展（SPI 即插即用）

- **业务附件权限**：实现 [BizAttachmentHandler.java](src/main/java/com/sk/boot/support/file/spi/BizAttachmentHandler.java)，接入上传、下载与在线编辑权限控制。
- **单据打印套打**：实现 [PrintDataProvider.java](src/main/java/com/sk/boot/support/print/spi/PrintDataProvider.java)，即可在模板中心配置并一键套打。

> **完整样板参考（请假审批 `biz_leave_request`）**：
> - 后端：[LeaveRequestController.java](src/main/java/com/sk/boot/biz/leave/controller/LeaveRequestController.java) · [LeaveRequestService.java](src/main/java/com/sk/boot/biz/leave/service/LeaveRequestService.java) · [LeaveBizFlowHandler.java](src/main/java/com/sk/boot/biz/leave/flow/LeaveBizFlowHandler.java) · [LeaveAttachmentHandler.java](src/main/java/com/sk/boot/biz/leave/flow/LeaveAttachmentHandler.java) · [LeavePrintDataProvider.java](src/main/java/com/sk/boot/biz/leave/flow/LeavePrintDataProvider.java)
> - 前端：[LeaveBizCard.vue](ui/src/views/workflow/detail/components/LeaveBizCard.vue) · [bizCardRegistry.ts](ui/src/views/workflow/detail/bizCardRegistry.ts) · [bizApprovalRegistry.ts](ui/src/views/workflow/detail/bizApprovalRegistry.ts)

---

## 六、系统预览

### 1. 登录与多主题工作台

![统一身份认证登录页](docs/images/preview/login.jpg)

| 工作台首页 | 项目配置（多套蓝系主题与布局） |
| :---: | :---: |
| ![工作台首页：待办概览、访问趋势与系统动态](docs/images/preview/dashboard.jpg) | ![项目配置：多套蓝系主题、导航布局与页签风格实时切换](docs/images/preview/theme-settings.jpg) |

### 2. 工作流引擎与全周期审批

| 可视化流程设计器 | 流程定义管理与多版本发布保护 |
| :---: | :---: |
| ![可视化流程设计器：拖拽编排互斥/并行/包含网关与会签节点](docs/images/preview/workflow-designer.jpg) | ![流程定义管理：发布/激活/挂起与运行中实例版本隔离保护](docs/images/preview/workflow-manage.jpg) |

| 流程审批详情与审计轨迹 | 实时可视化流程图 |
| :---: | :---: |
| ![流程审批详情：动态表单、附件在线编辑/套打与完整审批轨迹](docs/images/preview/workflow-detail.jpg) | ![实时可视化流程图：已走过/当前/未走三态高亮与悬停详情](docs/images/preview/workflow-chart.jpg) |

### 3. 权限治理与基础底座

| 组织架构与用户管理 | 打印模板与在线套打预览 |
| :---: | :---: |
| ![组织架构与用户管理：部门树联动筛选与角色权限分配](docs/images/preview/system-user.jpg) | ![打印模板中心：HTML / PDF 模板配置与在线套打预览测试](docs/images/preview/print-template.jpg) |

---

## 七、快速开始

### 环境要求

- JDK 17+
- Maven 3.8+
- MySQL 8.0+（数据库名：`sk_flowboot`）
- Redis 6.0+
- Node.js 18+ & pnpm（前端）

### 1. 一键启动基础中间件（可选）

使用内置 `docker-compose` 启动 MySQL 8.0、Redis 7.2 与 MinIO，并自动初始化数据库表与演示数据：

```bash
cd docker
docker compose -f ./docker-compose.yml -p sk-flowboot up -d
```

> 若使用已有 MySQL 实例，请直接执行全量脚本：[sql/init.sql](sql/init.sql)（包含建库 `sk_flowboot`、40 张全量表结构及演示数据）。

### 2. 配置与启动后端

默认开发配置位于 [application-dev.yml](src/main/resources/application-dev.yml)，支持通过环境变量覆盖连接信息（本地私有调试可新建 `src/main/resources/application-local.yml`，已在 `.gitignore` 中排除）：

| 环境变量 | 说明 | 默认值 |
| --- | --- | --- |
| `DB_HOST` / `DB_PORT` / `DB_NAME` | MySQL 地址、端口与库名 | `localhost` / `3306` / `sk_flowboot` |
| `DB_USER` / `DB_PASSWORD` | MySQL 账号与密码 | `root` / `123456` |
| `REDIS_HOST` / `REDIS_PORT` / `REDIS_PASSWORD` | Redis 连接配置 | `localhost` / `6379` / `123456` |

```bash
mvn spring-boot:run
```

- 后端接口地址：`http://localhost:8000`
- Swagger / Knife4j 接口文档：`http://localhost:8000/doc.html`

### 3. 启动前端

```bash
cd ui
pnpm install
pnpm dev
```

- 访问地址：`http://localhost:3000`
- 默认管理员账号：`admin` / `123456`

---

## 八、目录结构

```text
sk-flowboot/
├── docker/            # Docker / docker-compose 中间件编排
├── docs/              # 项目预览图等静态资源
├── sql/               # 数据库全量初始化脚本（init.sql）
├── src/
│   └── main/java/
│       ├── com/sk/boot/
│       │   ├── auth/        # 认证与多端登录（账号/短信/扫码/小程序）
│       │   ├── biz/         # 业务模块示例（请假审批 LeaveRequest）
│       │   ├── codegen/     # 代码生成器
│       │   ├── common/      # 公共枚举、异常、统一响应与工具类
│       │   ├── config/      # Security / Redis / OSS / Mail / OpenAPI 配置
│       │   ├── flowengine/  # Warm-Flow 门面封装、动态办理人与业务 SPI
│       │   ├── support/     # 底座能力（file / print / message / sse / mail / sms）
│       │   ├── system/      # 系统管理（用户 / 角色 / 菜单 / 部门 / 字典 / 看板）
│       │   ├── trail/       # 审计轨迹（SHA-256 哈希链）
│       │   └── SkFlowBootApplication.java
│       └── org/dromara/warm/  # Warm-Flow 1.8.9 内核源码（Spring Boot 4 适配版）
└── ui/                # Vue 3 + Vite + Element Plus 管理后台前端
```

---

## 九、开源许可

本项目主体采用 **Apache License 2.0** 发布（见根目录 [LICENSE](LICENSE)），前端工程 `ui/` 保留 **MIT License**（见 [ui/LICENSE](ui/LICENSE)）；完整上游署名与各组件许可说明见根目录 [NOTICE](NOTICE)。
