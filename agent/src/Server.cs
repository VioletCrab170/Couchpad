// The phone link: UDP discovery + a TCP connection carrying one JSON
// message per line. A phone must prove it knows the 6-digit pairing code
// (HMAC of a random challenge) before anything else is accepted.
using System;
using System.Collections.Generic;
using System.Linq;
using System.Net;
using System.Net.NetworkInformation;
using System.Net.Sockets;
using System.Text;
using System.Threading;

namespace Couchpad.Agent
{
    public class Server
    {
        public const int TcpPort = 48520;
        public const int UdpPort = TcpPort + 1; // discovery always listens on the TCP port + 1
        public const string DiscoverProbe = "COUCHPAD?";

        readonly Config config;
        readonly int port;
        readonly Audio audio = new Audio();
        readonly Media media = new Media();
        readonly Input input = new Input();
        readonly List<Session> sessions = new List<Session>();
        readonly object gate = new object();
        int failedAttempts;
        DateTime lockedUntil = DateTime.MinValue;
        string lastState;
        string sentArtKey;

        public event Action<string> PhoneConnected;
        public event Action<string> PhoneDisconnected;

        public Server(Config config, int port) { this.config = config; this.port = port; }

        /// <summary>Loopback for tests (no firewall prompt); every interface otherwise.</summary>
        public static IPAddress Bind = IPAddress.Any;

        public string PcName { get { return Environment.MachineName; } }

        public int PhoneCount { get { lock (gate) return sessions.Count(s => s.Authed); } }

        public void Start()
        {
            var tcp = new TcpListener(Bind, port);
            tcp.Start();
            Log.Write("listening on TCP " + port + " and UDP " + (port + 1) + " as " + PcName);
            new Thread(() => AcceptLoop(tcp)) { IsBackground = true, Name = "accept" }.Start();
            new Thread(DiscoveryLoop) { IsBackground = true, Name = "discovery" }.Start();
            new Thread(StateLoop) { IsBackground = true, Name = "state" }.Start();
        }

        /// <summary>Forget every paired phone by changing the code.</summary>
        public void ResetCode()
        {
            config.Code = Config.NewCode();
            config.Save();
            lock (gate) foreach (var s in sessions.ToArray()) s.Close();
        }

        void AcceptLoop(TcpListener tcp)
        {
            while (true)
            {
                try
                {
                    var c = tcp.AcceptTcpClient();
                    c.NoDelay = true;
                    var s = new Session(this, c);
                    lock (gate) sessions.Add(s);
                    new Thread(s.Run) { IsBackground = true, Name = "phone" }.Start();
                }
                catch (Exception ex) { Log.Write("accept: " + ex.Message); Thread.Sleep(500); }
            }
        }

        void DiscoveryLoop()
        {
            UdpClient udp = null;
            try
            {
                udp = new UdpClient(new IPEndPoint(Bind, port + 1));
                udp.EnableBroadcast = true;
            }
            catch (Exception ex) { Log.Write("discovery unavailable: " + ex.Message); return; }
            while (true)
            {
                try
                {
                    var from = new IPEndPoint(IPAddress.Any, 0);
                    var data = udp.Receive(ref from);
                    if (Encoding.UTF8.GetString(data).Trim() != DiscoverProbe) continue;
                    var reply = Encoding.UTF8.GetBytes(Json.Write(Json.Obj("t", "couchpad", "name", PcName, "id", config.Id, "port", port, "v", 1)));
                    udp.Send(reply, reply.Length, from);
                }
                catch (Exception ex) { Log.Write("discovery: " + ex.Message); Thread.Sleep(200); }
            }
        }

        void StateLoop()
        {
            while (true)
            {
                try { if (PhoneCount > 0) PushState(false); }
                catch (Exception ex) { Log.Write("state: " + ex.Message); }
                Thread.Sleep(400);
            }
        }

        readonly object pushGate = new object();

        // Called from the state loop and from phone threads (after volume/mute); one at a time.
        void PushState(bool force)
        {
            lock (pushGate) PushStateLocked(force);
        }

