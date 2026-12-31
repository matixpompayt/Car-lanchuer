"""Składa komplet paczek: świeżo zbudowane z „nowe/”, reszta z wydania. Wynik: zestaw/*.apk i zestaw/wersje.json."""
import hashlib, json, pathlib, shutil, subprocess
plan = json.load(open("plan.json")); out = pathlib.Path("zestaw"); out.mkdir(exist_ok=True)
for k, chans in plan.items():
    for ch, e in chans.items():
        for abi in ("arm64-v8a", "x86_64"):
            if abi in e["pliki"]:
                f = e["pliki"][abi]
                subprocess.run(["gh", "release", "download", "emulator-aplikacje", "--repo", "matixpompayt/Car-lanchuer", "--pattern", f["plik"], "--dir", str(out)], check=True)
            else:
                f = {"plik": f"{k}-{ch}-{e['wersja']}-{e['kod']}-{abi}.apk"}
                shutil.copy(f"nowe/app-{k}-{ch}-{abi}/app-release.apk", out / f["plik"])
            b = (out / f["plik"]).read_bytes()
            sha = hashlib.sha256(b).hexdigest()
            assert f.get("sha256", sha) == sha, f["plik"]
            e["pliki"][abi] = {"plik": f["plik"], "rozmiar": len(b), "sha256": sha}
json.dump(plan, open(out / "wersje.json", "w"), indent=1, ensure_ascii=False)
