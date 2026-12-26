# NOAA/USCG 历史 AIS · San Pedro Bay

本目录保存从 NOAA Office for Coastal Management 托管的 U.S. Coast Guard Nationwide AIS 2024 GeoParquet 中裁剪出的真实历史样本：

- 区域：美国加州 San Pedro Bay，洛杉矶港 / 长滩港附近
- 时间：2024-07-01 12:00:00–15:00:00 UTC
- 范围：`-118.25, 33.70` 到 `-118.15, 33.75`（WGS 84 / EPSG:4326）
- 原始采样：约 1 分钟粒度
- 本地样本：1,941 个点、53 个 MMSI、47 条多点船舶轨迹；另有 6 个 MMSI 只有一个观测点
- 授权：CC0 1.0 Universal

文件说明：

- `raw-points.csv`：从原始 Parquet 按时间和空间范围裁剪的字段快照；保留原始测点属性并补出经纬度。
- `snapshot.geojson`：前端 `OfflineGeoJsonAisProvider` 可直接读取的快照；每个 MMSI 的最后一点为 Point，窗口内历史点为 LineString。
- `manifest.json`：源地址、引用、时间、范围、数量和限制。

这是历史回放数据，不是实时 AIS，不是航行安全数据，也不代表香港、澳门或公司当前船舶。地图动画只能表示历史点之间的回放，不应解释为当前态势。

来源：

- NOAA AccessAIS：https://coast.noaa.gov/accessais/
- NOAA AIS 数据仓库：https://github.com/ocm-marinecadastre/ais-vessel-traffic
- 原始文件：https://ocmgeodatastor1.blob.core.windows.net/marinecadastre/ais2024/ais-2024-07-01.parquet