        void PushStateLocked(bool force)
        {
            var np = media.Read();
            object m = null;
            if (np != null)
                m = Json.Obj("title", np.Title, "artist", np.Artist, "app", np.App, "playing", np.Playing,
                    "pos", np.PositionMs, "dur", np.DurationMs, "at", np.UpdatedMs, "art", np.ArtKey);
            string state = Json.Write(Json.Obj("t", "state", "vol", audio.Level, "muted", audio.Muted, "media", m));
            string art = null;
            if (np != null && np.ArtKey != null && (force || np.ArtKey != sentArtKey) && media.ArtJpegBase64 != null)
            {
                art = Json.Write(Json.Obj("t", "art", "key", np.ArtKey, "jpg", media.ArtJpegBase64));
                sentArtKey = np.ArtKey;
            }
            if (!force && state == lastState && art == null) return;
            lastState = state;
            Session[] targets;
            // Ready, not just Authed: a phone must get its "welcome" before any state.
            lock (gate) targets = sessions.Where(s => s.Ready).ToArray();
            foreach (var s in targets)
            {
                if (art != null) s.Send(art);
                s.Send(state);
            }
        }

        internal bool CheckCode(string nonce, string mac, out string reason)
        {
            lock (gate)
            {
                if (DateTime.UtcNow < lockedUntil) { reason = "Too many wrong codes. Try again in a minute."; return false; }
                if (Crypto.SameText(Crypto.Hmac(config.Code, nonce), mac)) { failedAttempts = 0; reason = null; return true; }
                if (++failedAttempts >= 5) { lockedUntil = DateTime.UtcNow.AddSeconds(60); failedAttempts = 0; }
                reason = "Wrong pairing code.";
                return false;
            }
        }

        internal void OnAuthed(Session s)
        {
            if (PhoneConnected != null) PhoneConnected(s.DeviceName);
            sentArtKey = null;
            PushState(true);
        }

        internal void OnClosed(Session s)
        {
            bool wasAuthed;
            lock (gate) { sessions.Remove(s); wasAuthed = s.Authed; }
            if (wasAuthed)
            {
                if (PcPhonesLeft() == 0) input.ReleaseAll();
                if (PhoneDisconnected != null) PhoneDisconnected(s.DeviceName);
            }
        }

        int PcPhonesLeft() { lock (gate) return sessions.Count(x => x.Authed); }

        internal string Handle(Session s, Dictionary<string, object> m)
        {
            string t = Json.Str(m, "t");
            if (t != "hid" && t != "ping" && t != "text") Log.Write("cmd " + t + " " + (Json.Str(m, "a") ?? Json.Str(m, "on") ?? Json.Str(m, "level") ?? ""));
            switch (t)
            {
                case "ping":
                    return Json.Write(Json.Obj("t", "pong", "n", Json.Num(m, "n", 0)));
                case "hid":
                    {
                        byte[] d;
                        try { d = Convert.FromBase64String(Json.Str(m, "d") ?? ""); } catch { return null; }
                        input.Apply((int)Json.Num(m, "id", 0), d);
                        return null;
                    }
                case "text":
                    input.Text(Json.Str(m, "s") ?? "");
                    return null;
                case "volume":
                    audio.SetLevel((int)Json.Num(m, "level", 0));
                    if (audio.Muted) audio.SetMuted(false);
                    PushState(false);
                    return null;
                case "mute":
                    audio.SetMuted(Json.Bool(m, "on"));
                    PushState(false);
                    return null;
                case "media":
                    {
                        bool ok = false;
                        try { ok = media.Control(Json.Str(m, "a")); } catch (Exception ex) { Log.Write("media control: " + ex.Message); }
                        return Json.Write(Json.Obj("t", "ack", "for", "media", "ok", ok));
                    }
                case "power":
                    {
                        string a = Json.Str(m, "a");
                        // Answer first: after sleep/shutdown there is nobody left to answer.
                        s.Send(Json.Write(Json.Obj("t", "ack", "for", "power", "a", a, "ok", true, "dry", Power.DryRun)));
                        ThreadPool.QueueUserWorkItem(_ => { Thread.Sleep(300); Power.Do(a); });
                        return null;
                    }
                default:
                    return null;
            }
        }

        internal Dictionary<string, object> Welcome(Session s)
        {
            int w, h, hz;
            Display.Primary(out w, out h, out hz);
            return Json.Obj("t", "welcome", "name", PcName, "id", config.Id, "mac", MacFor(s.LocalAddress),
                "screen", Json.Obj("w", w, "h", h, "hz", hz), "dry", Power.DryRun);
        }

