# AtlasTransit — ChatGPT 分阶段工程任务单（Playbook）

> 历史开发记录。当前验收请使用 [复现说明](REPRODUCE.md)。旧任务中的建库和压测命令不适用于已有业务环境。

> **使用说明**：本文件将后端与 ETL 工程拆分为 **8 个按依赖顺序推进的独立任务单**。每次请只复制 **「第 2 节：共享上下文头」+「单个 Task 的 Prompt 区块」** 发送给 ChatGPT；代码合入仓库后，交由 Antigravity 做 Code Review 与本地编译/测试验收，通过后再发下一单。

---

## 1. 双模型协作标准作业流程（SOP）

1. **前置准备（本机一次性）**：
   - 确保 Postgres.app 运行中（PostgreSQL 18.6 + PostGIS 3.6.3），并创建数据库 `atlas_transit`（或按任务单内 `psql` 命令建库）。
   - 如尚未安装 Redis，执行 `brew install redis && brew services start redis`（Task-05 前完成即可）。
2. **投喂给 ChatGPT**：
   - 每次新开或延续对话时，把 **§2 共享上下文头** 连同当前 **Task-0X Prompt**，以及关联的 `docs/ARCHITECTURE.md` / `docs/API_CONTRACT.md` 相关章节一起提供给 ChatGPT。
   - 要求 ChatGPT **输出完整可落盘代码**（不要用 `// ... 省略`），并列出新增/修改文件清单。
3. **合入与验收**：
   - 将 ChatGPT 产出的文件写入 `./` 对应路径。
   - 回到 Antigravity，告诉它：`我已完成 Task-0X 的代码合入，请帮我 Review 并运行验收测试`。
   - 验收通过后再推进 `Task-0(X+1)`。

---

## 2. 共享上下文头（每次发给 ChatGPT 时放在 Prompt 最前面）

```text
你正在参与开发全栈实习项目「AtlasTransit（全域交通时空图谱平台 · 首期海运 AIS 港口轨迹回放与拥堵分析）」。
你的职责是严格按照总架构师给定的契约完成 Python ETL 或 Java 后端模块实现，不得擅自修改接口路径、字段名称、数据库列名或 Redis Key 规范。

【项目目录与现有环境】
- 项目根目录：.
- 原始数据目录：../atlas-transit-data/raw/noaa（H1: csv2024/*.csv.zst, H2: legacy-2024/*.zip）
- Java 运行时：Java 21
- 后端技术栈：Spring Boot 3.5.x LTS + MyBatis + Flyway + PostgreSQL 18 (PostGIS 3.6) + Redis 7 (Lettuce) + JJWT
- 后端根包名：com.sunday.ais
- 前端已由另一位工程师负责（Vue 3 + MapLibre + ECharts），你只需负责本次指定的后端/ETL/脚本任务。

【必须遵守的硬性规范】
1. 所有代码必须完整可编译运行，严禁使用省略号替代业务逻辑。
2. 所有时间字段在数据库与 JSON API 中统一使用 UTC（ISO-8601，如 2024-07-01T12:00:00Z）。
3. 所有空间坐标统一 WGS 84 (SRID 4326)，顺序 [lon, lat]。
4. 保留并兼容现有脚手架端点：/api/ais/snapshot、/api/ais/manifest、/api/download/progress。
5. 严格按照 docs/ARCHITECTURE.md 与 docs/API_CONTRACT.md 中的字段、枚举和错误码实现，并附带 JUnit 5 单元测试。
```

---

## 3. 分阶段任务单（Task-01 ~ Task-08）

### Task-01：后端基线对齐（Spring Boot 3.5 LTS）与 Flyway 分区建表 + 港区种子数据
- **前置依赖**：本地 PostgreSQL 18.6 已启动，已创建数据库 `atlas_transit`。
- **发给 ChatGPT 的 Prompt**：

