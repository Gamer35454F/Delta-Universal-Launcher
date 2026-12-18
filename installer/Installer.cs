// Instalador y desinstalador de Delta Universal Launcher (C# 5, .NET Framework 4.8: viene con Windows 10/11).
// Se compila dos veces (ver la tarea «installer» de build.gradle):
//   - con /define:UNINSTALLER sale «Desinstalar.exe»;
//   - sin ella sale el instalador, que lleva dentro el launcher (app.zip), el desinstalador y el logo.
// Se instala solo para el usuario (%LOCALAPPDATA%\Programs): no pide permisos de administrador.
//
// Opciones (para instalaciones automáticas y pruebas):
//   /silent  /dir=RUTA  /nodesktop  /nolaunch  /shot=archivo.png      (instalador)
//   /silent  /purge                                                  (desinstalador: /purge borra también los datos)

using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.IO;
using System.IO.Compression;
using System.Reflection;
using System.Runtime.InteropServices;
using System.Threading;
using System.Windows.Forms;
using Microsoft.Win32;

[assembly: AssemblyProduct("Delta Universal Launcher")]
#if UNINSTALLER
[assembly: AssemblyTitle("Desinstalar Delta Universal Launcher")]
#else
[assembly: AssemblyTitle("Instalar Delta Universal Launcher")]
#endif

namespace DeltaSetup
{
    static class Info
    {
        public const string Name = "Delta Universal Launcher";
        public const string ExeName = "Instance Launcher.exe";
        public const string ProcessName = "Instance Launcher";
        public const string UninstallerName = "Desinstalar.exe";
        public const string RegKey = @"Software\Microsoft\Windows\CurrentVersion\Uninstall\DeltaUniversalLauncher";

        public static string DefaultDir()
        {
            return Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "Programs", Name);
        }