        static string MacFor(IPAddress local)
        {
            try
            {
                foreach (var nic in NetworkInterface.GetAllNetworkInterfaces())
                {
                    if (nic.GetIPProperties().UnicastAddresses.Any(a => a.Address.Equals(local)))
                    {
                        var b = nic.GetPhysicalAddress().GetAddressBytes();
                        return string.Join(":", b.Select(x => x.ToString("X2")).ToArray());
                    }
                }
            }
            catch { }
            return null;
        }

        public string Code { get { return config.Code; } }

        public static IEnumerable<string> LocalAddresses()
        {
            return NetworkInterface.GetAllNetworkInterfaces()
                .Where(n => n.OperationalStatus == OperationalStatus.Up && n.NetworkInterfaceType != NetworkInterfaceType.Loopback
                    && n.GetIPProperties().GatewayAddresses.Count > 0)
                .SelectMany(n => n.GetIPProperties().UnicastAddresses)
                .Where(a => a.Address.AddressFamily == AddressFamily.InterNetwork)
                .Select(a => a.Address.ToString());
        }
    }

    internal class Session
    {
        readonly Server server;
        readonly TcpClient client;
        readonly NetworkStream stream;
        readonly object writeGate = new object();
        readonly string nonce = Crypto.Nonce();
        public volatile bool Authed;
        /// <summary>Welcome sent; state updates may follow.</summary>
        public volatile bool Ready;
        public string DeviceName = "phone";
        public IPAddress LocalAddress;

        public Session(Server server, TcpClient client)
        {
            this.server = server; this.client = client;
            stream = client.GetStream();
            LocalAddress = ((IPEndPoint)client.Client.LocalEndPoint).Address;
            if (LocalAddress.IsIPv4MappedToIPv6) LocalAddress = LocalAddress.MapToIPv4();
        }

        public void Send(string line)
        {
            try
            {
                var b = Encoding.UTF8.GetBytes(line + "\n");
                lock (writeGate) stream.Write(b, 0, b.Length);
            }
            catch { Close(); }
        }

        public void Close() { try { client.Close(); } catch { } }

        public void Run()
        {
            var remote = client.Client.RemoteEndPoint;
            try
            {
                client.ReceiveTimeout = 20000; // a phone pings every 2 s
                Send(Json.Write(Json.Obj("t", "hello", "name", server.PcName, "nonce", nonce, "v", 1)));
                var buf = new byte[64 * 1024];
                var pending = new StringBuilder();
                while (true)
                {
                    int n = stream.Read(buf, 0, buf.Length);
                    if (n <= 0) break;
                    pending.Append(Encoding.UTF8.GetString(buf, 0, n));
                    if (pending.Length > 4 * 1024 * 1024) break;
                    string all = pending.ToString();
                    int nl;
                    while ((nl = all.IndexOf('\n')) >= 0)
                    {
                        string line = all.Substring(0, nl).Trim();
                        all = all.Substring(nl + 1);
                        if (line.Length > 0 && !OnLine(line)) { Close(); return; }
                    }
                    pending.Clear(); pending.Append(all);
                }
            }
            catch (Exception ex) { if (Authed) Log.Write("phone link closed: " + ex.Message); }
            finally
            {
                Close();
                server.OnClosed(this);
                if (Authed) Log.Write(DeviceName + " disconnected (" + remote + ")");
            }
        }

        bool OnLine(string line)
        {
            var m = Json.Read(line);
            if (m == null) return true;
            if (!Authed)
            {
                if (Json.Str(m, "t") != "auth") return false;
                string reason;
                if (!server.CheckCode(nonce, Json.Str(m, "mac"), out reason))
                {
                    Log.Write("rejected " + client.Client.RemoteEndPoint + ": " + reason);
                    Send(Json.Write(Json.Obj("t", "denied", "reason", reason)));
                    return false;
                }
                Authed = true;
                DeviceName = Json.Str(m, "device") ?? "phone";
                Log.Write(DeviceName + " connected from " + client.Client.RemoteEndPoint);
                Send(Json.Write(server.Welcome(this)));
                Ready = true;
                server.OnAuthed(this);
                return true;
            }
            var reply = server.Handle(this, m);
            if (reply != null) Send(reply);
            return true;
        }
    }
}
