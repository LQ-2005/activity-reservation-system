# 后端主流程交接

## 分支

`feature/backend-core`

## 已完成

- 活动创建、编辑、提交、要求补充和重新提交。
- 场地存在性及容量校验。
- 按风险、人数、开放范围和设备需求生成审批任务。
- 审批批准、驳回、要求补充，以及审批意见校验。
- 审批任务和活动处理的并发锁。
- 全部审批通过后的整单资源确认。
- 场地行锁、时间重叠检查、事务回滚和重复确认幂等。
- 同一申请并发确认只产生一个承诺。
- 活动、审批和资源表索引及 UTC 时间配置。
- H2 本地配置和 PostgreSQL 运行配置。

## API 变化

- 新增 `PUT /api/activities/{id}`，允许编辑 `DRAFT` 或 `NEEDS_INFO` 活动。
- 活动创建和编辑在人数超过场地容量时返回 `VENUE_CAPACITY_EXCEEDED`。
- 驳回或要求补充未填写审批意见时返回 `DECISION_COMMENT_REQUIRED`。
- 重复确认返回已有承诺；错误复用幂等键返回 `IDEMPOTENCY_KEY_REUSED`。

## 启动

```powershell
cd backend
mvn test
```

```powershell
cd ..
.\scripts\run-backend.ps1
```

默认 H2 数据库启动后访问：

- API：`http://localhost:8080/api`
- Swagger：`http://localhost:8080/swagger-ui.html`

PostgreSQL 模式使用 `application-postgres.yml`，数据库结构暂时由 JPA 更新，删除表或字段前需要人工备份。

## 测试范围

自动化测试覆盖：

1. 申请、三项审批和确认完整流程。
2. 场地容量超限。
3. 审批要求补充、活动编辑和重新提交。
4. 审批驳回后不能确认。
5. 相同场地、相同时间的顺序冲突。
6. 两笔请求并发确认时只有一个成功。
7. 同一申请并发重复确认返回同一承诺。

## 未完成

- 前端页面尚未接入新增的编辑和重提接口。
- 尚未接入真实校园身份、场地、资产或审批系统。
- PostgreSQL 容器模式需要在具备 Docker 的环境中完成启动验证。
- 设备审批已建立，但设备实物分配和借还仍由赵佑赫后续模块补齐。
