using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.IO.Compression;
using System.Reflection;
using System.Runtime.InteropServices;
using System.Runtime.InteropServices.ComTypes;
using System.Security.Cryptography;
using System.Text;
using System.Threading;
using System.Threading.Tasks;
using System.Windows.Forms;

[assembly: AssemblyTitle("StatsRader")]
[assembly: AssemblyProduct("StatsRader")]
[assembly: AssemblyDescription("Bedwars Companion for Badlion 1.8.9")]
[assembly: AssemblyVersion("0.3.2.2")]

// One file for recipients. Application data stays outside this versioned, verified runtime cache.
internal static class Portable
{
    /// <summary>Shared by this starter, the Java app window and the Start menu shortcut, so Windows treats them as one app.</summary>
    private const string AppId = "CeliacCompass.StatsRader";
    /// <summary>Same pattern as BadlionStartup.OWN_ENTRY in the launcher.</summary>
    private static readonly System.Text.RegularExpressions.Regex OwnAgentEntry = new System.Text.RegularExpressions.Regex(
        "\\s*\"-Dbedwarstab\\.manualActivation=true\"( \"-Dbedwarstab\\.autostart=true\")? \"-javaagent:[^\"]*\"");

    [STAThread]
    private static int Main(string[] args)
    {
        bool check = args.Length == 2 && args[0] == "--verify-package";
        try
        {
            if (!Environment.Is64BitOperatingSystem) throw new InvalidOperationException("Diese Ausgabe benötigt Windows 64-Bit.");
            if (args.Length != 0 && !check) throw new ArgumentException("Unbekannte Startoption.");
            if (check)
            {
                string root = EnsurePackage(Path.GetFullPath(args[1]));
                File.WriteAllText(Path.Combine(Path.GetFullPath(args[1]), "verified-path.txt"), root, new UTF8Encoding(false));
                return 0;
            }
            try { SetCurrentProcessExplicitAppUserModelID(AppId); } catch { }
            // Pinning the taskbar button relaunches through this shortcut instead of the bundled javaw.exe.
            try { Taskbar.EnsureStartMenuShortcut(Application.ExecutablePath, AppId); } catch { }
            Application.EnableVisualStyles();
            Application.SetCompatibleTextRenderingDefault(false);
            using (GlassSplash splash = new GlassSplash())
            {
                Exception failure = null;
                splash.Shown += delegate
                {
                    Task.Run(delegate
                    {
                        try
                        {
                            string data = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "BedwarsTab", "app");
                            string root = EnsurePackage(data);
                            ProcessStartInfo start = new ProcessStartInfo(Path.Combine(root, "runtime", "bin", "javaw.exe"));
                            start.Arguments = "--add-modules jdk.incubator.foreign --enable-native-access=ALL-UNNAMED -Dstatsrader.appId=" + AppId +
                                " -jar " + Quote(Path.Combine(root, "dist", "launcher.jar")) + " " + Quote(root);
                            start.WorkingDirectory = root; start.UseShellExecute = false; start.CreateNoWindow = true;
                            // The app itself never loads its own startup agent: even if that agent file were missing,
                            // the app must still open so the "always start Badlion with StatsRader" setting can be switched off.
                            string toolOptions = start.EnvironmentVariables["JAVA_TOOL_OPTIONS"];
                            if (toolOptions != null)
                            {
                                string cleaned = OwnAgentEntry.Replace(toolOptions, "").Trim();
                                if (cleaned.Length == 0) start.EnvironmentVariables.Remove("JAVA_TOOL_OPTIONS");
                                else start.EnvironmentVariables["JAVA_TOOL_OPTIONS"] = cleaned;
                            }
                            using (Process process = Process.Start(start))
                            {
                                // Keep the loading screen until the app window is really there, so there is no empty gap.
                                Stopwatch waited = Stopwatch.StartNew();
                                while (waited.Elapsed < TimeSpan.FromSeconds(25))
                                {
                                    if (process.WaitForExit(100))
                                    {
                                        if (process.ExitCode != 0) throw new InvalidOperationException("Die App konnte nicht starten (Java-Code " + process.ExitCode + ").");
                                        break;
                                    }
                                    process.Refresh();
                                    if (process.MainWindowHandle != IntPtr.Zero) break;
                                }
                            }
                        }
                        catch (Exception e) { failure = e; }
                        finally { splash.BeginInvoke((Action)delegate { splash.Close(); }); }
                    });
                };
                Application.Run(splash);
                if (failure != null) throw failure;
            }
            return 0;
        }
        catch (Exception e)
        {
            if (check)
            {
                try { Directory.CreateDirectory(args[1]); File.WriteAllText(Path.Combine(args[1], "verification-error.txt"), e.ToString()); } catch { }
            }
            else MessageBox.Show(e.Message, "StatsRader – Start fehlgeschlagen", MessageBoxButtons.OK, MessageBoxIcon.Error);
            return 1;
        }
    }
    [DllImport("shell32.dll", CharSet = CharSet.Unicode, PreserveSig = false)]
    private static extern void SetCurrentProcessExplicitAppUserModelID(string appId);

    private static string Quote(string path)
    {
        if (path.IndexOf('"') >= 0 || path.IndexOf('\r') >= 0 || path.IndexOf('\n') >= 0) throw new IOException("Ungültiger Programmpfad.");
        return "\"" + path + "\"";
    }
    private static string Hash(Stream stream)
    {
        using (SHA256 sha = SHA256.Create()) return BitConverter.ToString(sha.ComputeHash(stream)).Replace("-", "").ToLowerInvariant();
    }
    private static string ResourceText(string name)
    {
        using (Stream stream = Assembly.GetExecutingAssembly().GetManifestResourceStream(name))
        using (StreamReader reader = new StreamReader(stream, Encoding.UTF8)) return reader.ReadToEnd().Trim();
    }
    private static Dictionary<string, string> Manifest()
    {
        Dictionary<string, string> files = new Dictionary<string, string>(StringComparer.OrdinalIgnoreCase);
        foreach (string line in ResourceText("payload.manifest").Split('\n'))
        {
            string trimmed = line.TrimEnd('\r'); if (trimmed.Length == 0) continue;
            if (trimmed.Length < 67 || trimmed.Substring(64, 2) != "  ") throw new IOException("Ungültiges Paketmanifest.");
            files.Add(trimmed.Substring(66), trimmed.Substring(0, 64));
        }
        return files;
    }
    private static string Child(string directory, string relative)
    {
        string prefix = Path.GetFullPath(directory).TrimEnd(Path.DirectorySeparatorChar) + Path.DirectorySeparatorChar;
        string path = Path.GetFullPath(Path.Combine(prefix, relative.Replace('/', Path.DirectorySeparatorChar)));
        if (!path.StartsWith(prefix, StringComparison.OrdinalIgnoreCase) || relative.Contains(":")) throw new IOException("Ungültiger Pfad im Paket.");
        return path;
    }
    private static bool Valid(string directory, Dictionary<string, string> files)
    {
        try
        {
            foreach (KeyValuePair<string, string> file in files)
            {
                string path = Child(directory, file.Key);
                if (!File.Exists(path) || (File.GetAttributes(path) & FileAttributes.ReparsePoint) != 0) return false;
                using (FileStream input = File.OpenRead(path)) if (Hash(input) != file.Value) return false;
            }
            return true;
        }
        catch (IOException) { return false; }
        catch (UnauthorizedAccessException) { return false; }
    }
    private static string EnsurePackage(string directory)
    {
        directory = Path.GetFullPath(directory); Directory.CreateDirectory(directory);
        string digest = ResourceText("payload.sha256");
        Dictionary<string, string> files = Manifest();
        string target = Child(directory, "v-" + digest.Substring(0, 16));
        string mutexId;
        using (MemoryStream bytes = new MemoryStream(Encoding.UTF8.GetBytes(directory.ToLowerInvariant()))) mutexId = Hash(bytes);
        using (Mutex mutex = new Mutex(false, "Local\\BedwarsTab-" + mutexId.Substring(0, 24)))
        {
            bool held = false;
            try
            {
                try { held = mutex.WaitOne(TimeSpan.FromMinutes(3)); } catch (AbandonedMutexException) { held = true; }
                if (!held) throw new IOException("Eine andere Bedwars-Tab-Instanz wird noch eingerichtet. Bitte erneut öffnen.");
                if (Valid(target, files)) return target;
                foreach (string repaired in Directory.EnumerateDirectories(directory, "v-" + digest.Substring(0, 16) + "-repair-*"))
                    if (Valid(repaired, files)) return repaired;
                // Never overwrite a previously extracted version or a running game's JARs.
                if (Directory.Exists(target)) target = Child(directory, "v-" + digest.Substring(0, 16) + "-repair-" + Guid.NewGuid().ToString("N"));
                string stage = Child(directory, "preparing-" + Guid.NewGuid().ToString("N"));
                Directory.CreateDirectory(stage);
                using (Stream input = Assembly.GetExecutingAssembly().GetManifestResourceStream("payload.zip"))
                    if (Hash(input) != digest) throw new IOException("Das Programmpaket ist beschädigt. Die EXE bitte erneut kopieren.");
                using (Stream input = Assembly.GetExecutingAssembly().GetManifestResourceStream("payload.zip"))
                using (ZipArchive zip = new ZipArchive(input, ZipArchiveMode.Read))
                {
                    HashSet<string> extracted = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
                    foreach (ZipArchiveEntry entry in zip.Entries)
                    {
                        if (entry.FullName.EndsWith("/")) continue;
                        if (!files.ContainsKey(entry.FullName) || !extracted.Add(entry.FullName)) throw new IOException("Unerwartete Datei im Paket.");
                        string path = Child(stage, entry.FullName); Directory.CreateDirectory(Path.GetDirectoryName(path));
                        using (Stream source = entry.Open())
                        using (FileStream output = new FileStream(path, FileMode.CreateNew, FileAccess.Write)) source.CopyTo(output);
                    }
                    if (extracted.Count != files.Count) throw new IOException("Unvollständiges Programmpaket.");
                }
                if (!Valid(stage, files)) throw new IOException("Prüfung der entpackten Dateien fehlgeschlagen.");
                Directory.Move(stage, target);
                return target;
            }
            finally { if (held) mutex.ReleaseMutex(); }
        }
    }
}

