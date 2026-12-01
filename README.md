# 校园活动场地与设备预约协同系统

Part III 的实现骨架。目标是先完成一条可运行的纵向流程：

`创建活动 -> 生成审批任务 -> 审批 -> 整单资源确认 -> 查看状态`

## 技术栈

- 后端：Java 17、Spring Boot 3、Spring Data JPA
- 数据库：开发环境默认 H2；正式运行使用 PostgreSQL
- 前端：Vue 3、TypeScript、Vite
- 接口文档：Swagger UI

## 目录

```text
activity-reservation-system/
├─ backend/                 Spring Boot 模块化单体
├─ frontend/                Vue 3 前端
├─ docs/                    架构、接口和协作规则
├─ compose.yaml             前后端与 PostgreSQL 容器编排
└─ .env.example             容器环境变量样例
```

## 本地启动

### 1. 后端

```powershell
.\scripts\run-backend.ps1
```

默认使用内存 H2 数据库，启动后：

- API：http://localhost:8080
- Swagger UI：http://localhost:8080/swagger-ui.html

### 2. 前端

```powershell
.\scripts\run-frontend.ps1
```

浏览器打开 http://localhost:5173。Vite 会把 `/api` 代理到
`http://localhost:8080`。

## PostgreSQL 模式

```powershell
cd backend
$env:SPRING_PROFILES_ACTIVE="postgres"
$env:DB_URL="jdbc:postgresql://localhost:5432/campus_activity"
$env:DB_USERNAME="campus"
$env:DB_PASSWORD="campus_dev_password"
mvn spring-boot:run
```

也可以使用：

```powershell
docker compose up --build
```

## 最小演示路径

1. 创建一个技术讲座活动，选择 `V-A201`。
2. 提交申请，查看自动生成的场地、保障或设备审批任务。
3. 逐项审批通过。
4. 执行整单确认，得到唯一资源承诺。
5. 再次确认同一申请，接口返回同一个承诺，不重复占用资源。
6. 另建同一场地和时段的活动，确认时应进入冲突状态。

## 验证命令

```powershell
cd backend
mvn test

cd ..\frontend
npm run build
```

仓库包含 GitHub Actions 配置；推送后会自动执行后端测试和前端生产构建。

## 开发边界

- 当前只验证设计，不接入真实校园系统。
- 校园身份、场地和资产由 Mock 数据与适配器接口模拟。
- Agent 只能查询资源和生成草稿，不能提交、审批或写入资源占用。
- 暂不实现真实统一身份认证、真实场地系统写入和复杂 Agent 规划。

## 协作规则

- `main` 保持可运行。
- 每人使用独立特性分支，合并请求至少由另一名成员审查。
- 每个模块提交时同时提供启动命令、测试命令和未完成事项。
- 详见 `docs/team-workstreams.md`。

