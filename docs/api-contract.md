# API 契约

基础地址：`http://localhost:8080`

## 活动和审批

| 方法 | 路径 | 用途 |
|---|---|---|
| `GET` | `/api/resources` | 获取 Mock 场地和设备目录 |
| `POST` | `/api/activities` | 创建活动草稿 |
| `GET` | `/api/activities` | 查询活动列表 |
| `GET` | `/api/activities/{id}` | 查询活动详情与状态 |
| `POST` | `/api/activities/{id}/submit` | 提交申请并生成审批任务 |
| `GET` | `/api/approvals?assigneeRole=...&status=PENDING` | 查询角色待办 |
| `POST` | `/api/approvals/{id}/decision` | 批准、驳回或要求补充 |
| `POST` | `/api/activities/{id}/confirm` | 校验并形成整单资源承诺 |
| `GET` | `/api/activities/{id}/commitment` | 查询有效承诺 |
| `POST` | `/api/agent/plan` | 生成只读候选，不保存资源 |
| `GET` | `/api/integration/sources` | 外部来源、版本、同步时间与过期标记 |
| `POST` | `/api/integration/sync` | 重新同步外部数据 |
| `GET` | `/api/integration/faults` | 查看故障开关 |
| `PUT` | `/api/integration/faults` | 设置过期/超时/外部冲突故障 |
| `GET` | `/api/integration/venues` | 外部场地快照 |
| `GET` | `/api/integration/assets` | 外部设备快照 |
| `GET` | `/api/integration/identity/{userId}` | 模拟校园身份与角色 |

`/api/integration/**` 由赵佑赫负责，详见 `docs/integration-poc.md`。

## 状态

活动状态：

```text
DRAFT
  -> PENDING_APPROVAL
  -> NEEDS_INFO -> PENDING_APPROVAL
  -> REJECTED
  -> APPROVAL_PASSED
  -> CONFIRMED
  -> CONFLICT
```

审批状态：`PENDING`、`APPROVED`、`REJECTED`、`NEEDS_INFO`。

## 创建活动示例

```json
{
  "title": "校园技术讲座",
  "activityType": "LECTURE",
  "organizerRef": "club-demo",
  "participantCount": 60,
  "openScope": "CAMPUS",
  "riskLevel": "MEDIUM",
  "venueId": "V-A201",
  "requiresEquipment": true,
  "startAt": "2026-12-10T10:00:00Z",
  "endAt": "2026-12-10T12:00:00Z"
}
```

## 确认请求

```json
{
  "requestId": "client-generated-idempotency-key"
}
```

所有错误采用：

```json
{
  "code": "RESERVATION_CONFLICT",
  "message": "The venue is already committed for the requested time",
  "timestamp": "2026-12-01T08:00:00Z"
}
```

## 集成与 Agent 边界（赵佑赫）

外部数据校验在确认接口之前执行，错误码：

| 错误码 | HTTP | 触发 |
|---|---|---|
| `EXTERNAL_DATA_EXPIRED` | 409 | 外部快照过期，需重新同步 |
| `EXTERNAL_SOURCE_TIMEOUT` | 503 | 外部系统超时，可重试 |
| `EXTERNAL_RESERVATION_CONFLICT` | 409 | 外部系统显示场地已被占用 |
| `EXTERNAL_VENUE_NOT_FOUND` | 404 | 外部快照缺少该场地 |
| `AGENT_WRITE_FORBIDDEN` | 403 | Agent 身份调用写接口 |

请求头 `X-Actor-Role: AGENT` 表示 Agent 身份：只允许 `GET` 与
`POST /api/agent/plan`，其余写接口返回 403。

