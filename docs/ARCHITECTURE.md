# AtlasTransit — 系统架构与工程规范

> **项目全称**：AtlasTransit — 全域交通时空图谱平台（首期：海运 AIS 港口轨迹回放与拥堵分析）  
> 本文保留设计阶段的分工与约束。当前环境、样本和验收流程见 [复现说明](REPRODUCE.md)。

---

## 1. 项目定位与双模型协作分工

### 1.1 业务定位与多模态演进路线
面向综合交通运输与时空轨迹分析场景，**AtlasTransit** 采用统一的“枢纽围栏 + 时空轨迹 + 停留状态机 + 拥堵指数”架构设计（数据库统一命名为 `atlas_transit`）：
- **Phase 1（已完成 · 海运 AIS）**：基于 NOAA / USCG 2024 年真实历史 AIS 广播数据，围绕美国三大核心门户港——**洛杉矶/长滩港（`USLAX`）**、**纽约/新泽西港（`USNYC`）**、**休斯敦港（`USHOU`）**——构建历史轨迹回放、船舶停泊/锚地等待（Port Call）识别、多港区拥堵对比及自定义电子围栏异步扫描闭环。
- **Phase 2（当前落地 · 港口集疏运海公/海铁联运）**：围绕三大港向内陆延伸 15–30 km，构建「货运高速走廊 + 货运铁路专线 + 多式联运场站/港区闸口」拓扑与 2024-06–2024-08 历史对齐时序，串联海运靠泊卸载 ↔ 闸口排队 ↔ 公路/铁路疏运拥堵的海陆滞后联动闭环，并打通电子围栏 `ST_Intersects` 联合扫描、异步 CSV/GeoJSON 导出与指标重算。
- **Phase 3（后续演进 · 航空）**：复用同一套时空分区表、PostGIS 围栏与状态机架构，平滑扩展至**空中交通（ADS-B 航迹与机场停机位拥堵分析）**。

### 1.2 数据规模三模式策略
| 运行模式 | 数据范围 | 估算规模 | 核心用途 |
| :--- | :--- | :--- | :--- |
| **本地全量模式** | 2024 年 6–8 月三港 | 71,536,065 条位置（历史基准） | SQL 与接口实验 |
| **本地体验模式** | 12 小时轨迹、1 天汇总 | 52,500 个点 | 三港回放和当日对比 |
| **七日导出** | 2024-07-01 至 07-07 海侧数据 | 5,572,870 个点（历史导出） | 可选独立分析，未随库发布 |

### 1.3 协作分工边界
- **总架构师 & 前端/GIS 可视化工程（Antigravity 主导）**：
  - 维护 `docs/ARCHITECTURE.md`、`docs/API_CONTRACT.md`、`docs/TASKS_FOR_CHATGPT.md`。
  - 全权负责 `frontend/` 的视觉设计系统、Vue Router 三视图工作台、MapLibre GL 帧间插值回放、交互式围栏绘制、ECharts 拥堵看板及 SSE 任务监控 UI。
  - 负责对 ChatGPT 提交的每个模块进行代码 Review、契约一致性核对与测试验收。
- **后端 & ETL 工程落地（ChatGPT 按任务单实施）**：
  - 严格依据 `docs/TASKS_FOR_CHATGPT.md` 分 8 个阶段交付 Python ETL、Flyway 迁移、MyBatis Mapper、Port Call 引擎、Redis 工程层、JWT 认证、虚拟线程异步任务与压测套件。

---

## 2. 技术栈基线与版本约束

| 层级 | 选型与精确版本基线 | 关键工程约束 |
| :--- | :--- | :--- |
| **Java 运行时** | **Java 21 LTS** | 启用虚拟线程（`spring.threads.virtual.enabled=true` 或自定义虚拟线程执行器）支撑异步任务 |
| **后端框架** | **Spring Boot 3.5.x LTS**（推荐 `3.5.9`） | **兼容性检查点**：当前骨架 `backend/pom.xml` 为 Spring Boot `4.2.0` 且使用 Jackson 3（`tools.jackson.*`）。为保证 MyBatis / Flyway / Spring Data Redis / JJWT 零兼容冲突，**Task-01 必须将 parent 固定为 Spring Boot `3.5.x` LTS**，并将现有 `AisSnapshotController` 与 `AisSnapshotService` 中的 `tools.jackson` 迁回 `com.fasterxml.jackson`，同时保留原有 `/api/ais/*` 与 `/api/download/progress` 兼容端点 |
| **持久层 & 迁移** | **MyBatis (`mybatis-spring-boot-starter`) + Flyway (`flyway-database-postgresql`)** | 所有复杂时空 SQL、动态筛选条件与批量写入均通过 MyBatis XML Mapper 显式编写，禁止 ORM 自动黑盒建表 |
| **关系与空间数据库** | **PostgreSQL 18.6 + PostGIS 3.6.3** | 本机 Postgres.app 已安装；启用扩展 `postgis`、`btree_gist`、`pg_trgm`、`pgcrypto` |
| **缓存与协调组件** | **Redis 7+**（Spring Data Redis + Lettuce） | 本机通过 Homebrew `brew install redis` 启动；提供缓存、Lua 限流、分布式锁/幂等、JWT 黑名单与任务进度推送 |
| **离线数据管线** | **Python 3**（`zstandard`, `psycopg2`, `pandas`, `pyarrow`） | 本机 Anaconda 环境已就绪；使用流式解压 + `COPY FROM STDIN` 入库 |
| **前端工作台** | **Vue 3.5 + TypeScript + Vite 8 + Pinia + Vue Router + MapLibre GL 6 + ECharts 5** | 前端通过 `VITE_API_MODE=mock|real` 支持契约 Mock 与真实后端无缝切换 |