/// <summary>Start menu shortcut carrying the AppUserModelID; Windows uses it to pin and relaunch the app.</summary>
internal static class Taskbar
{
    private static readonly PropertyKey AppUserModelId = new PropertyKey(new Guid("9F4C2855-9F79-4B39-A8D0-E1D42DE1D5F3"), 5);
    private const ushort VT_LPWSTR = 31;

    internal static void EnsureStartMenuShortcut(string exe, string appId)
    {
        EnsureShortcut(Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.Programs), "StatsRader.lnk"), exe, appId);
    }
    /// <summary>Creates or repairs the shortcut; returns false when it was already up to date.</summary>
    internal static bool EnsureShortcut(string path, string exe, string appId)
    {
        IShellLinkW link = (IShellLinkW)new CShellLink();
        try
        {
            if (File.Exists(path))
            {
                ((IPersistFile)link).Load(path, 0);
                StringBuilder target = new StringBuilder(1024);
                link.GetPath(target, target.Capacity, IntPtr.Zero, 0);
                // Up to date: same EXE (the portable file may have been moved) and same ID.
                if (string.Equals(target.ToString(), exe, StringComparison.OrdinalIgnoreCase) && ReadId(link) == appId) return false;
                // A loaded shortcut's property store is read-only; rebuild it from a fresh object.
                Marshal.ReleaseComObject(link);
                link = (IShellLinkW)new CShellLink();
            }
            link.SetPath(exe);
            link.SetWorkingDirectory(Path.GetDirectoryName(exe));
            link.SetIconLocation(exe, 0);
            link.SetDescription("StatsRader – Bedwars Companion");
            IPropertyStore store = (IPropertyStore)link;
            PropVariant value = new PropVariant { vt = VT_LPWSTR, pointer = Marshal.StringToCoTaskMemUni(appId) };
            try { PropertyKey key = AppUserModelId; store.SetValue(ref key, ref value); store.Commit(); }
            finally { PropVariantClear(ref value); }
            ((IPersistFile)link).Save(path, true);
            return true;
        }
        finally { Marshal.ReleaseComObject(link); }
    }
    private static string ReadId(IShellLinkW link)
    {
        PropertyKey key = AppUserModelId; PropVariant value;
        ((IPropertyStore)link).GetValue(ref key, out value);
        try { return value.vt == VT_LPWSTR ? Marshal.PtrToStringUni(value.pointer) : null; }
        finally { PropVariantClear(ref value); }
    }

    [DllImport("ole32.dll", PreserveSig = false)]
    private static extern void PropVariantClear(ref PropVariant value);

    [StructLayout(LayoutKind.Sequential, Pack = 4)]
    private struct PropertyKey
    {
        public Guid fmtid; public uint pid;
        public PropertyKey(Guid fmtid, uint pid) { this.fmtid = fmtid; this.pid = pid; }
    }
    [StructLayout(LayoutKind.Explicit, Size = 24)]
    private struct PropVariant
    {
        [FieldOffset(0)] public ushort vt;
        [FieldOffset(8)] public IntPtr pointer;
    }
    [ComImport, Guid("00021401-0000-0000-C000-000000000046")]
    private class CShellLink { }
    [ComImport, InterfaceType(ComInterfaceType.InterfaceIsIUnknown), Guid("000214F9-0000-0000-C000-000000000046")]
    private interface IShellLinkW
    {
        void GetPath([Out, MarshalAs(UnmanagedType.LPWStr)] StringBuilder file, int max, IntPtr findData, uint flags);
        void GetIDList(out IntPtr idList);
        void SetIDList(IntPtr idList);
        void GetDescription([Out, MarshalAs(UnmanagedType.LPWStr)] StringBuilder name, int max);
        void SetDescription([MarshalAs(UnmanagedType.LPWStr)] string name);
        void GetWorkingDirectory([Out, MarshalAs(UnmanagedType.LPWStr)] StringBuilder dir, int max);
        void SetWorkingDirectory([MarshalAs(UnmanagedType.LPWStr)] string dir);
        void GetArguments([Out, MarshalAs(UnmanagedType.LPWStr)] StringBuilder args, int max);
        void SetArguments([MarshalAs(UnmanagedType.LPWStr)] string args);
        void GetHotkey(out short hotkey);
        void SetHotkey(short hotkey);
        void GetShowCmd(out int showCmd);
        void SetShowCmd(int showCmd);
        void GetIconLocation([Out, MarshalAs(UnmanagedType.LPWStr)] StringBuilder path, int max, out int index);
        void SetIconLocation([MarshalAs(UnmanagedType.LPWStr)] string path, int index);
        void SetRelativePath([MarshalAs(UnmanagedType.LPWStr)] string path, uint reserved);
        void Resolve(IntPtr hwnd, uint flags);
        void SetPath([MarshalAs(UnmanagedType.LPWStr)] string file);
    }
    [ComImport, InterfaceType(ComInterfaceType.InterfaceIsIUnknown), Guid("886D8EEB-8CF2-4446-8D02-CDBA1DBDCF99")]
    private interface IPropertyStore
    {
        void GetCount(out uint count);
        void GetAt(uint index, out PropertyKey key);
        void GetValue(ref PropertyKey key, out PropVariant value);
        void SetValue(ref PropertyKey key, ref PropVariant value);
        void Commit();
    }
}

