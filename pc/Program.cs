// CAR OS Emulator na Windows: sam pobiera silnik Androida, tworzy urządzenie i uruchamia w nim emulator. Bez Android Studio.
using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.IO;
using System.Linq;
using System.Net;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading;
using System.Windows.Forms;
using System.Xml.Linq;

static class Program
{
    [STAThread]
    static int Main(string[] args)
    {
        ServicePointManager.SecurityProtocol = SecurityProtocolType.Tls12;
        ServicePointManager.DefaultConnectionLimit = 8;
        if (args.Contains("--test")) return Test();
        bool first;
        using (var one = new Mutex(true, "CarOsEmulator", out first))
        {
            if (!first) { MessageBox.Show("CAR OS Emulator już działa.", "CAR OS Emulator"); return 0; }
            Application.EnableVisualStyles();
            Application.Run(new Main());
        }
        return 0;
    }

    // próba w GitHub Actions: pobranie silnika, rozpakowanie i konfiguracja, bez okna
    static int Test()
    {
        try
        {
            var e = new Core(delegate(string s, int p) { if (p < 0) Console.WriteLine(s); });
            e.Prepare();
            Console.WriteLine(e.Run(e.EmuExe, "-version", 60));
            Console.WriteLine(e.Run(e.EmuExe, "-list-avds", 60));
            Console.WriteLine("ACCEL: " + e.Run(e.EmuExe, "-accel-check", 60));
            if (File.Exists(Path.Combine(e.Apps, "wersja.txt"))) { e.Gpu = "swiftshader_indirect"; e.Local = true; e.Start(); Console.WriteLine("URUCHOMIONY"); Thread.Sleep(100000); e.Shot("out\\pc-emulator.png"); if (!e.TestOff()) return 1; }
            return 0;
        }
        catch (Exception x) { Console.WriteLine("BŁĄD " + x); return 1; }
    }
}

class UserError : Exception { public UserError(string m) : base(m) { } }

class Core
{
    const string Repo = "https://dl.google.com/android/repository/";
    const string Releases = "https://api.github.com/repos/matixpompayt/Car-lanchuer/releases?per_page=40";
    const int Port = 5580;
    readonly Action<string, int> say;
    public readonly string Dir, Sdk, Avd, Apps;
    public string EmuExe { get { return Path.Combine(Sdk, "emulator", "emulator.exe"); } }
    string Adb { get { return Path.Combine(Sdk, "platform-tools", "adb.exe"); } }
    string Image { get { return Path.Combine(Sdk, "system-images", "android-31", "google_apis", "x86_64"); } }
    public Process Emu;
    /// Strona z nowszym programem na Windows, jeśli jest.
    public string NewProgram; int newN;
    public string Gpu = "host";
    /// Próba na GitHubie: aplikacje z tego budowania, a nie z ostatniego wydania.
    public bool Local;

