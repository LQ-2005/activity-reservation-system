# API 契约

基础地址：`http://localhost:8080`

## 活动和审批

| 方法 | 路径 | 用途 |
|---|---|---|
| `GET` | `/api/resources` | 获取 Mock 场地和设备目录 |
| `POST` | `/api/activities` | 创建活动草稿 |
| `GET` | `/api/activities` | 查询活动列表 |
| `GET` | `/api/activities/{id}` | 查询活动详情与状态 |
| `PUT` | `/api/activities/{id}` | 编辑草稿或要求补充的活动 |
| `POST` | `/api/activities/{id}/submit` | 提交申请并生成审批任务 |
| `GET` | `/api/approvals?assigneeRole=...&status=PENDING` | 查询角色待办 |
| `POST` | `/api/approvals/{id}/decision` | 批准、驳回或要求补充 |
| `POST` | `/api/activities/{id}/confirm` | 校验并形成整单资源承诺 |
| `GET` | `/api/activities/{id}/commitment` | 查询有效承诺 |
| `POST` | `/api/agent/plan` | 生成只读候选，不保存资源 |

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

## 业务规则

- 创建或编辑活动时，参与人数不能超过所选场地容量。
- 只有 `DRAFT` 或 `NEEDS_INFO` 状态的活动可以编辑和重新提交。
- `REJECTED` 和 `NEEDS_INFO` 审批必须填写意见。
- 重新提交会删除旧审批任务，并按照最新活动信息重新生成审批任务。
- 审批未全部通过时，确认接口返回 `409 APPROVAL_NOT_COMPLETE`。
- 同一场地时间重叠时，确认接口返回 `409 RESERVATION_CONFLICT`，活动进入 `CONFLICT`。
- 同一申请重复确认返回已有承诺；同一幂等键用于其他申请时返回 `409 IDEMPOTENCY_KEY_REUSED`。

