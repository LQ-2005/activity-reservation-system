# 认证设计

## 登录流程

1. 用户向 `POST /api/auth/login` 提交用户名和密码。
2. 后端从 `auth_account` 读取账号和 BCrypt 密码摘要。
3. 连续失败 5 次后锁定账号 15 分钟。
4. 验证成功后生成 32 字节随机令牌，仅向客户端返回一次。
5. 数据库 `auth_session` 保存令牌的 SHA-256 摘要和过期时间，不保存明文令牌。
6. 后续请求通过 `Authorization: Bearer <token>` 认证。

新用户通过 `POST /api/auth/register` 创建活动负责人账号。注册成功后系统直接签发
会话并进入系统，管理员可在后续权限管理中调整角色。

## 权限来源

- `campus_user_projection` 提供用户身份和角色。
- `campus_user_role` 保存账号拥有的多个角色。
- `campus_user_resource_scope` 提供审批与管理资源范围。
- `campus_door_permission` 提供签到门禁校验范围。

## 会话生命周期

- 默认有效期为 8 小时，可通过 `AUTH_SESSION_HOURS` 调整。
- 退出登录会立即撤销会话。
- 服务端每次认证都会检查令牌摘要、有效期、账号启用状态和撤销状态。
- 前端只把令牌保存在当前标签页的 `sessionStorage`，不写入 `localStorage`。

账号权限取全部角色的并集。例如一个账号可以同时是活动负责人和场地审批员；它既能
创建活动，也能审批其他负责人提交的场地申请，但不能审批自己创建的活动。

## 开发账号

登录账号由启动引导程序创建，默认密码通过 `AUTH_DEMO_PASSWORD` 配置。
生产环境应关闭自动创建或接入真实统一身份认证，并替换默认凭据。
