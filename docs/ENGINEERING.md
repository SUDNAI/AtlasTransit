# 从一条 AIS 报告到一次停靠事件

[返回首页](../README.md) · [接口](API_CONTRACT.md) · [性能数据](BENCHMARK.md) · [运行步骤](REPRODUCE.md)

## 两条查询路径

回放要回答某个时段内每艘船在哪里。停靠分析还需要知道船在哪里连续停留了多久。两条路径共享位置表，检测器读取按时间排序的位置，避免把画面抽稀后的结果当成检测输入。

```mermaid
flowchart TD
    A["NOAA AIS · ZIP / Zstandard"] --> B["Python 清洗与分钟去重"]
    B --> C["PostgreSQL 位置月分区"]
    C --> D["每船每时间桶取末点"]
    C --> E["PostGIS 围栏判断"]
    E --> F["按船运行停靠状态机"]
    F --> G["停靠事件与港口日指标"]
    G --> H["校准陆侧时序"]
    I["外部交通 CSV"] --> J["陆侧指标表"]
    H --> J
    J --> K["Spring Boot 查询接口"]
    D --> K
    G --> K
    K --> L["Vue · MapLibre 回放与 ECharts 对比"]
```

[ETL](../scripts/etl/ingest_noaa_ais.py) 在同一港口、MMSI 和分钟内优先取较早报告，再用源行号打破平局。[回放查询](../backend/src/main/resources/mapper/PlaybackMapper.xml) 在入库后按更大的时间桶取每船末点。查询采用左闭右开区间，12:00 到 12:15 的五分钟桶从 12:00、12:05、12:10 开始，12:15 归入下一段。

## 100 分钟的停靠，为什么只计 90 分钟？

这组输入取自 [anchorThenBerth 测试](../backend/src/test/java/com/sunday/ais/analytics/PortCallStateMachineTests.java)，用于验证边界，不代表某艘真实船舶。

| 相对时间 | 区域 | 对地速度 | 含义 |
| --- | --- | --- | --- |
| 0 分钟 | 锚地 | 0.4 节 | 开始低速锚泊段 |
| 30 分钟 | 锚地 | 缺失 | 目前按 0 节处理，锚泊段达到确认门槛 |
| 40 分钟 | 泊位 | 0.2 节 | 结束锚泊段，开始低速靠泊段 |
| 100 分钟 | 泊位 | 0.1 节 | 靠泊达到 60 分钟，结束扫描 |

状态机输出 `ANCHOR_AND_BERTH`。首次和末次观测相隔 **100 分钟**，已确认的锚泊与靠泊分别为 **30 和 60 分钟**。区域转换之间的 10 分钟计入总时长，不能确定属于哪种停留。

[围栏 SQL](../backend/src/main/resources/mapper/AnalyticsMapper.xml) 在重叠区域优先取泊位，其次锚地和港区边界。[检测器](../backend/src/main/java/com/sunday/ais/analytics/engine/PortCallDetectorService.java) 按天读取游标，为每个 MMSI 保留独立状态。[状态机](../backend/src/main/java/com/sunday/ais/analytics/engine/PortCallStateMachine.java) 对相邻报告间隔达到 120 分钟的低速段重新计时，超过 360 分钟则结束当前港口访问。

**误差来源** · 缺速按零处理可能高估停留，稀疏采样也可能漏掉短时移动。规则测试验证实现行为，真实识别准确率仍需独立靠港记录或人工标注。

## 查询性能和故障行为

| 设计选择 | 可以检查什么 |
| --- | --- |
| 月分区与索引 | [原始执行计划](../benchmarks/results/explain_2026-12-23.txt) 中的 `Subplans Removed: 3`、`Heap Blocks: lossy=11840`。BRIN 占用 216 kB，但在该时段需要大量复查。 |
| Redis 缓存 | [实现](../backend/src/main/java/com/sunday/ais/cache/CacheService.java) 给非空结果的过期时间加随机偏移。缓存异常时仍会访问数据库，需单独评估故障期间的数据库负载。 |
| 读请求限流 | [Lua](../backend/src/main/resources/lua/sliding_window_rate_limit.lua) 用 Redis 时间清理滑动窗口并计算重试间隔。[限流服务](../backend/src/main/java/com/sunday/ais/ratelimit/RateLimitService.java) 在 Redis 访问异常时放行读请求。 |
| 异步任务 | [任务服务](../backend/src/main/java/com/sunday/ais/job/JobService.java) 与 [锁服务](../backend/src/main/java/com/sunday/ais/lock/DistributedLockService.java) 可分别检查任务状态、锁所有者校验与续期。 |

## 独立预览的数据处理

[生成器](../scripts/portfolio.py) 从校验过的压缩包读取 AIS，按港口及 MMSI 分组，以各港中心纬度修正经度的横向比例。每幅图独立缩放，5 km 标尺为局地近似。三港样本均有 143 个非空五分钟桶，14:25–14:30 UTC 没有报告。预览在空桶处断开连线，不对缺测原因作推断。连线仅用于观察相邻采样位置。橙点对应所选窗口内最后一条报告，不能视为统一时刻的实时船位。预览不加载第三方瓦片、字体或远端脚本。

```sh
python3 -B scripts/portfolio.py
```

此命令会从固定样本重新生成 [静态图](assets/ports.svg) 和 [离线预览](assets/replay.html)。预览按原采样时刻展示，完整应用采用服务端时间桶，二者显示的点数可以不同。详细来源见 [数据说明](../DATA_NOTICE.md)。
