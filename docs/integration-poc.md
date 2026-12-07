# Integration 与 Agent 边界 PoC

本文件是赵佑赫负责的 `integration` 模块与 Agent 只读边界的**契约与复现说明**。
接口和错误码在此冻结；变更前必须先通知罗强与齐欣然。

## 1. 范围

- 模拟四类校园外部系统：身份（IDENTITY）、场地（VENUE）、设备（ASSET）、审批（APPROVAL）。
- 每条外部数据都带来源系统、版本、同步时间和有效期（TTL）。
- 提供故障开关，可主动制造**过期、超时、外部冲突**，用于演示和自动化测试。
- Agent 只能查询与生成候选，任何业务写入都会被拒绝。
- **不接入真实校园系统，不写入真实场地或资产。**

## 2. 数据新鲜度

| 项 | 约定 |
|---|---|
| 默认 TTL | `PT10M`（`integration.snapshot.ttl` 可覆盖） |
| 判定 | `syncedAt + ttl` 早于当前时间即为过期 |
| 过期后果 | 确认接口返回 `409 EXTERNAL_DATA_EXPIRED`，不写入承诺 |
| 恢复方式 | `POST /api/integration/sync` 重新同步 |

启动时 `IntegrationBootstrap` 会自动同步一次，保证正常流程开箱可用。

## 3. 接口

| 方法 | 路径 | 用途 |
|---|---|---|
| `GET` | `/api/integration/sources` | 四类来源的来源系统、版本、同步时间、过期标记 |
| `POST` | `/api/integration/sync` | 重新同步全部来源，或 body `{"source":"VENUE"}` 只同步一个 |
| `GET` | `/api/integration/faults` | 查看当前故障开关 |
| `PUT` | `/api/integration/faults` | 设置故障：`{"source":"VENUE","mode":"STALE"}` |
| `GET` | `/api/integration/venues` | 外部场地快照 |
| `GET` | `/api/integration/assets` | 外部设备快照 |
| `GET` | `/api/integration/identity/{userId}` | 模拟校园身份（含角色） |

故障模式：

| 模式 | 含义 | 确认接口表现 |
|---|---|---|
| `NORMAL` | 正常 | 正常确认 |
| `STALE` | 数据未及时刷新 | `409 EXTERNAL_DATA_EXPIRED` |
| `TIMEOUT` | 外部系统不响应 | `503 EXTERNAL_SOURCE_TIMEOUT`（可重试，状态不变） |
| `CONFLICT` | 外部系统显示场地已被占用 | `409 EXTERNAL_RESERVATION_CONFLICT` |

设置 `NORMAL` 会自动重新同步该来源。

## 4. 新增错误码

| 错误码 | HTTP | 触发 |
|---|---|---|
| `EXTERNAL_DATA_EXPIRED` | 409 | 外部快照超过 TTL 仍尝试确认 |
| `EXTERNAL_SOURCE_TIMEOUT` | 503 | 外部来源超时 |
| `EXTERNAL_RESERVATION_CONFLICT` | 409 | 外部系统显示场地已被占用 |
| `EXTERNAL_VENUE_NOT_FOUND` | 404 | 外部快照中没有该场地 |
| `EXTERNAL_VENUE_UNAVAILABLE` | 409 | 外部快照显示场地维护或停用 |
| `EXTERNAL_IDENTITY_NOT_FOUND` | 404 | 身份快照中没有该用户 |
| `INVALID_SOURCE` / `INVALID_FAULT_MODE` | 400 | 故障开关参数非法 |
| `AGENT_WRITE_FORBIDDEN` | 403 | Agent 身份调用写接口 |

## 5. Agent 只读边界

调用方通过请求头 `X-Actor-Role: AGENT` 声明自己是 Agent。此时：

- 允许：所有 `GET`、`POST /api/agent/plan`。
- 拒绝：`POST /api/activities`、`POST /api/activities/{id}/submit`、
  `POST /api/activities/{id}/confirm`、`POST /api/approvals/{id}/decision` 等一切写入，
  返回 `403 AGENT_WRITE_FORBIDDEN`。
- 测试同时做静态校验：`agent` 包内除 `/api/agent/plan` 外不得出现写端点。

真实身份认证不在范围内，这里是可测试的权限替身。

## 6. 三个关键失败场景的复现步骤

一键脚本会自己创建活动、跑完三次审批，再依次触发三种故障并校验结果：

```powershell
# 终端 1：启动后端（保持运行）
.\scripts\run-backend.ps1

# 终端 2：执行五个场景
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\poc\fault-scenarios.ps1
```

