# AtlasTransit — REST & SSE 接口契约

> **文档地位**：本文档是后端（ChatGPT 实施）与前端（Antigravity 实施）之间的**唯一接口契约（Single Source of Truth）**。任何接口路径、字段名称、枚举值、时间格式与错误码变更，必须先修订本文档再同步两端代码。

---

## 1. 全局约定

### 1.1 Base Path 与版本控制
- 业务接口统一前缀：`/api/v1`
- 兼容保留原有 MVP 端点（不得删除，确保现有脚手架测试与历史面板可用）：
  - `GET /api/ais/snapshot`
  - `GET /api/ais/manifest`
  - `GET /api/download/progress`

### 1.2 统一 JSON 响应包裹
除 `text/event-stream`（SSE）与文件二进制下载外，所有 `/api/v1/*` 接口统一返回如下结构：

```json
{
  "code": "OK",
  "message": "success",
  "data": {},
  "timestamp": "2024-07-01T12:00:00Z"
}
```

### 1.3 统一错误码与 HTTP 状态码映射
| HTTP Status | `code` | 适用场景 |
| :--- | :--- | :--- |
| `400` | `VALIDATION_ERROR` | 参数缺失、时间跨度超限、非法围栏坐标/面积超限、`bucketSeconds` 不合法 |
| `401` | `UNAUTHORIZED` | 未携带 Token、Token 过期或已在 Redis 黑名单中 |
| `403` | `FORBIDDEN` | 试图访问/删除其他用户的围栏、书签或异步任务 |
| `404` | `NOT_FOUND` | 港区 `portCode`、船舶 `mmsi`、围栏或任务不存在 |
| `409` | `CONFLICT` | 注册用户名/邮箱已存在、重复幂等请求正在处理中 |
| `429` | `RATE_LIMITED` | 触发 Redis + Lua 滑动窗口限流 |
| `500` | `INTERNAL_ERROR` | 未预期的服务端异常 |

### 1.4 统一分页结构
```json
{
  "items": [],
  "page": 1,
  "size": 20,
  "total": 142,
  "totalPages": 8
}
```
> 约定：`page` 从 `1` 开始，默认 `20`，最大 `100`。

### 1.5 时间、空间与 Header 约定
- **时间格式**：所有请求与响应时间戳统一采用 **UTC ISO-8601**（如 `2024-07-01T12:00:00Z`）；日级日期采用 `YYYY-MM-DD`。
- **空间坐标**：统一 WGS 84 (`EPSG:4326`)，经度在前、纬度在后 `[lon, lat]`。
- **鉴权 Header**：`Authorization: Bearer <accessToken>`
- **幂等 Header**：`Idempotency-Key: <client-uuid-or-hash>`（用于 `POST /api/v1/jobs/*`）
- **限流响应头**：所有经限流器处理的响应均返回 `X-RateLimit-Limit`、`X-RateLimit-Remaining`；触发 `429` 时额外返回 `Retry-After`（秒）。

### 1.6 枚举值字典
- `portCode`: `USLAX` | `USNYC` | `USHOU`
- `zoneType`: `PORT_BOUNDARY` | `ANCHORAGE` | `BERTH_AREA`
- `vesselCategory`: `CARGO` | `TANKER` | `PASSENGER` | `TUG_SERVICE` | `FISHING` | `PLEASURE` | `OTHER`
- `stayType`: `ANCHOR_AND_BERTH` | `DIRECT_BERTH` | `ANCHOR_ONLY`
- `jobType`: `GEOFENCE_SCAN` | `DATA_EXPORT` | `PORT_CALL_RECOMPUTE` | `LAND_RECOMPUTE`
- `jobStatus`: `PENDING` | `RUNNING` | `COMPLETED` | `FAILED`
- `bookmarkType`: `VESSEL` | `PLAYBACK_VIEW`
- `landMode`: `HIGHWAY` | `RAIL`
- `hubType`: `PORT_GATE` | `INTERMODAL_YARD`
- `hubMode`: `ROAD` | `RAIL` | `MULTIMODAL`
- `trafficStatus`: `FREE` | `MODERATE` | `CONGESTED` | `SEVERE`
- `landSourceType`: `CALIBRATED` | `EXTERNAL_CSV`
- `exportDataset`: `POSITIONS` | `PORT_CALLS` | `LAND_CORRIDOR_METRICS` | `LAND_HUB_METRICS`

