// Now playing, through Windows' media sessions (the same source as the
// volume flyout's media controls): title, artist, app, position, artwork.
using System;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Drawing.Imaging;
using System.IO;
using System.Threading;
using Windows.Foundation;
using Windows.Media.Control;
using Windows.Storage.Streams;

namespace Couchpad.Agent
{
    public class NowPlaying
    {
        public string Title, Artist, App, ArtKey;
        public bool Playing;
        public long PositionMs, DurationMs, UpdatedMs; // UpdatedMs: unix ms when PositionMs was true
    }

    public class Media
    {
        GlobalSystemMediaTransportControlsSessionManager manager;
        string lastArtKey;
        public string ArtJpegBase64 { get; private set; }
        public string ArtKey { get; private set; }

        static T Wait<T>(IAsyncOperation<T> op, int timeoutMs)
        {
            var until = DateTime.UtcNow.AddMilliseconds(timeoutMs);
            while (op.Status == AsyncStatus.Started)
            {
                if (DateTime.UtcNow > until) { op.Cancel(); throw new TimeoutException(); }
                Thread.Sleep(2);
            }
            if (op.Status != AsyncStatus.Completed) throw new InvalidOperationException("WinRT call " + op.Status);
            return op.GetResults();
        }

        GlobalSystemMediaTransportControlsSession Session()
        {
            if (manager == null) manager = Wait(GlobalSystemMediaTransportControlsSessionManager.RequestAsync(), 3000);
            return manager.GetCurrentSession();
        }

        public NowPlaying Read()
        {
            try
            {
                var s = Session();
                if (s == null) return null;
                var p = Wait(s.TryGetMediaPropertiesAsync(), 2000);
                var info = s.GetPlaybackInfo();
                var tl = s.GetTimelineProperties();
                var np = new NowPlaying
                {
                    Title = p.Title ?? "",
                    Artist = string.IsNullOrEmpty(p.Artist) ? (p.AlbumTitle ?? "") : p.Artist,
                    App = FriendlyApp(s.SourceAppUserModelId),
                    Playing = info.PlaybackStatus == GlobalSystemMediaTransportControlsSessionPlaybackStatus.Playing,
                    PositionMs = (long)tl.Position.TotalMilliseconds,
                    DurationMs = (long)(tl.EndTime - tl.StartTime).TotalMilliseconds,
                    UpdatedMs = tl.LastUpdatedTime.ToUnixTimeMilliseconds(),
                };
                string key = np.App + "|" + np.Title + "|" + np.Artist;
                if (key != lastArtKey)
                {
                    lastArtKey = key;
                    ArtJpegBase64 = p.Thumbnail != null ? ReadArt(p.Thumbnail) : null;
                    ArtKey = ArtJpegBase64 != null ? key.GetHashCode().ToString("x8") : null;
                }
                np.ArtKey = ArtKey;
                if (string.IsNullOrEmpty(np.Title)) return null;
                return np;
            }
            catch (Exception ex)
            {
                Log.Write("media read failed: " + ex.Message);
                manager = null;
                return null;
            }
        }

        static string ReadArt(IRandomAccessStreamReference r)
        {
            try
            {
                var stream = Wait(r.OpenReadAsync(), 3000);
                var size = (uint)stream.Size;
                if (size == 0 || size > 8 * 1024 * 1024) return null;
                var reader = new DataReader(stream.GetInputStreamAt(0));
                Wait(reader.LoadAsync(size), 3000);
                var bytes = new byte[size];
                reader.ReadBytes(bytes);
                using (var src = Image.FromStream(new MemoryStream(bytes)))
                using (var dst = new Bitmap(256, 256))
                {
                    // Centre-crop to a square, like album art.
                    int side = Math.Min(src.Width, src.Height);
                    var crop = new Rectangle((src.Width - side) / 2, (src.Height - side) / 2, side, side);
                    using (var g = Graphics.FromImage(dst))
                    {
                        g.InterpolationMode = InterpolationMode.HighQualityBicubic;
                        g.DrawImage(src, new Rectangle(0, 0, 256, 256), crop, GraphicsUnit.Pixel);
                    }
                    var ms = new MemoryStream();
                    var jpeg = Array.Find(ImageCodecInfo.GetImageEncoders(), c => c.FormatID == ImageFormat.Jpeg.Guid);
                    var ps = new EncoderParameters(1);
                    ps.Param[0] = new EncoderParameter(System.Drawing.Imaging.Encoder.Quality, 82L);
                    dst.Save(ms, jpeg, ps);
                    return Convert.ToBase64String(ms.ToArray());
                }
            }
            catch (Exception ex)
            {
                Log.Write("artwork failed: " + ex.Message);
                return null;
            }
        }

        public bool Control(string action)
        {
            var s = Session();
            if (s == null) return false;
            IAsyncOperation<bool> op;
            switch (action)
            {
                case "play_pause": op = s.TryTogglePlayPauseAsync(); break;
                case "next": op = s.TrySkipNextAsync(); break;
                case "prev": op = s.TrySkipPreviousAsync(); break;
                default: return false;
            }
            return Wait(op, 2000);
        }

        /// <summary>"Spotify.exe" -> "Spotify", "Microsoft.ZuneMusic_8wekyb3d8bbwe!Microsoft.ZuneMusic" -> "ZuneMusic".</summary>
        public static string FriendlyApp(string aumid)
        {
            if (string.IsNullOrEmpty(aumid)) return "";
            string a = aumid;
            int bang = a.IndexOf('!');
            if (bang > 0) a = a.Substring(0, bang);
            int us = a.IndexOf('_');
            if (us > 0) a = a.Substring(0, us);
            if (a.EndsWith(".exe", StringComparison.OrdinalIgnoreCase)) a = a.Substring(0, a.Length - 4);
            int dot = a.LastIndexOf('.');
            if (dot >= 0 && dot < a.Length - 1) a = a.Substring(dot + 1);
            int slash = a.LastIndexOfAny(new[] { '\\', '/' });
            if (slash >= 0) a = a.Substring(slash + 1);
            switch (a.ToLowerInvariant())
            {
                case "chrome": return "Chrome";
                case "msedge": return "Edge";
                case "firefox": return "Firefox";
                case "spotify": return "Spotify";
                case "vlc": return "VLC";
                case "zunemusic": return "Media Player";
                case "zunevideo": return "Movies & TV";
            }
            // Strip a leading numeric publisher prefix such as "18496Starpine".
            int i = 0;
            while (i < a.Length && char.IsDigit(a[i])) i++;
            return a.Substring(i);
        }
    }
}