---

## 3. 系统总体架构

```mermaid
flowchart TD
    subgraph Offline["离线数据层 (E30 102GB 原始仓库)"]
        ZST["H1: csv2024/*.csv.zst (snake_case)"]
        ZIP["H2: legacy-2024/*.zip (PascalCase)"]
        ETL["Python 流式 ETL (BBox 裁剪 + 清洗去重 + COPY 入库)"]
        ZST --> ETL
        ZIP --> ETL
    end

    subgraph Storage["存储与中间件层"]
        PG["PostgreSQL 18 + PostGIS 3.6 (按月分区 + GIST/BTree/BRIN)"]
        REDIS["Redis 7+ (缓存 / Lua 限流 / 分布式锁 / JWT 黑名单 / 任务进度)"]
    end

    subgraph Backend["Java 后端 (Spring Boot 3.5 LTS + MyBatis + Flyway)"]
        API["REST API (/api/v1/*) + SSE 推送"]
        AUTH["轻量 JWT 认证与权限拦截器"]
        ENGINE["Port Call 状态机 + 拥堵聚合 + 抽稀 + 异步围栏扫描"]
        API --> AUTH
        API --> ENGINE
        ENGINE --> PG
        ENGINE --> REDIS
        AUTH --> REDIS
    end

    subgraph Frontend["前端工作台 (Vue 3 + TS + Pinia + Vue Router)"]
        V1["视图 1: 港区历史回放工作台 (MapLibre GL + 插值 + 围栏绘制)"]
        V2["视图 2: 港口拥堵对比看板 (ECharts 趋势 / 等泊 / 船型)"]
        V3["视图 3: 异步任务与个人工作台 (SSE 进度 / 导出 / 书签)"]
    end

    ETL --> PG
    V1 --> API
    V2 --> API
    V3 --> API
```

---

## 4. 三大目标港区空间基准（WGS 84 / EPSG:4326）

所有经纬度统一采用 **WGS 84 (`SRID 4326`)**，顺序为 `[lon, lat]`（`west, south, east, north`）。ETL 空间裁剪、Flyway `V3` 种子多边形与前端地图 `fitBounds` 必须使用完全一致的基准坐标：

### 4.1 港口外接矩形与默认视角

| `port_code` | 英文名称 | 中文名称 | 时区 | BBox (`west, south, east, north`) | Center `[lon, lat]` | 默认 `zoom` |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| **`USLAX`** | Los Angeles / Long Beach | 洛杉矶 / 长滩港（圣佩德罗湾） | `America/Los_Angeles` | `-118.35, 33.62, -118.08, 33.80` | `[-118.21, 33.73]` | `11.5` |
| **`USNYC`** | New York / New Jersey | 纽约 / 新泽西港 | `America/New_York` | `-74.22, 40.46, -73.92, 40.72` | `[-74.08, 40.62]` | `11.2` |
| **`USHOU`** | Houston | 休斯敦港（加尔维斯顿湾与航道） | `America/Chicago` | `-95.32, 29.24, -94.68, 29.78` | `[-94.96, 29.58]` | `10.2` |

### 4.2 港口功能区多边形基准（`port_zones`）
每个港口在数据库中预置三类功能区（`MultiPolygon`），用于 `ST_Within` 区域判定与地图图层展示：

1. **`USLAX`（San Pedro Bay）**
   - `PORT_BOUNDARY` (`USLAX_BOUNDARY`)：覆盖外防波堤内外及圣佩德罗湾主航道 `[-118.35, 33.62] ~ [-118.08, 33.80]`（多边形围合港区水域）。
   - `ANCHORAGE` (`USLAX_ANCHORAGE`)：防波堤外及内外锚地区域 `[-118.24, 33.66] ~ [-118.12, 33.715]`。
   - `BERTH_AREA` (`USLAX_BERTH`)：LA/Long Beach 内港集装箱与散货码头群 `[-118.29, 33.718] ~ [-118.18, 33.78]`。
2. **`USNYC`（NY/NJ Harbor）**
   - `PORT_BOUNDARY` (`USNYC_BOUNDARY`)：覆盖 Lower Bay、Upper Bay、Newark Bay 与 Kill Van Kull `[-74.22, 40.46] ~ [-73.92, 40.72]`。
   - `ANCHORAGE` (`USNYC_ANCHORAGE`)：Gravesend / Stapleton / Upper Bay 锚地区 `[-74.08, 40.54] ~ [-73.98, 40.63]`。
   - `BERTH_AREA` (`USNYC_BERTH`)：Port Newark / Elizabeth、Howland Hook 与 Bayonne 码头区 `[-74.17, 40.64] ~ [-74.05, 40.71]`。