---

## 2. 认证与用户模块（Auth）

### 2.1 注册账号
- **Endpoint**: `POST /api/v1/auth/register`
- **Auth**: 公开
- **Body**:
```json
{
  "username": "port_analyst",
  "email": "analyst@atlastransit.dev",
  "password": "Password123!"
}
```
- **校验规则**：`username` 3–32 位字母/数字/下划线；`email` 合法格式；`password` 8–64 位。
- **Response (`201 Created`)**:
```json
{
  "code": "OK",
  "message": "registered",
  "data": {
    "accessToken": "eyJhbGciOiJIUzI1NiJ9...",
    "tokenType": "Bearer",
    "expiresInSeconds": 7200,
    "user": {
      "id": 1,
      "username": "port_analyst",
      "email": "analyst@atlastransit.dev",
      "role": "ANALYST"
    }
  },
  "timestamp": "2026-12-12T05:30:00Z"
}
```
- **典型错误**：`400 VALIDATION_ERROR`、`409 CONFLICT`（用户名或邮箱已注册）。

### 2.2 登录
- **Endpoint**: `POST /api/v1/auth/login`
- **Auth**: 公开
- **Body**:
```json
{
  "account": "port_analyst",
  "password": "Password123!"
}
```
> `account` 支持 `username` 或 `email`。
- **Response (`200 OK`)**：同注册响应 `data` 结构。
- **典型错误**：`401 UNAUTHORIZED`（账号或密码错误）。

### 2.3 登出（拉黑当前 JWT）
- **Endpoint**: `POST /api/v1/auth/logout`
- **Auth**: 需登录（`Authorization: Bearer <token>`）
- **行为**：解析 Token 的 `jti` 与剩余 TTL，写入 Redis `atlastransit:auth:blacklist:{jti}`。
- **Response (`200 OK`)**: `{ "code": "OK", "message": "logged out", "data": null, "timestamp": "..." }`

### 2.4 获取当前登录用户信息
- **Endpoint**: `GET /api/v1/auth/me`
- **Auth**: 需登录
- **Response (`200 OK`)**:
```json
{
  "code": "OK",
  "message": "success",
  "data": {
    "id": 1,
    "username": "port_analyst",
    "email": "analyst@atlastransit.dev",
    "role": "ANALYST"
  },
  "timestamp": "2026-12-12T05:30:00Z"
}
```

---

## 3. 港区与功能区模块（Ports & Zones）

### 3.1 获取全部支持港区元数据
- **Endpoint**: `GET /api/v1/ports`
- **Auth**: 公开（访客可用）
- **Response (`200 OK`)**:
```json
{
  "code": "OK",
  "message": "success",
  "data": [
    {
      "portCode": "USLAX",
      "nameEn": "Los Angeles / Long Beach",
      "nameZh": "洛杉矶 / 长滩港",
      "timezone": "America/Los_Angeles",
      "boundingBox": {
        "west": -118.35,
        "south": 33.62,
        "east": -118.08,
        "north": 33.80
      },
      "center": [-118.21, 33.73],
      "defaultZoom": 11.5,
      "availableTimeRange": {
        "start": "2024-06-01T00:00:00Z",
        "endExclusive": "2024-09-01T00:00:00Z"
      }
    }
  ],
  "timestamp": "2026-12-12T05:30:00Z"
}
```
> `availableTimeRange` 优先根据该港已入库 `ais_positions` 的 `MIN/MAX(base_date_time)` 动态聚合返回（无数据时返回 `null`）。

