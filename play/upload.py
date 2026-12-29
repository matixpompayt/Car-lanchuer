"""Wysyła paczkę .aab do Google Play (Android Publisher API v3).
Użycie: upload.py <pakiet> <plik.aab> <internal|alpha|production> <wersja>; konto usługi w zmiennej PLAY_SERVICE_ACCOUNT."""
import json, os, pathlib, sys

from google.auth.transport.requests import AuthorizedSession
from google.oauth2 import service_account

pkg, aab, track, ver = sys.argv[1:5]
raw = os.environ.get("PLAY_SERVICE_ACCOUNT", "")
if not raw:
    sys.exit("::error::Brak sekretu PLAY_SERVICE_ACCOUNT")
cred = service_account.Credentials.from_service_account_info(json.loads(raw), scopes=["https://www.googleapis.com/auth/androidpublisher"])
http = AuthorizedSession(cred)
API = f"https://androidpublisher.googleapis.com/androidpublisher/v3/applications/{pkg}/edits"
UP = f"https://androidpublisher.googleapis.com/upload/androidpublisher/v3/applications/{pkg}/edits"


def ok(r):
    if not r.ok:
        sys.exit(f"::error::Google Play {r.status_code}: {r.text[:600]}")
    return r.json() if r.content else {}


notes = []
for lang, name in (("pl-PL", f"release/play-{ver}.txt"), ("en-US", f"release/play-{ver}.en.txt")):
    p = pathlib.Path(name)
    if p.exists():
        text = p.read_text(encoding="utf8").strip()
        if len(text) > 500:
            sys.exit(f"::error::{name}: {len(text)} znaków, Play przyjmuje 500")
        notes.append({"language": lang, "text": text})

edit = ok(http.post(API, json={}))["id"]
with open(aab, "rb") as f:
    code = ok(http.post(f"{UP}/{edit}/bundles?uploadType=media", data=f, headers={"Content-Type": "application/octet-stream"}, timeout=900))["versionCode"]
ok(http.put(f"{API}/{edit}/tracks/{track}", json={"track": track, "releases": [
    {"name": f"{ver} ({code})", "versionCodes": [str(code)], "status": "completed", "releaseNotes": notes}]}))
ok(http.post(f"{API}/{edit}:commit"))
print(f"Wysłano {ver} ({code}) na ścieżkę {track}")