3. **`USHOU`（Houston & Galveston Bay）**
   - `PORT_BOUNDARY` (`USHOU_BOUNDARY`)：覆盖 Galveston Entrance 至 Turning Basin 航道全域 `[-95.32, 29.24] ~ [-94.68, 29.78]`。
   - `ANCHORAGE` (`USHOU_ANCHORAGE`)：Galveston Entrance / Bolivar Roads 锚地区 `[-94.82, 29.26] ~ [-94.69, 29.38]`。
   - `BERTH_AREA` (`USHOU_BERTH`)：Bayport、Barbours Cut 与 Houston Ship Channel 工业码头带（由两个子多边形组成的 `MultiPolygon`，覆盖 `[-95.06, 29.60] ~ [-94.96, 29.70]` 与 `[-95.28, 29.69] ~ [-95.05, 29.77]`）。

> 注：以上区域以真实港区地理轮廓构建闭合多边形，满足 Port Call 空间锚定与可视化边界展示；若后续引入 NOAA/USACE 官方精细电子海图（ENC）泊位边界，仅需更新 `port_zones` 表记录即可生效，无需改动任何业务代码。

---

## 5. 异构原始数据与 ETL 清洗规范

### 5.1 数据源路径与异构格式映射
原始数据位于 `../atlas-transit-data/raw/noaa/`：
- **H1 源（2024-01-01 至 2024-06-30）**：`csv2024/ais-YYYY-MM-DD.csv.zst`（Zstandard 压缩 CSV）
- **H2 源（2024-07-01 至 2024-12-31）**：`legacy-2024/AIS_YYYY_MM_DD.zip`（ZIP 内含单日 CSV）

| 目标标准字段 | H1 表头 (`csv2024`) | H2 表头 (`legacy-2024`) | 转换与清洗规则 |
| :--- | :--- | :--- | :--- |
| `mmsi` | `mmsi` | `MMSI` | 去除首尾空白；必须为 9 位合法整数 (`100000000 <= mmsi <= 999999999`)，否则丢弃 |
| `base_date_time` | `base_date_time` (`YYYY-MM-DD HH:MM:SS`) | `BaseDateTime` (`YYYY-MM-DDTHH:MM:SS`) | 统一解析为 **UTC** `TIMESTAMPTZ` |
| `lon` | `longitude` | `LON` | 必须满足 `-180 <= lon <= 180` 且落入目标港口 BBox |
| `lat` | `latitude` | `LAT` | 必须满足 `-90 <= lat <= 90` 且落入目标港口 BBox |
| `sog` | `sog` | `SOG` | 浮点型；`< 0` 或 `> 50` 视作异常噪音置 `NULL` |
| `cog` | `cog` | `COG` | 浮点型；归一化至 `[0, 360)`，越界置 `NULL` |
| `heading` | `heading` | `Heading` | 整型；AIS 协议规定 `511` 表示不可用，需转为 `NULL`；有效范围 `[0, 359]` |
| `nav_status` | `status` | `Status` | 整型（0–15）；空值置 `15`（Undefined） |
| `vessel_name` | `vessel_name` | `VesselName` | Trim 并转大写，空串转 `NULL` |
| `imo` | `imo` | `IMO` | Trim，空串转 `NULL` |
| `call_sign` | `call_sign` | `CallSign` | Trim 并转大写，空串转 `NULL` |
| `vessel_type` | `vessel_type` | `VesselType` | 整型；用于归类 `vessel_category` |
| `length` / `width` / `draft` | `length`, `width`, `draft` | `Length`, `Width`, `Draft` | 正数保留，`<= 0` 置 `NULL` |
| `cargo` | `cargo` | `Cargo` | 整型，空值置 `NULL` |
| `transceiver` | `transceiver` | `TransceiverClass` | `'A'` 或 `'B'`，其他截断或置 `NULL` |

### 5.2 去重策略与业务船型归类
- **降噪去重**：同一港口、同一 MMSI 在同一分钟内仅保留第一条有效广播点（按 `(port_code, mmsi, date_trunc('minute', base_date_time))` 唯一约束配合 `ON CONFLICT DO NOTHING`）。
- **`vessel_category` 统一枚举**（基于 AIS `vessel_type` 编码）：
  - `CARGO`：`70–79`
  - `TANKER`：`80–89`
  - `PASSENGER`：`60–69`
  - `TUG_SERVICE`：`31, 32, 50–59`（拖轮、引航、执法、搜救、工程船）
  - `FISHING`：`30`
  - `PLEASURE`：`36, 37`
  - `OTHER`：其余编码或 `NULL`

---

## 6. 数据库表结构、分区与索引设计（PostgreSQL 18 + PostGIS 3.6）

由 Flyway 统一管理迁移脚本（`backend/src/main/resources/db/migration/`）：

### 6.1 表清单与精确定义