    public Core(Action<string, int> say)
    {
        this.say = say;
        Dir = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "CarOsEmulator");
        Sdk = Path.Combine(Dir, "sdk"); Avd = Path.Combine(Dir, "avd"); Apps = Path.Combine(Dir, "apps");
        foreach (var d in new[] { Sdk, Avd, Apps, Path.Combine(Sdk, "platforms") }) Directory.CreateDirectory(d);
    }

    public bool Installed { get { return File.Exists(EmuExe) && File.Exists(Adb) && File.Exists(Path.Combine(Image, "system.img")); } }

    public void Prepare()
    {
        Engine(); AndroidImage(); Device();
    }

    // ---------- pobieranie ----------

    static HttpWebRequest Req(string url)
    {
        var r = (HttpWebRequest)WebRequest.Create(url);
        r.UserAgent = "CarOS-Emulator"; r.Timeout = 30000; r.ReadWriteTimeout = 60000;
        return r;
    }

    static string Text(string url)
    {
        using (var a = Req(url).GetResponse()) using (var s = new StreamReader(a.GetResponseStream(), Encoding.UTF8)) return s.ReadToEnd();
    }

    void Download(string url, string file, string label, string sha1)
    {
        var part = file + ".part";
        for (int tryNo = 0; ; tryNo++)
        {
            try
            {
                long have = File.Exists(part) ? new FileInfo(part).Length : 0;
                var r = Req(url); if (have > 0) r.AddRange(have);
                using (var a = (HttpWebResponse)r.GetResponse())
                {
                    if (have > 0 && a.StatusCode != HttpStatusCode.PartialContent) have = 0;
                    long all = have + a.ContentLength, n = have; int last = -1;
                    using (var i = a.GetResponseStream()) using (var o = new FileStream(part, have > 0 ? FileMode.Append : FileMode.Create))
                    {
                        var buf = new byte[1 << 17]; int k;
                        while ((k = i.Read(buf, 0, buf.Length)) > 0)
                        {
                            o.Write(buf, 0, k); n += k;
                            int p = all > 0 ? (int)(n * 100 / all) : 0;
                            if (p != last) { last = p; say(label + ": " + (n >> 20) + " z " + (all >> 20) + " MB", p); }
                        }
                    }
                    if (n < all) throw new IOException("Połączenie przerwane");
                }
                if (sha1 != null)
                {
                    say(label + ": sprawdzam plik", -1);
                    using (var h = System.Security.Cryptography.SHA1.Create()) using (var f = File.OpenRead(part))
                        if (BitConverter.ToString(h.ComputeHash(f)).Replace("-", "").ToLower() != sha1.ToLower()) { f.Close(); File.Delete(part); throw new IOException("Pobrany plik jest uszkodzony"); }
                }
                if (File.Exists(file)) File.Delete(file);
                File.Move(part, file);
                return;
            }
            catch (Exception x)
            {
                var w = x as WebException; var h = w == null ? null : w.Response as HttpWebResponse;
                if (h != null && (int)h.StatusCode == 416 && File.Exists(part)) File.Delete(part);
                if (tryNo >= 5) throw new UserError("Nie udało się pobrać: " + label + ".\n" + x.Message);
                Thread.Sleep(2000 * (tryNo + 1));
            }
        }
    }

    // [strip] – pierwszy katalog w paczce, zamieniany na [target]. Rozpakowuje tar.exe z Windows: obsługuje pliki ponad 4 GB
    void Unzip(string zip, string strip, string target, string label)
    {
        var tmp = target + ".tmp";
        if (Directory.Exists(tmp)) Directory.Delete(tmp, true);
        Directory.CreateDirectory(tmp);
        say(label + ": rozpakowuję", -1);
        var tar = Path.Combine(Environment.SystemDirectory, "tar.exe");
        if (!File.Exists(tar)) throw new UserError("Ten Windows jest za stary. Potrzebny jest Windows 10 (wersja 1803) lub nowszy.");
        using (var p = new Process { StartInfo = Info(tar, "-xf \"" + zip + "\" -C \"" + tmp + "\"") })
        {
            var err = new StringBuilder();
            p.ErrorDataReceived += delegate(object s, DataReceivedEventArgs e) { if (e.Data != null) lock (err) err.AppendLine(e.Data); };
            p.OutputDataReceived += delegate { };
            p.Start(); p.BeginErrorReadLine(); p.BeginOutputReadLine(); p.WaitForExit();
            if (p.ExitCode != 0) { File.Delete(zip); throw new UserError(label + ": nie udało się rozpakować.\n" + err); }
        }
        if (Directory.Exists(target)) Directory.Delete(target, true);
        Directory.CreateDirectory(Path.GetDirectoryName(target));
        for (int i = 0; ; i++) { try { Directory.Move(Path.Combine(tmp, strip), target); break; } catch (IOException) { if (i > 9) throw; Thread.Sleep(1000); } }
        Directory.Delete(tmp, true);
        File.Delete(zip);
    }

    static string Kid(XElement e, string n) { var x = e.Elements().FirstOrDefault(k => k.Name.LocalName == n); return x == null ? null : x.Value.Trim(); }

    // najnowsza stabilna paczka z katalogu Google
    static string[] Find(string xml, string path)
    {
        var doc = XDocument.Parse(xml); string[] best = null; var bv = new Version(0, 0, 0);
        foreach (var p in doc.Descendants().Where(x => x.Name.LocalName == "remotePackage" && (string)x.Attribute("path") == path))
        {
            var ch = p.Elements().FirstOrDefault(x => x.Name.LocalName == "channelRef");
            if (ch != null && (string)ch.Attribute("ref") != "channel-0") continue;
            var r = p.Elements().First(x => x.Name.LocalName == "revision");
            var v = new Version(int.Parse(Kid(r, "major") ?? "0"), int.Parse(Kid(r, "minor") ?? "0"), int.Parse(Kid(r, "micro") ?? "0"));
            foreach (var a in p.Descendants().Where(x => x.Name.LocalName == "archive"))
            {
                var os = Kid(a, "host-os"); if (os != null && os != "windows") continue;
                var arch = Kid(a, "host-arch"); if (arch != null && arch != "x64") continue;
                var c = a.Elements().First(x => x.Name.LocalName == "complete");
                if (best == null || v > bv) { bv = v; best = new[] { Kid(c, "url"), Kid(c, "checksum") }; }
            }
        }
        if (best == null) throw new UserError("Google nie podaje paczki: " + path);
        return best;
    }

    void Engine()
    {
        if (File.Exists(EmuExe) && File.Exists(Adb)) return;
        var xml = Text(Repo + "repository2-3.xml");
        var zip = Path.Combine(Dir, "pobrane.zip");
        if (!File.Exists(Adb)) { var p = Find(xml, "platform-tools"); Download(Repo + p[0], zip, "Narzędzia", p[1]); Unzip(zip, "platform-tools", Path.Combine(Sdk, "platform-tools"), "Narzędzia"); }
        if (!File.Exists(EmuExe)) { var e = Find(xml, "emulator"); Download(Repo + e[0], zip, "Silnik emulatora", e[1]); Unzip(zip, "emulator", Path.Combine(Sdk, "emulator"), "Silnik emulatora"); }
    }

    void AndroidImage()
    {
        if (File.Exists(Path.Combine(Image, "system.img"))) return;
        var root = Repo + "sys-img/google_apis/";
        var p = Find(Text(root + "sys-img2-3.xml"), "system-images;android-31;google_apis;x86_64");
        var zip = Path.Combine(Dir, "android.zip");
        Download(root + p[0], zip, "System Android", p[1]);
        Unzip(zip, "x86_64", Image, "System Android");
    }

    void Device()
    {
        var d = Path.Combine(Avd, "caros.avd"); var ini = Path.Combine(d, "config.ini");
        if (File.Exists(ini)) return;
        Directory.CreateDirectory(d);
        ulong ram = new Microsoft.VisualBasic.Devices.ComputerInfo().TotalPhysicalMemory >> 20;
        int mem = ram > 14000 ? 6144 : 4096, cores = Math.Max(2, Math.Min(6, Environment.ProcessorCount / 2));
        File.WriteAllText(Path.Combine(Avd, "caros.ini"), "avd.ini.encoding=UTF-8\npath=" + d + "\npath.rel=avd\\caros.avd\ntarget=android-31\n");
        File.WriteAllText(ini, string.Join("\n", new[] {
            "avd.ini.encoding=UTF-8", "AvdId=caros", "avd.ini.displayname=CAR OS Emulator", "PlayStore.enabled=no",
            "abi.type=x86_64", "hw.cpu.arch=x86_64", "hw.cpu.ncore=" + cores, "hw.ramSize=" + mem, "vm.heapSize=512", "disk.dataPartition.size=6G",
            "image.sysdir.1=system-images\\android-31\\google_apis\\x86_64\\", "tag.id=google_apis", "tag.display=Google APIs", "target=android-31",
            "hw.lcd.width=1920", "hw.lcd.height=1080", "hw.lcd.density=160", "hw.initialOrientation=landscape", "hw.gpu.enabled=yes", "hw.gpu.mode=host",
            "hw.keyboard=yes", "hw.mainKeys=no", "hw.gps=yes", "hw.camera.back=none", "hw.camera.front=none", "hw.sdCard=no", "showDeviceFrame=no", "skin.dynamic=yes", "fastboot.forceColdBoot=no", "" }));
    }

    // ---------- polecenia ----------

    ProcessStartInfo Info(string exe, string args)
    {
        var i = new ProcessStartInfo(exe, args) { UseShellExecute = false, CreateNoWindow = true, RedirectStandardOutput = true, RedirectStandardError = true, WorkingDirectory = Path.GetDirectoryName(exe) };
        i.EnvironmentVariables["ANDROID_SDK_ROOT"] = Sdk; i.EnvironmentVariables["ANDROID_HOME"] = Sdk; i.EnvironmentVariables["ANDROID_AVD_HOME"] = Avd;
        // własny port, żeby nie gryźć się z adb z Android Studio
        i.EnvironmentVariables["ANDROID_ADB_SERVER_PORT"] = "5038";
        return i;
    }

    public string Run(string exe, string args, int seconds)
    {
        using (var p = new Process { StartInfo = Info(exe, args) })
        {
            var sb = new StringBuilder();
            DataReceivedEventHandler h = delegate(object s, DataReceivedEventArgs e) { if (e.Data != null) lock (sb) sb.AppendLine(e.Data); };
            p.OutputDataReceived += h; p.ErrorDataReceived += h;
            p.Start(); p.BeginOutputReadLine(); p.BeginErrorReadLine();
            if (!p.WaitForExit(seconds * 1000)) { try { p.Kill(); } catch { } }
            Thread.Sleep(50);
            lock (sb) return sb.ToString().Trim();
        }
    }

    string A(string args, int seconds = 60) { return Run(Adb, "-s emulator-" + Port + " " + args, seconds); }

    // ---------- aplikacje ----------

    /// Najnowsze wydanie „emulator-N” z GitHuba.
    void GetApps()
    {
        var verFile = Path.Combine(Apps, "wersja.txt"); var mine = File.Exists(verFile) ? File.ReadAllText(verFile) : "";
        try
        {
            say("Sprawdzam najnowszą wersję", -1);
            var js = new System.Web.Script.Serialization.JavaScriptSerializer { MaxJsonLength = int.MaxValue };
            int best = 0; string url = null;
            foreach (Dictionary<string, object> r in (object[])js.DeserializeObject(Text(Releases)))
            {
                var m = Regex.Match((string)r["tag_name"], "^emulator-(\\d+)$"); if (!m.Success) continue;
                int n = int.Parse(m.Groups[1].Value);
                if (Wersja.N > 0 && n > Wersja.N && n > newN) { newN = n; NewProgram = (string)r["html_url"]; }
                if (n <= best) continue;
                foreach (Dictionary<string, object> a in (object[])r["assets"])
                    if (((string)a["name"]).EndsWith("komputer-aplikacje.zip")) { best = n; url = (string)a["browser_download_url"]; }
            }
            if (url != null && best.ToString() != mine)
            {
                var zip = Path.Combine(Dir, "aplikacje-" + best + ".zip");
                Download(url, zip, "Aplikacje CAR OS", null);
                Unzip(zip, "apps", Apps, "Aplikacje CAR OS");
                File.WriteAllText(verFile, best.ToString());
            }
        }
        catch (Exception x) { if (mine == "") throw new UserError("Nie udało się pobrać aplikacji CAR OS.\n" + x.Message); }
    }

    public void Start()
    {
        if (!Local) GetApps();
        var acc = Run(EmuExe, "-accel-check", 60);
        if (!Regex.IsMatch(acc, "is installed and usable|usable", RegexOptions.IgnoreCase) || Regex.IsMatch(acc, "not installed|not usable", RegexOptions.IgnoreCase))
            throw new UserError("WHPX\n" + acc);
        say("Uruchamiam Androida (pierwszy raz trwa kilka minut)", -1);
        Run(Adb, "start-server", 30);
        var log = new StreamWriter(Path.Combine(Dir, "emulator.log"), false) { AutoFlush = true };
        Emu = new Process { StartInfo = Info(EmuExe, "-avd caros -port " + Port + " -gpu " + Gpu + " -no-boot-anim -no-metrics"), EnableRaisingEvents = true };
        DataReceivedEventHandler h = delegate(object s, DataReceivedEventArgs e) { if (e.Data != null) lock (log) { try { log.WriteLine(e.Data); } catch { } } };
        Emu.OutputDataReceived += h; Emu.ErrorDataReceived += h;
        Emu.Start(); Emu.BeginOutputReadLine(); Emu.BeginErrorReadLine();
        var until = DateTime.Now.AddMinutes(8);
        while (!A("shell getprop sys.boot_completed", 15).EndsWith("1"))
        {
            if (Emu.HasExited) throw new UserError("Android się zamknął. Opis jest w pliku:\n" + Path.Combine(Dir, "emulator.log"));
            if (DateTime.Now > until) throw new UserError("Android nie wystartował w 8 minut.\nOpis jest w pliku:\n" + Path.Combine(Dir, "emulator.log"));
            Thread.Sleep(2000);
        }
        Thread.Sleep(3000);
        var stamp = File.ReadAllText(Path.Combine(Apps, "wersja.txt")).Trim();
        if (A("shell cat /data/local/tmp/caros-wersja").Trim() != stamp)
        {
            foreach (var f in new[] { "caros.apk", "connect.apk", "emulator.apk" })
            {
                say("Instaluję aplikacje: " + f, -1);
                // zaraz po starcie Android bywa jeszcze zajęty: do pięciu prób
                string o = "";
                for (int n = 0; n < 5; n++)
                {
                    o = A("install -r -d -g \"" + Path.Combine(Apps, f) + "\"", 300);
                    if (o.Contains("Success") || o.Contains("VERSION_DOWNGRADE")) break; // starsza niż ta, którą emulator już sam pobrał: zostaje nowsza
                    Thread.Sleep(10000); A("wait-for-device", 120);
                }
                if (!o.Contains("Success") && !o.Contains("VERSION_DOWNGRADE")) throw new UserError("Instalacja nie wyszła (" + f + ").\n" + o);
            }
            A("shell \"echo " + stamp + " > /data/local/tmp/caros-wersja\"");
        }
        A("shell settings put system screen_off_timeout 1800000");
        // CAR OS i Connect aktualizuje potem sam emulator, bez pytania o zgodę w ustawieniach Androida
        A("shell appops set pl.mati.caros.emulator REQUEST_INSTALL_PACKAGES allow");
        A("shell settings put global policy_control immersive.full=*");
        A("shell settings put secure immersive_mode_confirmations confirmed");
        Open();
    }

    // znak tego uruchomienia: po nim program rozpoznaje „Wyłącz wszystko” naciśnięte w emulatorze
    readonly string session = Guid.NewGuid().ToString("N").Substring(0, 12);

    public void Open()
    {
        A("shell am start -n pl.mati.caros.emulator/.MainActivity --ez pc true --es sesja " + session + (Gpu == "host" ? "" : " --ez auto true"));
        say("Działa. Emulator jest w osobnym oknie", 100);
    }

    /// Czeka, aż w emulatorze ktoś naciśnie „Wyłącz wszystko”. False: Android zamknął się inaczej.
    public bool WaitOff()
    {
        var f = "/sdcard/Android/data/pl.mati.caros.emulator/files/wylacz-" + session;
        while (Emu != null && !Emu.HasExited)
        {
            if (A("shell \"while [ ! -f " + f + " ]; do sleep 1; done; echo WYLACZ\"", 1000000).Contains("WYLACZ")) return true;
            Thread.Sleep(3000);
        }
        return false;
    }

    // próba na GitHubie: „Wyłącz wszystko” zamyka obie aplikacje, emulator i Androida
    public bool TestOff()
    {
        bool seen = false;
        var t = new Thread(delegate() { seen = WaitOff(); }) { IsBackground = true }; t.Start();
        Thread.Sleep(3000);
        A("shell am start -n pl.mati.caros.emulator/.MainActivity --ez wylacz true");
        t.Join(60000);
        Console.WriteLine("WYLACZ: " + seen);
        string left = "?";
        for (int n = 0; n < 12 && left != ""; n++)
        {
            Thread.Sleep(1000);
            left = A("shell ps -A -o PID,NAME | grep pl.mati").Trim();
            Console.WriteLine("ZOSTALO po " + (n + 1) + " s: [" + left + "]");
        }
        Stop();
        Console.WriteLine("ANDROID ZAMKNIETY: " + Emu.HasExited);
        return seen && left == "" && Emu.HasExited;
    }

    // zrzut całego ekranu Androida (próba na GitHubie)
    public void Shot(string file)
    {
        A("shell screencap -p /data/local/tmp/s.png"); Console.WriteLine(A("pull /data/local/tmp/s.png \"" + Path.GetFullPath(file) + "\""));
        Console.WriteLine(A("shell pidof pl.mati.carlauncher.emu pl.mati.carosconnect.emu pl.mati.caros.emulator"));
    }

    public void Stop()
    {
        if (Emu == null || Emu.HasExited) return;
        say("Zamykam Androida", -1);
        A("emu kill", 20);
        if (!Emu.WaitForExit(40000)) try { Emu.Kill(); } catch { }
        Run(Adb, "kill-server", 15);
    }
}

