# AtlasTransit · 港口轨迹回放与拥堵分析

[v0.1.0 版本说明](docs/releases/v0.1.0.md) · [安全边界](SECURITY.md)

[English](README.en.md) · [离线回放](docs/assets/replay.html) · [工程设计](docs/ENGINEERING.md) · [性能实验](docs/BENCHMARK.md) · [运行验收](docs/evidence/docker-2026-12-27.txt)

[自动化测试与浏览器验收](docs/CI.md) · [GitHub Actions 工作流](.github/workflows/ci.yml)

**船在港区停了多久，其中多少时间在等泊？** AtlasTransit 用船舶自动识别系统（AIS）的历史位置、航速和港区围栏推断停靠事件。用户可以回放一艘船的行程，也可以比较洛杉矶／长滩、纽约／新泽西和休斯敦三个港区的等待时间。

![2024 年 7 月 1 日三港 AIS 抽样轨迹，青线表示同船相邻位置，橙点表示末次报告](docs/assets/ports.svg)

*三港各取 17,500 个位置点。青线连接同一船舶相隔不超过 20 分钟的报告，橙点表示各船最后一次报告。三幅图比例尺不同。三港样本在 14:25–14:30 UTC 均无报告，图中在此断线。*

**无需安装** · 下载 [replay.html](docs/assets/replay.html) 后用浏览器打开，拖动时间轴，切换到「近 15 分钟」观察航道。这个独立预览使用仓库样本，无需联网或启动后端。完整工作台另有围栏、轨迹查询、陆侧回放和异步任务。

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
- **仓库体验版** · 52,500 个位置点、1,455 条船舶记录、827 条停靠事件。使用本地构建产物和缓存镜像完成 [Docker 验收](docs/evidence/docker-2026-12-27.txt)，每港验证了 3 帧海陆回放、6 条走廊和 4 个枢纽。首次联网构建仍待验证。

## 三港看板实测

![2024 年 7 月 1 日三港拥堵指数、船型占比和海陆联动看板](docs/assets/analytics.png)

样本只有一天，因此按港口画柱状图，并明确提示无法估算滞后相关。浏览器测试逐港核对页面指数与 API 返回值，还覆盖暂停、单步回放和切港。[查看本机验收日志](docs/evidence/browser-2026-12-27.txt) · [复跑 64 项测试和浏览器验收](docs/CI.md)

## 本地运行

需要 Docker 和支持 `--wait` 的 Compose v2。首次构建需联网。Apple Silicon 需能运行 amd64 PostGIS 镜像。建议先确认本机端口及同名项目未被占用。

```sh
docker compose -p atlastransit-p0 up -d --build --wait
python3 scripts/verify_demo.py --live 28081
```

打开 [本机工作台](http://127.0.0.1:28081)，选择 **USLAX · 2024-07-01 12:00–12:15 UTC · 300 秒**。在分析页将日期范围设为 7 月 1 日。结束后运行 `docker compose -p atlastransit-p0 stop` 保留数据卷。

[环境、端口与故障排查](docs/REPRODUCE.md) · [API 契约](docs/API_CONTRACT.md) · [数据来源](DATA_NOTICE.md) · [前端开发](frontend/README.md)

## 如何理解这些数据

历史位置来自 NOAA / USCG，停靠与拥堵指标由规则推断。默认陆侧交通序列用海侧指标校准，不能独立验证海陆因果关系。样本仅含 12 小时轨迹和 1 天汇总，不适合多日诊断或全量压测。系统用于历史分析，不提供实时导航。代码尚未指定开源许可证。
