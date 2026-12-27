"""Check reachable Git data without printing matching secrets. Run from repo root."""
import gzip
import re
import subprocess
import sys
from collections import Counter


def git(*args):
    return subprocess.check_output(["git", *args])


rules = {
    "private key": rb"-----BEGIN (?:[A-Z0-9 ]+ )?PRIVATE KEY-----",
    "provider credential": rb"(?:gh[pousr]_[a-zA-Z0-9]{30,}|github_pat_[\w]{40,}|(?:AKIA|ASIA)[A-Z0-9]{16}|AIza[\w-]{35}|sk-[\w-]{24,}|xox[baprs]-[\w-]{16,})",
    "JWT": rb"eyJ[\w-]{10,}\.eyJ[\w-]{10,}\.[\w-]{15,}",
    "embedded password": rb"://[^/\s:@]+:[^/\s@]+@",
    "local path": rb"(?:/Users/|/Volumes/|[A-Za-z]:\\Users\\)[^\s/]+",
    "literal credential": rb"""(?i)\b(?:api[_-]?key|access[_-]?token|client[_-]?secret|password|secret)\s*[:=]\s*['"][^'"\n]{8,}['"]""",
    "email": rb"(?i)[\w.+-]+@[\w.-]+\.[a-z]{2,}",
}
patterns = {k: re.compile(v) for k, v in rules.items()}
objects = git("rev-list", "--objects", "--all").splitlines()
kinds = subprocess.check_output(["git", "cat-file", "--batch-check=%(objecttype)"],
                                input=b"\n".join(x.split()[0] for x in objects)+b"\n").splitlines()
counts = Counter()
issues = 0
for line, kind in zip(objects, kinds):
    if kind not in (b"commit", b"blob"):
        continue
    oid, _, name = line.partition(b" ")
    counts[kind.decode()] += 1
    data = git("cat-file", kind, oid)
    if data.startswith(b"\x1f\x8b"):
        data = gzip.decompress(data)
        counts["gzip"] += 1
        print("SQL tables", sorted(set(re.findall(rb"(?im)^INSERT INTO (\w+)", data))))
    for label, pattern in patterns.items():
        subject = data
        if name == b"scripts/audit_release.py" and label == "local path":
            subject = data.replace(rules[label], b"")
        matches = set(pattern.findall(subject))
        matches = {m for m in matches if not m.endswith((b"@localhost.invalid", b"@example.com"))}
        # Explicit demo examples reviewed in the original snapshots.
        if name in {b"scripts/audit_release.py", b"frontend/src/api/mockAdapter.ts", b"frontend/src/components/auth/AuthModal.vue",
                    b"frontend/src/views/WorkspaceView.vue", b"docs/API_CONTRACT.md"}:
            matches -= {b"analyst@atlastransit.dev", b"ops@atlastransit.dev",
                        b"password: 'Password123!'", b"password = 'Password123!'"}
        if name.endswith(b"/JwtTokenProviderTests.java") or name == b"scripts/audit_release.py":
            matches.discard(b'SECRET = "A-long-local-test-secret-with-at-least-thirty-two-bytes"')
        if matches:
            print(oid[:8].decode(), name.decode(), label, len(matches))
            issues += 1
for path in set(git("log", "--all", "--format=", "--name-only").splitlines()):
    if re.search(rb"(?i)(^|/)(\.env($|\.)|\.npmrc|id_rsa|id_ed25519)|\.(key|pem|p12|pfx|dump|sqlite|jks)$", path) and path not in {b'.env.example', b'frontend/.env.example', b'frontend/.env.development'}:
        print("Review filename", path.decode())
        issues += 1
print(dict(counts), "findings", issues)
sys.exit(bool(issues))