/// <summary>Loading screen in the app's liquid glass style: dark teal scene, soft coloured light, glass sheen and a glowing progress capsule.</summary>
internal sealed class GlassSplash : Form
{
    private static readonly System.Drawing.Color Accent = System.Drawing.Color.FromArgb(44, 245, 160);
    private readonly System.Windows.Forms.Timer timer = new System.Windows.Forms.Timer();
    private readonly System.Drawing.Image mark;
    private float phase;

    internal GlassSplash()
    {
        Text = "StatsRader"; ClientSize = new System.Drawing.Size(500, 190);
        FormBorderStyle = FormBorderStyle.None; StartPosition = FormStartPosition.CenterScreen;
        BackColor = System.Drawing.Color.FromArgb(3, 24, 31); DoubleBuffered = true;
        Icon = System.Drawing.Icon.ExtractAssociatedIcon(Application.ExecutablePath);
        mark = LoadMark() ?? Icon.ToBitmap();
        timer.Interval = 16;
        timer.Tick += delegate { phase = (phase + 0.011f) % 1f; Invalidate(Track()); };
        timer.Start();
    }
    /// <summary>The flat logo, embedded in full resolution; the EXE icon alone is only 32 pixels.</summary>
    private static System.Drawing.Image LoadMark()
    {
        try
        {
            using (Stream stream = Assembly.GetExecutingAssembly().GetManifestResourceStream("statsrader-icon.png"))
                return stream == null ? null : new System.Drawing.Bitmap(stream);
        }
        catch { return null; }
    }
    private System.Drawing.Rectangle Track() { return new System.Drawing.Rectangle(30, 134, ClientSize.Width - 60, 8); }