1. **`ports`（港口元数据表）**
   - `port_code VARCHAR(16) PRIMARY KEY`（`USLAX`, `USNYC`, `USHOU`）
   - `name_en VARCHAR(128) NOT NULL`, `name_zh VARCHAR(128) NOT NULL`, `timezone VARCHAR(64) NOT NULL`
   - `bbox_west DOUBLE PRECISION NOT NULL`, `bbox_south DOUBLE PRECISION NOT NULL`, `bbox_east DOUBLE PRECISION NOT NULL`, `bbox_north DOUBLE PRECISION NOT NULL`
   - `center_lon DOUBLE PRECISION NOT NULL`, `center_lat DOUBLE PRECISION NOT NULL`, `default_zoom DOUBLE PRECISION NOT NULL`
   - `baseline_wait_min DOUBLE PRECISION NOT NULL DEFAULT 240.0`（用于拥堵指数基准对比）

2. **`port_zones`（港口功能区多边形表）**
   - `id BIGSERIAL PRIMARY KEY`
   - `port_code VARCHAR(16) NOT NULL REFERENCES ports(port_code)`
   - `zone_code VARCHAR(64) NOT NULL UNIQUE`
   - `zone_name VARCHAR(128) NOT NULL`
   - `zone_type VARCHAR(32) NOT NULL`（`PORT_BOUNDARY` / `ANCHORAGE` / `BERTH_AREA`）
   - `geom GEOMETRY(MultiPolygon, 4326) NOT NULL`
   - 索引：`idx_port_zones_geom` (`GIST (geom)`), `idx_port_zones_port_type` (`(port_code, zone_type)`)

3. **`vessels`（船舶静态档案表）**
   - `mmsi BIGINT PRIMARY KEY`
   - `vessel_name VARCHAR(128)`
   - `imo VARCHAR(32)`, `call_sign VARCHAR(32)`
   - `vessel_type SMALLINT`, `vessel_category VARCHAR(32) NOT NULL DEFAULT 'OTHER'`
   - `length REAL`, `width REAL`, `draft REAL`, `cargo SMALLINT`, `transceiver VARCHAR(8)`
   - `last_seen_at TIMESTAMPTZ`
   - `updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()`
   - 索引：`idx_vessels_category` (`(vessel_category)`), `idx_vessels_name_trgm` (`GIN (vessel_name gin_trgm_ops)`), `idx_vessels_imo` (`(imo)`)

4. **`ais_positions`（核心时空轨迹点表 — 按月范围分区）**
   - `port_code VARCHAR(16) NOT NULL`
   - `mmsi BIGINT NOT NULL`
   - `base_date_time TIMESTAMPTZ NOT NULL`
   - `bucket_minute TIMESTAMPTZ NOT NULL`（存储 `date_trunc('minute', base_date_time)` 以支持分区唯一去重）
   - `lon DOUBLE PRECISION NOT NULL`, `lat DOUBLE PRECISION NOT NULL`
   - `sog REAL`, `cog REAL`, `heading SMALLINT`, `nav_status SMALLINT`
   - `geom GEOMETRY(Point, 4326) NOT NULL`
   - 分区键：`PARTITION BY RANGE (base_date_time)`
   - 主键 / 唯一约束：`PRIMARY KEY (port_code, mmsi, bucket_minute, base_date_time)`（或唯一索引 `(port_code, mmsi, bucket_minute, base_date_time)`，满足分区表必须包含分区键的 PG 约束）
   - 初始分区（`V2` 迁移脚本创建）：`ais_positions_2024_06`（`2024-06-01` ~ `2024-07-01`）、`ais_positions_2024_07`、`ais_positions_2024_08`（并预留 `2024_01..2024_12` 可选脚本或 `ais_positions_default` 兜底分区）
   - 分区局部索引：
     - `idx_ais_pos_port_time`：`BTREE (port_code, base_date_time)`
     - `idx_ais_pos_mmsi_time`：`BTREE (mmsi, base_date_time)`
     - `idx_ais_pos_geom`：`GIST (geom)`（配合 `btree_gist` 支持时空围栏混合扫描）
     - `benchmarks/` 实验对比索引：`BRIN (base_date_time)`（用于压测阶段对比 B-Tree 与 BRIN 在顺序时空表上的空间与延迟差异）

5. **`port_calls`（船舶停泊与等泊事件表）**
   - `id BIGSERIAL PRIMARY KEY`
   - `port_code VARCHAR(16) NOT NULL REFERENCES ports(port_code)`
   - `mmsi BIGINT NOT NULL`
   - `vessel_category VARCHAR(32) NOT NULL DEFAULT 'OTHER'`
   - `entered_at TIMESTAMPTZ NOT NULL`, `exited_at TIMESTAMPTZ NOT NULL`
   - `anchorage_wait_min INTEGER NOT NULL DEFAULT 0`
   - `berth_stay_min INTEGER NOT NULL DEFAULT 0`
   - `total_stay_min INTEGER NOT NULL DEFAULT 0`
   - `stay_type VARCHAR(32) NOT NULL`（`ANCHOR_AND_BERTH` / `DIRECT_BERTH` / `ANCHOR_ONLY`）
   - `point_count INTEGER NOT NULL DEFAULT 0`
   - `max_draft REAL`
   - 唯一约束 / 幂等重算保障：`UNIQUE (port_code, mmsi, entered_at)`
   - 索引：`idx_port_calls_port_time` (`(port_code, entered_at DESC)`), `idx_port_calls_wait` (`(port_code, anchorage_wait_min DESC)`)

