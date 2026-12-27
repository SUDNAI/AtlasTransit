# AtlasTransit · 港口交通回放与拥堵分析

[English](README.en.md) · [本地运行](#本地运行) · [离线轨迹预览](docs/assets/replay.html) · [工程设计](docs/ENGINEERING.md) · [v0.1.1](docs/releases/v0.1.1.md)

**一艘船抵港后，等了多久才靠泊？** AtlasTransit 将历史 AIS 船位、航速和港区围栏放在同一条时间轴上。回放洛杉矶／长滩港的船舶进出，再与纽约／新泽西、休斯敦的锚泊和靠泊记录对比。

![洛杉矶／长滩港的 16-bit 像素船舶回放，底部时间轴随船位推进](docs/assets/pixel-replay.gif)

*工作台实录 · USLAX · 2024-07-01 · 16-bit 主题。相邻时间桶之间的移动由插值生成，录屏经过抽帧，船速请以原始记录为准。*

**想直接看轨迹？** 下载 [replay.html](docs/assets/replay.html)，用浏览器打开并拖动时间轴。离线版展示三港抽样轨迹。体验像素船舶、地图切换和海陆联动，请[启动完整工作台](#本地运行)。

## 同一片港区，两种视图

在「海陆回放」中选择「海运」，点击右上角 **16-BIT** 进入像素主题，点击 **专业图** 切回。两种主题共用船位和时间轴，浏览器会记住选择。[查看主题切换动图](docs/assets/theme-switch.gif) · [像素图标实现](frontend/src/utils/pixelSprites.ts)

![专业海图视图中的船位、航迹与港区围栏](docs/assets/professional-map.png)

## 从港池到公路和铁路

选择「海陆全景」，观察同一时刻的船舶、集疏运走廊和枢纽。海上位置来自历史 AIS。默认陆侧流量由海侧指标和预设时滞生成，可用于比较情景，不能据此推断真实道路拥堵由哪艘船造成。

![海陆全景中的港口、道路与铁路联动回放](docs/assets/sea-land.gif)

*底图 © Esri 及其数据提供方，部分路网 © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright)。[数据来源与限制](DATA_NOTICE.md)*

## 三港看板实测

![2024 年 7 月 1 日三港拥堵指数、船型占比和海陆联动看板](docs/assets/analytics.png)

样本只有一天，因此按港口画柱状图，并明确提示无法估算滞后相关。浏览器测试逐港核对页面指数与 API 返回值，还覆盖暂停、单步回放和切港。[查看本机验收日志](docs/evidence/browser-2026-12-27.txt) · [复跑 64 项测试和浏览器验收](docs/CI.md)

## 三港样本覆盖范围

![2024 年 7 月 1 日三港 AIS 抽样轨迹，青线表示同船相邻位置，橙点表示末次报告](docs/assets/ports.svg)

*三港各取 17,500 个位置点。青线连接同一船舶相隔不超过 20 分钟的报告，橙点表示各船最后一次报告。三幅图比例尺不同。三港样本在 14:25–14:30 UTC 均无报告，图中在此断线。*

## 系统架构

![AIS 经 Python 导入 PostgreSQL，按时间桶回放和按围栏检测停靠分别处理，结果由 Spring Boot 提供给 Vue 工作台](docs/assets/architecture.svg)

回放查询按船和时间桶取末点，降低浏览器绘制负担。停靠分析直接读取按时间排序的位置，避免画面抽稀改变等待时长。[查看 100 分钟港口访问如何拆分为 90 分钟有效停留](docs/ENGINEERING.md)

## 三个值得看代码的问题

| 问题 | 实现与取舍 | 代码或实验 |
| --- | --- | --- |
| 如何从千万级记录中取出 15 分钟的轨迹？ | 按月分区，用港口和 UTC 时间限制扫描范围。每个时间桶、每艘船只返回最后一个位置。 | [表与索引](backend/src/main/resources/db/migration/V2__ais_positions_partitions.sql) · [回放 SQL](backend/src/main/resources/mapper/PlaybackMapper.xml) |
| 如何区分等待与靠泊？ | PostGIS 判断所在区域，Java 状态机按船处理低速时段。锚地满 30 分钟、泊位满 60 分钟才计入。 | [状态机](backend/src/main/java/com/sunday/ais/analytics/engine/PortCallStateMachine.java) · [边界测试](backend/src/test/java/com/sunday/ais/analytics/PortCallStateMachineTests.java) |
| Redis 故障时还能回放吗？ | 缓存读取失败时查询数据库，写入失败时仍返回结果。空结果缓存 60 秒，以减少重复查询。 | [缓存实现](backend/src/main/java/com/sunday/ais/cache/CacheService.java) · [故障测试](backend/src/test/java/com/sunday/ais/cache/CacheServiceFallbackTests.java) |

**技术栈** · Java 21、Spring Boot、MyBatis、PostgreSQL/PostGIS、Redis、Python、Vue 3、MapLibre、ECharts、Docker Compose。

## 可复核的结果

- **历史全量库** · 2024 年 6–8 月共 71,536,065 条位置记录。洛杉矶半小时查询中，启用分区裁剪后 PostgreSQL 排除了 3 个子计划，两次查询均返回 2,681 条记录。[查看执行计划](benchmarks/results/explain_2026-12-23.txt)
- **索引实验** · 同一小时范围扫描中，强制 BRIN 路径需要复查并排除 737,149 行。查询规划器仍选择 B-tree。磁盘缓存影响了耗时，不能把单次耗时比当作稳定加速倍数。[实验方法与限制](docs/BENCHMARK.md)

## 自动化验证

[v0.1.1 云端 CI](https://github.com/SUDNAI/AtlasTransit/actions/runs/52088210634) 通过了 23 项前端测试、26 项 Java 单元测试和 15 项 Python 测试。Ubuntu 运行器从源码构建 Docker 镜像，随后通过 Chromium 验证暂停、归零、单步回放、三港切换和看板指数。

仓库样本含 **52,500 个位置点、1,455 条船舶记录、827 条推断停靠事件**。每港的 15 分钟验收窗口覆盖 3 帧海陆回放、6 条走廊和 4 个枢纽。CI 屏蔽外部底图，未运行全量库压测。

[工作流](.github/workflows/ci.yml) · [测试步骤](docs/CI.md) · [本地 Docker 记录](docs/evidence/docker-2026-12-27.txt) · [安全边界](SECURITY.md)

## 本地运行

需要 Docker 和支持 `--wait` 的 Compose v2。首次构建需联网。Apple Silicon 需能运行 amd64 PostGIS 镜像。建议先确认本机端口及同名项目未被占用。

```sh
docker compose -p atlastransit-p0 up -d --build --wait
python3 scripts/verify_demo.py --live 28081
```

打开 [本机工作台](http://127.0.0.1:28081)，选择 **USLAX · 2024-07-01 12:00–12:15 UTC · 300 秒**。点击右上角 **16-BIT** 可切换像素模式。在分析页将日期范围设为 7 月 1 日。结束后运行 `docker compose -p atlastransit-p0 stop` 保留数据卷。

[环境、端口与故障排查](docs/REPRODUCE.md) · [API 契约](docs/API_CONTRACT.md) · [数据来源](DATA_NOTICE.md) · [前端开发](frontend/README.md)

## 如何理解这些数据

历史位置来自 NOAA / USCG，停靠与拥堵指标由规则推断。默认陆侧交通序列用海侧指标校准，不能独立验证海陆因果关系。样本仅含 12 小时轨迹和 1 天汇总，不适合多日诊断或全量压测。系统用于历史分析，不提供实时导航。代码尚未指定开源许可证。
