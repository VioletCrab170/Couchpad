// Couchpad end-to-end harness (Windows).
// Opens a small focused window, records every raw keyboard / mouse / HID
// report Windows receives (tagged with the device it came from), the text
// typed into the window, and the system volume, as JSON lines.
using System;
using System.Collections.Generic;
using System.Drawing;
using System.IO;
using System.Runtime.InteropServices;
using System.Text;
using System.Windows.Forms;

namespace CouchpadE2E
{
    public class HarnessForm : Form
    {
        const int WM_INPUT = 0x00FF;
        const int RIM_TYPEMOUSE = 0, RIM_TYPEKEYBOARD = 1, RIM_TYPEHID = 2;
        const uint RIDEV_INPUTSINK = 0x00000100;
        const uint RID_INPUT = 0x10000003;
        const uint RIDI_DEVICENAME = 0x20000007;

        [StructLayout(LayoutKind.Sequential)]
        struct RAWINPUTDEVICE { public ushort UsagePage; public ushort Usage; public uint Flags; public IntPtr Target; }
        [StructLayout(LayoutKind.Sequential)]
        struct RAWINPUTHEADER { public uint Type; public uint Size; public IntPtr Device; public IntPtr WParam; }
        [StructLayout(LayoutKind.Sequential)]
        struct RECT { public int L, T, R, B; }

        [DllImport("user32.dll", SetLastError = true)] static extern bool RegisterRawInputDevices(RAWINPUTDEVICE[] d, uint n, uint size);
        [DllImport("user32.dll")] static extern uint GetRawInputData(IntPtr h, uint cmd, IntPtr data, ref uint size, uint headerSize);
        [DllImport("user32.dll", CharSet = CharSet.Unicode)] static extern uint GetRawInputDeviceInfo(IntPtr dev, uint cmd, StringBuilder data, ref uint size);
        [DllImport("user32.dll")] static extern bool ClipCursor(ref RECT r);
        [DllImport("user32.dll")] static extern bool ClipCursor(IntPtr r);
        [DllImport("user32.dll")] static extern bool SetCursorPos(int x, int y);

        readonly StreamWriter log;
        readonly DateTime started = DateTime.UtcNow;
        readonly Dictionary<IntPtr, string> names = new Dictionary<IntPtr, string>();
        readonly Label typed;
        readonly Label status;
        readonly Timer timer;
        readonly string stopFile;
        readonly int timeoutSec;
        readonly bool clip;
        readonly Volume volume;
        float lastLevel = -1; bool lastMute;
        int events;

        public HarnessForm(string logPath, string stopFile, int timeoutSec, bool clip)
        {
            this.stopFile = stopFile; this.timeoutSec = timeoutSec; this.clip = clip;
            log = new StreamWriter(logPath, false, new UTF8Encoding(false)) { AutoFlush = true };
            Text = "Couchpad E2E target";
            TopMost = true; KeyPreview = true; ShowInTaskbar = true;
            StartPosition = FormStartPosition.Manual;
            var wa = Screen.PrimaryScreen.WorkingArea;
            Bounds = new Rectangle(wa.Left + wa.Width / 2 - 320, wa.Top + wa.Height / 2 - 200, 640, 400);
            BackColor = Color.FromArgb(18, 30, 33); ForeColor = Color.White;
            Font = new Font("Segoe UI", 12f);
            status = new Label { Dock = DockStyle.Top, Height = 80, Padding = new Padding(16), Text = "Recording input from the phone. Don't touch the keyboard or mouse." };
            typed = new Label { Dock = DockStyle.Fill, Padding = new Padding(16), Font = new Font("Consolas", 18f), Text = "" };
            Controls.Add(typed); Controls.Add(status);
            KeyPress += (s, e) => { typed.Text += e.KeyChar; Write("{\"kind\":\"char\",\"code\":" + (int)e.KeyChar + "}"); e.Handled = true; };
            try { volume = new Volume(); } catch (Exception ex) { Write("{\"kind\":\"note\",\"text\":\"volume unavailable: " + Esc(ex.Message) + "\"}"); }
            timer = new Timer { Interval = 40 };
            timer.Tick += Tick;
        }