```text
【Task-01 目标】
将现有 Spring Boot 4.2.0 骨架平滑固定为企业级最稳的 Spring Boot 3.5.x LTS（保留 Java 21），接入 MyBatis、Flyway、PostgreSQL/PostGIS、Redis 依赖，并编写 Flyway V1~V3 数据库迁移脚本。

【具体要求】
1. 更新 backend/pom.xml：
   - parent 设为 org.springframework.boot:spring-boot-starter-parent:3.5.9，java.version 保持 21。
   - 保留 actuator、validation、web（spring-boot-starter-web）及对应 test 依赖。
   - 新增依赖：
     - org.mybatis.spring.boot:mybatis-spring-boot-starter:3.0.4
     - org.postgresql:postgresql
     - org.flywaydb:flyway-core 与 org.flywaydb:flyway-database-postgresql
     - org.springframework.boot:spring-boot-starter-data-redis
     - org.springframework.boot:spring-boot-starter-security（供后续 JWT 使用，本阶段暂放行全部请求并在 SecurityConfig 中标注 TODO）
     - io.jsonwebtoken:jjwt-api / jjwt-impl / jjwt-jackson (0.12.6)
2. 修复 Jackson 兼容迁移：
   - 现有 AisSnapshotController.java 与 AisSnapshotService.java 使用了 Spring Boot 4 / Jackson 3 的 tools.jackson.databind.*，请迁移为标准的 com.fasterxml.jackson.databind.*，确保现有 3 个测试类（AisPlatformApiApplicationTests, AisSnapshotServiceTests, DownloadProgressServiceTests）编译并测试通过。
3. 配置 backend/src/main/resources/application.properties：
   - 配置 PostgreSQL 数据源（默认 jdbc:postgresql://127.0.0.1:5432/atlas_transit，支持环境变量 DB_URL / DB_USERNAME / DB_PASSWORD 覆盖）。
   - 配置 MyBatis mapper-locations=classpath:mapper/**/*.xml、map-underscore-to-camel-case=true。
   - 配置 Flyway 启用及 baseline-on-migrate=true。
   - 配置 Redis（127.0.0.1:6379，支持环境变量 REDIS_HOST / REDIS_PORT）与 spring.threads.virtual.enabled=true。
   - 保留原有 aeromarine.* 配置项。
4. 编写 Flyway 迁移脚本（路径：backend/src/main/resources/db/migration/）：
   - V1__init_schema.sql：
     - 启用扩展：CREATE EXTENSION IF NOT EXISTS postgis; CREATE EXTENSION IF NOT EXISTS btree_gist; CREATE EXTENSION IF NOT EXISTS pg_trgm; CREATE EXTENSION IF NOT EXISTS pgcrypto;
     - 创建表：ports, port_zones, vessels, port_calls, port_daily_metrics, users, user_geofences, vessel_bookmarks, async_jobs, etl_file_checkpoint（列名、数据类型、约束和索引严格遵循 docs/ARCHITECTURE.md 第 6 节）。
   - V2__ais_positions_partitions.sql：
     - 创建主分区表 ais_positions (port_code, mmsi, base_date_time, bucket_minute, lon, lat, sog, cog, heading, nav_status, geom) PARTITION BY RANGE (base_date_time)，主键 (port_code, mmsi, bucket_minute, base_date_time)。
     - 创建月分区：ais_positions_2024_06 (2024-06-01 ~ 2024-07-01)、ais_positions_2024_07、ais_positions_2024_08，以及 2024 年其余月份可选分区或 ais_positions_default 默认分区。
     - 为分区表建立索引：(port_code, base_date_time)、(mmsi, base_date_time)、GIST(geom)。
   - V3__seed_ports_and_zones.sql：
     - 插入三大港区元数据：USLAX、USNYC、USHOU（BBox、center、default_zoom、timezone、baseline_wait_min 严格一致）。
     - 为每个港区插入 PORT_BOUNDARY、ANCHORAGE、BERTH_AREA 三类 MultiPolygon 种子记录（使用 ST_GeomFromText(..., 4326) 和 ST_Multi(...)）。
```