### 3.2 获取指定港区功能区 GeoJSON
- **Endpoint**: `GET /api/v1/ports/{portCode}/zones`
- **Auth**: 公开
- **Response (`200 OK`)**:
```json
{
  "code": "OK",
  "message": "success",
  "data": {
    "type": "FeatureCollection",
    "features": [
      {
        "type": "Feature",
        "id": "USLAX_ANCHORAGE",
        "geometry": {
          "type": "MultiPolygon",
          "coordinates": [[[[ -118.24, 33.66 ], [ -118.12, 33.66 ], [ -118.12, 33.715 ], [ -118.24, 33.715 ], [ -118.24, 33.66 ]]]]
        },
        "properties": {
          "portCode": "USLAX",
          "zoneCode": "USLAX_ANCHORAGE",
          "zoneName": "San Pedro Bay Outer Anchorage",
          "zoneType": "ANCHORAGE"
        }
      }
    ]
  },
  "timestamp": "2026-12-12T05:30:00Z"
}
```
- **典型错误**：`404 NOT_FOUND`（`portCode` 不存在）。

---

## 4. 历史轨迹回放模块（Playback）

### 4.1 获取港区时间窗口分片回放帧数据
- **Endpoint**: `GET /api/v1/ports/{portCode}/playback`
- **Auth**: 公开（受限流保护）
- **Query 参数**：
  - `start` (必填，ISO-8601 UTC)：窗口起始时间
  - `end` (必填，ISO-8601 UTC)：窗口结束时间（开区间），**单次最大跨度 ≤ 24 小时**
  - `bucketSeconds` (可选，默认 `300`)：时间桶粒度，仅允许 `60 | 300 | 600 | 900`
  - `categories` (可选，逗号分隔)：如 `CARGO,TANKER`
  - `minSog` / `maxSog` (可选，数字)：航速筛选区间
- **Response (`200 OK`)**：
  采用**静态字典 + 紧凑点位元组**格式，最大化压缩带宽并支持前端 60fps 帧间位置/航向插值：
```json
{
  "code": "OK",
  "message": "success",
  "data": {
    "portCode": "USLAX",
    "start": "2024-07-01T12:00:00Z",
    "end": "2024-07-01T15:00:00Z",
    "bucketSeconds": 300,
    "pointSchema": ["mmsi", "lon", "lat", "sog", "cog", "heading", "navStatus"],
    "vessels": {
      "241326000": {
        "vesselName": "SEA FALCON",
        "vesselCategory": "TANKER",
        "length": 234.0,
        "width": 42.0,
        "draft": 13.7
      }
    },
    "frames": [
      {
        "ts": "2024-07-01T12:00:00Z",
        "points": [
          [241326000, -118.21973, 33.70165, 0.1, 224.0, 147, 1]
        ]
      },
      {
        "ts": "2024-07-01T12:05:00Z",
        "points": [
          [241326000, -118.21977, 33.70161, 0.1, 227.0, 145, 1]
        ]
      }
    ]
  },
  "timestamp": "2026-12-12T05:30:00Z"
}
```
> 约定：`points` 中每条记录固定 7 个元素，对应 `pointSchema` 顺序；`sog`, `cog`, `heading`, `navStatus` 允许为 `null`。同一船舶在同一时间桶内取该桶内**最后一条**观测点。
- **典型错误**：`400 VALIDATION_ERROR`（`end <= start`、跨度超 24h、非法 `bucketSeconds`）、`404 NOT_FOUND`、`429 RATE_LIMITED`。

---

## 5. 船舶检索与轨迹剖面模块（Vessels）

### 5.1 船舶检索
- **Endpoint**: `GET /api/v1/vessels/search`
- **Auth**: 公开
- **Query 参数**：
  - `q` (可选)：匹配船名（模糊）、`MMSI`（前缀或精确）、`IMO`
  - `portCode` (可选)：仅返回在该港出现过的船舶
  - `category` (可选)：`vesselCategory` 枚举
  - `page` (默认 `1`)、`size` (默认 `20`，最大 `100`)
