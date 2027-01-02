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
    (f'else "{pkg}"', f'else "{pkg}" + System.getenv("EMU_SUFFIX")', 1),
    ("versionCode = (if (play) 200_000 else 100_000) + buildNumber", 'versionCode = 1_000_000 + System.getenv("EMU_RUN").toInt()', 1),
    ('listOf("arm64-v8a", "armeabi-v7a")', 'listOf(System.getenv("EMU_ABI"))', 1),
])

# na komputerze mapa przez Vulkan: sterownik OpenGL emulatora wysypuje się przy rysowaniu mapy.
# Cała linijka z biblioteką mapy jest podmieniana, więc zmiana jej zapisu w aplikacji niczego nie psuje.
g = repo / "app/build.gradle.kts"
t, n = re.subn(r'(?m)^(\s*)implementation\(.*org\.maplibre\.gl:android-sdk.*$',
    r'\1implementation(if (System.getenv("EMU_ABI") == "x86_64") "org.maplibre.gl:android-sdk-vulkan:11.13.5" else "org.maplibre.gl:android-sdk:11.5.2")', g.read_text())
if n != 1: sys.exit(f"::error::app/build.gradle.kts: biblioteka mapy ({n}×)")
g.write_text(t)

# okna dialogowe Compose na wyświetlaczu emulatora: DialogWrapper dostaje własne show()
g = repo / "app/build.gradle.kts"
t = g.read_text()
g.write_text("""import com.android.build.api.instrumentation.AsmClassVisitorFactory
import com.android.build.api.instrumentation.ClassContext
import com.android.build.api.instrumentation.ClassData
import com.android.build.api.instrumentation.FramesComputationMode
import com.android.build.api.instrumentation.InstrumentationParameters
import com.android.build.api.instrumentation.InstrumentationScope
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.Opcodes

""" + t + """

abstract class EmuDialogs : AsmClassVisitorFactory<InstrumentationParameters.None> {
    override fun isInstrumentable(c: ClassData) = c.className in listOf("androidx.compose.ui.window.DialogWrapper", "androidx.compose.material3.ModalBottomSheetDialogWrapper")
    override fun createClassVisitor(c: ClassContext, next: ClassVisitor): ClassVisitor = object : ClassVisitor(Opcodes.ASM9, next) {
        private var sup = "androidx/activity/ComponentDialog"
        override fun visit(v: Int, a: Int, n: String, s: String?, p: String, i: Array<out String>?) { sup = p; super.visit(v, a, n, s, p, i) }
        override fun visitEnd() {
            val m = super.visitMethod(Opcodes.ACC_PUBLIC, "show", "()V", null, null)
            m.visitCode()
            m.visitVarInsn(Opcodes.ALOAD, 0)
            m.visitMethodInsn(Opcodes.INVOKESTATIC, "pl/mati/emu/Screens", "dialog", "(Landroid/app/Dialog;)V", false)
            m.visitVarInsn(Opcodes.ALOAD, 0)
            m.visitMethodInsn(Opcodes.INVOKESPECIAL, sup, "show", "()V", false)
            m.visitInsn(Opcodes.RETURN)
            m.visitMaxs(1, 1)
            m.visitEnd()
            super.visitEnd()
        }
    }
}

androidComponents {
    onVariants { v ->
        v.instrumentation.transformClassesWith(EmuDialogs::class.java, InstrumentationScope.ALL) {}
        v.instrumentation.setAsmFramesComputationMode(FramesComputationMode.COPY_FRAMES)
    }
}
""")

# MainActivity: rozmiar i okna z wyświetlacza emulatora
ma = repo / src / "MainActivity.kt"
t = ma.read_text()
h = re.search(r"\nclass MainActivity : ComponentActivity\(\)[^{]*\{\n", t)
if not h: sys.exit("::error::MainActivity")
ma.write_text(t[:h.end()] + """    override fun attachBaseContext(b: android.content.Context) = super.attachBaseContext(pl.mati.emu.Screens.wrap(b))
    override fun getSystemService(name: String): Any? = pl.mati.emu.Screens.service(applicationContext ?: this, name) ?: super.getSystemService(name)
""" + t[h.end():])