- **目标文件清单**：`backend/pom.xml`, `backend/src/main/java/com/sunday/ais/ais/*`, `backend/src/main/java/com/sunday/ais/config/SecurityConfig.java`, `backend/src/main/resources/application.properties`, `backend/src/main/resources/db/migration/V1__init_schema.sql`, `V2__ais_positions_partitions.sql`, `V3__seed_ports_and_zones.sql`
- **本地验证命令与验收标准**：
  - `./mvnw test` 全绿，且启动应用后 Flyway 成功执行 V1–V3，PostgreSQL 中可见 11 张表与 `ports` (3 行)、`port_zones` (9 行)。

---

### Task-02：Python 异构流式 ETL（`.csv.zst` + `.zip`）与 3 分钟 Seed 数据生成器
- **前置依赖**：Task-01 已完成建表。
- **发给 ChatGPT 的 Prompt**：

```text
【Task-02 目标】
编写高性能、断点续传的 Python 流式 ETL 脚本，从 E30 硬盘中 102 GB NOAA 原始数据裁剪美国三大港区（USLAX, USNYC, USHOU）历史数据并高速导入 PostgreSQL；同时编写 3 分钟体验 Seed 导出脚本。

【具体要求】
1. 新增 scripts/etl/ingest_noaa_ais.py：
   - CLI 参数：--data-root (默认 ../atlas-transit-data/raw/noaa)、--start (默认 2024-06-01)、--end (默认 2024-08-31)、--db-dsn (支持环境变量)、--ports (默认 USLAX,USNYC,USHOU)、--batch-size (默认 50000)、--force。
   - 异构源自动适配（严禁整包解压落盘，必须流式读取）：
     - 日期 <= 2024-06-30：读取 csv2024/ais-YYYY-MM-DD.csv.zst（使用 zstandard 流式解压，表头 snake_case，时间格式 YYYY-MM-DD HH:MM:SS）。
     - 日期 >= 2024-07-01：读取 legacy-2024/AIS_YYYY_MM_DD.zip（使用 zipfile 流式打开内部 CSV，表头 PascalCase，时间格式 YYYY-MM-DDTHH:MM:SS）。
   - 清洗与空间裁剪：
     - 严格使用三大港 BBox 过滤（USLAX: [-118.35,33.62,-118.08,33.80], USNYC: [-74.22,40.46,-73.92,40.72], USHOU: [-95.32,29.24,-94.68,29.78]）。
     - 清洗规则：9 位 MMSI、有效经纬度、0 <= sog <= 50（越界置 None）、heading==511 置 None、UTC 时间归一化。
     - 船型映射：根据 vessel_type 映射为 CARGO / TANKER / PASSENGER / TUG_SERVICE / FISHING / PLEASURE / OTHER。
   - 高速入库与幂等断点续传：
     - 查询 etl_file_checkpoint，若状态为 COMPLETED 且无 --force 则跳过。
     - 将清洗后批次通过 StringIO + psycopg2 copy_expert("COPY ... FROM STDIN") 写入临时 UNLOGGED/TEMP staging 表。
     - 单事务内执行：INSERT INTO ais_positions ... ON CONFLICT DO NOTHING（自动路由月分区），同时 UPSERT 更新 vessels 静态档案表（保留最新非空属性与 last_seen_at）。
     - 更新 etl_file_checkpoint 记录 rows_read、rows_inserted、duration_ms、status。
   - 在控制台输出清晰的进度、速率（rows/sec）与每日汇总。
2. 新增 scripts/etl/export_seed_sql.py：
   - 从已入库数据库中抽取三大港各约 15,000–20,000 条代表性点位（涵盖连续数小时的典型船舶轨迹）及对应 vessels、port_calls、port_daily_metrics，导出为 scripts/etl/seed_sample.sql.gz（供无 E30 硬盘的审阅者 3 分钟复现）。
3. 编写 scripts/etl/test_etl_parser.py（使用 Python unittest/pytest）：
   - 测试 H1（csv.zst 格式）与 H2（legacy zip 格式）行解析、heading=511 清洗、BBox 归属判定与 vessel_category 映射逻辑。
```