class Main : Form
{
    readonly Label title = new Label(), info = new Label();
    readonly ProgressBar bar = new ProgressBar();
    readonly Button go = new Button(), fix = new Button();
    readonly LinkLabel lic = new LinkLabel(), fresh = new LinkLabel();
    readonly CheckBox ok = new CheckBox();
    readonly Core core;
    bool closing, busy;

    public Main()
    {
        core = new Core(Say);
        Text = "CAR OS Emulator"; ClientSize = new Size(520, 270); FormBorderStyle = FormBorderStyle.FixedSingle; MaximizeBox = false;
        StartPosition = FormStartPosition.CenterScreen; try { Icon = Icon.ExtractAssociatedIcon(Application.ExecutablePath); } catch { } BackColor = Color.FromArgb(52, 56, 62); ForeColor = Color.FromArgb(243, 244, 241); Font = new Font("Segoe UI", 10f); AutoScaleMode = AutoScaleMode.Dpi;
        title.Text = "CAR OS Emulator"; title.Font = new Font("Segoe UI Semibold", 18f); title.SetBounds(24, 20, 470, 40);
        info.SetBounds(26, 66, 470, 66); info.ForeColor = Color.FromArgb(180, 186, 194);
        bar.SetBounds(26, 138, 468, 10); bar.Visible = false;
        ok.SetBounds(26, 158, 270, 26); ok.Text = "Akceptuję licencję Android SDK"; ok.CheckedChanged += delegate { go.Enabled = ok.Checked; };
        lic.SetBounds(300, 160, 190, 24); lic.Text = "Przeczytaj licencję"; lic.LinkColor = Color.FromArgb(53, 208, 238);
        lic.LinkClicked += delegate { Process.Start("https://developer.android.com/studio/terms"); };
        fresh.SetBounds(26, 176, 460, 24); fresh.Text = "Jest nowszy program na Windows. Pobierz"; fresh.LinkColor = Color.FromArgb(53, 208, 238); fresh.Visible = false;
        fresh.LinkClicked += delegate { Process.Start(core.NewProgram); };
        go.SetBounds(26, 204, 220, 44); go.FlatStyle = FlatStyle.Flat; go.BackColor = Color.FromArgb(53, 208, 238); go.ForeColor = Color.Black; go.FlatAppearance.BorderSize = 0;
        go.Click += delegate { Go(); };
        fix.SetBounds(260, 204, 234, 44); fix.FlatStyle = FlatStyle.Flat; fix.Text = "Otwórz funkcje systemu Windows"; fix.Visible = false;
        fix.Click += delegate { Process.Start(new ProcessStartInfo("optionalfeatures.exe") { UseShellExecute = true }); };
        Controls.AddRange(new Control[] { title, info, bar, ok, lic, fresh, go, fix });
        bool have = core.Installed; ok.Visible = lic.Visible = !have; go.Enabled = have; go.Text = have ? "Uruchom" : "Pobierz i uruchom";
        info.Text = have ? "Gotowy do uruchomienia." : "Za pierwszym razem program pobierze z serwerów Google silnik Androida (ok. 2 GB). Potrzebuje ok. 12 GB miejsca na dysku.";
        FormClosing += OnClose;
        if (have) Shown += delegate { Go(); };
    }