- **Response (`200 OK`)**：
```json
{
  "code": "OK",
  "message": "success",
  "data": {
    "items": [
      {
        "mmsi": 241326000,
        "vesselName": "SEA FALCON",
        "imo": "IMO9346859",
        "callSign": "SVBZ6",
        "vesselType": 80,
        "vesselCategory": "TANKER",
        "length": 234.0,
        "width": 42.0,
        "draft": 13.7,
        "lastSeenAt": "2024-07-01T14:58:00Z"
      }
    ],
    "page": 1,
    "size": 20,
    "total": 1,
    "totalPages": 1
  },
  "timestamp": "2026-12-12T05:30:00Z"
}
```

### 5.2 获取单船静态档案
- **Endpoint**: `GET /api/v1/vessels/{mmsi}`
- **Auth**: 公开
- **Response (`200 OK`)**：返回单条船舶信息对象（同 `items[0]`，附带 `transceiver` 和 `cargo`）。
- **典型错误**：`404 NOT_FOUND`。

### 5.3 获取单船抽稀轨迹、航速剖面与历史靠泊记录
- **Endpoint**: `GET /api/v1/vessels/{mmsi}/track`
- **Auth**: 公开
- **Query 参数**：
  - `start` (必填，ISO-8601 UTC)
  - `end` (必填，ISO-8601 UTC，最大跨度 ≤ 14 天)
  - `portCode` (可选)：限定港区
  - `zoom` (可选，默认 `11.0`)：用于 `ST_SimplifyPreserveTopology` 抽稀容差计算
- **Response (`200 OK`)**：
```json
{
  "code": "OK",
  "message": "success",
  "data": {
    "mmsi": 241326000,
    "vesselName": "SEA FALCON",
    "vesselCategory": "TANKER",
    "rawPointCount": 642,
    "simplifiedPointCount": 94,
    "toleranceDegrees": 0.001,
    "trackGeoJson": {
      "type": "Feature",
      "geometry": {
        "type": "LineString",
        "coordinates": [[-118.21973, 33.70165], [-118.21540, 33.71210]]
      },
      "properties": {
        "mmsi": 241326000
      }
    },
    "telemetry": [
      { "ts": "2024-07-01T12:02:50Z", "sog": 0.1, "cog": 224.0, "heading": 147, "navStatus": 1 }
    ],
    "portCalls": [
      {
        "id": 108,
        "portCode": "USLAX",
        "enteredAt": "2024-07-01T08:10:00Z",
        "exitedAt": "2024-07-02T14:20:00Z",
        "anchorageWaitMin": 185,
        "berthStayMin": 1420,
        "stayType": "ANCHOR_AND_BERTH"
      }
    ]
  },
  "timestamp": "2026-12-12T05:30:00Z"
}
```
> 约定：`telemetry` 最多降采样返回 240 个等距点，避免长时段轨迹前端折线图卡顿。

---

## 6. 港口拥堵与停泊分析模块（Analytics）

### 6.1 三大港核心指标横向对比
- **Endpoint**: `GET /api/v1/analytics/overview`
- **Auth**: 公开（命中 Redis 缓存）
- **Query 参数**：`start` (`YYYY-MM-DD`, 必填)、`end` (`YYYY-MM-DD`, 必填，闭区间，最大跨度 366 天)
- **Response (`200 OK`)**：
```json
{
  "code": "OK",
  "message": "success",
  "data": {
    "startDate": "2024-06-01",
    "endDate": "2024-08-31",
    "ports": [
      {
        "portCode": "USLAX",
        "nameZh": "洛杉矶 / 长滩港",
        "totalPortCalls": 1842,
        "avgDailyActiveVessels": 96.4,
        "avgAnchoredVessels": 14.2,
        "avgAnchorageWaitMin": 268.5,
        "avgCongestionIndex": 58.3,
        "peakCongestionDate": "2024-07-18",
        "peakCongestionIndex": 81.4
      }
    ]
  },
  "timestamp": "2026-12-12T05:30:00Z"
}
```