- **目标文件清单**：`scripts/etl/ingest_noaa_ais.py`, `scripts/etl/export_seed_sql.py`, `scripts/etl/test_etl_parser.py`
- **本地验证命令与验收标准**：
  - `python3 -m unittest scripts/etl/test_etl_parser.py` 通过。
  - 先试跑 2 天跨格式窗口（`--start 2024-06-30 --end 2024-07-01`）验证 H1 `.csv.zst` 与 H2 `.zip` 均可正确入库及断点重跑跳过；确认无误后跑满 `2024-06-01` ~ `2024-08-31`。

---

### Task-03：全局响应契约 + 港区、历史回放分片与船舶轨迹 API
- **前置依赖**：Task-01（及少量入库测试数据）。
- **发给 ChatGPT 的 Prompt**：

```text
【Task-03 目标】
实现统一的 REST 响应包裹与全局异常处理，并完成 docs/API_CONTRACT.md 第 3、4、5 节的全部只读核心查询接口。

【具体要求】
1. 公共基础层（com.sunday.ais.common）：
   - ApiResponse<T>：{ code, message, data, timestamp } 及 ok()/error() 工厂方法。
   - BusinessException 与 ErrorCode 枚举（VALIDATION_ERROR=400, UNAUTHORIZED=401, FORBIDDEN=403, NOT_FOUND=404, CONFLICT=409, RATE_LIMITED=429, INTERNAL_ERROR=500）。
   - GlobalExceptionHandler：统一处理 BusinessException、MethodArgumentNotValidException、MissingServletRequestParameterException 等。
2. 港区与功能区模块（com.sunday.ais.port）：
   - GET /api/v1/ports：返回 ports 元数据，并实时/高效查询每个港在 ais_positions 中的 MIN/MAX(base_date_time) 作为 availableTimeRange。
   - GET /api/v1/ports/{portCode}/zones：利用 PostGIS ST_AsGeoJSON(geom) 返回标准 GeoJSON FeatureCollection。
3. 历史回放分片模块（com.sunday.ais.playback）：
   - GET /api/v1/ports/{portCode}/playback：
     - 校验：end > start 且跨度 <= 24 小时；bucketSeconds 仅允许 60|300|600|900；支持可选 categories 逗号分隔过滤及 minSog/maxSog。
     - MyBatis SQL 优化：利用 PostgreSQL 时间桶表达式（to_timestamp(floor(extract(epoch from base_date_time) / #{bucketSeconds}) * #{bucketSeconds})）与 DISTINCT ON (bucket_ts, mmsi) 取每桶最后一点（确保命中 (port_code, base_date_time) 分区索引）。
     - 返回契约要求的紧凑结构（vessels 字典 + frames 数组 + pointSchema）。
4. 船舶检索与抽稀轨迹模块（com.sunday.ais.vessel）：
   - GET /api/v1/vessels/search：支持 q（船名 ILIKE / MMSI 前缀 / IMO 精确匹配）、portCode、category、标准分页。
   - GET /api/v1/vessels/{mmsi}：返回单船静态档案。
   - GET /api/v1/vessels/{mmsi}/track：
     - 校验：end > start 且跨度 <= 14 天。
     - 根据 zoom 计算容差（<=8: 0.005, <=11: 0.001, <=13: 0.0002, >13: 0），在 PostGIS 中用 ST_MakeLine(geom ORDER BY base_date_time) + ST_SimplifyPreserveTopology 生成 GeoJSON LineString，并返回 rawPointCount、simplifiedPointCount、toleranceDegrees。
     - telemetry 降采样至最多 240 个点；同时查询该船在此时间窗内的 portCalls 列表。
5. 单元测试：使用 MockMvc / Mockito 或测试数据库为参数校验、时间桶聚合与抽稀容差映射编写单元测试。
```