    protected override void OnLoad(EventArgs e)
    {
        base.OnLoad(e);
        using (System.Drawing.Drawing2D.GraphicsPath shape = Rounded(new System.Drawing.RectangleF(0, 0, ClientSize.Width, ClientSize.Height), 20))
            Region = new System.Drawing.Region(shape);
    }
    protected override void OnPaint(PaintEventArgs e)
    {
        System.Drawing.Graphics g = e.Graphics;
        g.SmoothingMode = System.Drawing.Drawing2D.SmoothingMode.AntiAlias;
        g.InterpolationMode = System.Drawing.Drawing2D.InterpolationMode.HighQualityBicubic;
        g.TextRenderingHint = System.Drawing.Text.TextRenderingHint.AntiAliasGridFit;
        int w = ClientSize.Width, h = ClientSize.Height;
        using (var scene = new System.Drawing.Drawing2D.LinearGradientBrush(new System.Drawing.Rectangle(0, 0, w, h + 1),
            System.Drawing.Color.FromArgb(5, 34, 43), System.Drawing.Color.FromArgb(2, 11, 17), 90f)) g.FillRectangle(scene, 0, 0, w, h);
        Light(g, w * 0.12f, h * 0.25f, 230, System.Drawing.Color.FromArgb(110, 44, 245, 160));
        Light(g, w * 0.88f, -10, 210, System.Drawing.Color.FromArgb(80, 32, 196, 226));
        Light(g, w * 0.98f, h + 20, 230, System.Drawing.Color.FromArgb(70, 112, 92, 255));
        using (var sheen = new System.Drawing.Drawing2D.LinearGradientBrush(new System.Drawing.Rectangle(0, 0, w, h / 2 + 1),
            System.Drawing.Color.FromArgb(30, 255, 255, 255), System.Drawing.Color.FromArgb(0, 255, 255, 255), 90f)) g.FillRectangle(sheen, 0, 0, w, h / 2);

        g.DrawImage(mark, 30, 34, 58, 58);
        using (var title = new System.Drawing.Font("Segoe UI", 24, System.Drawing.FontStyle.Bold))
        using (var accent = new System.Drawing.SolidBrush(Accent)) g.DrawString("StatsRader", title, accent, 100, 30);
        using (var body = new System.Drawing.Font("Segoe UI", 10))
        using (var text = new System.Drawing.SolidBrush(System.Drawing.Color.FromArgb(205, 233, 225)))
            g.DrawString("Dein Bedwars Companion wird vorbereitet …", body, text, 104, 74);

        // Glass progress capsule with a glowing segment that sweeps across.
        System.Drawing.Rectangle track = Track();
        using (System.Drawing.Drawing2D.GraphicsPath capsule = Rounded(track, track.Height / 2f))
        {
            using (var glass = new System.Drawing.SolidBrush(System.Drawing.Color.FromArgb(34, 255, 255, 255))) g.FillPath(glass, capsule);
            System.Drawing.Region clip = g.Clip; g.SetClip(capsule, System.Drawing.Drawing2D.CombineMode.Intersect);
            float segment = 150, x = track.X - segment + (track.Width + segment) * phase;
            using (var brush = new System.Drawing.Drawing2D.LinearGradientBrush(new System.Drawing.RectangleF(x - 1, track.Y, segment + 2, track.Height),
                System.Drawing.Color.FromArgb(0, Accent), System.Drawing.Color.FromArgb(0, Accent), 0f))
            {
                var blend = new System.Drawing.Drawing2D.ColorBlend();
                blend.Colors = new[] { System.Drawing.Color.FromArgb(0, Accent), System.Drawing.Color.FromArgb(255, Accent), System.Drawing.Color.FromArgb(0, Accent) };
                blend.Positions = new[] { 0f, 0.5f, 1f };
                brush.InterpolationColors = blend;
                g.FillRectangle(brush, x, track.Y, segment, track.Height);
            }
            g.Clip = clip;
            using (var rim = new System.Drawing.Pen(System.Drawing.Color.FromArgb(60, 255, 255, 255), 1f)) g.DrawPath(rim, capsule);
        }
        // Bright glass rim around the window, stronger at the top.
        using (System.Drawing.Drawing2D.GraphicsPath edge = Rounded(new System.Drawing.RectangleF(0.5f, 0.5f, w - 1, h - 1), 20))
        using (var rimBrush = new System.Drawing.Drawing2D.LinearGradientBrush(new System.Drawing.Rectangle(0, 0, w, h + 1),
            System.Drawing.Color.FromArgb(120, 255, 255, 255), System.Drawing.Color.FromArgb(25, 255, 255, 255), 90f))
        using (var rimPen = new System.Drawing.Pen(rimBrush, 1.2f)) g.DrawPath(rimPen, edge);
    }
    private static void Light(System.Drawing.Graphics g, float x, float y, float radius, System.Drawing.Color color)
    {
        using (var path = new System.Drawing.Drawing2D.GraphicsPath())
        {
            path.AddEllipse(x - radius, y - radius, radius * 2, radius * 2);
            using (var brush = new System.Drawing.Drawing2D.PathGradientBrush(path))
            {
                brush.CenterColor = color;
                brush.SurroundColors = new[] { System.Drawing.Color.FromArgb(0, color) };
                g.FillPath(brush, path);
            }
        }
    }
    private static System.Drawing.Drawing2D.GraphicsPath Rounded(System.Drawing.RectangleF r, float radius)
    {
        var path = new System.Drawing.Drawing2D.GraphicsPath(); float d = radius * 2;
        path.AddArc(r.X, r.Y, d, d, 180, 90); path.AddArc(r.Right - d, r.Y, d, d, 270, 90);
        path.AddArc(r.Right - d, r.Bottom - d, d, d, 0, 90); path.AddArc(r.X, r.Bottom - d, d, d, 90, 90);
        path.CloseFigure(); return path;
    }
    protected override void Dispose(bool disposing)
    {
        if (disposing) { timer.Dispose(); mark.Dispose(); }
        base.Dispose(disposing);
    }
}