### 6.2 单港每日拥堵趋势与船型构成
- **Endpoint**: `GET /api/v1/analytics/ports/{portCode}/daily`
- **Auth**: 公开（命中 Redis 缓存）
- **Query 参数**：`start` (`YYYY-MM-DD`, 必填)、`end` (`YYYY-MM-DD`, 必填)
- **Response (`200 OK`)**：
```json
{
  "code": "OK",
  "message": "success",
  "data": {
    "portCode": "USLAX",
    "series": [
      {
        "metricDate": "2024-07-01",
        "activeVessels": 102,
        "anchoredVessels": 16,
        "berthedVessels": 61,
        "arrivals": 21,
        "departures": 19,
        "avgAnchorageWaitMin": 245.0,
        "congestionIndex": 54.6,
        "typeBreakdown": {
          "CARGO": 48,
          "TANKER": 19,
          "TUG_SERVICE": 24,
          "PASSENGER": 4,
          "OTHER": 7
        }
      }
    ]
  },
  "timestamp": "2026-12-12T05:30:00Z"
}
```

### 6.3 停泊事件（Port Call）明细分页查询
- **Endpoint**: `GET /api/v1/analytics/ports/{portCode}/port-calls`
- **Auth**: 公开
- **Query 参数**：
  - `start` (`ISO-8601 UTC`, 必填)、`end` (`ISO-8601 UTC`, 必填)
  - `stayType` (可选)：`ANCHOR_AND_BERTH | DIRECT_BERTH | ANCHOR_ONLY`
  - `category` (可选)：`vesselCategory`
  - `sortBy` (可选，默认 `enteredAt`)：`enteredAt | anchorageWaitMin | berthStayMin`
  - `sortDir` (可选，默认 `desc`)：`asc | desc`
  - `page` (默认 `1`)、`size` (默认 `20`)
- **Response (`200 OK`)**：
```json
{
  "code": "OK",
  "message": "success",
  "data": {
    "items": [
      {
        "id": 108,
        "portCode": "USLAX",
        "mmsi": 241326000,
        "vesselName": "SEA FALCON",
        "vesselCategory": "TANKER",
        "enteredAt": "2024-07-01T08:10:00Z",
        "exitedAt": "2024-07-02T14:20:00Z",
        "anchorageWaitMin": 185,
        "berthStayMin": 1420,
        "totalStayMin": 1810,
        "stayType": "ANCHOR_AND_BERTH",
        "maxDraft": 13.7
      }
    ],
    "page": 1,
    "size": 20,
    "total": 412,
    "totalPages": 21
  },
  "timestamp": "2026-12-12T05:30:00Z"
}
```

---

## 7. 自定义电子围栏模块（Geofences，需登录）

### 7.1 列出当前用户的电子围栏
- **Endpoint**: `GET /api/v1/geofences`
- **Auth**: 需登录
- **Query 参数**：`portCode` (可选)
- **Response (`200 OK`)**：
```json
{
  "code": "OK",
  "message": "success",
  "data": [
    {
      "id": 12,
      "portCode": "USLAX",
      "name": "外防波堤入口待泊区",
      "description": "监测进入 Angel's Gate 航道前的高密度待泊区域",
      "areaSqKm": 18.42,
      "geometry": {
        "type": "Polygon",
        "coordinates": [[[-118.26, 33.68], [-118.18, 33.68], [-118.18, 33.71], [-118.26, 33.71], [-118.26, 33.68]]]
      },
      "createdAt": "2026-12-12T05:40:00Z"
    }
  ],
  "timestamp": "2026-12-12T05:40:00Z"
}
```

### 7.2 创建电子围栏
- **Endpoint**: `POST /api/v1/geofences`
- **Auth**: 需登录
- **Body**：
```json
{
  "portCode": "USLAX",
  "name": "外防波堤入口待泊区",
  "description": "监测进入 Angel's Gate 航道前的高密度待泊区域",
  "geometry": {
    "type": "Polygon",
    "coordinates": [[[-118.26, 33.68], [-118.18, 33.68], [-118.18, 33.71], [-118.26, 33.71], [-118.26, 33.68]]]
  }
}
```
- **校验规则**：`geometry` 必须为有效闭合单环或多环 `Polygon`（`ST_IsValid` 为真），顶点数 `4 <= n <= 200`，且投影面积 `<= 2500 km²`。
- **Response (`201 Created`)**：返回创建后的围栏对象（同 `GET` 单条）。

