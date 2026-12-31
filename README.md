# 校园活动场地与设备预约协同系统

本仓库是校园活动资源预约协同系统的实现阶段基础框架，设计边界以现有需求规格和系统设计结论为准。

当前框架已经具备：

- Vue 3 + TypeScript 前端与六个角色化工作区骨架。
- 独立资源查询页，支持按时间、名称、位置和编号查询场地及设备。
- Spring Boot 模块化单体后端。
- 活动组合申请、分角色审批、最终校验和整单资源承诺主链路。
- Docker 中的 PostgreSQL 数据库，以及本地与容器化运行配置。
- 30 个场地和 30 类设备的本地图片、开放时间及可用状态数据。
- Flyway 管理的完整业务数据库，覆盖预约、资源、现场、通知、审计和扩展模块。
- 可替换的校园身份、资源和门禁模拟网关。
- 基于确定性查询规则的规划候选接口，为后续 Agent 接入保留只读边界。
- 资源级数据库锁、活动版本控制、整单事务确认和基础权限范围检查。
- 活动签到、设备实物借出、归还验收、异常设备锁定和活动完成闭环。
- 已确认活动的时间、场地和设备变更，受影响资源重新审批后原子切换资源承诺。
- 签到截止后仍未到场的已确认活动自动取消、释放资源，并记录状态历史、操作审计和通知事件。
- 事务型 outbox 通知投递、站内通知列表、未读数量和已读状态。
- 活动状态历史、审批任务历史、关键操作审计以及系统管理员查询页面。
- 管理员控制台摘要、场地/设备新增编辑与停用、版本化预约规则、用户角色和资源范围配置、资源使用统计。
- 设备实物状态维护、维修/保养任务创建、开始、完成、取消和到期自动处理。
- 写接口幂等键、响应重放、并发请求保护和前端网络失败自动重试。
- 通知 outbox 租约、失败退避重试、DEAD 终止状态和错误记录。
- 活动模板：保存常用场地、设备和人数配置，新建申请时一键填充并可停用模板。
- 候补预约：资源冲突时加入候补，资源释放后自动匹配并通知，可转正式申请草稿。
- 替代资源推荐：指定原场地后推荐可用替代场地，并直接带入申请表单。
- 自然语言规划 Agent：通过多轮对话持续修改日期、时段、人数、场地和设备需求，每轮实时重算候选并保存 120 秒快照，采纳后复核资源并预填申请表，由用户确认后保存或提交。
- 全局及资源级预约规则、活动规则快照；提交后的活动按快照执行取消、签到和未到场规则。
- 每日资源使用投影：从资源分配、借出、归还和异常事实生成最近日期统计。

## 目录结构

```text
activity-reservation-system/
├─ backend/                 Spring Boot 后端
├─ frontend/                Vue 3 前端
├─ docs/                    数据库、认证、模拟系统及资源图片说明
├─ scripts/                 Windows 开发脚本
└─ docker-compose.yml       PostgreSQL 与容器化部署示例
```

## 本地启动

各步骤均从包含 docker-compose.yml 的项目根目录打开新终端。使用 Docker 直接运行完整系统时，请参见“容器化运行”。

### 1. 数据库

先启动 PostgreSQL：

```powershell
docker compose -f docker-compose.yml -f docker-compose.dev.yml up -d db
```

### 2. 后端

```powershell
cd backend
mvn spring-boot:run
```

后端直接连接 Docker 中的 PostgreSQL，启动后访问：

- API：`http://localhost:8081/api`
- PostgreSQL：`localhost:5432/activity_reservation`

后端启动时自动执行 Flyway 数据库迁移，并使用 Hibernate `validate`
校验实体与数据库结构。完整表清单见 `docs/database-schema.md`。

### 3. 前端

```powershell
cd frontend
npm install
npm run dev
```

访问 `http://localhost:5173`。Vite 会把 `/api` 代理到本地后端。

也可以从仓库根目录执行：

```powershell
powershell -ExecutionPolicy Bypass -File .\scripts\start-dev.ps1
```