        protected override void OnShown(EventArgs e)
        {
            base.OnShown(e);
            var devs = new[] {
                new RAWINPUTDEVICE { UsagePage = 0x01, Usage = 0x06, Flags = RIDEV_INPUTSINK, Target = Handle }, // keyboard
                new RAWINPUTDEVICE { UsagePage = 0x01, Usage = 0x02, Flags = RIDEV_INPUTSINK, Target = Handle }, // mouse
                new RAWINPUTDEVICE { UsagePage = 0x0C, Usage = 0x01, Flags = RIDEV_INPUTSINK, Target = Handle }, // consumer control
                new RAWINPUTDEVICE { UsagePage = 0x01, Usage = 0x80, Flags = RIDEV_INPUTSINK, Target = Handle }, // system control
            };
            bool ok = RegisterRawInputDevices(devs, (uint)devs.Length, (uint)Marshal.SizeOf(typeof(RAWINPUTDEVICE)));
            if (!ok)
            {
                // System control can't always be registered; retry without it.
                ok = RegisterRawInputDevices(new[] { devs[0], devs[1], devs[2] }, 3, (uint)Marshal.SizeOf(typeof(RAWINPUTDEVICE)));
                Write("{\"kind\":\"note\",\"text\":\"system-control raw input unavailable\"}");
            }
            Write("{\"kind\":\"ready\",\"rawinput\":" + (ok ? "true" : "false") + "}");
            Activate();
            if (clip) SetCursorPos(Left + Width / 2, Top + Height / 2);
            timer.Start();
        }

        void Tick(object s, EventArgs e)
        {
            if (clip && ContainsFocus) { var r = new RECT { L = Left + 20, T = Top + 60, R = Right - 20, B = Bottom - 20 }; ClipCursor(ref r); }
            if (volume != null)
            {
                try
                {
                    float lv = volume.Level; bool m = volume.Muted;
                    if (Math.Abs(lv - lastLevel) > 0.0001f || m != lastMute)
                    {
                        Write("{\"kind\":\"volume\",\"level\":" + lv.ToString("0.0000", System.Globalization.CultureInfo.InvariantCulture) + ",\"mute\":" + (m ? "true" : "false") + "}");
                        lastLevel = lv; lastMute = m;
                    }
                }
                catch { }
            }
            status.Text = "Recording input from the phone. Don't touch the keyboard or mouse.\r\nEvents: " + events;
            if (File.Exists(stopFile) || (DateTime.UtcNow - started).TotalSeconds > timeoutSec) Close();
        }

        protected override void OnFormClosed(FormClosedEventArgs e)
        {
            ClipCursor(IntPtr.Zero);
            Write("{\"kind\":\"end\"}");
            log.Dispose();
            base.OnFormClosed(e);
        }

        string DeviceName(IntPtr h)
        {
            string n;
            if (names.TryGetValue(h, out n)) return n;
            uint size = 0;
            GetRawInputDeviceInfo(h, RIDI_DEVICENAME, null, ref size);
            var sb = new StringBuilder((int)size + 1);
            GetRawInputDeviceInfo(h, RIDI_DEVICENAME, sb, ref size);
            n = h == IntPtr.Zero ? "(injected)" : sb.ToString();
            names[h] = n;
            return n;
        }

        protected override void WndProc(ref Message m)
        {
            if (m.Msg == WM_INPUT) HandleInput(m.LParam);
            base.WndProc(ref m);
        }

        void HandleInput(IntPtr hRaw)
        {
            uint hdr = (uint)Marshal.SizeOf(typeof(RAWINPUTHEADER));
            uint size = 0;
            GetRawInputData(hRaw, RID_INPUT, IntPtr.Zero, ref size, hdr);
            if (size == 0) return;
            IntPtr buf = Marshal.AllocHGlobal((int)size);
            try
            {
                if (GetRawInputData(hRaw, RID_INPUT, buf, ref size, hdr) != size) return;
                var h = (RAWINPUTHEADER)Marshal.PtrToStructure(buf, typeof(RAWINPUTHEADER));
                IntPtr body = IntPtr.Add(buf, (int)hdr);
                string dev = Esc(DeviceName(h.Device));
                if (h.Type == RIM_TYPEKEYBOARD)
                {
                    // RAWKEYBOARD: MakeCode u16, Flags u16, Reserved u16, VKey u16, Message u32, ExtraInfo u32
                    int flags = Marshal.ReadInt16(body, 2) & 0xFFFF;
                    int vkey = Marshal.ReadInt16(body, 6) & 0xFFFF;
                    Write("{\"kind\":\"key\",\"vk\":" + vkey + ",\"up\":" + ((flags & 1) != 0 ? "true" : "false") + ",\"dev\":\"" + dev + "\"}");
                }
                else if (h.Type == RIM_TYPEMOUSE)
                {
                    // RAWMOUSE: Flags u16, (pad u16), ButtonFlags u16, ButtonData u16, RawButtons u32, LastX i32, LastY i32, Extra u32
                    int bflags = Marshal.ReadInt16(body, 4) & 0xFFFF;
                    short bdata = Marshal.ReadInt16(body, 6);
                    int x = Marshal.ReadInt32(body, 12);
                    int y = Marshal.ReadInt32(body, 16);
                    Write("{\"kind\":\"mouse\",\"dx\":" + x + ",\"dy\":" + y + ",\"buttons\":" + bflags + ",\"data\":" + bdata + ",\"dev\":\"" + dev + "\"}");
                }
                else if (h.Type == RIM_TYPEHID)
                {
                    // RAWHID: SizeHid u32, Count u32, then Count reports of SizeHid bytes
                    int sz = Marshal.ReadInt32(body, 0);
                    int count = Marshal.ReadInt32(body, 4);
                    var sb = new StringBuilder();
                    for (int i = 0; i < sz * count; i++) sb.Append((Marshal.ReadByte(body, 8 + i)).ToString("X2"));
                    Write("{\"kind\":\"hid\",\"bytes\":\"" + sb + "\",\"dev\":\"" + dev + "\"}");
                }
            }
            finally { Marshal.FreeHGlobal(buf); }
        }