        public static string StartMenuLink()
        {
            return Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.Programs), Name + ".lnk");
        }

        public static string DesktopLink()
        {
            return Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.DesktopDirectory), Name + ".lnk");
        }

        /** Datos del launcher (ajustes, caché, registro): los guarda el propio launcher, no el instalador. */
        public static string DataDir()
        {
            return Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), ".instancelauncher");
        }

        /** Carpeta de la instalación anterior, si la hay. */
        public static string InstalledDir()
        {
            try
            {
                using (RegistryKey k = Registry.CurrentUser.OpenSubKey(RegKey))
                {
                    string d = k == null ? null : k.GetValue("InstallLocation") as string;
                    return d != null && File.Exists(Path.Combine(d, ExeName)) ? d : null;
                }
            }
            catch (Exception)
            {
                return null;
            }
        }

        public static string InstalledVersion()
        {
            try
            {
                using (RegistryKey k = Registry.CurrentUser.OpenSubKey(RegKey))
                {
                    return k == null ? null : k.GetValue("DisplayVersion") as string;
                }
            }
            catch (Exception)
            {
                return null;
            }
        }
    }

    class Options
    {
        public bool Silent, NoDesktop, NoLaunch, Purge;
        public string Dir, Shot;

        public static Options Parse(string[] args)
        {
            Options o = new Options();
            foreach (string a in args)
            {
                string s = a.Trim();
                string low = s.ToLowerInvariant();
                if (low == "/silent" || low == "/s") o.Silent = true;
                else if (low == "/nodesktop") o.NoDesktop = true;
                else if (low == "/nolaunch") o.NoLaunch = true;
                else if (low == "/purge") o.Purge = true;
                else if (low.StartsWith("/dir=")) o.Dir = s.Substring(5).Trim('"');
                else if (low.StartsWith("/shot=")) o.Shot = s.Substring(6).Trim('"');
            }
            return o;
        }
    }

    static class Program
    {
        [STAThread]
        static int Main(string[] args)
        {
            Options o = Options.Parse(args);
            Application.EnableVisualStyles();
            Application.SetCompatibleTextRenderingDefault(false);
#if UNINSTALLER
            return Uninstaller.Run(o);
#else
            if (o.Silent)
            {
                try
                {
                    string dir = Core.ChooseDir(o.Dir ?? Info.InstalledDir() ?? Info.DefaultDir());
                    Core.CloseRunning(dir, true);
                    Core.Install(dir, !o.NoDesktop, null);
                    if (!o.NoLaunch) Core.Launch(dir);
                    return 0;
                }
                catch (Exception e)
                {
                    try { File.WriteAllText(Path.Combine(Path.GetTempPath(), "delta-setup-error.txt"), e.ToString()); } catch (Exception) { }
                    return 1;
                }
            }
            Application.Run(new SetupForm(o));
            return 0;
#endif
        }
    }

    static class Core
    {
        /** Si la carpeta elegida ya tiene otras cosas, se instala en una subcarpeta (nunca se mezcla ni se borra nada ajeno). */
        public static string ChooseDir(string dir)
        {
            dir = Path.GetFullPath(dir.Trim());
            if (Directory.Exists(dir) && !File.Exists(Path.Combine(dir, Info.ExeName)))
            {
                bool empty = Directory.GetFileSystemEntries(dir).Length == 0;
                if (!empty && !string.Equals(Path.GetFileName(dir.TrimEnd('\\')), Info.Name, StringComparison.OrdinalIgnoreCase))
                    dir = Path.Combine(dir, Info.Name);
            }
            return dir;
        }

        /** Launchers abiertos desde esa carpeta (o de los que no se puede saber la carpeta). */
        public static List<Process> Running(string dir)
        {
            List<Process> list = new List<Process>();
            foreach (Process p in Process.GetProcessesByName(Info.ProcessName))
            {
                string path = null;
                try { path = p.MainModule.FileName; } catch (Exception) { }
                if (path == null || path.StartsWith(dir.TrimEnd('\\') + "\\", StringComparison.OrdinalIgnoreCase)) list.Add(p);
            }
            return list;
        }

        public static void CloseRunning(string dir, bool force)
        {
            foreach (Process p in Running(dir))
            {
                if (!force) throw new InvalidOperationException("El launcher está abierto.");
                try
                {
                    p.Kill();
                    p.WaitForExit(8000);
                }
                catch (Exception) { }
            }
        }

        /** Copia el launcher, el desinstalador, los accesos directos y lo registra en «Aplicaciones» de Windows. */
        public static void Install(string dir, bool desktop, Action<long, long> progress)
        {
            Directory.CreateDirectory(dir);
            string root = Path.GetFullPath(dir).TrimEnd('\\') + "\\";
            // Versión anterior: solo lo que pone el instalador (los datos del jugador están en %APPDATA%).
            foreach (string sub in new string[] { "app", "runtime" })
            {
                string p = Path.Combine(dir, sub);
                if (Directory.Exists(p)) Directory.Delete(p, true);
            }
            DeleteFile(Path.Combine(dir, Info.ExeName));

            Assembly asm = Assembly.GetExecutingAssembly();
            long total = 0, done = 0;
            using (Stream s = asm.GetManifestResourceStream("app.zip"))
            using (ZipArchive zip = new ZipArchive(s, ZipArchiveMode.Read))
            {
                foreach (ZipArchiveEntry e in zip.Entries) total += e.Length;
                byte[] buf = new byte[1 << 16];
                foreach (ZipArchiveEntry e in zip.Entries)
                {
                    string dest = Path.GetFullPath(Path.Combine(dir, e.FullName.Replace('/', '\\')));
                    if (!dest.StartsWith(root, StringComparison.OrdinalIgnoreCase)) continue; // nada fuera de la carpeta
                    if (e.FullName.EndsWith("/"))
                    {
                        Directory.CreateDirectory(dest);
                        continue;
                    }
                    Directory.CreateDirectory(Path.GetDirectoryName(dest));
                    using (Stream input = e.Open())
                    using (FileStream output = new FileStream(dest, FileMode.Create, FileAccess.Write))
                    {
                        int n;
                        while ((n = input.Read(buf, 0, buf.Length)) > 0)
                        {
                            output.Write(buf, 0, n);
                            done += n;
                            if (progress != null) progress(done, total);
                        }
                    }
                }
            }

            string uninstaller = Path.Combine(dir, Info.UninstallerName);
            using (Stream s = asm.GetManifestResourceStream("uninstall.exe"))
            using (FileStream f = new FileStream(uninstaller, FileMode.Create, FileAccess.Write))
            {
                s.CopyTo(f);
            }

            string exe = Path.Combine(dir, Info.ExeName);
            Shortcut(Info.StartMenuLink(), exe, dir);
            if (desktop) Shortcut(Info.DesktopLink(), exe, dir);
            else DeleteFile(Info.DesktopLink());

            using (RegistryKey k = Registry.CurrentUser.CreateSubKey(Info.RegKey))
            {
                k.SetValue("DisplayName", Info.Name);
                k.SetValue("DisplayVersion", BuildInfo.Version);
                k.SetValue("Publisher", Info.Name);
                k.SetValue("DisplayIcon", "\"" + exe + "\",0");
                k.SetValue("InstallLocation", dir);
                k.SetValue("UninstallString", "\"" + uninstaller + "\"");
                k.SetValue("QuietUninstallString", "\"" + uninstaller + "\" /silent");
                k.SetValue("InstallDate", DateTime.Now.ToString("yyyyMMdd"));
                k.SetValue("EstimatedSize", (int) Math.Min(int.MaxValue, (total + 1023) / 1024), RegistryValueKind.DWord);
                k.SetValue("NoModify", 1, RegistryValueKind.DWord);
                k.SetValue("NoRepair", 1, RegistryValueKind.DWord);
            }
        }

        public static void Launch(string dir)
        {
            ProcessStartInfo psi = new ProcessStartInfo(Path.Combine(dir, Info.ExeName));
            psi.WorkingDirectory = dir;
            psi.UseShellExecute = true;
            Process.Start(psi);
        }

        static void Shortcut(string link, string target, string dir)
        {
            Directory.CreateDirectory(Path.GetDirectoryName(link));
            Type t = Type.GetTypeFromProgID("WScript.Shell");
            object shell = Activator.CreateInstance(t);
            try
            {
                dynamic sh = shell;
                dynamic lnk = sh.CreateShortcut(link);
                lnk.TargetPath = target;
                lnk.WorkingDirectory = dir;
                lnk.IconLocation = target + ",0";
                lnk.Description = Info.Name;
                lnk.Save();
                Marshal.FinalReleaseComObject(lnk);
            }
            finally
            {
                Marshal.FinalReleaseComObject(shell);
            }
        }

        public static void DeleteFile(string path)
        {
            try { if (File.Exists(path)) File.Delete(path); } catch (Exception) { }
        }

        public static Image Logo()
        {
            using (Stream s = Assembly.GetExecutingAssembly().GetManifestResourceStream("logo.png"))
            {
                return s == null ? null : new Bitmap(s);
            }
        }
    }

