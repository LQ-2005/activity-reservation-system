# 数据库结构

数据库由 Flyway 管理，完整基线位于
`backend/src/main/resources/db/migration/V1__complete_system_schema.sql`，
现场执行生命周期约束由 `V5__field_operations_lifecycle.sql` 升级，
活动变更流程字段和约束由 `V6__activity_change_workflow.sql` 升级。
站内通知收件箱由 `V7__user_notifications.sql` 增加。
活动变更审批意见和审批历史查询支持由 `V8__change_approval_history.sql` 升级。
管理员维护资源标记和用户范围配置状态由 `V9__admin_managed_resources.sql` 增加。

V10 保存智能规划对话。V11 增加活动场景、审批依据、现场负责人、冲突原因和来源记录。V12 增加变更安全审核及人工核对版本。

## 核心预约

- `activity_applications`：活动申请和整单生命周期。
- `resource_demands`：活动需要的场地和设备类型。
- `approval_tasks`：场地、设备、活动指导和安全保障审批任务。
- `resource_commitments`：活动的正式资源承诺。
- `resource_allocations`：资源承诺内的时段与数量分配。
- `resource_locks`：确认事务使用的资源级锁。

## 校园资源与身份投影

- `campus_source` 保存四种模拟来源的状态、版本和最近同步时间。
- `campus_course` 保存教务课程，录入课程和确认活动按相同场地键串行检查占用。

- `resource_catalog`：场地和设备类型目录，包含开放时间、库存与 `image_url` 图片字段。
- `equipment_asset`：逐件设备实物。
- `campus_user_projection`：校园身份只读投影。
- `campus_user_role`：账号拥有的多个角色。
- `campus_user_resource_scope`：用户资源审批或管理范围。
- `campus_door_permission`：用户门禁权限。
- `auth_account`：可登录账号、BCrypt 密码摘要和锁定状态。
- `auth_session`：服务端会话令牌摘要、有效期和撤销状态。

## 规则与历史

- `booking_rule`：可版本化的预约规则。
- `booking_rule_snapshot`：申请提交时的规则快照。
- `activity_status_history`：活动状态变化历史。
- `approval_task_history`：审批任务多轮处理历史。
- `operation_audit`：追加式关键操作审计。

## 生命周期与现场执行

- `activity_change_request`：改期、换场地和设备调整请求。
- `change_request_item`：变更前后资源与时段。
- `check_in_record`：现场签到及门禁结果。
- `equipment_loan`：设备实物借出。
- `equipment_return`：归还验收结果。
- `equipment_maintenance`：保养、维修和停用区间。

## 可靠性与扩展

- `notification_outbox`：通知事务型 outbox。
- `user_notification`：投递后的站内通知及已读状态。
- `idempotency_record`：命令幂等结果。
- `activity_template`：活动模板。
- `activity_template_resource`：模板资源项。
- `waitlist_request`：候补申请。
- `waitlist_resource_need`：候补资源条件。
- `waitlist_match`：候补匹配与通知结果。
- `agent_planning_session`：短期规划会话。
- `agent_conversation_message`：规划会话中的用户消息与助手回复。
- `agent_candidate_snapshot`：短期候选快照。
- `resource_usage_daily`：可重建的按日资源统计投影。

## 一致性约束

- 活动申请、审批任务、规则快照、变更和现场记录均使用 UUID 关联。
- 活动只能存在一个 `ACTIVE` 资源承诺；释放后可以生成新的承诺版本。
- 设备实物借出根据活动、分配、资产和归还记录保持关联。
- 同一资源键的锁记录唯一。
- 规划候选和静态统计属于投影数据，可从事实表重建。
