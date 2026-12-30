<div align="center">
  <img src="docs/images/logo/logo.png" width="84" height="84" alt="SK-FlowBoot Logo" />
  <h1>SK-FlowBoot</h1>
  <p>English | <a href="README.md">简体中文</a></p>
  <p>
    <a href="https://github.com/huahuafg/sk-flowboot/actions/workflows/ci.yml"><img src="https://img.shields.io/github/actions/workflow/status/huahuafg/sk-flowboot/ci.yml?branch=main&style=flat-square&label=CI" alt="CI" /></a>
    <a href="https://github.com/huahuafg/sk-flowboot/releases"><img src="https://img.shields.io/github/v/release/huahuafg/sk-flowboot?include_prereleases&style=flat-square&label=Release" alt="Release" /></a>
    <a href="https://github.com/huahuafg/sk-flowboot/stargazers"><img src="https://img.shields.io/github/stars/huahuafg/sk-flowboot?style=flat-square&label=Stars" alt="Stars" /></a>
    <img src="https://img.shields.io/badge/Java-17-orange?style=flat-square&logo=openjdk" alt="Java 17" />
    <img src="https://img.shields.io/badge/Spring%20Boot-4.0.10-6DB33F?style=flat-square&logo=springboot" alt="Spring Boot 4.0.10" />
    <img src="https://img.shields.io/badge/Vue-3.5-4FC08D?style=flat-square&logo=vuedotjs" alt="Vue 3.5" />
    <img src="https://img.shields.io/badge/License-Apache--2.0%20%2F%20MIT-green?style=flat-square" alt="License" />
  </p>
</div>

> **`SK-FlowBoot`** (`SK` = **Secure & Keel**) — An enterprise-grade lightweight workflow & tamper-evident audit scaffolding base (for Audit / OA / Risk-Control systems), built with **Spring Boot 4.0.10 + Vue 3**. It embeds the **Warm-Flow** workflow engine behind the `com.sk.boot.flowengine` facade, along with an **append-only SHA-256 audit hash chain**, **CAS-deduplicated versioned file center**, **print templates**, and **message center**. Upstream attributions and license notices are documented in [NOTICE](NOTICE).

## Key Features

- **Modern Stack**: Java 17 + Spring Boot 4.0.10 + Spring Security + MyBatis-Plus 3.5.15; Vue 3.5 + Vite 8 + Element Plus 2.14 + Pinia + TypeScript.
- **Multi-Channel Authentication**:
  - **Username & Password** with 2x anti-aliased graphic captcha.
  - **SMS Verification Login** (`POST /api/v1/auth/sms/code`, `POST /api/v1/auth/sms/login`) with rate limiting, cooldown, and atomic verification; automatically uses dev code `1234` when `sms.aliyun.*` remains placeholder values.
  - **WeChat Open Platform QR Login** (`GET /api/v1/auth/wechat-open/authorize-url`, `callback`, `exchange`, `send-code`, `bind`) protected by one-time Redis `state` / `ticket` / `bindKey` credentials (tokens never appear in 302 URLs), with built-in callback and phone-binding pages (`#/social-callback`, `#/social-bind`). Configured via `wx.open.*` (separate from `wx.miniapp`).
- **5-Level RBAC**: Data scope, menu, button, API, and form-field permissions.
- **Workflow Engine Facade (`flowengine`)**: Wraps Warm-Flow 1.8.9 (start, approve, reject, reject-to-node with impact preview, transfer, delegate, add/reduce sign, terminate, CC, timeout auto-approve) with dynamic `mainTable`-based process resolution.
- **Tamper-Evident Audit Trail (`trail`)**: Append-only SHA-256 hash chain (`flw_audit_operation`) for verifiable approval logs.
- **Enterprise Support Services (`support`)**:
  - **File Center**: SHA-256 content-addressable deduplication, multi-versioning & rollback, chunked upload, magic-number validation, and business attachment binding (`BizAttachment`).
  - **Print & Message Center**: Template management, print data SPI, and in-app notifications.

## Rapid Business Onboarding

Adding a new workflow-backed business table requires **zero changes** to the engine core or shared approval views (todo / done / CC / detail / live chart), decoupled by `mainTable` (and optional `mainTable::bizType` for multi-flow tables):

1. **Schema & Designer**: Add `flow_instance_id` and `status` columns to your table, draw the process in the visual designer, bind `mainTable`, configure node field permissions (`edit` / `readonly` / `hidden`), and publish.
2. **Backend (3 thin classes)**:
   - `XxxService extends AbstractBizFlowService<T>` (7 approval actions, status sync, SHA-256 trail, SSE push).
   - `XxxController extends AbstractBizFlowController<T>` (draft/start/detail + 7 approval endpoints with handler enforcement, binding check, IDOR guard, and `@RepeatSubmit`).
   - `XxxBizFlowHandler implements BizFlowHandler` (`@Component` SPI for `mainTable`, semantic todo titles, timeout/status callbacks, designer form tree & listeners).
3. **Frontend (1 card + 2 registries)**: Add `XxxBizCard.vue` (`props: { bizData, fieldPermissions }`), then register it in `bizCardRegistry.ts` and `bizApprovalRegistry.ts`.
4. **Optional SPIs**: Plug in `BizAttachmentHandler` (attachment permissions) and `PrintDataProvider` (print templates). See `com.sk.boot.biz.leave` for the complete reference implementation.

## Preview

![Login](docs/images/preview/login.jpg)

| Dashboard | Theme & Layout Settings |
| :---: | :---: |
| ![Dashboard](docs/images/preview/dashboard.jpg) | ![Theme Settings](docs/images/preview/theme-settings.jpg) |

| Workflow Designer | Process Definitions & Versioning |
| :---: | :---: |
| ![Workflow Designer](docs/images/preview/workflow-designer.jpg) | ![Workflow Management](docs/images/preview/workflow-manage.jpg) |

| Approval Detail & Audit Trail | Live Process Chart |
| :---: | :---: |
| ![Workflow Detail](docs/images/preview/workflow-detail.jpg) | ![Workflow Chart](docs/images/preview/workflow-chart.jpg) |

| Organization & User Management | Print Template Preview |
| :---: | :---: |
| ![System User](docs/images/preview/system-user.jpg) | ![Print Template](docs/images/preview/print-template.jpg) |

## Quick Start

1. **Start Middleware (Optional)**:
   ```bash
   cd docker
   docker compose up -d
   ```
   Or manually execute `sql/init.sql` against MySQL 8.0+ (`sk_flowboot`).

2. **Start Backend**:
   Configure `src/main/resources/application-dev.yml` (or override via `DB_HOST`, `DB_USER`, `DB_PASSWORD`, `REDIS_HOST`, `REDIS_PASSWORD` env vars), then run:
   ```bash
   mvn spring-boot:run
   ```
   - API Docs (Knife4j): http://localhost:8000/doc.html

3. **Start Frontend**:
   ```bash
   cd ui
   pnpm install
   pnpm dev
   ```
   - Admin Console: http://localhost:3000 (`admin` / `123456`)

## License

The main repository is licensed under the **Apache License 2.0** ([LICENSE](LICENSE)), and `ui/` retains the **MIT License** ([ui/LICENSE](ui/LICENSE)). See [NOTICE](NOTICE) for complete upstream attributions and third-party notices.
