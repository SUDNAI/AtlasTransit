"""Local Docker Desktop acceptance. Run from a terminal with Docker access."""
import argparse
import json
import os
from pathlib import Path
import secrets
import socket
import subprocess
import sys
import time
from urllib.request import build_opener, ProxyHandler

import verify_demo as demo

ROOT = demo.ROOT
PROJECT = "atlastransit-p0-check-" + secrets.token_hex(5)
ENV = dict(os.environ, ATLAS_WEB_PORT="28081", ATLAS_API_PORT="28080",
           ATLAS_DB_PORT="55433", ATLAS_REDIS_PORT="16380",
           ATLAS_DB_PASSWORD=secrets.token_hex(24), ATLAS_JWT_SECRET=secrets.token_hex(40))
DOCKER = ["docker", "--context", "desktop-linux"]
COMPOSE = DOCKER + ["compose", "--env-file", os.devnull, "-f", "docker-compose.yml", "-p", PROJECT]


def run(*command, show=False):
    result = subprocess.run(command, cwd=ROOT, env=ENV, check=True, text=True,
                            stdout=None if show else subprocess.PIPE)
    return (result.stdout or "").strip()


def check_stack():
    for service in ("db", "redis", "backend", "frontend", "seed"):
        cid = run(*COMPOSE, "ps", "-aq", service)
        state = run(*DOCKER, "inspect", "--format",
                    "{{.State.Status}} {{.State.ExitCode}} {{if .State.Health}}{{.State.Health.Status}}{{end}}", cid)
        print(service, state)
        demo.require(state == ("exited 0" if service == "seed" else "running 0 healthy"), service)
    demo.require(run(*COMPOSE, "exec", "-T", "redis", "redis-cli", "ping") == "PONG", "Redis")
    sql = ["SELECT count(*) FROM " + table for table in demo.EXPECTED]
    sql.append("SELECT count(*) FROM flyway_schema_history WHERE success AND version IN ('1','2','3','4','5','6')")
    values = run(*COMPOSE, "exec", "-T", "db", "psql", "-XAtq", "-v", "ON_ERROR_STOP=1",
                 "-U", "atlas", "-d", "atlas_transit", "-c", ";".join(sql))
    counts = list(map(int, values.splitlines()))
    demo.require(counts == [*demo.EXPECTED.values(), 6], f"Database mismatch: {counts}")
    print("OK  Flyway and database", dict(zip(demo.EXPECTED, counts)))
    http = build_opener(ProxyHandler({}), demo.NoRedirect())
    with http.open("http://127.0.0.1:28080/actuator/health", timeout=10) as res:
        demo.require(json.load(res)["status"] == "UP", "Spring Boot")
    with http.open("http://127.0.0.1:28081/", timeout=10) as res:
        demo.require(b'id="app"' in res.read(), "Nginx frontend")
    demo.live(28081)


def offline_runtime(revision, browser):
    folder = ROOT / "exports" / ("runtime-" + revision)
    dist = folder / "dist"
    if browser:
        # Exercise the current UI without modifying the archived runtime bundle.
        dist = ROOT / "exports" / PROJECT / "dist"
        ENV["VITE_API_MODE"] = "real"
        run("npm", "--prefix", "frontend", "run", "build", "--", "--outDir", str(dist), show=True)
    for path in (folder / "app.jar", dist / "index.html"):
        demo.require(path.is_file(), f"Missing prebuilt asset: {path}")
    images = set(run(*DOCKER, "image", "ls", "--format", "{{.Repository}}:{{.Tag}}").splitlines())
    for image in ("postgis/postgis:16-3.4", "redis:7-alpine"):
        demo.require(image in images, f"Missing local image: {image}")
    services = {}
    for name, candidates, command, mounts in [
        ("backend", ["atlastransit-seed-backend:latest", "eclipse-temurin:21-jre-alpine",
                     "maven:3.9-eclipse-temurin-21-alpine"], ["java", "-jar", "/app/app.jar"],
         [f"{folder}/app.jar:/app/app.jar:ro"]),
        ("frontend", ["atlastransit-seed-frontend:latest", "nginx:alpine"],
         ["nginx", "-g", "daemon off;"],
         [f"{dist}:/usr/share/nginx/html:ro", "./frontend/nginx.conf:/etc/nginx/conf.d/default.conf:ro"]),
    ]:
        image = next((ref for ref in candidates if ref in images), None)
        demo.require(image, f"Missing {name} runtime; expected one of {candidates}")
        print("Local runtime", name, image)
        services[name] = dict(image=image, entrypoint=command, command=[], volumes=mounts)
    override = folder / (PROJECT + ".json")
    override.write_text(json.dumps({"services": services}))
    COMPOSE.extend(["-f", str(override)])


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--offline", action="store_true", help="Use prebuilt P0 assets and cached runtime images")
    parser.add_argument("--browser", action="store_true", help="Also run the local Chromium smoke test")
    args = parser.parse_args()
    if args.browser:
        COMPOSE.extend(["-f", "docker-compose.e2e.yml"])
    revision = run("git", "rev-parse", "--short", "HEAD")
    print(PROJECT, revision)
    demo.offline()
    run(*COMPOSE, "config", "-q")
    endpoint = run("docker", "context", "inspect", "desktop-linux", "--format", "{{.Endpoints.docker.Host}}")
    demo.require(endpoint.startswith("unix://"), "Local Docker Desktop required")
    print("Docker", run(*DOCKER, "info", "--format", "{{.ServerVersion}}"))
    if args.offline:
        offline_runtime(revision, args.browser)
        run(*COMPOSE, "config", "-q")
    for kind in ("container", "network", "volume"):
        flags = ["-a"] if kind == "container" else []
        demo.require(not run(*DOCKER, kind, "ls", *flags, "-q", "--filter",
                             "label=com.docker.compose.project=" + PROJECT), "Project collision")
    for port in (28081, 28080, 55433, 16380):
        with socket.socket() as sock:
            sock.bind(("127.0.0.1", port))
    start = time.monotonic()
    try:
        build = ["--no-build", "--pull", "never"] if args.offline else ["--build"]
        run(*COMPOSE, "up", "-d", *build, "--wait", "--wait-timeout", "300", show=True)
        print("Started in %.1fs" % (time.monotonic() - start))
        check_stack()
        if args.browser:
            run("npm", "--prefix", "frontend", "run", "test:e2e", show=True)
    except Exception:
        run(*COMPOSE, "ps", "-a", show=True)
        run(*COMPOSE, "logs", "--tail=25", "seed", "backend", show=True)
        raise
    finally:
        # Only stop containers belonging to this unique test. Keep volumes and images.
        run(*COMPOSE, "stop", show=True)
    print("PASS", PROJECT)


if __name__ == "__main__":
    try:
        main()
    except Exception as exc:
        sys.exit(f"FAIL  {exc}")