        void Write(string json)
        {
            events++;
            double t = (DateTime.UtcNow - started).TotalMilliseconds;
            log.WriteLine("{\"t\":" + ((long)t) + "," + json.Substring(1));
        }

        static string Esc(string s) { return s.Replace("\\", "\\\\").Replace("\"", "\\\""); }

        [STAThread]
        public static void Run(string logPath, string stopFile, int timeoutSec, bool clip)
        {
            Application.EnableVisualStyles();
            Application.Run(new HarnessForm(logPath, stopFile, timeoutSec, clip));
        }
    }

    // ---- Core Audio: read the default speaker's volume and mute ----
    [ComImport, Guid("BCDE0395-E52F-467C-8E3D-C4579291692E")] class MMDeviceEnumeratorCom { }

    [ComImport, Guid("A95664D2-9614-4F35-A746-DE8DB63617E6"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    interface IMMDeviceEnumerator
    {
        int NotImpl1();
        [PreserveSig] int GetDefaultAudioEndpoint(int dataFlow, int role, out IMMDevice device);
    }

    [ComImport, Guid("D666063F-1587-4E43-81F1-B948E807363F"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    interface IMMDevice
    {
        [PreserveSig] int Activate(ref Guid iid, int clsCtx, IntPtr activationParams, [MarshalAs(UnmanagedType.IUnknown)] out object iface);
    }

    [ComImport, Guid("5CDF2C82-841E-4546-9722-0CF74078229A"), InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    interface IAudioEndpointVolume
    {
        int RegisterControlChangeNotify(IntPtr p);
        int UnregisterControlChangeNotify(IntPtr p);
        int GetChannelCount(out uint c);
        int SetMasterVolumeLevel(float l, ref Guid g);
        int SetMasterVolumeLevelScalar(float l, ref Guid g);
        int GetMasterVolumeLevel(out float l);
        int GetMasterVolumeLevelScalar(out float l);
        int SetChannelVolumeLevel(uint c, float l, ref Guid g);
        int SetChannelVolumeLevelScalar(uint c, float l, ref Guid g);
        int GetChannelVolumeLevel(uint c, out float l);
        int GetChannelVolumeLevelScalar(uint c, out float l);
        int SetMute([MarshalAs(UnmanagedType.Bool)] bool m, ref Guid g);
        int GetMute([MarshalAs(UnmanagedType.Bool)] out bool m);
    }

    class Volume
    {
        readonly IAudioEndpointVolume ep;
        public Volume()
        {
            var en = (IMMDeviceEnumerator)new MMDeviceEnumeratorCom();
            IMMDevice dev;
            Marshal.ThrowExceptionForHR(en.GetDefaultAudioEndpoint(0 /*render*/, 1 /*multimedia*/, out dev));
            var iid = typeof(IAudioEndpointVolume).GUID;
            object o;
            Marshal.ThrowExceptionForHR(dev.Activate(ref iid, 23 /*CLSCTX_ALL*/, IntPtr.Zero, out o));
            ep = (IAudioEndpointVolume)o;
        }
        public float Level { get { float l; ep.GetMasterVolumeLevelScalar(out l); return l; } }
        public bool Muted { get { bool m; ep.GetMute(out m); return m; } }
    }
}
