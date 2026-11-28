// Couchpad agent: a tray app that lets the Couchpad phone app control this PC over Wi-Fi.
//   CouchpadAgent.exe [--dry-run] [--console] [--code 123456] [--port 48520] [--no-tray]
using System;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Linq;
using System.Runtime.InteropServices;
using System.Threading;
using System.Windows.Forms;
using Microsoft.Win32;

namespace Couchpad.Agent
{
    public static class Display
    {
        [DllImport("user32.dll")] static extern bool EnumDisplaySettings(string device, int mode, ref DEVMODE dm);
        [StructLayout(LayoutKind.Sequential, CharSet = CharSet.Ansi)]
        struct DEVMODE
        {
            [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 32)] public string dmDeviceName;
            public short dmSpecVersion, dmDriverVersion, dmSize, dmDriverExtra;
            public int dmFields, dmPositionX, dmPositionY, dmDisplayOrientation, dmDisplayFixedOutput;
            public short dmColor, dmDuplex, dmYResolution, dmTTOption, dmCollate;
            [MarshalAs(UnmanagedType.ByValTStr, SizeConst = 32)] public string dmFormName;
            public short dmLogPixels;
            public int dmBitsPerPel, dmPelsWidth, dmPelsHeight, dmDisplayFlags, dmDisplayFrequency;
            public int dmICMMethod, dmICMIntent, dmMediaType, dmDitherType, dmReserved1, dmReserved2, dmPanningWidth, dmPanningHeight;
        }

