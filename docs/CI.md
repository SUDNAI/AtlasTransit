# 自动化测试与端到端验收

[工作流](../.github/workflows/ci.yml) · [前端用例](../frontend/tests/) · [浏览器场景](../frontend/e2e/smoke.mjs) · [复现指南](REPRODUCE.md)

推送到 main、portfolio、p2-ci、release-v0.1.0，提交拉取请求或手动触发时，工作流在 GitHub 托管的 Ubuntu 运行器上执行。工作流仅申请仓库内容读取权限，无需连接个人数据库或配置云服务密钥。仓库当前的本机验收记录与 GitHub 运行状态分开维护。

| 任务 | 检查内容 | 失败时优先排查 |
| --- | --- | --- |
| frontend | Node 24、npm ci、测试类型检查、Vitest、真实 API 模式生产构建 | 锁文件、依赖引擎要求、失败组件 |
| backend | Java 21、Maven Wrapper、9 个无需数据库的测试类、Spring Boot 打包 | Surefire 报告、Maven 依赖下载 |
| data | Python 3.12、Git 历史敏感信息检查、ETL、样本摘要、重新生成 SVG 和 HTML、Compose 配置 | 样本 SHA-256、数据口径、生成物差异 |
| browser | 前三项成功后，从源码构建隔离 Compose，核查三港 API 与 Chromium 页面操作 | 容器状态、失败截图、浏览器异常和接口状态码 |

## 快速检查

在仓库根目录执行。前端测试依赖需要 Node 24.15 或更高的 24.x 版本。

```sh
cd frontend
npm ci
npm run check:tests
npm test
VITE_API_MODE=real npm run build
```

后端和 Python 命令见 [复现指南](REPRODUCE.md)。Java 单元测试名单刻意排除了会写数据库和 Redis 或依赖全量轨迹的用例。新增无需服务的 Java 测试类时，同步更新工作流与复现指南中的测试名单。

## 浏览器验收

已有独立的样本服务时，在仓库根目录运行 `npm --prefix frontend run test:e2e`。脚本固定访问 127.0.0.1:28081，使用全新浏览器上下文，只允许同源 GET。macOS 使用已安装的 Google Chrome，Linux 使用 Playwright Chromium。测试屏蔽外部底图和字体，无法证明在线瓦片或地图视觉效果。

在 macOS Docker Desktop 上，从仓库根目录启动完整隔离验收。先完成前端依赖安装，检查 28081、28080、55433、16380 四个端口可用。

```sh
bash scripts/accept_docker.sh --browser
```

Docker Hub 不可达且已经准备好匹配的本地后端与镜像时，使用 `bash scripts/accept_docker.sh --offline --browser`。此组合沿用 [已有 JAR](REPRODUCE.md)，从工作区重建前端到独立输出目录。后端代码有变化时，先为当前版本重新打包。验收脚本停止本次容器，保留卷和镜像，不清理其他项目。

浏览器测试与 API 验收共用代理地址。[测试覆盖配置](../docker-compose.e2e.yml) 将独立测试栈的访客限额调整为每分钟 120 次，默认演示栈配置保持原值。此流程不测试限流阈值。

1. 打开 USLAX 15 分钟回放，验证海、陆接口分别返回 3 个非空帧。
2. 暂停并回到起点，前进一步，验证当前帧为 2/3，时间轴位于 50%。
3. 切换到纽约和休斯敦，核对响应港口代码和每帧数据。
4. 进入三港看板，逐一核对 API 返回值与页面指数，选择 7 月 1 日，检查单日提示、相关性不可估计提示、图表和停靠明细。

本机截图位于 `exports/e2e/`，日志位于 `exports/docker-check.*`。GitHub 工作流只收集截图，保留 7 天。截图只用于辅助定位，断言失败时工作流失败。

## 本机验收记录 · 2026-12-27

[日志摘录](evidence/browser-2026-12-27.txt) 首行的 `7f45198` 是执行时的 HEAD。验收使用该版本的后端 JAR、缓存镜像和当时尚未提交的 P2 工作区前端。P2 没有修改后端源代码。四个服务健康，样本导入退出码为 0，三港回放和看板断言通过。[浏览器截图](assets/analytics.png) 显示单日柱状图及样本不足提示。

另在干净源码目录中通过了 23 项前端、26 项 Java 和 15 项 Python 测试。以上结果不包含 GitHub 托管运行器、首次联网构建或全量库集成测试。