### 7.3 删除电子围栏
- **Endpoint**: `DELETE /api/v1/geofences/{id}`
- **Auth**: 需登录（仅限本人创建，否则返回 `403 FORBIDDEN`）
- **Response (`200 OK`)**：`{ "code": "OK", "message": "deleted", "data": null, "timestamp": "..." }`

---

## 8. 异步任务与 SSE 实时推送模块（Jobs，需登录）

所有 `POST /api/v1/jobs/*` 接口均受 **Redis + Lua 滑动窗口限流** 保护，且支持（推荐必传）请求头 `Idempotency-Key`。若相同 `(userId, Idempotency-Key)` 已存在任务，则直接返回原任务对象（HTTP `200 OK`）而不重复触发执行。

### 8.1 提交自定义围栏空间扫描任务
- **Endpoint**: `POST /api/v1/jobs/geofence-scan`
- **Auth**: 需登录
- **Body**（支持传 `geofenceId` 或内联 `geometry`）：
```json
{
  "portCode": "USLAX",
  "geofenceId": 12,
  "geometry": null,
  "start": "2024-07-01T00:00:00Z",
  "end": "2024-07-07T23:59:59Z",
  "categories": ["CARGO", "TANKER"]
}
```
> 校验：`start` 至 `end` 最大跨度 ≤ 31 天；`geofenceId` 与 `geometry` 二选一。
- **Response (`202 Accepted`)**：
```json
{
  "code": "OK",
  "message": "job accepted",
  "data": {
    "jobId": "6f8a1e20-5c41-4c9e-9b7a-1234567890ab",
    "jobType": "GEOFENCE_SCAN",
    "status": "PENDING",
    "progressPct": 0,
    "createdAt": "2026-12-12T05:45:00Z"
  },
  "timestamp": "2026-12-12T05:45:00Z"
}
```

### 8.2 提交数据异步导出任务（CSV / GeoJSON）
- **Endpoint**: `POST /api/v1/jobs/export`
- **Auth**: 需登录
- **Body**：
```json
{
  "portCode": "USLAX",
  "dataset": "POSITIONS",
  "format": "CSV",
  "start": "2024-07-01T12:00:00Z",
  "end": "2024-07-01T18:00:00Z",
  "categories": ["CARGO"],
  "mmsi": null
}
```
> `dataset`: `POSITIONS` | `PORT_CALLS` | `LAND_CORRIDOR_METRICS` | `LAND_HUB_METRICS`；`format`: `CSV` | `GEOJSON`。导出上限 200,000 行。
- **Response (`202 Accepted`)**：同上。

### 8.3 提交 Port Call 停留事件重算任务
- **Endpoint**: `POST /api/v1/jobs/port-call-recompute`
- **Auth**: 需登录
- **Body**：
```json
{
  "portCode": "USLAX",
  "startDate": "2024-07-01",
  "endDate": "2024-07-31"
}
```
- **行为**：获取 Redis 分布式锁 `atlastransit:lock:recompute:{portCode}` 后异步重算该港停留事件与日级指标，完成后清理对应港分析缓存。
- **Response (`202 Accepted`)**：同上。

### 8.3.1 提交陆路集疏运日级指标重算任务
- **Endpoint**: `POST /api/v1/jobs/land-recompute`
- **Auth**: 需登录
- **Body**：
```json
{
  "portCode": "USLAX",
  "startDate": "2024-07-01",
  "endDate": "2024-07-31"
}
```
- **行为**：获取 Redis 分布式锁 `atlastransit:lock:land-recompute:{portCode}` 后异步重算 `land_daily_metrics` 并清理对应港陆路与海陆联动缓存。
- **Response (`202 Accepted`)**：同上（`jobType: "LAND_RECOMPUTE"`）。

