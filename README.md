# AtlasTransit · 三港海陆交通回放与分析

从船舶位置点回放一段港区交通，查看同一时段的货运走廊与闸口，再对比三港当天的运行指标。覆盖洛杉矶/长滩（USLAX）、纽约/新泽西（USNYC）和休斯敦（USHOU）。

| 可核查的内容 | 范围 | 入口 |
| --- | --- | --- |
| 本地体验 | 52,500 个 AIS 点、1,455 艘船、827 条停靠记录 | [样本核验脚本](scripts/verify_demo.py) |
| 历史性能实验 | 2024 年 6–8 月三港 71,536,065 个位置点 | [实验条件、SQL 计划与原始结果](docs/BENCHMARK.md) |
| 数据处理 | Python ETL、PostGIS 月分区、靠港状态机 | [ETL](scripts/etl/) · [数据库迁移](backend/src/main/resources/db/migration/) · [算法](backend/src/main/java/com/sunday/ais/analytics/engine/) |
| 服务与界面 | Java 21、Spring Boot、MyBatis、Redis、Vue 3、MapLibre、ECharts | [API](docs/API_CONTRACT.md) · [前端](frontend/README.md) |

历史基准采用单机实测，每组接口仅 16 次请求。小样本用于验证功能，不能复现全量吞吐率。项目用于历史分析和演示，不提供实时导航或调度。

## 从干净目录启动

需要已运行的 Docker 和支持 `--wait` 的 Compose v2。首次构建需联网拉取镜像和依赖。Apple Silicon 需能运行 amd64 PostGIS 镜像。底图和在线字体也可能需要网络。无需安装本地数据库或下载全年 AIS。

```sh
docker compose -p atlastransit-p0 config -q
docker compose -p atlastransit-p0 up -d --build --wait
docker compose -p atlastransit-p0 ps -a
```

打开 [本机工作台](http://127.0.0.1:28081)。首次运行时，后端先应用 Flyway V1–V6，再由 seed 容器导入示例数据。seed 任务正常退出码为 0。Web 容器代理 API，默认连接真实后端。开发模式另有 mock 数据源。

1. 选择 USLAX，回放 **2024-07-01 12:00–12:15 UTC**，时间桶设为 300 秒。预期有 3 个非空船舶帧。
2. 打开陆侧图层，查看同一时段的走廊和枢纽，切换 USNYC、USHOU。
3. 将分析日期设为 **2024-07-01**，查看三个港口的日指标。样本只有一个统计日，不足以验证跨日滞后关系。缺少样本时不能把零值解释为零影响。

使用 Python 3.10+ 标准库可独立验收。第一条只检查本地文件，第二条额外经 Nginx 发送 10 个只读 GET 请求，验证三港概览、海陆回放、走廊和枢纽。

```sh
python3 scripts/verify_demo.py
python3 scripts/verify_demo.py --live 28081
```

默认只绑定 127.0.0.1。Web、API、PostgreSQL、Redis 端口依次为 28081、28080、55433、16380。可在首次启动前参考 [.env.example](.env.example) 新建本地 .env。使用独立项目名和新端口，不复用已有业务卷。不要把本地示例凭据用于共享服务。

```sh
docker compose -p atlastransit-p0 logs --tail=60 seed backend
docker compose -p atlastransit-p0 stop
```

停止会保留容器和卷。需要全新数据库时请另选项目名和可用端口。不要将 seed、集成测试或压测指向已有业务库。压测脚本会清理指定 Redis 库中的项目缓存。

## 数据和复现边界

- [数据来源和限制](DATA_NOTICE.md) 列出海侧观测、停靠推断、路网几何和校准交通序列。默认陆侧数据依赖海侧输入，不能用来独立证明现实因果关系。
- [开发与验收](docs/REPRODUCE.md) 包括独立单元测试、只读导出、92 天汇总扩展和七日演示包。默认样本覆盖 12 小时，未附完整业务数据库。
- [架构设计](docs/ARCHITECTURE.md) 和 [历史任务单](docs/TASKS_FOR_CHATGPT.md) 记录早期规划。当前启动参数以本页和 Compose 文件为准。
- 本副本未指定代码开源许可证。公开分发前请确认代码和数据授权。