- **目标文件清单**：`backend/src/main/java/com/sunday/ais/common/*`, `port/*`, `playback/*`, `vessel/*`, `backend/src/main/resources/mapper/{Port,Playback,Vessel}Mapper.xml`, 对应 `*Tests.java`
- **本地验证命令与验收标准**：
  - `./mvnw test` 全绿；用 `curl` 验证 `/api/v1/ports`、`/api/v1/ports/USLAX/playback`、`/api/v1/vessels/search` 返回结构与 `API_CONTRACT.md` 100% 吻合。

---

### Task-04：Port Call 停泊/锚地等待识别引擎 + 日级拥堵聚合 + Analytics API
- **前置依赖**：Task-01、Task-02（已有 3 港数据）、Task-03。
- **发给 ChatGPT 的 Prompt**：

```text
【Task-04 目标】
实现核心业务引擎：基于 PostGIS 区域判定与航速状态机识别船舶停泊/等泊事件（Port Call），聚合港口每日拥堵指标，并实现 docs/API_CONTRACT.md 第 6 节的 3 个分析接口。

【具体要求】
1. Port Call 停留状态机引擎（com.sunday.ais.analytics.engine.PortCallDetectorService）：
   - 按 (portCode, startDate, endDate) 分批查询 ais_positions 并通过 PostGIS ST_Within 关联 port_zones 判定每个点位所属区（BERTH_AREA > ANCHORAGE > PORT_BOUNDARY）。
   - 严格按 docs/ARCHITECTURE.md 7.1 规则编写纯 Java 状态机（方便单测）：
     - ANCHORED：在 ANCHORAGE 且 sog < 1.0 连续 >= 30 分钟。
     - BERTHED：在 BERTH_AREA 且 sog < 0.5 连续 >= 60 分钟。
     - 信号断档 < 120 分钟合并；离开或断档 > 360 分钟切分为新 Port Call。
     - 输出 anchorageWaitMin、berthStayMin、totalStayMin、stayType (ANCHOR_AND_BERTH / DIRECT_BERTH / ANCHOR_ONLY)、maxDraft。
   - 幂等写入 port_calls（按 (port_code, mmsi, entered_at) ON CONFLICT DO UPDATE）。
2. 日级拥堵聚合服务（PortDailyMetricsService）：
   - 基于 ais_positions 与 port_calls 计算每日 active_vessels、anchored_vessels、berthed_vessels、arrivals、departures、avg_anchorage_wait_min、type_breakdown (JSONB)，并按 docs/ARCHITECTURE.md 7.2 公式计算 0~100 标准化 congestion_index，UPSERT 写入 port_daily_metrics。
   - 提供一个 ApplicationRunner / CLI 触发参数（如 --atlastransit.bootstrap-analytics=true）或管理员初始化入口，便于入库后一次性生成全量历史分析表。
3. Analytics REST API（AnalyticsController）：
   - GET /api/v1/analytics/overview?start=&end=
   - GET /api/v1/analytics/ports/{portCode}/daily?start=&end=
   - GET /api/v1/analytics/ports/{portCode}/port-calls?start=&end=&stayType=&category=&sortBy=&sortDir=&page=&size=
   - 严格对齐 API_CONTRACT.md 第 6 节响应字段。
4. 单元测试（重点）：
   - 为 PortCallStateMachine 编写至少 5 个边界测试场景（先锚地等待再靠泊、直接靠泊、仅锚地等待、信号短时中断合并、超 6 小时分离为两次进港）。
   - 为拥堵指数公式与 AnalyticsController 编写单测。
```

- **目标文件清单**：`backend/src/main/java/com/sunday/ais/analytics/*`, `mapper/AnalyticsMapper.xml`, `PortCallStateMachineTests.java`, `AnalyticsControllerTests.java`
- **本地验证命令与验收标准**：
  - `./mvnw test` 全绿；运行全量重算后，`port_calls` 与 `port_daily_metrics` 有合理数据，三港对比接口返回非零指标。

---