#if UNINSTALLER
    static class Uninstaller
    {
        public static int Run(Options o)
        {
            string dir = Path.GetDirectoryName(Application.ExecutablePath);
            if (!File.Exists(Path.Combine(dir, Info.ExeName)) && !Directory.Exists(Path.Combine(dir, "runtime")))
            {
                if (!o.Silent) MessageBox.Show("Esta carpeta no parece una instalación de " + Info.Name + ".", Info.Name,
                        MessageBoxButtons.OK, MessageBoxIcon.Warning);
                return 1;
            }
            if (!o.Silent && MessageBox.Show("¿Desinstalar " + Info.Name + "?\n\nTus instancias de Minecraft no se tocan.", "Desinstalar",
                    MessageBoxButtons.YesNo, MessageBoxIcon.Question, MessageBoxDefaultButton.Button2) != DialogResult.Yes)
                return 0;

            List<Process> running = Core.Running(dir);
            if (running.Count > 0)
            {
                if (!o.Silent && MessageBox.Show("El launcher está abierto. ¿Cerrarlo para continuar?", "Desinstalar",
                        MessageBoxButtons.YesNo, MessageBoxIcon.Question) != DialogResult.Yes)
                    return 0;
                Core.CloseRunning(dir, true);
            }

            bool purge = o.Purge;
            if (!o.Silent && Directory.Exists(Info.DataDir()))
                purge = MessageBox.Show("¿Borrar también tus ajustes y la caché del launcher?\n\n(" + Info.DataDir() + ")\n\n"
                        + "Si vas a volver a instalarlo, elige «No».", "Desinstalar",
                        MessageBoxButtons.YesNo, MessageBoxIcon.Question, MessageBoxDefaultButton.Button2) == DialogResult.Yes;

            try
            {
                foreach (string sub in new string[] { "app", "runtime" })
                {
                    string p = Path.Combine(dir, sub);
                    if (Directory.Exists(p)) Directory.Delete(p, true);
                }
                Core.DeleteFile(Path.Combine(dir, Info.ExeName));
                foreach (string link in new string[] { Info.StartMenuLink(), Info.DesktopLink() }) Core.DeleteFile(link);
                try { Registry.CurrentUser.DeleteSubKeyTree(Info.RegKey, false); } catch (Exception) { }
                if (purge && Directory.Exists(Info.DataDir())) Directory.Delete(Info.DataDir(), true);
            }
            catch (Exception e)
            {
                if (!o.Silent) MessageBox.Show("No se pudo desinstalar del todo:\n" + e.Message, Info.Name, MessageBoxButtons.OK, MessageBoxIcon.Error);
                return 1;
            }

            // Este programa no puede borrarse a sí mismo mientras se ejecuta: lo hace cmd unos segundos después
            // (y la carpeta, solo si queda vacía).
            ProcessStartInfo psi = new ProcessStartInfo("cmd.exe", "/c ping 127.0.0.1 -n 3 >nul & del /f /q \""
                    + Application.ExecutablePath + "\" & rmdir \"" + dir + "\"");
            psi.CreateNoWindow = true;
            psi.UseShellExecute = false;
            psi.WindowStyle = ProcessWindowStyle.Hidden;
            Process.Start(psi);
            if (!o.Silent) MessageBox.Show(Info.Name + " se desinstaló.", "Desinstalar", MessageBoxButtons.OK, MessageBoxIcon.Information);
            return 0;
        }
    }