## 登录与模拟校园系统

系统不会连接真实校级身份平台，但登录流程是真实的：账号保存在 PostgreSQL，
密码使用 BCrypt 摘要，登录成功后签发随机 Bearer 会话令牌；数据库只保存令牌的
SHA-256 摘要、过期时间和撤销状态。所有业务接口都要求有效登录会话。

默认开发账号：

| 用户名 | 角色 |
| --- | --- |
| `student` | 活动负责人 |
| `venue` | 场地审批员、活动负责人 |
| `equipment` | 设备管理员、活动负责人 |
| `admin` | 所有角色 |

默认开发密码为 `Activity@2026!`，可通过 `AUTH_DEMO_PASSWORD` 环境变量覆盖。

校园资源、库存和门禁能力通过 `CampusGateway` 端口接入，当前实现为
`MockCampusGateway`，数据位于：

```text
backend/src/main/resources/mock/campus-data.json
```

模拟内容包括：

- 场地、设备类型、库存、开放时间和门禁权限。
- 审批人员的资源管理范围。
- 门禁校验结果。

用户必须在登录页输入账号密码，不能通过修改前端请求头切换角色。后续接入真实统一
身份认证时，只需替换账号和身份提供方适配层，业务权限模型保持不变。

一个账号可以同时拥有多个角色，左侧功能入口和审批任务按角色并集计算。活动创建人
不能审批自己的申请。

## 主要接口

| 方法 | 路径 | 作用 |
| --- | --- | --- |
| POST | `/api/auth/login` | 账号密码登录并签发会话 |
| POST | `/api/auth/register` | 注册活动负责人账号并自动登录 |
| GET | `/api/auth/me` | 获取当前登录身份 |
| POST | `/api/auth/logout` | 撤销当前会话 |
| GET | `/api/meta/bootstrap` | 获取系统与校园集成状态 |
| GET | `/api/resources` | 获取资源和当前可用性 |
| POST | `/api/applications` | 创建组合申请 |
| POST | `/api/applications/{id}/submit` | 提交申请并创建审批任务 |
| GET | `/api/applications/mine` | 查看本人活动 |
| GET | `/api/approval-tasks/inbox` | 查看角色范围内的审批任务 |
| POST | `/api/approval-tasks/{id}/decision` | 批准、驳回或要求补正 |
| POST | `/api/applications/{id}/check-in` | 活动签到 |
| GET | `/api/field/activities` | 查看可执行活动的现场台账 |
| GET | `/api/field/activities/{id}` | 查看签到、设备实物和借还状态 |
| POST | `/api/field/activities/{id}/loans` | 登记设备实物借出 |
| POST | `/api/field/loans/{id}/return` | 登记归还和验收结果 |
| POST | `/api/field/activities/{id}/complete` | 完成设备已结清的活动 |
| POST | `/api/applications/{id}/changes` | 为已确认活动提交变更申请 |
| GET | `/api/change-requests/mine` | 查看本人提交的活动变更 |
| GET | `/api/change-requests/inbox` | 查看待处理的变更审批项 |
| POST | `/api/change-requests/items/{id}/decision` | 处理活动变更审批 |
| GET | `/api/notifications` | 查看当前账号的站内通知 |
| GET | `/api/notifications/unread-count` | 获取未读通知数量 |
| POST | `/api/notifications/{id}/read` | 将单条通知标为已读 |
| POST | `/api/notifications/read-all` | 将全部通知标为已读 |
| GET | `/api/admin/status-history` | 查询活动状态变化历史 |
| GET | `/api/admin/approval-history` | 查询审批任务历史 |
| GET | `/api/admin/audit-log` | 查询关键操作审计 |
| GET | `/api/admin/overview` | 获取管理摘要和资源使用统计 |
| GET/POST | `/api/admin/resources` | 查看或新增资源 |
| PUT | `/api/admin/resources/{type}/{code}` | 编辑场地或设备 |
| GET/PUT | `/api/admin/rules` | 查看或更新版本化预约规则 |
| GET | `/api/admin/users` | 查看账号角色和资源范围 |
| PUT | `/api/admin/users/{id}/permissions` | 修改用户角色和资源范围 |
| GET | `/api/admin/assets` | 查看设备实物状态 |
| PUT | `/api/admin/assets/{id}` | 修改设备实物状态、位置和备注 |
| GET/POST | `/api/admin/maintenance` | 查看或创建设备维护任务 |
| PUT | `/api/admin/maintenance/{id}/status` | 开始、完成或取消维护任务 |
| GET | `/api/templates/mine` | 查看本人可用的活动模板 |
| POST | `/api/templates` | 将常用配置保存为活动模板 |
| POST | `/api/templates/{id}/use` | 应用模板并记录使用次数 |
| DELETE | `/api/templates/{id}` | 停用活动模板 |
| GET | `/api/waitlists/mine` | 查看本人候补申请 |
| POST | `/api/waitlists` | 加入候补预约 |
| POST | `/api/waitlists/{id}/cancel` | 取消候补 |
| POST | `/api/waitlists/{id}/create-draft` | 根据候补条件创建申请草稿 |
| POST | `/api/agent/plan` | 通过自然语言生成只读候选方案 |
| POST | `/api/agent/sessions/{id}/candidates/{snapshotId}/select` | 采用候选方案 |
| POST | `/api/agent/plan` | 自然语言条件提取与只读候选生成 |
| GET | `/api/planning/candidates` | 生成只读资源候选 |

