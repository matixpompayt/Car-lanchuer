"""Co trzeba zbudować: najnowsza oficjalna i beta CAR OS i Connect, o ile nie ma ich już w wydaniu „emulator-aplikacje”."""
import json, os, re, subprocess
def gh(*a): return subprocess.run(["gh", *a], capture_output=True, text=True)
def rel(repo): return json.loads(gh("api", f"repos/{repo}/releases?per_page=100").stdout)
REPOS = {"car": "matixpompayt/Car-lanchuer", "phone": "matixpompayt/Caros-connect"}
bridge = subprocess.run("git ls-files -s bridge tools/patch.py | git hash-object --stdin", shell=True, capture_output=True, text=True).stdout.strip()[:12]
r = gh("release", "download", "emulator-aplikacje", "--repo", REPOS["car"], "--pattern", "wersje.json", "--output", "-")
now = json.loads(r.stdout) if r.returncode == 0 and r.stdout.strip() else {}
want, matrix = {}, []
for k, repo in REPOS.items():
    tags = [(int(m[2]), m[0], m[1], x["prerelease"]) for x in rel(repo) if not x["draft"] and (m := re.match(r"^v(.+)-b(\d+)$", x["tag_name"]))]
    for ch in ("stable", "beta"):
        t = max((t for t in tags if ("-beta." in t[2]) == (ch == "beta") and t[3] == (ch == "beta")), default=None)
        if not t: continue
        old = now.get(k, {}).get(ch)
        keep = bool(old and old["tag"] == t[1] and old["mostek"] == bridge and len(old["pliki"]) == 2)
        want.setdefault(k, {})[ch] = old if keep else {"wersja": t[2], "tag": t[1], "mostek": bridge, "kod": 1_000_000 + int(os.environ["EMU_RUN"]), "pliki": {}}
        if not keep:
            for abi in ("arm64-v8a", "x86_64"): matrix.append({"co": k, "kanal": ch, "tag": t[1], "abi": abi, "repo": repo})
json.dump(want, open("plan.json", "w"), indent=1, ensure_ascii=False)
print(json.dumps(want, indent=1, ensure_ascii=False))
with open(os.environ.get("GITHUB_OUTPUT", "/dev/stdout"), "a") as f: f.write(f"matrix={json.dumps(matrix)}\nzmiany={'tak' if matrix else 'nie'}\n")