### 8.4 查询任务列表与单任务详情
- **Endpoint**: `GET /api/v1/jobs?page=1&size=20` / `GET /api/v1/jobs/{jobId}`
- **Auth**: 需登录（仅返回当前用户任务）
- **单任务对象结构**：
```json
{
  "jobId": "6f8a1e20-5c41-4c9e-9b7a-1234567890ab",
  "jobType": "GEOFENCE_SCAN",
  "status": "COMPLETED",
  "progressPct": 100,
  "params": { "portCode": "USLAX", "start": "2024-07-01T00:00:00Z", "end": "2024-07-07T23:59:59Z" },
  "resultSummary": {
    "matchedPointCount": 48210,
    "uniqueVesselCount": 146,
    "topVessels": [
      { "mmsi": 241326000, "vesselName": "SEA FALCON", "vesselCategory": "TANKER", "pointCount": 412, "avgSog": 0.4 }
    ],
    "landImpact": {
      "matchedCorridorCount": 2,
      "matchedHubCount": 1,
      "avgCorridorCongestion": 52.4,
      "maxHubQueueMin": 38.5,
      "corridors": [
        { "corridorCode": "USLAX_HWY_I710", "nameZh": "I-710 长滩货运高速", "mode": "HIGHWAY", "avgCongestionIndex": 58.2, "avgSpeedKph": 44.1 }
      ],
      "hubs": [
        { "hubCode": "USLAX_GATE_PIER400", "nameZh": "Pier 400 / TraPac 码头闸口", "hubType": "PORT_GATE", "avgQueueWaitMin": 31.2, "maxQueueWaitMin": 38.5 }
      ]
    },
    "downloadReady": true
  },
  "errorMessage": null,
  "createdAt": "2026-12-12T05:45:00Z",
  "finishedAt": "2026-12-12T05:45:03Z"
}
```

### 8.5 SSE 实时任务进度订阅
- **Endpoint**: `GET /api/v1/jobs/{jobId}/events`
- **Content-Type**: `text/event-stream;charset=UTF-8`
- **鉴权约定**：由于浏览器原生 `EventSource` 不支持自定义 `Authorization` Header，服务端同时支持：
  1. 标准 Header `Authorization: Bearer <token>`（供 `@microsoft/fetch-event-source` 或 `fetch` 流式读取使用）；
  2. Query 参数 `?token=<accessToken>`（兜底供原生 `EventSource` 使用，后端 Filter 校验同权且校验任务归属）。
- **四类标准 SSE 事件格式**：
```text
event: progress
data: {"jobId":"6f8a1e20-...","status":"RUNNING","progressPct":45,"message":"正在执行 PostGIS 空间过滤..."}

event: heartbeat
data: {"ts":"2026-12-12T05:45:02Z"}

event: completed
data: {"jobId":"6f8a1e20-...","status":"COMPLETED","progressPct":100,"resultSummary":{...}}

event: failed
data: {"jobId":"6f8a1e20-...","status":"FAILED","progressPct":45,"errorMessage":"Query timeout"}
```

### 8.6 下载任务产物文件
- **Endpoint**: `GET /api/v1/jobs/{jobId}/download`
- **Auth**: 需登录（校验归属）
- **Response (`200 OK`)**：返回 `text/csv` 或 `application/geo+json` 文件流，附带 `Content-Disposition: attachment; filename="atlastransit-{jobId}.{ext}"`。

---

## 9. 个人书签模块（Bookmarks，需登录）

### 9.1 获取个人书签列表
- **Endpoint**: `GET /api/v1/bookmarks`
- **Auth**: 需登录
- **Response (`200 OK`)**：
```json
{
  "code": "OK",
  "message": "success",
  "data": [
    {
      "id": 3,
      "bookmarkType": "PLAYBACK_VIEW",
      "portCode": "USLAX",
      "mmsi": 241326000,
      "title": "LA港 7月1日 SEA FALCON 等泊复盘",
      "payload": {
        "start": "2024-07-01T12:00:00Z",
        "end": "2024-07-01T15:00:00Z",
        "bucketSeconds": 300,
        "center": [-118.21, 33.72],
        "zoom": 12.2
      },
      "createdAt": "2026-12-12T05:50:00Z"
    }
  ],
  "timestamp": "2026-12-12T05:50:00Z"
}
```