#else
    /** Barra de progreso fina, como la del launcher. */
    class Bar : Control
    {
        double value;

        public Bar()
        {
            SetStyle(ControlStyles.AllPaintingInWmPaint | ControlStyles.OptimizedDoubleBuffer | ControlStyles.UserPaint | ControlStyles.ResizeRedraw, true);
        }

        public double Value
        {
            get { return value; }
            set { this.value = Math.Max(0, Math.Min(1, value)); Invalidate(); }
        }

        protected override void OnPaint(PaintEventArgs e)
        {
            Graphics g = e.Graphics;
            g.SmoothingMode = SmoothingMode.AntiAlias;
            g.Clear(Parent.BackColor);
            using (Brush b = new SolidBrush(Color.FromArgb(40, 40, 48))) FillRound(g, b, new RectangleF(0, 0, Width - 1, Height - 1));
            float w = (float) ((Width - 1) * value);
            if (w > Height) using (Brush b = new SolidBrush(Color.White)) FillRound(g, b, new RectangleF(0, 0, w, Height - 1));
        }

        static void FillRound(Graphics g, Brush b, RectangleF r)
        {
            float d = r.Height;
            using (GraphicsPath p = new GraphicsPath())
            {
                p.AddArc(r.X, r.Y, d, d, 90, 180);
                p.AddArc(r.Right - d, r.Y, d, d, 270, 180);
                p.CloseFigure();
                g.FillPath(b, p);
            }
        }
    }

    class SetupForm : Form
    {
        static readonly Color Bg = Color.Black;
        static readonly Color Field = Color.FromArgb(22, 22, 28);
        static readonly Color Muted = Color.FromArgb(0x9A, 0x9A, 0xA3);
        static readonly Color Line = Color.FromArgb(52, 52, 60);
        static readonly Color Ok = Color.FromArgb(0x66, 0xBB, 0x6A);

        readonly Options options;
        readonly TextBox dirBox = new TextBox();
        readonly Button browse = new Button();
        readonly CheckBox desktopBox = new CheckBox();
        readonly CheckBox launchBox = new CheckBox();
        readonly Bar bar = new Bar();
        readonly Label status = new Label();
        readonly Button primary = new Button();
        readonly Button cancel = new Button();
        bool working, finished;
        string installedTo;

        [DllImport("dwmapi.dll")]
        static extern int DwmSetWindowAttribute(IntPtr hwnd, int attr, ref int value, int size);

        public SetupForm(Options o)
        {
            options = o;
            string previous = Info.InstalledDir();
            string prevVersion = Info.InstalledVersion();

            SuspendLayout();
            AutoScaleDimensions = new SizeF(96F, 96F);
            AutoScaleMode = AutoScaleMode.Dpi;
            Font = new Font("Segoe UI", 9F);
            Text = previous != null ? "Actualizar " + Info.Name : "Instalar " + Info.Name;
            FormBorderStyle = FormBorderStyle.FixedSingle;
            MaximizeBox = false;
            StartPosition = FormStartPosition.CenterScreen;
            ClientSize = new Size(560, 336);
            BackColor = Bg;
            ForeColor = Color.White;
            try { Icon = Icon.ExtractAssociatedIcon(Application.ExecutablePath); } catch (Exception) { }

            PictureBox logo = new PictureBox();
            logo.Image = Core.Logo();
            logo.SizeMode = PictureBoxSizeMode.Zoom;
            logo.SetBounds(28, 24, 60, 60);
            Controls.Add(logo);

            Label title = new Label();
            title.Text = Info.Name;
            title.Font = new Font("Segoe UI", 17F, FontStyle.Bold);
            title.AutoSize = true;
            title.Location = new Point(100, 24);
            Controls.Add(title);

            Label version = new Label();
            version.Text = previous != null && prevVersion != null && prevVersion != BuildInfo.Version
                    ? "Se actualizará de la versión " + prevVersion + " a la " + BuildInfo.Version
                    : "Versión " + BuildInfo.Version;
            version.ForeColor = Muted;
            version.AutoSize = true;
            version.Location = new Point(102, 62);
            Controls.Add(version);

            Panel sep = new Panel();
            sep.BackColor = Line;
            sep.SetBounds(28, 100, 504, 1);
            Controls.Add(sep);

            Label where = new Label();
            where.Text = "Carpeta de instalación";
            where.AutoSize = true;
            where.Location = new Point(26, 118);
            Controls.Add(where);

            dirBox.Text = previous ?? Info.DefaultDir();
            dirBox.BackColor = Field;
            dirBox.ForeColor = Color.White;
            dirBox.BorderStyle = BorderStyle.FixedSingle;
            dirBox.SetBounds(28, 142, 404, 28);
            Controls.Add(dirBox);

            Style(browse, false);
            browse.Text = "Cambiar...";
            browse.SetBounds(442, 140, 90, 28);
            browse.Click += delegate
            {
                using (FolderBrowserDialog d = new FolderBrowserDialog())
                {
                    d.Description = "Elige dónde instalar " + Info.Name;
                    d.SelectedPath = Directory.Exists(dirBox.Text) ? dirBox.Text : "";
                    if (d.ShowDialog(this) == DialogResult.OK) dirBox.Text = Core.ChooseDir(d.SelectedPath);
                }
            };
            Controls.Add(browse);

            Label note = new Label();
            note.Text = "Se instala solo para tu usuario: no hace falta ser administrador.";
            note.ForeColor = Muted;
            note.AutoSize = true;
            note.Location = new Point(26, 176);
            Controls.Add(note);

            desktopBox.Text = "Crear acceso directo en el escritorio";
            desktopBox.Checked = previous == null || File.Exists(Info.DesktopLink());
            desktopBox.AutoSize = true;
            desktopBox.Location = new Point(28, 206);
            Controls.Add(desktopBox);

            launchBox.Text = "Abrir el launcher al terminar";
            launchBox.Checked = true;
            launchBox.AutoSize = true;
            launchBox.Location = new Point(28, 232);
            Controls.Add(launchBox);

            bar.SetBounds(28, 266, 504, 6);
            bar.Visible = false;
            Controls.Add(bar);

            status.ForeColor = Muted;
            status.AutoSize = false;
            status.SetBounds(26, 278, 504, 20);
            Controls.Add(status);

            Style(cancel, false);
            cancel.Text = "Cancelar";
            cancel.SetBounds(332, 292, 96, 32);
            cancel.Click += delegate { if (!working) Close(); };
            Controls.Add(cancel);

            Style(primary, true);
            primary.Text = previous != null ? "Actualizar" : "Instalar";
            primary.SetBounds(436, 292, 96, 32);
            primary.Click += delegate { OnPrimary(); };
            Controls.Add(primary);
            AcceptButton = primary;

            ResumeLayout(false);
            PerformLayout();
        }

        static void Style(Button b, bool main)
        {
            b.FlatStyle = FlatStyle.Flat;
            b.Cursor = Cursors.Hand;
            b.UseVisualStyleBackColor = false;
            b.BackColor = main ? Color.White : Color.Black;
            b.ForeColor = main ? Color.Black : Color.White;
            b.FlatAppearance.BorderColor = main ? Color.White : Line;
            b.FlatAppearance.MouseOverBackColor = main ? Color.FromArgb(225, 225, 230) : Color.FromArgb(28, 28, 34);
            b.FlatAppearance.MouseDownBackColor = main ? Color.FromArgb(200, 200, 206) : Color.FromArgb(40, 40, 48);
            if (main) b.Font = new Font("Segoe UI", 9F, FontStyle.Bold);
        }

        protected override void OnHandleCreated(EventArgs e)
        {
            base.OnHandleCreated(e);
            try
            {
                int on = 1; // barra de título oscura (Windows 10 2004+ y 11)
                if (DwmSetWindowAttribute(Handle, 20, ref on, 4) != 0) DwmSetWindowAttribute(Handle, 19, ref on, 4);
            }
            catch (Exception) { }
        }

        protected override void OnShown(EventArgs e)
        {
            base.OnShown(e);
            ActiveControl = primary;
            dirBox.SelectionStart = dirBox.Text.Length;
            dirBox.SelectionLength = 0;
            if (options.Shot != null)
            {
                using (Bitmap bmp = new Bitmap(ClientSize.Width, ClientSize.Height))
                {
                    DrawToBitmap(bmp, new Rectangle(0, 0, bmp.Width, bmp.Height));
                    bmp.Save(options.Shot);
                }
                Close();
            }
        }

        protected override void OnFormClosing(FormClosingEventArgs e)
        {
            if (working) e.Cancel = true;
            base.OnFormClosing(e);
        }

        void OnPrimary()
        {
            if (finished)
            {
                if (launchBox.Checked && installedTo != null)
                {
                    try { Core.Launch(installedTo); } catch (Exception ex) { MessageBox.Show(this, "No se pudo abrir el launcher: " + ex.Message, Info.Name); }
                }
                Close();
                return;
            }
            if (working) return;
            string dir;
            try
            {
                dir = Core.ChooseDir(dirBox.Text);
            }
            catch (Exception)
            {
                MessageBox.Show(this, "La carpeta no es válida.", Info.Name, MessageBoxButtons.OK, MessageBoxIcon.Warning);
                return;
            }
            if (Core.Running(dir).Count > 0)
            {
                if (MessageBox.Show(this, "El launcher está abierto. ¿Cerrarlo para continuar?", Info.Name,
                        MessageBoxButtons.YesNo, MessageBoxIcon.Question) != DialogResult.Yes)
                    return;
                Core.CloseRunning(dir, true);
            }

            working = true;
            dirBox.Enabled = browse.Enabled = desktopBox.Enabled = primary.Enabled = cancel.Enabled = false;
            bar.Visible = true;
            bar.Value = 0;
            status.Text = "Instalando...";
            bool desktop = desktopBox.Checked;
            Thread t = new Thread(delegate ()
            {
                Exception error = null;
                try
                {
                    long last = 0;
                    Core.Install(dir, desktop, delegate (long done, long total)
                    {
                        long now = Environment.TickCount;
                        if (now - last < 40 && done < total) return;
                        last = now;
                        double v = total > 0 ? (double) done / total : 1;
                        BeginInvoke((MethodInvoker) delegate { bar.Value = v; status.Text = "Instalando... " + (int) (v * 100) + " %"; });
                    });
                }
                catch (Exception ex)
                {
                    error = ex;
                }
                BeginInvoke((MethodInvoker) delegate { Done(dir, error); });
            });
            t.IsBackground = true;
            t.Start();
        }

        void Done(string dir, Exception error)
        {
            working = false;
            if (error != null)
            {
                bar.Visible = false;
                status.Text = "";
                dirBox.Enabled = browse.Enabled = desktopBox.Enabled = primary.Enabled = cancel.Enabled = true;
                MessageBox.Show(this, "No se pudo instalar:\n" + error.Message, Info.Name, MessageBoxButtons.OK, MessageBoxIcon.Error);
                return;
            }
            finished = true;
            installedTo = dir;
            bar.Value = 1;
            status.ForeColor = Ok;
            status.Text = "Instalado. Lo encontrarás en el menú Inicio" + (desktopBox.Checked ? " y en el escritorio." : ".");
            primary.Text = "Terminar";
            primary.Enabled = true;
            cancel.Visible = false;
            primary.Focus();
        }
    }
#endif
}