6. **`port_daily_metrics`（港口日级拥堵预聚合表）**
   - `id BIGSERIAL PRIMARY KEY`
   - `port_code VARCHAR(16) NOT NULL REFERENCES ports(port_code)`
   - `metric_date DATE NOT NULL`
   - `active_vessels INTEGER NOT NULL DEFAULT 0`
   - `anchored_vessels INTEGER NOT NULL DEFAULT 0`
   - `berthed_vessels INTEGER NOT NULL DEFAULT 0`
   - `arrivals INTEGER NOT NULL DEFAULT 0`
   - `departures INTEGER NOT NULL DEFAULT 0`
   - `avg_anchorage_wait_min REAL NOT NULL DEFAULT 0`
   - `congestion_index REAL NOT NULL DEFAULT 0`（`0.0 ~ 100.0`）
   - `type_breakdown JSONB NOT NULL DEFAULT '{}'::jsonb`
   - `computed_at TIMESTAMPTZ NOT NULL DEFAULT NOW()`
   - 唯一约束：`UNIQUE (port_code, metric_date)`

7. **`users`（轻量用户表）**
   - `id BIGSERIAL PRIMARY KEY`
   - `username VARCHAR(64) NOT NULL UNIQUE`
   - `email VARCHAR(128) NOT NULL UNIQUE`
   - `password_hash VARCHAR(255) NOT NULL`（BCrypt）
   - `role VARCHAR(32) NOT NULL DEFAULT 'ANALYST'`
   - `created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()`

8. **`user_geofences`（用户自定义电子围栏表）**
   - `id BIGSERIAL PRIMARY KEY`
   - `user_id BIGINT NOT NULL REFERENCES users(id)`
   - `port_code VARCHAR(16) NOT NULL REFERENCES ports(port_code)`
   - `name VARCHAR(128) NOT NULL`
   - `description VARCHAR(512)`
   - `geom GEOMETRY(Polygon, 4326) NOT NULL`
   - `area_sq_km DOUBLE PRECISION NOT NULL`
   - `created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()`
   - 索引：`idx_geofences_user` (`(user_id, created_at DESC)`), `idx_geofences_geom` (`GIST (geom)`)

9. **`vessel_bookmarks`（个人收藏船舶 / 回放视角书签表）**
   - `id BIGSERIAL PRIMARY KEY`
   - `user_id BIGINT NOT NULL REFERENCES users(id)`
   - `bookmark_type VARCHAR(32) NOT NULL`（`VESSEL` / `PLAYBACK_VIEW`）
   - `port_code VARCHAR(16) NOT NULL REFERENCES ports(port_code)`
   - `mmsi BIGINT`
   - `title VARCHAR(128) NOT NULL`
   - `payload JSONB NOT NULL DEFAULT '{}'::jsonb`（记录回放时间窗、视角中心、倍速等）
   - `created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()`
   - 索引：`idx_bookmarks_user` (`(user_id, created_at DESC)`)

10. **`async_jobs`（异步分析与导出任务表）**
    - `job_id UUID PRIMARY KEY DEFAULT gen_random_uuid()`
    - `user_id BIGINT NOT NULL REFERENCES users(id)`
    - `job_type VARCHAR(32) NOT NULL`（`GEOFENCE_SCAN` / `DATA_EXPORT` / `PORT_CALL_RECOMPUTE`）
    - `idempotency_key VARCHAR(128) NOT NULL`
    - `status VARCHAR(24) NOT NULL`（`PENDING` / `RUNNING` / `COMPLETED` / `FAILED`）
    - `progress_pct SMALLINT NOT NULL DEFAULT 0`
    - `params JSONB NOT NULL`
    - `result_summary JSONB`
    - `artifact_path VARCHAR(512)`
    - `error_message TEXT`
    - `created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()`, `updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()`, `finished_at TIMESTAMPTZ`
    - 唯一约束：`UNIQUE (user_id, idempotency_key)`
    - 索引：`idx_async_jobs_user_created` (`(user_id, created_at DESC)`)

11. **`etl_file_checkpoint`（ETL 断点续传状态表）**
    - `filename VARCHAR(255) PRIMARY KEY`
    - `source_type VARCHAR(16) NOT NULL`（`CSV_ZST` / `LEGACY_ZIP`）
    - `data_date DATE NOT NULL`
    - `file_bytes BIGINT NOT NULL`
    - `rows_read BIGINT NOT NULL DEFAULT 0`, `rows_inserted BIGINT NOT NULL DEFAULT 0`
    - `status VARCHAR(24) NOT NULL`（`RUNNING` / `COMPLETED` / `FAILED`）
    - `duration_ms BIGINT`
    - `updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW()`

### 6.2 Phase 2 陆路集疏运表清单（Flyway `V4`–`V6`）

12. **`land_corridors`（货运高速与铁路走廊静态拓扑表）**
    - `corridor_code VARCHAR(64) PRIMARY KEY`、`port_code VARCHAR(16) NOT NULL REFERENCES ports(port_code)`
    - `name_en` / `name_zh`、`mode`（`HIGHWAY` | `RAIL`）、`road_ref`、`direction`（默认 `BIDIRECTIONAL`）
    - `free_flow_speed_kph REAL`、`capacity_veh_per_hr INTEGER`、`length_km REAL`、`geometry_source`（`OSM` | `CURATED_FALLBACK`）
    - `geom GEOMETRY(MultiLineString, 4326) NOT NULL`
    - 索引：`idx_land_corridors_port_mode (port_code, mode)`、`idx_land_corridors_geom` (`GIST (geom)`)