        public static void Primary(out int w, out int h, out int hz)
        {
            var dm = new DEVMODE { dmSize = (short)Marshal.SizeOf(typeof(DEVMODE)) };
            if (EnumDisplaySettings(null, -1, ref dm)) { w = dm.dmPelsWidth; h = dm.dmPelsHeight; hz = dm.dmDisplayFrequency; }
            else { w = Screen.PrimaryScreen.Bounds.Width; h = Screen.PrimaryScreen.Bounds.Height; hz = 60; }
        }
    }

    static class Program
    {
        [DllImport("user32.dll")] static extern bool SetProcessDPIAware();
        const string RunKey = @"Software\Microsoft\Windows\CurrentVersion\Run";

        [STAThread]
        static int Main(string[] args)
        {
            bool tray = !args.Contains("--no-tray");
            Log.ToConsole = args.Contains("--console");
            Power.DryRun = args.Contains("--dry-run");
            if (args.Contains("--loopback")) Server.Bind = System.Net.IPAddress.Loopback;
            int port = Server.TcpPort;
            for (int i = 0; i < args.Length - 1; i++) if (args[i] == "--port") int.TryParse(args[i + 1], out port);

            bool created;
            var single = new Mutex(true, "Couchpad.Agent." + port, out created);
            if (!created) { Log.Write("already running"); return 1; }

            SetProcessDPIAware();
            var config = Config.Load();
            // A code given on the command line (tests) is used for this run only, never saved.
            for (int i = 0; i < args.Length - 1; i++) if (args[i] == "--code") config.Code = args[i + 1];

            var server = new Server(config, port);
            try { server.Start(); }
            catch (Exception ex) { Log.Write("could not start: " + ex.Message); MessageBox.Show("Couchpad couldn't start: " + ex.Message, "Couchpad"); return 2; }

            if (!tray) { Thread.Sleep(Timeout.Infinite); return 0; }

            Application.EnableVisualStyles();
            Application.SetCompatibleTextRenderingDefault(false);
            using (var app = new TrayApp(server)) Application.Run();
            GC.KeepAlive(single);
            return 0;
        }

        public static bool StartsWithWindows
        {
            get { using (var k = Registry.CurrentUser.OpenSubKey(RunKey)) return k != null && k.GetValue("Couchpad") != null; }
            set
            {
                using (var k = Registry.CurrentUser.CreateSubKey(RunKey))
                {
                    if (value) k.SetValue("Couchpad", "\"" + Application.ExecutablePath + "\" --quiet");
                    else k.DeleteValue("Couchpad", false);
                }
            }
        }
    }

    class TrayApp : IDisposable
    {
        readonly NotifyIcon icon;
        readonly Server server;
        readonly ToolStripMenuItem codeItem;
        readonly SynchronizationContext ui;

        public TrayApp(Server server)
        {
            this.server = server;
            ui = SynchronizationContext.Current ?? new WindowsFormsSynchronizationContext();
            var menu = new ContextMenuStrip();
            menu.Items.Add(new ToolStripMenuItem("Couchpad · " + server.PcName) { Enabled = false });
            codeItem = new ToolStripMenuItem("Pairing code: " + Pretty(server.Code), null, (s, e) => PairingWindow.ShowFor(server));
            menu.Items.Add(codeItem);
            menu.Items.Add("Pair a new phone…", null, (s, e) => PairingWindow.ShowFor(server));
            menu.Items.Add("Forget paired phones", null, (s, e) =>
            {
                if (MessageBox.Show("Phones will need the new code to connect again.", "Forget paired phones?", MessageBoxButtons.OKCancel) == DialogResult.OK)
                { server.ResetCode(); codeItem.Text = "Pairing code: " + Pretty(server.Code); PairingWindow.ShowFor(server); }
            });
            var startup = new ToolStripMenuItem("Start with Windows") { Checked = Program.StartsWithWindows, CheckOnClick = true };
            startup.CheckedChanged += (s, e) => Program.StartsWithWindows = startup.Checked;
            menu.Items.Add(startup);
            menu.Items.Add(new ToolStripSeparator());
            menu.Items.Add("Quit", null, (s, e) => { icon.Visible = false; Application.Exit(); });

            icon = new NotifyIcon { Icon = Brand.TrayIcon(), Text = "Couchpad agent", ContextMenuStrip = menu, Visible = true };
            icon.DoubleClick += (s, e) => PairingWindow.ShowFor(server);

            server.PhoneConnected += n => ui.Post(_ => { icon.Text = "Couchpad · " + n + " connected"; icon.ShowBalloonTip(2000, "Couchpad", n + " connected", ToolTipIcon.None); }, null);
            server.PhoneDisconnected += n => ui.Post(_ => icon.Text = "Couchpad agent", null);

            // Started by hand (not at sign-in): show the code so a phone can pair.
            if (!Environment.GetCommandLineArgs().Contains("--quiet")) PairingWindow.ShowFor(server);
        }

        static string Pretty(string code) { return code.Substring(0, 3) + " " + code.Substring(3); }

        public void Dispose() { icon.Visible = false; icon.Dispose(); }
    }

    static class Brand
    {
        // Same teal as the phone app (hsl 190 55% 32%).
        public static readonly Color Teal = Color.FromArgb(37, 117, 127);
        public static readonly Color Ink = Color.FromArgb(18, 30, 33);
        public static readonly Color Pale = Color.FromArgb(205, 241, 248);

        public static Icon TrayIcon()
        {
            var bmp = new Bitmap(32, 32);
            using (var g = Graphics.FromImage(bmp))
            {
                g.SmoothingMode = SmoothingMode.AntiAlias;
                using (var b = new SolidBrush(Teal)) g.FillEllipse(b, 1, 1, 30, 30);
                using (var p = new Pen(Color.White, 3f)) g.DrawEllipse(p, 7, 7, 18, 18);
                g.FillEllipse(Brushes.White, 13, 13, 6, 6);
            }
            return Icon.FromHandle(bmp.GetHicon());
        }
    }

    class PairingWindow : Form
    {
        static PairingWindow open;

        public static void ShowFor(Server s)
        {
            if (open != null && !open.IsDisposed) { open.Close(); }
            open = new PairingWindow(s);
            open.Show();
            open.Activate();
        }

        PairingWindow(Server s)
        {
            Text = "Couchpad — pair your phone";
            Icon = Brand.TrayIcon();
            FormBorderStyle = FormBorderStyle.FixedSingle; MaximizeBox = false; MinimizeBox = false;
            StartPosition = FormStartPosition.CenterScreen;
            ClientSize = new Size(460, 330);
            BackColor = Brand.Ink; ForeColor = Color.White;
            Font = new Font("Segoe UI", 10.5f);

            var title = new Label { Text = "Pair your phone", Font = new Font("Segoe UI Semibold", 16f), AutoSize = true, Location = new Point(28, 24) };
            var hint = new Label
            {
                Text = "Open Couchpad on your phone, tap the PC name at the top, choose " + s.PcName + " under \"On your Wi-Fi\", and enter this code:",
                Location = new Point(30, 66), Size = new Size(400, 48), ForeColor = Color.FromArgb(190, 215, 220)
            };
            var code = new Label
            {
                Text = s.Code.Substring(0, 3) + " " + s.Code.Substring(3),
                Font = new Font("Segoe UI Semibold", 38f), ForeColor = Brand.Pale, AutoSize = false, TextAlign = ContentAlignment.MiddleCenter,
                Location = new Point(30, 124), Size = new Size(400, 80), BackColor = Color.FromArgb(28, 52, 57)
            };
            var addrs = string.Join("  ·  ", Server.LocalAddresses().ToArray());
            var net = new Label
            {
                Text = "This PC: " + (addrs.Length > 0 ? addrs : "no network") + "\nBoth devices must be on the same Wi-Fi. If Windows asks, allow Couchpad on private networks.",
                Location = new Point(30, 220), Size = new Size(400, 60), ForeColor = Color.FromArgb(150, 180, 186), Font = new Font("Segoe UI", 9f)
            };
            var done = new Button { Text = "Done", Location = new Point(340, 282), Size = new Size(90, 32), FlatStyle = FlatStyle.Flat, BackColor = Brand.Teal, ForeColor = Color.White };
            done.FlatAppearance.BorderSize = 0;
            done.Click += (a, b) => Close();
            Controls.AddRange(new Control[] { title, hint, code, net, done });
            AcceptButton = done;
        }
    }
}