### Task-05：Redis 四大工程层（热点缓存 / Lua 滑动窗口限流 / 分布式锁 / 幂等）
- **前置依赖**：Task-03、Task-04，本机 Redis 服务已启动。
- **发给 ChatGPT 的 Prompt**：

```text
【Task-05 目标】
落地 Redis 工程中间件层，严格遵循 docs/ARCHITECTURE.md 第 8 节的 Key 规范与四大实战策略。

【具体要求】
1. Redis 基础设施配置（com.sunday.ais.config.RedisConfig）：
   - 配置 StringRedisTemplate 与序列化器；编写 Lua 脚本资源加载（resources/lua/sliding_window_rate_limit.lua 与 release_lock.lua）。
2. 热点缓存封装（CacheService）：
   - 接入 AnalyticsService（overview / daily）与 PlaybackService（闭合历史窗口）：
   - 实现随机 TTL 抖动（防雪崩）、__EMPTY__ 空占位缓存（TTL 60s，防穿透）、以及重算完成后的缓存失效（cache evict）。
3. 滑动窗口限流组件（@RateLimit 注解 + AOP 或 HandlerInterceptor）：
   - 使用 Redis ZSET + Lua 脚本原子实现滑动窗口限流。
   - 为所有公开高频接口（如 playback）设置访客 IP 限流（如 60 req/min），为后续异步任务接口预留用户维度限流（如 10 req/min）。
   - 响应头注入 X-RateLimit-Limit、X-RateLimit-Remaining；超限时抛出限流异常返回 HTTP 429 + Retry-After + 标准 RATE_LIMITED JSON。
4. 分布式锁与幂等组件（DistributedLockService）：
   - 基于 SET key token NX EX 实现加锁，Lua 脚本原子比对 token 解锁。
   - 编写可测试的单元测试或 Redis 集成测试（验证 Lua 限流超限触发 429、空值防穿透生效、分布式锁互斥与安全释放）。
```

- **目标文件清单**：`RedisConfig.java`, `CacheService.java`, `RateLimit.java`, `RateLimitInterceptor.java`, `DistributedLockService.java`, `resources/lua/*.lua`, 对应测试类
- **本地验证命令与验收标准**：
  - `./mvnw test` 通过；连续压测回放接口验证第 2 次起耗时显著下降（命中缓存），高频请求超出阈值返回 `429`。

---

### Task-06：轻量 JWT 认证（Redis 黑名单）+ 自定义围栏 CRUD + 个人书签 CRUD
- **前置依赖**：Task-01、Task-05。
- **发给 ChatGPT 的 Prompt**：

```text
【Task-06 目标】
实现“访客只读公开访问 + 登录解锁写操作”的轻量 JWT 认证体系，并完成自定义电子围栏与个人书签 CRUD 接口（API_CONTRACT.md 第 2、7、9 节）。

【具体要求】
1. JWT 与安全配置（com.sunday.ais.auth & SecurityConfig）：
   - JwtTokenProvider：生成含 userId, username, role, jti, exp 的 HS256 Token（默认 7200s，密钥支持环境变量 JWT_SECRET）。
   - JwtAuthenticationFilter：支持从 Authorization: Bearer <token> 解析；同时对 /api/v1/jobs/*/events 额外支持 ?token=<token> 参数；校验 Token 是否在 Redis atlastransit:auth:blacklist:{jti} 中。
   - SecurityConfig：
     - 放行：GET /api/v1/ports/**, GET /api/v1/vessels/**, GET /api/v1/analytics/**, POST /api/v1/auth/register, POST /api/v1/auth/login, /api/ais/**, /api/download/progress。
     - 需认证：POST /api/v1/auth/logout, GET /api/v1/auth/me, /api/v1/geofences/**, /api/v1/jobs/**, /api/v1/bookmarks/**。
     - 未登录或黑名单 Token 统一返回 401 UNAUTHORIZED JSON 包裹结构（非默认 403 HTML）。
2. AuthController & AuthService：
   - POST /api/v1/auth/register（BCrypt 加密，默认 ANALYST，用户名/邮箱冲突返回 409 CONFLICT）。
   - POST /api/v1/auth/login（支持 username 或 email）。
   - POST /api/v1/auth/logout（将 jti 写入 Redis 黑名单并设置剩余有效时间 TTL）。
   - GET /api/v1/auth/me。
3. 自定义电子围栏模块（com.sunday.ais.geofence）：
   - GET /api/v1/geofences（可选 portCode 过滤，仅返回当前 userId）。
   - POST /api/v1/geofences：接收 GeoJSON Polygon，使用 PostGIS ST_GeomFromGeoJSON + ST_IsValid + ST_Area(geom::geography)/1e6 校验闭合、顶点数（4~200）及面积 <= 2500 km²。
   - DELETE /api/v1/geofences/{id}：校验不存在返回 404，非本人返回 403 FORBIDDEN。
4. 个人书签模块（com.sunday.ais.bookmark）：
   - GET /api/v1/bookmarks、POST /api/v1/bookmarks（支持 VESSEL 与 PLAYBACK_VIEW 及 JSONB payload）、DELETE /api/v1/bookmarks/{id}（校验归属）。
5. 单元测试：覆盖注册冲突、登录、登出黑名单拦截、围栏非法多边形校验、跨用户删除 403 防护。
```

