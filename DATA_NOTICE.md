# 数据来源与可解释范围

| 图层或文件 | 生成方式 | 注意事项 |
| --- | --- | --- |
| 三港 AIS 回放 | NOAA/USCG 2024 年历史 AIS 经 [ETL](scripts/etl/ingest_noaa_ais.py) 筛选、按时间抽样 | 每港 17,500 个位置，UTC 2024-07-01 12:00 至次日 00:00，右端不含。轨迹插值不是额外观测 |
| 停靠与日指标 | 靠港状态机推断，日指标由源库汇总 | 827 条停靠事件与窗口相交，起止时间可能跨窗。日指标不能从抽样点精确反推 |
| 独立洛杉矶样本 | [San Pedro Bay 说明](data/noaa-la-long-beach-2024-07-01/DATA_NOTICE.md) 和 [来源清单](data/noaa-la-long-beach-2024-07-01/manifest.json) | 1,941 个点，仅用于独立样本功能，不计入三港 Seed |
| 陆侧网络 | [路网说明](data/land-network/DATA_NOTICE.md)，12 条 OSM 走廊和 6 条人工整理线路 | © OpenStreetMap contributors，见 [ODbL](https://www.openstreetmap.org/copyright)。外部底图遵循各提供方的使用条款 |
| 陆侧时序 | [校准脚本](scripts/etl/ingest_land_traffic.py) 依据海侧输入及预设时滞生成 CALIBRATED 指标 | 2,592 条走廊记录、1,728 条枢纽记录。EXTERNAL_CSV 是可选导入方式。情景推演不能当作实测交通或已验证的因果效应 |

NOAA 下载工具分别记录 [上半年 CSV/Zstandard](scripts/download_noaa_csv_zst_2024.py)、[下半年 ZIP](scripts/download_noaa_legacy_2024.py) 和 [GeoParquet](scripts/download_noaa_ais_2024.py) 的来源与参数。原始大文件不随仓库分发。独立样本的授权说明仅适用于对应文件。

## 发布范围与署名

- AIS 来源引用为 Martin, Daniel R., Jesse Brass, Matthew Dornback, and Jeremy Fontenault. 2025. Nationwide Automatic Identification System 2024. NOAA Office for Coastal Management. [NOAA 项目](https://github.com/ocm-marinecadastre/ais-vessel-traffic) 标注 [CC0 1.0](https://creativecommons.org/publicdomain/zero/1.0/)。[2024 数据目录](https://www.fisheries.noaa.gov/inport/item/73064) 列出海岸与海洋规划用途。此处用于港口规划分析演示，保留历史 MMSI、部分船名、呼号和坐标，不用于实时跟踪、人员识别或航行决策。三港抽样库缺少逐文件原始归档校验链，不能由独立样本的 manifest 推断全部来源。
- 路网中的 OSM 派生数据按 [ODbL 1.0](https://opendatacommons.org/licenses/odbl/1-0/) 提供，© OpenStreetMap contributors。可直接取得[机器可读路网](data/land-network/network.geojson)和[处理脚本](scripts/etl/fetch_osm_land_network.py)。相同署名与许可适用于 V6 SQL 和前端模拟数据中的对应路网。人工补线以 CURATED_FALLBACK 区分，来源依据见脚本内坐标，未独立核验第三方权属。
- Esri 瓦片仅在运行时引用，仓库未打包底图。公开提供在线地图前需另行确认服务许可与各图层署名。第三方依赖保留各自许可。以上数据声明不授予项目源代码的额外使用权。
