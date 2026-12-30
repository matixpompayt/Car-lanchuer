"""Dokłada mostek emulatora do świeżo pobranego kodu CAR OS / CAR OS Connect. Repozytoria aplikacji się nie zmieniają."""
import re, shutil, sys
from pathlib import Path

kind, repo = sys.argv[1], Path(sys.argv[2])
here = Path(__file__).resolve().parent.parent

def sub(path, pairs):
    p = repo / path
    s = p.read_text()
    for a, b, *n in pairs:
        k = s.count(a)
        if k == 0 or (n and k != n[0]):
            sys.exit(f"::error::{path}: nie pasuje ({k}×): {a[:80]}")
        s = s.replace(a, b)
    p.write_text(s)

pkg = {"car": "pl.mati.carlauncher", "phone": "pl.mati.carosconnect"}[kind]
src = f"app/src/main/java/{pkg.replace('.', '/')}"
dst = repo / "app/src/main/java/pl/mati/emu"
dst.mkdir(parents=True, exist_ok=True)
for f in [*(here / "bridge/shared").glob("*.kt"), *(here / f"bridge/{kind}").glob("*.kt")]:
    shutil.copy(f, dst / f.name)

sub("app/build.gradle.kts", [
    (f'else "{pkg}"', f'else "{pkg}.emu"', 1),
    ("versionCode = (if (play) 200_000 else 100_000) + buildNumber", 'versionCode = 900_000 + System.getenv("EMU_RUN").toInt()', 1),
    ('listOf("arm64-v8a", "armeabi-v7a")', 'listOf(System.getenv("EMU_ABI"))', 1),
    # na komputerze mapa przez Vulkan: sterownik OpenGL emulatora wysypuje się przy rysowaniu mapy
    ('(if (emu) "org.maplibre.gl:android-sdk-vulkan:" else "org.maplibre.gl:android-sdk:") + if (play) project.property("maplibrePlay") else "11.5.2"',
     'if (System.getenv("EMU_ABI") == "x86_64") "org.maplibre.gl:android-sdk-vulkan:" + project.property("maplibrePlay") else "org.maplibre.gl:android-sdk:11.5.2"', 1),
])

parts = """
        <activity
            android:name="pl.mati.emu.StartActivity"
            android:excludeFromRecents="true"
            android:exported="true"
            android:taskAffinity=""
            android:theme="@android:style/Theme.Translucent.NoTitleBar" />
        <service android:name="pl.mati.emu.BridgeService" android:exported="true" />
        <provider
            android:name="pl.mati.emu.EmuInit"
            android:authorities="${applicationId}.emuinit"
            android:exported="false"
            android:initOrder="1000" />
    </application>"""
m = repo / "app/src/main/AndroidManifest.xml"
s = m.read_text()
if s.count("</application>") != 1: sys.exit("::error::manifest")
s = s.replace("    </application>", parts)
# bez ikony na ekranie głównym i bez pytania o domyślny ekran główny
s = s.replace("android.intent.category.LAUNCHER\" />\n            </intent-filter>", "android.intent.category.INFO\" />\n            </intent-filter>", 1)
s = re.sub(r'\s*<intent-filter>\s*<action android:name="android.intent.action.MAIN" />\s*<category android:name="android.intent.category.HOME" />.*?</intent-filter>', "", s, flags=re.S)
s = s.replace('android:resizeableActivity="false"', 'android:resizeableActivity="true"')
if "category.INFO" not in s or "category.HOME" in s: sys.exit("::error::manifest: filtry")
m.write_text(s)

if kind == "car":
    sub(f"{src}/data/ObdManager.kt", [
        ("private var socket: BluetoothSocket? = null", "private var socket: java.io.Closeable? = null", 1),
        ("                val s = connect(mac)\n                socket = s\n                val io = ElmIo(s.inputStream, s.outputStream)",
         "                val io = if (mac.startsWith(\"tcp:\")) {\n"
         "                    val p = mac.removePrefix(\"tcp:\").split(':')\n"
         "                    val s = java.net.Socket(); socket = s\n"
         "                    s.connect(java.net.InetSocketAddress(p[0], p[1].toInt()), 4000)\n"
         "                    ElmIo(s.getInputStream(), s.getOutputStream())\n"
         "                } else {\n"
         "                    val s = connect(mac); socket = s\n"
         "                    ElmIo(s.inputStream, s.outputStream)\n"
         "                }", 1),
    ])
    sub(f"{src}/data/LocationRepository.kt", [
        ("lm.requestLocationUpdates(p, ", "pl.mati.emu.Sim.req(lm, p, ", 2),
        ("lm.removeUpdates(this)", "pl.mati.emu.Sim.stop(lm, this)", 1),
        ("lm.getLastKnownLocation(p)?.let", "pl.mati.emu.Sim.fix()?.let", 1),
    ])
else:
    sub(f"{src}/Locator.kt", [
        ("    fun lastKnown(ctx: Context): Location? {\n", "    fun lastKnown(ctx: Context): Location? {\n        if (ctx.packageName.endsWith(\".emu\")) return pl.mati.emu.Sim.fix()\n", 1),
        ("    fun freshFix(ctx: Context, timeoutS: Long = 25): Location? {\n", "    fun freshFix(ctx: Context, timeoutS: Long = 25): Location? {\n        if (ctx.packageName.endsWith(\".emu\")) return pl.mati.emu.Sim.fix()\n", 1),
    ])
    sub(f"{src}/DriveService.kt", [
        ("if (m.isProviderEnabled(p)) m.requestLocationUpdates(p, ", "pl.mati.emu.Sim.req(m, p, ", 1),
        ("lm?.removeUpdates(this)", "pl.mati.emu.Sim.stop(lm, this)", 1),
        ("    private fun carConnected(): Boolean? {\n", "    private fun carConnected(): Boolean? {\n        if (packageName.endsWith(\".emu\")) return pl.mati.emu.Sim.bt\n", 1),
    ])
    sub(f"{src}/Ui.kt", [
        ("lm?.requestLocationUpdates(", "pl.mati.emu.Sim.req(lm, ", 2),
        ("lm?.removeUpdates(l)", "pl.mati.emu.Sim.stop(lm, l)", 1),
    ])
left = [str(p) for p in (repo / src).rglob("*.kt") if re.search(r"\.requestLocationUpdates\(", p.read_text())]
if left: print("::warning::prawdziwy GPS nadal używany w: " + ", ".join(left))
print("ok", kind)
