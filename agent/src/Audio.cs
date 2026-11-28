// System volume through Core Audio (default speakers).
using System;
using System.Runtime.InteropServices;

namespace Couchpad.Agent
{
    public class Audio
    {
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

        IAudioEndpointVolume ep;
        DateTime acquired = DateTime.MinValue;
        readonly object gate = new object();

        IAudioEndpointVolume Endpoint()
        {
            // Re-acquire now and then so switching speakers/headphones is picked up.
            if (ep == null || (DateTime.UtcNow - acquired).TotalSeconds > 5)
            {
                var en = (IMMDeviceEnumerator)new MMDeviceEnumeratorCom();
                IMMDevice dev;
                Marshal.ThrowExceptionForHR(en.GetDefaultAudioEndpoint(0, 1, out dev));
                var iid = typeof(IAudioEndpointVolume).GUID;
                object o;
                Marshal.ThrowExceptionForHR(dev.Activate(ref iid, 23, IntPtr.Zero, out o));
                ep = (IAudioEndpointVolume)o;
                acquired = DateTime.UtcNow;
            }
            return ep;
        }

        /// <summary>Volume 0-100, or -1 when there is no audio device.</summary>
        public int Level
        {
            get
            {
                lock (gate)
                {
                    try { float l; Endpoint().GetMasterVolumeLevelScalar(out l); return (int)Math.Round(l * 100); }
                    catch { ep = null; return -1; }
                }
            }
        }

        public bool Muted
        {
            get
            {
                lock (gate)
                {
                    try { bool m; Endpoint().GetMute(out m); return m; }
                    catch { ep = null; return false; }
                }
            }
        }

        public void SetLevel(int level)
        {
            lock (gate)
            {
                var g = Guid.Empty;
                Endpoint().SetMasterVolumeLevelScalar(Math.Max(0, Math.Min(100, level)) / 100f, ref g);
            }
        }

        public void SetMuted(bool on)
        {
            lock (gate)
            {
                var g = Guid.Empty;
                Endpoint().SetMute(on, ref g);
            }
        }
    }
}