除登录和系统状态接口外，其余接口必须携带登录响应中的会话令牌：

```http
Authorization: Bearer <accessToken>
```

## 容器化运行

在“源代码”目录执行以下命令。Docker 会构建前后端，仅在本机开放网页端口 5173。后端和数据库通过容器内部网络通信。服务就绪后打开 http://127.0.0.1:5173/login，演示账号见报告第 3.2 节。

```powershell
docker compose up -d --build
```

首次构建需要联网下载镜像和依赖。执行 `docker compose ps` 可查看服务状态，执行 `docker compose down` 可停止服务并保留数据。单独启动数据库供本地开发或测试时，按上文“数据库”一节加载开发配置，将数据库映射到本机 5432 端口。

## 验证

```powershell
docker compose -f docker-compose.yml -f docker-compose.dev.yml up -d db

cd backend
mvn test

cd ..\frontend
npm run type-check
npm run build
```

## 当前边界

- 校园身份、资源和门禁均为模拟实现，不代表真实校级接口。
- 第 4 部分列出了本地并发、权限、状态一致性与智能规划的验证范围及局限。
- 智能规划的语义理解固定调用真实远程模型；资源可用性、冲突判断和候选校验始终由后端确定性规则完成。

## 远程智能规划模型

智能规划通过 HTTPS 调用 OpenAI Compatible 的远程 `/chat/completions` 服务。复制 `.env.example` 为 `.env`，按所选服务填写：

```dotenv
AGENT_BASE_URL=https://api.deepseek.com/v1
AGENT_API_KEY=你的密钥
AGENT_MODEL=deepseek-chat
AGENT_TIMEOUT_SECONDS=30
```

也可使用通义千问：

```dotenv
AGENT_BASE_URL=https://dashscope.aliyuncs.com/compatible-mode/v1
AGENT_API_KEY=你的密钥
AGENT_MODEL=qwen-plus
```

`scripts/start-dev.ps1` 会自动读取 `.env`；Docker Compose 同样会读取该文件。密钥不会写入数据库、前端代码或接口响应。

系统不会伪装模型结果：缺少配置、认证失败、超时、服务异常或返回格式错误时，自然语言规划会直接提示失败；用户仍可使用“条件规划”或手动申请。模型每轮接收最近对话、当前规划和用户最新消息，只输出更新后的条件与简短回复；资源候选由后端重新校验。模型不接收密码、会话凭证或联系人信息，也不具备提交、审批、取消或修改资源的工具。