脚本退出码为 0 表示全部符合预期；任何一项不符会打印 FAIL 并返回 1。

| 步骤 | 操作 | 期望 |
|---|---|---|
| 1 | `PUT /api/integration/faults` `VENUE/STALE` + `POST /sync` | `GET /api/integration/sources` 中 `VENUE.stale=true` |
| 2 | `POST /api/activities/{id}/confirm` | `409 EXTERNAL_DATA_EXPIRED`，活动仍为 `APPROVAL_PASSED`，无承诺 |
| 3 | 切 `VENUE/TIMEOUT` 后再次确认 | `503 EXTERNAL_SOURCE_TIMEOUT`，可重试 |
| 4 | 切 `VENUE/CONFLICT` 后再次确认 | `409 EXTERNAL_RESERVATION_CONFLICT` |
| 5 | 切回 `NORMAL` 后确认两次（同一 `requestId`） | 两次均 `200`，返回同一条承诺，活动 `CONFIRMED` |
| 6 | 用 `X-Actor-Role: AGENT` 调用 `submit` | `403 AGENT_WRITE_FORBIDDEN`；`/api/agent/plan` 仍 `200` |

2026-12-03 实测输出（后端 `localhost:8080`）：

```text
== scenario 1: expired external data -> 409 EXTERNAL_DATA_EXPIRED ==
  PASS  source marked stale (True)
  PASS  confirmation rejected (409)
  PASS  error code (EXTERNAL_DATA_EXPIRED)
  PASS  activity status unchanged (APPROVAL_PASSED)
== scenario 2: external timeout -> 503 EXTERNAL_SOURCE_TIMEOUT ==
  PASS  confirmation returns 503 (503)
== scenario 3: external conflict -> 409 EXTERNAL_RESERVATION_CONFLICT ==
  PASS  confirmation rejected (409)
== scenario 4: after recovery -> success and idempotent ==
  PASS  confirmation succeeds (200)
  PASS  same commitment returned (34146008-...)
  PASS  activity is CONFIRMED (CONFIRMED)
== scenario 5: agent write boundary -> 403 AGENT_WRITE_FORBIDDEN ==
  PASS  agent cannot submit (403)
  PASS  agent planning still allowed (200)
all scenarios matched the expectation.
```

2026-12-03 23:17 复核：同一脚本在后端 `localhost:8080` 上 5 个场景全部 PASS，退出码 0。

2026-12-07 23:48 又在 PostgreSQL 16（WSL2 Docker，`SPRING_PROFILES_ACTIVE=postgres`）上复跑同一脚本：
5 个场景全部 PASS，`reservation_commitment` 落库 1 条，四张表由 Hibernate 自动建立。

手工调试接口时可直接用 Swagger UI：`http://localhost:8080/swagger-ui.html`。

## 7. 自动化测试

```powershell
cd backend
mvn test
```

| 测试类 | 覆盖 |
|---|---|
| `CoreFlowIntegrationTest` | 主流程：创建 → 三项审批 → 整单确认，全部走真实接口 |
| `IntegrationFaultPoCTest` | 过期阻断、重新同步恢复、超时、外部冲突 |
| `AgentBoundaryTest` | Agent 越权 403、只读端点放行、agent 包端点与依赖扫描 |
| `DuplicateAndConcurrentConfirmationTest` | 重复确认幂等、并发同场地仅一笔成功 |
| `IntegrationApiTest` | 来源/版本/同步时间/TTL、故障开关、快照查询 |

上面几组用例共用 `support/FlowDriver` 造数据：创建、提交、逐角色审批都调用接口，不直接调 service。

最近一次执行（`clean test`，2026-12-03 23:10 复跑）：

```text
Tests run: 18, Failures: 0, Errors: 0, Skipped: 1
BUILD SUCCESS
```

跳过的一项为"同一幂等键用于其他申请"，等 `feature/backend-core` 合并后再启用。


## 8. 已知限制

- 快照保存在内存中，重启即重同步；PoC 可接受，正式实现应落表。
- 身份是请求头模拟，没有认证与签名。
- 校验位于 Web 拦截器，未下沉到 `commitment` 领域服务；这样可避免改动他人模块，
  正式版应改为端口调用。
- 外部审批来源只提供查询，不参与确认判定。
- 外部场地镜像只包含 PoC 的 `V-A201`、`V-B205`、`V-C301`；新增内部场地必须同步加进
  `MockCampusGateway`，否则确认会返回 `404 EXTERNAL_VENUE_NOT_FOUND`。
