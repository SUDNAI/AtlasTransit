# 复现与验收

## 1. 最小演示

按 [首页](../README.md) 从仓库根目录启动。默认仅绑定 127.0.0.1，Web、API、PostgreSQL、Redis 端口分别为 28081、28080、55433、16380。首次运行前可参照 [.env.example](../.env.example) 设置 .env 文件，不要共享本地示例凭据。

默认 Compose 项目名为 atlastransit-p0，使用独立命名卷。首次使用前检查同名项目和端口是否已占用。历史开发环境和历史基准中的端口与本副本不同。

| 验收层次 | 方法 | 通过条件 |
| --- | --- | --- |
| 静态样本 | `python3 scripts/verify_demo.py` | SHA-256、迁移序号、7 张表的插入条数和三港点数全部匹配 |
| 服务编排 | `docker compose -p atlastransit-p0 config -q` | 返回 0，仅检查配置 |
| 运行时 | `docker compose -p atlastransit-p0 ps -a` | db、redis、backend、frontend 健康，seed 正常退出 |
| 端到端 API | `python3 scripts/verify_demo.py --live 28081` | 经前端代理返回 3 港、每港 3 帧海陆数据、6 条走廊和 4 个枢纽 |

如果发生 429，请等待一分钟后再运行。页面空白时先检查 API、数据时间范围和网络底图。端口占用时调整 .env，live 参数同步采用新 Web 端口。完整种子依赖 V1–V6；压缩包内旧注释只提到 V1–V3，文件按原样保留。七日导出仅含海侧表。

## 2. 无业务服务的构建测试

在仓库根目录运行，首次安装依赖需要网络。推荐 JDK 21 或 25、Node 24、Python 3.11–3.13。前端使用 package-lock，Java 通过 Maven Wrapper 构建。下列 Java 白名单只执行无需真实数据库和 Redis 的测试。

```sh
python3 -m venv .venv
.venv/bin/python -m pip install -r requirements.txt
.venv/bin/python -B -m unittest discover -s scripts/etl
(cd frontend && npm ci && VITE_API_MODE=real npm run build)
(cd backend && ./mvnw -Dtest=AisSnapshotServiceTests,CongestionIndexTests,PortCallStateMachineTests,JwtTokenProviderTests,QueryValidationTests,DiagnosticsMathTests,DownloadProgressServiceTests,LandTrafficMathTests,CacheServiceFallbackTests package)
```

全量 Java 集成测试含数据库写入、迁移和缓存操作。仅在单独准备好测试库、Redis、测试数据并显式配置 DB_URL、DB_USERNAME、DB_PASSWORD、REDIS_HOST、REDIS_PORT 后执行。开发服务从 backend 目录运行 `./mvnw spring-boot:run`，使用独立本机服务时默认数据库名为 atlas_transit。

## 3. 可选数据准备

Compose 体验无需以下操作。Python 下载器和从 backend 目录启动的 Java 进度查询默认使用仓库同级的 atlas-transit-data。环境变量 AEROMARINE_DOWNLOAD_ROOT 指向其绝对路径，目录下为 raw/noaa/csv2024 和 raw/noaa/legacy-2024。下载器也接受 --output，入库脚本接受 --data-root 指向 raw/noaa。下载和入库会产生大量磁盘写入，先检查空间与目标库。

已有完整源库时，用 DB_DSN 指定只读账户并在仓库根目录运行以下命令。不要把连接信息写入版本库。例子只生成候选文件，不会自动替换内置样本。

```sh
.venv/bin/python scripts/etl/export_seed_sql.py \
  --window-start 2024-07-01T12:00:00+00:00 \
  --daily-start 2024-06-01 --daily-end 2024-08-31 \
  --output exports/seed_92d.sql.gz
```

导出采用只读一致性快照，要求每港的海、陆日指标各 92 行，任一序列缺失则中止。候选文件应分别包含 276 条港口和 276 条陆侧日指标。轨迹、停靠细节和陆侧高频序列依然只覆盖抽样窗口，不能据此验证完整季度的事件诊断。省略两个 daily 参数可按轨迹窗口导出。请在支持硬链接的本地文件系统中生成候选文件，已有文件不会被替换。替换样本前需另行核对数据来源、行数、校验值和运行效果。

单独导出七日海侧数据时使用 `.venv/bin/python scripts/etl/export_demo_subset.py --output exports/demo_subset.sql.gz`。核对同名 manifest 中的日期、行数和 SHA-256。仅向已应用所需迁移的空白独立库导入，避免与现有 Seed 合并。

## 4. 实验记录

[性能报告](BENCHMARK.md) 对应早期版本、当时的机器及数据库。不要用本次样本的局部检查代替全量性能实验。测试期间只应使用专用 Redis，避免清理业务缓存。

## 5. 2026-12-27 运行验收记录

[终端输出节选](evidence/docker-2026-12-27.txt) 来自本地源码快照 `a7cba5a`。当时 Docker Hub 请求超时，改用本机已缓存的运行镜像，挂载从该快照重新构建的 Spring Boot JAR、前端 dist 和 Nginx 配置。23.2 秒从 Compose 启动算到服务就绪，不包括依赖下载、源码编译和随后的 API 核查。

[验收脚本](../scripts/accept_docker.py) 针对 macOS Docker Desktop 的 desktop-linux 本机上下文。默认命令为 `bash scripts/accept_docker.sh`。每次分配独立 Compose 项目，核查容器健康、Redis PING、迁移、表行数、首页和三港请求，结束后停止本次容器，保留数据卷和镜像。日志保存在受 Git 忽略的 exports 目录。日常体验使用首页的 Compose 命令即可。

使用 `--offline` 需要已有匹配的镜像，并在 `exports/runtime-<当前 Git 短哈希>/` 下准备当前源码构建的 app.jar 和 dist 目录。该模式验证容器运行和接口，不验证远程镜像拉取或 Dockerfile 构建。普通克隆不会包含预构建产物。