### 9.2 创建与删除书签
- **创建**: `POST /api/v1/bookmarks`（Body 包含 `bookmarkType`, `portCode`, `mmsi`(选填), `title`, `payload`）→ `201 Created`
- **删除**: `DELETE /api/v1/bookmarks/{id}`（校验归属）→ `200 OK`

---

## 10. 陆路集疏运与海陆联动模块（Phase 2）

### 10.1 获取指定港口陆路集疏运拓扑网络
- **Endpoint**: `GET /api/v1/ports/{portCode}/land/network`
- **Auth**: 公开（命中 Redis 缓存 + Lua 限流）
- **Response (`200 OK`)**：返回 `{ portCode, hinterlandBounds, corridors: FeatureCollection(MultiLineString), hubs: FeatureCollection(Point) }`。

### 10.2 获取指定港口陆路时间窗口分片回放
- **Endpoint**: `GET /api/v1/ports/{portCode}/land/playback`
- **Auth**: 公开（命中 Redis 缓存 + Lua 限流）
- **Query 参数**：`start`（必填 UTC ISO-8601）、`end`（必填，跨度 ≤ 24h）、`bucketSeconds`（`60 | 300 | 600 | 900`，默认 `300`）、`modes`（可选，`HIGHWAY,RAIL`）
- **Response (`200 OK`)**：
  - `corridorSchema`: `["corridorCode", "avgSpeedKph", "volumeVehPerHr", "congestionIndex", "status"]`
  - `hubSchema`: `["hubCode", "queueWaitMin", "throughputTeuPerHr", "utilizationPct", "congestionIndex", "status"]`
  - `frames`: `[{ ts, corridors: [...], hubs: [...] }]`

### 10.3 获取单条走廊或单个场站时序剖面
- `GET /api/v1/land/corridors/{corridorCode}/profile?start=...&end=...`（跨度 ≤ 14 天，最多降采样至 288 点；返回 `corridor`, `summary`, `peakPeriods`, `series`）
- `GET /api/v1/land/hubs/{hubCode}/profile?start=...&end=...`（跨度 ≤ 14 天，最多降采样至 288 点；返回 `hub`, `linkedMaritime`, `summary`, `series`）

### 10.4 海陆联动横向对比与单港滞后相关性分析
- `GET /api/v1/analytics/sea-land/overview?start=YYYY-MM-DD&end=YYYY-MM-DD`：三港海运拥堵指数 vs 陆路走廊拥堵指数、公路/铁路指数、闸口排队时长、铁路分担率与滞后小时数。
- `GET /api/v1/analytics/ports/{portCode}/sea-land?start=YYYY-MM-DD&end=YYYY-MM-DD`：单港每日海陆配对曲线、Pearson 滞后相关性（`lagCorrelation: { bestLagDays, bestCorrelation, lags }`）、公/铁分担占比（`modeSplit`）以及 Top 瓶颈走廊与场站排行（`topCorridors`, `topHubs`）。

---

## 11. 前端 Mock / Real 双模式适配约定

为支持前后端并行开发，前端在 `frontend/src/api/` 中通过环境变量控制数据源：
- `VITE_API_MODE=mock`：使用基于真实 `noaa-la-long-beach-2024-07-01` 样本及三大港仿真数据构建的本地 Mock 适配器，**严格遵循本契约的每一个字段与状态码**（含模拟登录、模拟围栏创建与 SSE 渐进进度）。
- `VITE_API_MODE=real`（默认联调模式）：直接请求 `/api/v1/*`（由 Vite 代理至 `http://127.0.0.1:8080`），无需修改任何页面组件代码即可完成全量联调。
