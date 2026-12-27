# Security and demo scope

AtlasTransit is intended for historical analysis on a local workstation. Keep the Compose ports bound to loopback. The example database password, development JWT fallback and mock login are public demo values. Never reuse them on a shared host. Supply unique ATLAS_DB_PASSWORD and ATLAS_JWT_SECRET values before initializing a new volume. Changing an environment variable does not rotate an existing database password.

Keep .env, exports, logs, original archives and credentials outside Git. Run `python3 scripts/audit_release.py` from the repository root to scan reachable commits and file contents, including the compressed seed. This pattern check cannot certify that all sensitive content is absent. Review screenshots and new data manually.

Report security concerns privately to the repository owner. Do not paste credentials, personal information or private logs into public issues.