parts = """
        <activity
            android:name="pl.mati.emu.StartActivity"
            android:configChanges="orientation|screenSize|screenLayout|smallestScreenSize|keyboard|keyboardHidden|navigation|uiMode|density|fontScale|locale"
            android:label="Ekran emulatora"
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

# znalezione emulatorem: zapytanie mapy bez powierzchni wywraca aplikację (MapGate; do przeniesienia do CAR OS i Connect)
ui = f"{src}/ui" if kind == "car" else src
gate = "pl.mati.emu.MapGate"
sub(f"{ui}/{'VectorMap' if kind == 'car' else 'PhoneMaps'}.kt", [("            map = m\n", f"            map = m\n            {gate}.track(m, view)\n", 1)])
for f in ("HouseNumbersOverlay", "MiamiOverlay"):
    sub(f"{ui}/{f}.kt", [("src?.querySourceFeatures(", f"src?.takeIf {{ {gate}.ok(map) }}?.querySourceFeatures(", 1)])
sub(f"{ui}/BuildingRoofs.kt", [("        lastCam[style] = doubleArrayOf(", f"        if (!{gate}.ok(map)) return\n        lastCam[style] = doubleArrayOf(", 1)])
if kind == "car":
    sub(f"{ui}/VectorMap.kt", [("commit: Boolean = true): Pair<LatLng, Float?>? {\n        val m = map ?: return null\n", f"commit: Boolean = true): Pair<LatLng, Float?>? {{\n        val m = map ?: return null\n        if (!{gate}.ok(m)) return null\n", 1)])
else:
    sub(f"{ui}/PhoneMaps.kt", [('val hit = m.queryRenderedFeatures(m.projection.toScreenLocation(ll), "caros-others-layer").firstOrNull()',
        f'val hit = if ({gate}.ok(m)) m.queryRenderedFeatures(m.projection.toScreenLocation(ll), "caros-others-layer").firstOrNull() else null', 1)])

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
        ("    fun lastKnown(ctx: Context): Location? {\n", "    fun lastKnown(ctx: Context): Location? {\n        if (ctx.packageName.contains(\".emu\")) return pl.mati.emu.Sim.fix()\n", 1),
        ("    fun freshFix(ctx: Context, timeoutS: Long = 25): Location? {\n", "    fun freshFix(ctx: Context, timeoutS: Long = 25): Location? {\n        if (ctx.packageName.contains(\".emu\")) return pl.mati.emu.Sim.fix()\n", 1),
    ])
    sub(f"{src}/DriveService.kt", [
        ("if (m.isProviderEnabled(p)) m.requestLocationUpdates(p, ", "pl.mati.emu.Sim.req(m, p, ", 1),
        ("lm?.removeUpdates(this)", "pl.mati.emu.Sim.stop(lm, this)", 1),
        ("    private fun carConnected(): Boolean? {\n", "    private fun carConnected(): Boolean? {\n        if (packageName.contains(\".emu\")) return pl.mati.emu.Sim.bt\n", 1),
    ])
    sub(f"{src}/Ui.kt", [
        ("lm?.requestLocationUpdates(", "pl.mati.emu.Sim.req(lm, ", 2),
        ("lm?.removeUpdates(l)", "pl.mati.emu.Sim.stop(lm, l)", 1),
    ])
# dymki na prawdziwym ekranie: na prywatnym wyświetlaczu wywracają interfejs systemu
for f in (repo / "app/src").rglob("*.kt"):
    if "/mati/emu/" in str(f): continue
    t = f.read_text(); n = re.sub(r"(?<![\w.])(?:android\.widget\.)?Toast\.makeText\(", "pl.mati.emu.Screens.toast(", t)
    if n != t: f.write_text(n)

left = [str(p) for p in (repo / src).rglob("*.kt") if re.search(r"\.requestLocationUpdates\(", p.read_text())]
if left: print("::warning::prawdziwy GPS nadal używany w: " + ", ".join(left))
print("ok", kind)