- **目标文件清单**：`auth/*`, `geofence/*`, `bookmark/*`, `SecurityConfig.java`, `mapper/{User,Geofence,Bookmark}Mapper.xml`, 对应测试类
- **本地验证命令与验收标准**：
  - `./mvnw test` 全绿；验证未登录可正常访问 `/api/v1/ports`，但访问 `/api/v1/geofences` 返回 401；登录后可建围栏/书签，登出后原 Token 立即失效。

---

### Task-07：虚拟线程异步任务引擎 + SSE 实时推送 + 围栏扫描 / 导出 / 重算任务
- **前置依赖**：Task-04、Task-05、Task-06。
- **发给 ChatGPT 的 Prompt**：

```text
【Task-07 目标】
实现 docs/API_CONTRACT.md 第 8 节的全部异步任务与 SSE 实时推送链路，结合 Java 21 虚拟线程、Redis 分布式锁/幂等与 PostGIS 空间分析。

【具体要求】
1. 异步任务基础设施（com.sunday.ais.job）：
   - 使用 Java 21 Executors.newVirtualThreadPerTaskExecutor() 执行后台任务。
   - 幂等性保障：POST 提交接口读取可选 Header Idempotency-Key（缺省则基于请求体与 userId 生成或要求校验）；结合 Redis 锁 atlastransit:lock:job:{userId}:{idempotencyKey} 与数据库 async_jobs(user_id, idempotency_key) 唯一约束，重复提交直接返回已有任务（HTTP 200），新任务返回 HTTP 202。
   - 三类任务接口均标注 @RateLimit（每用户 10 req/min）。
2. 三类业务任务执行器：
   - GEOFENCE_SCAN（POST /api/v1/jobs/geofence-scan）：
     - 支持传 geofenceId 或内联 GeoJSON Polygon，时间跨度 <= 31 天。
     - 分阶段推进进度（10% 校验参数 → 40% 执行 PostGIS ST_Within 空间分区过滤 → 75% 聚合命中船只与均速 → 100% 生成结果 JSON 摘要并写入本地结果文件供下载），更新 async_jobs 与 Redis atlastransit:job:progress:{jobId}。
   - DATA_EXPORT（POST /api/v1/jobs/export）：
     - 支持 dataset=POSITIONS|PORT_CALLS，format=CSV|GEOJSON，单次导出上限 200,000 行。
     - 流式查询并写入配置目录（如 ${aeromarine.export-dir:./exports}），更新进度与 artifact_path。
   - PORT_CALL_RECOMPUTE（POST /api/v1/jobs/port-call-recompute）：
     - 先抢占 Redis 分布式锁 atlastransit:lock:recompute:{portCode}（冲突则返回 409），调用 Task-04 引擎重算并清理 Redis 对应港分析缓存。
3. 任务查询、SSE 与下载接口：
   - GET /api/v1/jobs?page=&size=、GET /api/v1/jobs/{jobId}（校验本人归属）。
   - GET /api/v1/jobs/{jobId}/events：返回 SseEmitter（text/event-stream），订阅任务进度；若任务已结束直接补发 completed/failed 事件并关闭；运行中推送 progress 与每 5s heartbeat。
   - GET /api/v1/jobs/{jobId}/download：校验本人归属后流式输出 CSV 或 GeoJSON 文件。
4. 单元测试：覆盖幂等重复提交、越权访问 403、围栏扫描异步完成与导出文件生成验证。
```