13. **`land_hubs`（港区闸口与多式联运场站表）**
    - `hub_code VARCHAR(64) PRIMARY KEY`、`port_code VARCHAR(16) NOT NULL REFERENCES ports(port_code)`、`linked_zone_code VARCHAR(64) REFERENCES port_zones(zone_code)`
    - `name_en` / `name_zh`、`hub_type`（`PORT_GATE` | `INTERMODAL_YARD`）、`mode`（`ROAD` | `RAIL` | `MULTIMODAL`）
    - `capacity_teu_per_hr INTEGER`、`lon`、`lat`、`geom GEOMETRY(Point, 4326) NOT NULL`
    - 索引：`idx_land_hubs_port_type (port_code, hub_type)`、`idx_land_hubs_geom` (`GIST (geom)`)

14. **`land_corridor_metrics`（走廊时序运行指标表 — 按月范围分区 `V5`）**
    - 分区键：`PARTITION BY RANGE (bucket_time)`（`2024_06`、`2024_07`、`2024_08` + `default`）
    - 主键：`PRIMARY KEY (port_code, corridor_code, bucket_time)`
    - 字段：`avg_speed_kph`、`volume_veh_per_hr`、`truck_share_pct`、`congestion_index`（`0–100`）、`status`（`FREE` | `MODERATE` | `CONGESTED` | `SEVERE`）、`source_type`（`CALIBRATED` | `EXTERNAL_CSV`）
    - 索引：`idx_land_corr_port_time (port_code, bucket_time)`、`idx_land_corr_code_time (corridor_code, bucket_time)`

15. **`land_hub_metrics`（场站/闸口时序指标表 — 按月范围分区 `V5`）**
    - 分区键：`PARTITION BY RANGE (bucket_time)`（`2024_06`、`2024_07`、`2024_08` + `default`）
    - 主键：`PRIMARY KEY (port_code, hub_code, bucket_time)`
    - 字段：`queue_wait_min`、`throughput_teu_per_hr`、`utilization_pct`、`congestion_index`（`0–100`）、`status`、`source_type`
    - 索引：`idx_land_hub_port_time (port_code, bucket_time)`、`idx_land_hub_code_time (hub_code, bucket_time)`

16. **`land_daily_metrics`（陆路日级集疏运预聚合表）**
    - `UNIQUE (port_code, metric_date)`
    - 字段：`avg_corridor_congestion`、`highway_congestion_index`、`rail_utilization_pct`、`avg_gate_queue_min`、`peak_gate_queue_min`、`total_freight_volume`、`rail_mode_share_pct`、`bottleneck_corridor_code`、`bottleneck_hub_code`、`sea_land_lag_hours`、`computed_at`

---

## 7. 核心后端算法规范（Java）

### 7.1 Port Call 停泊与锚地等待状态机
按 `(port_code, 日期区间)` 扫描时序点并结合 PostGIS `port_zones` 空间标签执行确定性状态转移：
1. **点位空间标签判定**：在 SQL 查询阶段左连接 `port_zones`（优先匹配 `BERTH_AREA`，其次 `ANCHORAGE`，最后 `PORT_BOUNDARY`）。
2. **停留判定阈值**：
   - `ANCHORED`（锚地等待）：位于 `ANCHORAGE` 多边形内且 `COALESCE(sog, 0) < 1.0` kn，连续持续时间 **≥ 30 分钟**。
   - `BERTHED`（靠泊作业）：位于 `BERTH_AREA` 多边形内且 `COALESCE(sog, 0) < 0.5` kn，连续持续时间 **≥ 60 分钟**。
   - 其余点位归为 `TRANSIT`（在港航行/机动）。
3. **信号断档容错规则**：
   - 同一船舶前后两段停留之间若仅出现 `< 120 分钟`（2 小时）的 AIS 信号空窗且仍处于同一功能区，合并为同一次停留状态。
   - 同一船舶离开泊位/锚地或信号消失超过 `> 360 分钟`（6 小时）再次出现，切分为新的一次 `PortCall` 事件。
4. **事件归类 (`stay_type`)**：
   - 同时包含锚地等待（`anchorage_wait_min >= 30`）与靠泊（`berth_stay_min >= 60`）：`ANCHOR_AND_BERTH`
   - 直接靠泊（`anchorage_wait_min < 30` 且 `berth_stay_min >= 60`）：`DIRECT_BERTH`
   - 仅锚地停留（`anchorage_wait_min >= 30` 且无靠泊）：`ANCHOR_ONLY`

### 7.2 港口日级拥堵指数（`congestion_index`，0–100）
在计算 `port_daily_metrics` 时，按如下可解释公式计算标准化拥堵指数（保证三港横向可比）：
- `wait_ratio = LEAST(2.0, avg_anchorage_wait_min / ports.baseline_wait_min)`（等泊时长相对港基线比值）
- `anchor_share = anchored_vessels / GREATEST(1, active_vessels)`（锚地等待船舶占比）
- `congestion_index = ROUND(LEAST(100.0, (0.60 * (wait_ratio / 2.0) + 0.40 * LEAST(1.0, anchor_share / 0.50)) * 100.0), 1)`

