// Lock, sleep, restart, shut down. In dry-run mode (tests) it only logs.
using System;
using System.Diagnostics;
using System.Runtime.InteropServices;

namespace Couchpad.Agent
{
    public static class Power
    {
        [DllImport("user32.dll")] static extern bool LockWorkStation();
        [DllImport("powrprof.dll")] static extern bool SetSuspendState(bool hibernate, bool force, bool disableWake);

        public static bool DryRun;

        public static bool Do(string action)
        {
            if (DryRun) { Log.Write("power (dry run): " + action); return true; }
            Log.Write("power: " + action);
            switch (action)
            {
                case "lock": return LockWorkStation();
                case "sleep": return SetSuspendState(false, false, false);
                case "restart": Process.Start(new ProcessStartInfo("shutdown", "/r /t 0") { CreateNoWindow = true, UseShellExecute = false }); return true;
                case "shutdown": Process.Start(new ProcessStartInfo("shutdown", "/s /hybrid /t 0") { CreateNoWindow = true, UseShellExecute = false }); return true;
                default: return false;
            }
        }
    }
}