- **目标文件清单**：`backend/src/main/java/com/sunday/ais/job/*`, `mapper/AsyncJobMapper.xml`, 对应测试类
- **本地验证命令与验收标准**：
  - `./mvnw test` 全绿；提交 `geofence-scan` 后可通过 SSE 收到 `progress` -> `completed` 事件，并可下载结果文件。

---

### Task-08：可复现性能压测套件 + GitHub 3 分钟 Seed Compose + 公网精简 Demo 配置
- **前置依赖**：Task-01 ~ Task-07 全部完成且全量数据已入库。
- **发给 ChatGPT 的 Prompt**：

```text
【Task-08 目标】
交付可量化写入简历的压测工具、面向审阅者的 3 分钟一键 Docker Compose 环境，以及面向公网线上 Demo 的后端打包配置。

【具体要求】
1. 性能基准测试套件（benchmarks/）：
   - benchmarks/explain_plans.sql：
     - 编写对比 SQL：在千万级 ais_positions 上分别测试：(a) 关闭分区裁剪 SET enable_partition_pruning = off；(b) 开启分区裁剪 + 复合 B-Tree / GIST；(c) 创建临时 BRIN 索引对比索引体积与范围扫描耗时。输出可清晰解析的 EXPLAIN (ANALYZE, BUFFERS) 语句。
   - benchmarks/load_test.py：
     - 使用标准库/asyncio 或 requests 并发压测 /api/v1/ports/USLAX/playback、/api/v1/analytics/overview、/api/v1/vessels/{mmsi}/track，分别在“冷查询/无缓存”与“Redis 预热命中”下统计 QPS、P50、P95、P99（毫秒）与错误率，并打印 Markdown 表格。
   - 创建 docs/BENCHMARK_TEMPLATE.md 模板用于记录实测数字。
2. GitHub 3 分钟复现环境（根目录）：
   - 编写 docker-compose.yml（postgis/postgis:16-3.4 + redis:7-alpine），支持挂载初始化 Seed SQL 或配合后端 Flyway 自动建表。
   - 更新 README.md 中的本地全量启动、3 分钟 Seed 启动与测试说明。
3. 公网在线 Demo 配置：
   - 编写 backend/Dockerfile（多阶段构建 Maven + Eclipse Temurin 21 JRE Alpine）。
   - 编写 backend/src/main/resources/application-demo.properties（收紧限流、配置 CORS 允许公网前端域名、支持环境变量注入数据库连接与导出目录）。
   - 编写 scripts/etl/export_demo_subset.py：从本地库导出 3 港 × 7 天（2024-07-01~07-07）裁剪 SQL 包用于线上 Demo 导入。
```

- **目标文件清单**：`benchmarks/explain_plans.sql`, `benchmarks/load_test.py`, `docs/BENCHMARK_TEMPLATE.md`, `docker-compose.yml`, `backend/Dockerfile`, `backend/src/main/resources/application-demo.properties`, `scripts/etl/export_demo_subset.py`
- **本地验证命令与验收标准**：
  - 在本地千万级库上运行 `explain_plans.sql` 与 `load_test.py`，产出真实的 P50/P95/P99 与 `Subplans Removed` 证据，汇总至 `docs/BENCHMARK.md`。
