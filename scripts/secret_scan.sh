#!/usr/bin/env bash
# Secret scan: fails if any local secret value, private key, secret file, or LAN IP appears in the repo.
#
#   bash scripts/secret_scan.sh --staged   # what is about to be committed (pre-commit hook)
#   bash scripts/secret_scan.sh --tree     # tracked + untracked files (ignored files skipped)
#   bash scripts/secret_scan.sh --history  # every file in every commit (run before the first push)
#
# Values come from the local secrets file ($FIRETV_IPTV_SECRETS, default
# ~/.config/firetv-iptv/secrets.env), parsed in Python without shell sourcing or temp files.
# Prints only variable NAMES and file PATHS, never values or matching lines.
set -euo pipefail

MODE="${1:---staged}"
FILE="${FIRETV_IPTV_SECRETS:-$HOME/.config/firetv-iptv/secrets.env}"
cd "$(git rev-parse --show-toplevel)"

case "$MODE" in
  --staged|--tree|--history) ;;
  *) echo "usage: $0 [--staged|--tree|--history]" >&2; exit 64 ;;
esac

python3 -I - "$MODE" "$FILE" <<'PY'
import os
import re
import shlex
import stat
import subprocess
import sys

mode, secrets_path = sys.argv[1], sys.argv[2]
failed = False

def git_bytes(args):
    res = subprocess.run(["git"] + args, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
    if res.returncode != 0:
        sys.stderr.write(f"secret-scan: git {' '.join(args)} failed (exit {res.returncode})\n")
        sys.exit(2)
    return res.stdout

def git_grep(args, stdin_bytes=None):
    res = subprocess.run(["git", "grep"] + args, input=stdin_bytes, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
    if res.returncode == 0:
        return [line for line in res.stdout.decode("utf-8", "replace").splitlines() if line]
    if res.returncode == 1:
        return []
    sys.stderr.write(f"secret-scan: git grep failed (exit {res.returncode})\n")
    sys.exit(2)

# Check forbidden tracked/staged filenames even when secrets.env is absent (e.g. CI).
FORBIDDEN_FILE_RE = re.compile(
    r"(^|/)(release\.properties|secrets\.env|dev-config[^/]*\.json)$|\.(jks|keystore|p12|pfx|pem|key|pk8|bks|cindercast)$",
    re.IGNORECASE,
)
if mode == "--staged":
    file_list = git_bytes(["diff", "--cached", "--name-only", "--diff-filter=ACMR"]).decode("utf-8", "replace").splitlines()
    grep_base = ["--cached", "-l"]
    rev_chunks = [[]]
elif mode == "--tree":
    file_list = (
        git_bytes(["ls-files"]).decode("utf-8", "replace").splitlines()
        + git_bytes(["ls-files", "--others", "--exclude-standard"]).decode("utf-8", "replace").splitlines()
    )
    grep_base = ["--untracked", "-l"]
    rev_chunks = [[]]
else:
    file_list = []
    revs = git_bytes(["rev-list", "--all"]).decode("utf-8", "replace").splitlines()
    grep_base = ["-l"]
    rev_chunks = [revs[i:i + 100] for i in range(0, len(revs), 100)] or [[]]

bad_files = sorted({f for f in file_list if FORBIDDEN_FILE_RE.search(f)})
if bad_files:
    print("secret-scan: forbidden secret/signing file(s) present:")
    for f in bad_files:
        print(f"  {f}")
    failed = True

def run_pattern_chunks(flags, pattern_args, stdin_bytes=None):
    hits = set()
    for chunk in rev_chunks:
        hits.update(git_grep(grep_base + flags + pattern_args + chunk, stdin_bytes=stdin_bytes))
    return sorted(hits)

# Load local secret values safely without shell sourcing or temp files.
if os.path.isfile(secrets_path):
    st = os.stat(secrets_path)
    mode_bits = stat.S_IMODE(st.st_mode)
    if (mode_bits & 0o077) != 0:
        print(f"secret-scan: WARNING secrets file mode is {oct(mode_bits)}; recommend chmod 600")
    entries = []
    with open(secrets_path, "r", encoding="utf-8") as fh:
        for raw_line in fh:
            line = raw_line.strip()
            if not line or line.startswith("#") or "=" not in line:
                continue
            if line.startswith("export "):
                line = line[len("export "):].strip()
            k, v = line.split("=", 1)
            k = k.strip()
            if not re.match(r"^[A-Za-z_][A-Za-z0-9_]*$", k):
                continue
            try:
                parsed = shlex.split(v)
                val = parsed[0] if parsed else ""
            except ValueError:
                val = v.strip().strip("'\"")
            if len(val) >= 4:
                entries.append((k, val))
    for name, value in entries:
        spellings = [value]
        if value.lower().startswith(("http://", "https://")):
            rest = value.split("://", 1)[1].split("/", 1)[0]
            if "@" in rest:
                rest = rest.rsplit("@", 1)[1]
            spellings.append(rest)
            spellings.append(rest.split(":", 1)[0])
        if re.match(r"^([0-9A-Fa-f]{2}[:-]){5}[0-9A-Fa-f]{2}$", value):
            compact = re.sub(r"[:-]", "", value)
            colon = re.sub(r"-", ":", value)
            dash = re.sub(r":", "-", value)
            enc = re.sub(r"[:-]", "%3A", value)
            spellings.extend([compact, colon, dash, enc])
        unique = [s for s in dict.fromkeys(spellings) if len(s) >= 4]
        stdin_data = ("\n".join(unique) + "\n").encode("utf-8")
        hits = run_pattern_chunks(["-i", "-F", "-f", "-"], [], stdin_bytes=stdin_data)
        if hits:
            print(f"secret-scan: value of {name} found in:")
            for h in hits:
                print(f"  {h}")
            failed = True
else:
    print("secret-scan: no secrets file at the configured path; value scan skipped (baseline checks still active)")

# Baseline checks (always active, including CI).
lan_hits = run_pattern_chunks(["-E", "-e"], [r"192\.168\.[0-9]{1,3}\.[0-9]{1,3}"])
if lan_hits:
    print("secret-scan: LAN IP address (192.168.x.x) found in:")
    for h in lan_hits:
        print(f"  {h}")
    failed = True

pem_hits = run_pattern_chunks(["-E", "-e"], [r"-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----"])
if pem_hits:
    print("secret-scan: private key header found in:")
    for h in pem_hits:
        print(f"  {h}")
    failed = True

if failed:
    print("secret-scan: FAILED. Remove the values above (use placeholders) before committing.")
    sys.exit(1)
print(f"secret-scan: OK ({mode})")
PY