### 7.3 轨迹分级抽稀策略（`ST_SimplifyPreserveTopology`）
单船长时段轨迹查询 `/api/v1/vessels/{mmsi}/track` 根据前端地图 `zoom` 参数动态下推抽稀容差（单位：度，EPSG:4326）：

| 前端 `zoom` 区间 | 抽稀容差 `tolerance` | 适用场景 |
| :--- | :--- | :--- |
| `zoom <= 8` | `0.005`（约 500 m） | 远景概览跨湾航道形态 |
| `8 < zoom <= 11` | `0.001`（约 100 m） | 港区全局轨迹浏览 |
| `11 < zoom <= 13` | `0.0002`（约 20 m） | 进港航道与锚地转弯细节 |
| `zoom > 13` | `0`（不抽稀，返回原始点） | 码头泊位微操与靠离泊复盘 |

### 7.4 陆路拥堵指数与海陆滞后相关性算法（Phase 2）
- **走廊拥堵指数（`0–100`）**：
  - `speedDrop = clamp(0, 1, 1 - avg_speed_kph / free_flow_speed_kph)`
  - `vcRatio = clamp(0, 1.25, volume_veh_per_hr / capacity_veh_per_hr) / 1.25`
  - `congestion_index = ROUND(clamp(0, 100, (0.65 * speedDrop + 0.35 * vcRatio) * 100), 1)`
- **场站/闸口拥堵指数（`0–100`）**：
  - `queueScore = clamp(0, 1, queue_wait_min / 90.0)`
  - `utilScore = clamp(0, 1, utilization_pct / 100.0)`
  - `congestion_index = ROUND(clamp(0, 100, (0.55 * queueScore + 0.45 * utilScore) * 100), 1)`
- **运行状态阈值**：`< 30` → `FREE`，`[30, 55)` → `MODERATE`，`[55, 75)` → `CONGESTED`，`>= 75` → `SEVERE`。
- **海→陆滞后相关性（Pearson `r`）**：
  - 对 `port_daily_metrics.congestion_index`（`sea[t]`）与 `land_daily_metrics.avg_corridor_congestion`（`land[t + lag]`），在 `lag ∈ {0, 1, 2}` 天上计算 Pearson 相关系数 `r`，选出相关系数最高的 `bestLagDays` 与 `bestCorrelation`（样本数 `< 3` 或方差为 `0` 时返回 `null`）。

---

## 8. Redis Key 规范与四大工程实践

所有 Key 统一以 `atlastransit:` 为前缀，禁止裸 Key：

| 场景 | Key 命名模板 | 数据结构 | TTL 与核心策略 |
| :--- | :--- | :--- | :--- |
| **港区概览 / 日级拥堵缓存** | `atlastransit:cache:analytics:overview:{start}:{end}`<br>`atlastransit:cache:analytics:daily:{portCode}:{start}:{end}` | String (JSON) | `1800s + random(0, 300s)`（**随机 TTL 抖动防雪崩**）；空查询写入 `__EMPTY__` 占位符 TTL `60s`（**防穿透**）；`PORT_CALL_RECOMPUTE` 成功后主动删除对应港缓存 |
| **回放分片数据缓存** | `atlastransit:cache:playback:{portCode}:{startEpoch}:{endEpoch}:{bucketSec}:{filterHash}` | String (JSON) | `900s + random(0, 120s)`；仅缓存历史已闭合窗口（只读不变） |
| **滑动窗口限流** | `atlastransit:ratelimit:{scope}:{identity}` | ZSET | 通过 **Redis + Lua 脚本**原子执行 `ZREMRANGEBYSCORE` + `ZCARD` + `ZADD` + `PEXPIRE`；访客按 IP（`60 req/min`），异步任务/导出接口按 `userId`（`10 req/min`），超限返回 HTTP `429` 与 `Retry-After` |
| **分布式锁与幂等** | `atlastransit:lock:job:{userId}:{idempotencyKey}`<br>`atlastransit:lock:recompute:{portCode}` | String (token) | `SET NX EX 30`，执行完毕用 Lua 脚本比对 token 后释放；配合 `async_jobs(user_id, idempotency_key)` 数据库唯一约束实现双重幂等 |
| **JWT 登出黑名单** | `atlastransit:auth:blacklist:{jti}` | String (`"1"`) | TTL 等于该 JWT 剩余有效时间；每次鉴权 Filter 检查存在即拒绝 |
| **异步任务进度** | `atlastransit:job:progress:{jobId}` | Hash (`status, progressPct, message, updatedAt`) | TTL `3600s`；后台任务每推进一阶段更新 Hash 并通过内存/Redis PubSub 推送至 SSE Emitter |
| **陆路路网静态缓存** | `atlastransit:cache:land:network:{portCode}` | String (JSON) | `1800s + random(0, 300s)`；`LAND_RECOMPUTE` 后清理 |
| **陆路回放分片缓存** | `atlastransit:cache:land:playback:{portCode}:{startEpoch}:{endEpoch}:{bucketSec}:{modesHash}` | String (JSON) | `900s + random(0, 120s)`；仅缓存历史闭合窗口 |
| **走廊 / 场站剖面缓存** | `atlastransit:cache:land:corridor:{corridorCode}:{startEpoch}:{endEpoch}`<br>`atlastransit:cache:land:hub:{hubCode}:{startEpoch}:{endEpoch}` | String (JSON) | `900s + random(0, 120s)` |
| **海陆联动分析缓存** | `atlastransit:cache:analytics:sea-land:overview:{start}:{end}`<br>`atlastransit:cache:analytics:sea-land:port:{portCode}:{start}:{end}` | String (JSON) | `1800s + random(0, 300s)`；海运或陆路重算后同步清理 |
| **陆路重算分布式锁** | `atlastransit:lock:land-recompute:{portCode}` | String (token) | `SET NX EX 60`，执行期续租、结束 Lua 释放 |