    void Say(string s, int p)
    {
        if (IsDisposed || !IsHandleCreated) return;
        try { BeginInvoke((Action)delegate { info.Text = s; bar.Visible = p != 100 || busy; bar.Style = p < 0 ? ProgressBarStyle.Marquee : ProgressBarStyle.Continuous; if (p >= 0) bar.Value = Math.Min(100, p); }); } catch { }
    }

    void Go()
    {
        if (busy) return;
        busy = true; go.Enabled = false; ok.Visible = lic.Visible = false; fix.Visible = false; bar.Visible = true;
        new Thread(delegate()
        {
            string err = null;
            try
            {
                if (core.Emu != null && !core.Emu.HasExited) core.Open();
                else
                {
                    var free = new DriveInfo(Path.GetPathRoot(core.Dir)).AvailableFreeSpace >> 30;
                    if (!core.Installed && free < 12) throw new UserError("Za mało miejsca na dysku: wolne " + free + " GB, potrzeba 12 GB.");
                    core.Prepare(); core.Start(); Watch();
                }
            }
            catch (UserError x) { err = x.Message; }
            catch (Exception x) { err = "Błąd: " + x.Message; }
            if (closing) return;
            try
            {
                BeginInvoke((Action)delegate
                {
                    busy = false; bar.Visible = false; go.Enabled = true; fresh.Visible = core.NewProgram != null;
                    if (err == null) { go.Text = "Pokaż emulator"; WindowState = FormWindowState.Minimized; core.Emu.Exited += delegate { if (!closing) try { BeginInvoke((Action)delegate { go.Text = "Uruchom"; info.Text = "Emulator zamknięty."; WindowState = FormWindowState.Normal; }); } catch { } }; }
                    else if (err.StartsWith("WHPX")) { info.Text = "Włącz wirtualizację: zaznacz „Platforma funkcji hypervisor systemu Windows”, uruchom komputer ponownie. Jeśli dalej nie działa, włącz wirtualizację (VT-x / SVM) w BIOS-ie."; fix.Visible = true; go.Text = "Spróbuj ponownie"; }
                    else { info.Text = err; go.Text = "Spróbuj ponownie"; }
                });
            }
            catch { }
        }) { IsBackground = true }.Start();
    }

    /// „Wyłącz wszystko” w emulatorze zamyka też Androida i ten program.
    void Watch()
    {
        new Thread(delegate() { try { if (core.WaitOff() && !closing) BeginInvoke((Action)Close); } catch { } }) { IsBackground = true }.Start();
    }

    void OnClose(object s, FormClosingEventArgs e)
    {
        if (closing || core.Emu == null || core.Emu.HasExited) { closing = true; return; }
        e.Cancel = true; closing = true; go.Enabled = false; bar.Visible = true; WindowState = FormWindowState.Normal;
        new Thread(delegate() { try { core.Stop(); } catch { } try { BeginInvoke((Action)Close); } catch { } }) { IsBackground = true }.Start();
    }
}