---

## 9. 工程目录结构规划

```text
atlas-transit/
├── backend/
│   ├── pom.xml                                  # Spring Boot 3.5.x LTS + MyBatis + Flyway + Redis + JJWT
│   └── src/main/
│       ├── java/com/sunday/ais/
│       │   ├── config/                          # MyBatis / Redis / Security / VirtualThread / Jackson 配置
│       │   ├── common/                          # ApiResponse / BusinessException / GlobalExceptionHandler / RateLimitAspect
│       │   ├── auth/                            # JWT 工具、Filter、注册/登录/登出与黑名单
│       │   ├── port/                            # 港区与功能区查询（及保留兼容的 ais/ download/）
│       │   ├── playback/                        # 历史回放时间桶分片聚合
│       │   ├── vessel/                          # 船舶档案模糊检索、抽稀轨迹与 Telemetry
│       │   ├── analytics/                       # Port Call 状态机引擎、日级拥堵聚合与对比查询
│       │   ├── geofence/                        # 自定义多边形围栏 CRUD 与 PostGIS 校验
│       │   ├── job/                             # 虚拟线程异步执行器、围栏扫描、导出、SSE 推送
│       │   └── bookmark/                        # 船舶与回放视角书签 CRUD
│       └── resources/
│           ├── application.properties
│           ├── application-demo.properties      # 公网精简 Demo 配置
│           ├── db/migration/                    # V1__init_schema.sql, V2__partitions.sql, V3__seed_ports_zones.sql
│           └── mapper/                          # MyBatis XML Mappers
├── frontend/
│   └── src/
│       ├── api/                                 # 统一 HTTP 客户端、SSE 客户端与 mock/real 适配器
│       ├── types/                               # 与 API_CONTRACT.md 一一对应的 TypeScript 类型
│       ├── stores/                              # Pinia (auth, port, playback, analytics, jobs, bookmarks)
│       ├── router/                              # Vue Router (/playback, /analytics, /workspace)
│       ├── composables/                         # 帧间插值引擎、MapLibre 围栏绘制器、SSE 订阅器
│       ├── components/                          # 顶部导航、登录弹窗、船舶详情抽屉、时间轴播放器
│       └── views/                               # PlaybackView, AnalyticsView, WorkspaceView
├── scripts/
│   ├── etl/
│   │   ├── ingest_noaa_ais.py                   # 异构 .csv.zst/.zip 流式裁剪与 COPY 入库
│   │   └── export_seed_sql.py                   # 生成 3 分钟 GitHub 体验 Seed 数据集
│   └── ... (保留现有 NOAA 下载脚本)
├── benchmarks/
│   ├── explain_plans.sql                        # 无索引/分区 vs 分区+GIST+BTREE vs BRIN 对比脚本
│   └── load_test.py                             # 并发回放/围栏压测脚本（产出 P50/P95/P99 与 QPS）
├── docs/
│   ├── ARCHITECTURE.md                          # 本文档
│   ├── API_CONTRACT.md                          # REST + SSE 接口唯一契约
│   ├── TASKS_FOR_CHATGPT.md                     # 给 ChatGPT 的 8 份分段任务单
│   └── BENCHMARK.md                             # 第 3 周压测后产出的真实量化报告
└── docker-compose.yml                           # 面向审阅者 3 分钟复现的一键 Postgres/PostGIS + Redis 编排
```

---

## 10. 性能基准测试与交付验收标准

1. **三阶段压测基准（第 3 周在千万级数据上执行并固化至 `docs/BENCHMARK.md`）**：
   - **Baseline**：关闭分区裁剪或无时空索引下的单月窗口与多边形检索延迟。
   - **Phase 2（存储优化）**：开启 PostgreSQL 按月分区（验证 `EXPLAIN ANALYZE` 出现 `Subplans Removed`）+ 复合 B-Tree + `GIST` 索引。
   - **Phase 3（缓存与抽稀）**：叠加 Redis 分片缓存与 `ST_SimplifyPreserveTopology` 抽稀后的热查询 P95/P99 与 QPS。
2. **验收门槛**：
   - 后端所有核心 Service 与状态机具备 JUnit 5 单元测试与集成验证；`./mvnw test` 全绿。
   - 前端 `npm run build` 零 TypeScript / Vite 错误。
   - GitHub Seed 模式通过 `docker-compose up -d` + Flyway + Seed SQL 能在 3 分钟内无 E30 硬盘完整运行。
