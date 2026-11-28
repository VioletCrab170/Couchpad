// Turns the phone's HID reports (the same bytes it sends over Bluetooth)
// into real Windows keyboard and mouse input with SendInput.
using System;
using System.Collections.Generic;
using System.Runtime.InteropServices;

namespace Couchpad.Agent
{
    public class Input
    {
        [StructLayout(LayoutKind.Sequential)]
        struct MOUSEINPUT { public int dx, dy; public uint mouseData, dwFlags, time; public IntPtr extra; }
        [StructLayout(LayoutKind.Sequential)]
        struct KEYBDINPUT { public ushort wVk, wScan; public uint dwFlags, time; public IntPtr extra; }
        [StructLayout(LayoutKind.Explicit)]
        struct INPUTUNION { [FieldOffset(0)] public MOUSEINPUT mi; [FieldOffset(0)] public KEYBDINPUT ki; }
        [StructLayout(LayoutKind.Sequential)]
        struct INPUT { public uint type; public INPUTUNION u; }

        [DllImport("user32.dll", SetLastError = true)] static extern uint SendInput(uint n, INPUT[] inputs, int size);
        [DllImport("user32.dll")] static extern uint MapVirtualKey(uint code, uint mapType);

        const uint INPUT_MOUSE = 0, INPUT_KEYBOARD = 1;
        const uint KEYEVENTF_EXTENDEDKEY = 0x1, KEYEVENTF_KEYUP = 0x2, KEYEVENTF_UNICODE = 0x4;
        const uint MOUSEEVENTF_MOVE = 0x1, MOUSEEVENTF_LEFTDOWN = 0x2, MOUSEEVENTF_LEFTUP = 0x4,
            MOUSEEVENTF_RIGHTDOWN = 0x8, MOUSEEVENTF_RIGHTUP = 0x10, MOUSEEVENTF_MIDDLEDOWN = 0x20,
            MOUSEEVENTF_MIDDLEUP = 0x40, MOUSEEVENTF_WHEEL = 0x800, MOUSEEVENTF_HWHEEL = 0x1000;

        // Modifier bits in the keyboard report -> virtual keys.
        static readonly ushort[] ModVk = { 0xA2, 0xA0, 0xA4, 0x5B, 0xA3, 0xA1, 0xA5, 0x5C };
        static readonly bool[] ModExt = { false, false, false, true, true, false, true, true };

        static readonly Dictionary<int, ushort> KeyVk = BuildKeyMap();
        static readonly HashSet<ushort> Extended = new HashSet<ushort> {
            0x21, 0x22, 0x23, 0x24, 0x25, 0x26, 0x27, 0x28, 0x2D, 0x2E, 0x5D, 0x5B, 0x5C, 0x6F, 0x90 };

        static Dictionary<int, ushort> BuildKeyMap()
        {
            var m = new Dictionary<int, ushort>();
            for (int i = 0; i < 26; i++) m[0x04 + i] = (ushort)(0x41 + i);       // A-Z
            for (int i = 0; i < 9; i++) m[0x1E + i] = (ushort)(0x31 + i);        // 1-9
            m[0x27] = 0x30;                                                       // 0
            m[0x28] = 0x0D; m[0x29] = 0x1B; m[0x2A] = 0x08; m[0x2B] = 0x09; m[0x2C] = 0x20;
            m[0x2D] = 0xBD; m[0x2E] = 0xBB; m[0x2F] = 0xDB; m[0x30] = 0xDD; m[0x31] = 0xDC;
            m[0x33] = 0xBA; m[0x34] = 0xDE; m[0x35] = 0xC0; m[0x36] = 0xBC; m[0x37] = 0xBE; m[0x38] = 0xBF;
            m[0x39] = 0x14;                                                       // Caps Lock
            for (int i = 0; i < 12; i++) m[0x3A + i] = (ushort)(0x70 + i);       // F1-F12
            m[0x49] = 0x2D; m[0x4A] = 0x24; m[0x4B] = 0x21; m[0x4C] = 0x2E; m[0x4D] = 0x23; m[0x4E] = 0x22;
            m[0x4F] = 0x27; m[0x50] = 0x25; m[0x51] = 0x28; m[0x52] = 0x26;      // arrows
            m[0x65] = 0x5D;                                                       // context menu
            return m;
        }

        static readonly Dictionary<int, ushort> ConsumerVk = new Dictionary<int, ushort> {
            { 0xCD, 0xB3 }, { 0xB5, 0xB0 }, { 0xB6, 0xB1 }, { 0xB7, 0xB2 },
            { 0xE2, 0xAD }, { 0xE9, 0xAF }, { 0xEA, 0xAE } };

        int prevMods;
        readonly HashSet<int> prevKeys = new HashSet<int>();
        int prevButtons;
        int prevConsumer;
        readonly object gate = new object();

        /// <summary>Applies one report. Returns false for unknown reports.</summary>
        public bool Apply(int id, byte[] d)
        {
            lock (gate)
            {
                switch (id)
                {
                    case 1: if (d.Length < 8) return false; Keyboard(d); return true;
                    case 2: if (d.Length < 5) return false; Mouse(d); return true;
                    case 3: if (d.Length < 2) return false; Consumer(d[0] | (d[1] << 8)); return true;
                    case 4: return true; // power keys go through the explicit "power" message instead
                    default: return false;
                }
            }
        }

        /// <summary>Types text in any language (not limited to a US keyboard).</summary>
        public void Text(string s)
        {
            var list = new List<INPUT>();
            foreach (char c in s.Replace("\r\n", "\n"))
            {
                if (c == '\n') { list.Add(Key(0x0D, false, false)); list.Add(Key(0x0D, true, false)); continue; }
                list.Add(Unicode(c, false)); list.Add(Unicode(c, true));
            }
            Send(list);
        }

        void Keyboard(byte[] d)
        {
            int mods = d[0];
            var keys = new HashSet<int>();
            for (int i = 2; i < 8; i++) if (d[i] != 0) keys.Add(d[i]);
            var list = new List<INPUT>();
            // Releases first (keys, then modifiers), then presses (modifiers, then keys).
            foreach (int k in prevKeys) if (!keys.Contains(k) && KeyVk.ContainsKey(k)) list.Add(Key(KeyVk[k], true, Extended.Contains(KeyVk[k])));
            for (int b = 0; b < 8; b++) if ((prevMods & (1 << b)) != 0 && (mods & (1 << b)) == 0) list.Add(Key(ModVk[b], true, ModExt[b]));
            for (int b = 0; b < 8; b++) if ((prevMods & (1 << b)) == 0 && (mods & (1 << b)) != 0) list.Add(Key(ModVk[b], false, ModExt[b]));
            foreach (int k in keys) if (!prevKeys.Contains(k) && KeyVk.ContainsKey(k)) list.Add(Key(KeyVk[k], false, Extended.Contains(KeyVk[k])));
            prevMods = mods;
            prevKeys.Clear(); foreach (int k in keys) prevKeys.Add(k);
            Send(list);
        }

        void Mouse(byte[] d)
        {
            int buttons = d[0];
            int dx = (sbyte)d[1], dy = (sbyte)d[2], wheel = (sbyte)d[3], pan = (sbyte)d[4];
            var list = new List<INPUT>();
            if (dx != 0 || dy != 0) list.Add(MouseEv(MOUSEEVENTF_MOVE, dx, dy, 0));
            ButtonEdge(list, buttons, 0x1, MOUSEEVENTF_LEFTDOWN, MOUSEEVENTF_LEFTUP);
            ButtonEdge(list, buttons, 0x2, MOUSEEVENTF_RIGHTDOWN, MOUSEEVENTF_RIGHTUP);
            ButtonEdge(list, buttons, 0x4, MOUSEEVENTF_MIDDLEDOWN, MOUSEEVENTF_MIDDLEUP);
            if (wheel != 0) list.Add(MouseEv(MOUSEEVENTF_WHEEL, 0, 0, (uint)(wheel * 120)));
            if (pan != 0) list.Add(MouseEv(MOUSEEVENTF_HWHEEL, 0, 0, (uint)(pan * 120)));
            prevButtons = buttons;
            Send(list);
        }

        void ButtonEdge(List<INPUT> list, int buttons, int bit, uint down, uint up)
        {
            bool was = (prevButtons & bit) != 0, now = (buttons & bit) != 0;
            if (now && !was) list.Add(MouseEv(down, 0, 0, 0));
            if (!now && was) list.Add(MouseEv(up, 0, 0, 0));
        }

        void Consumer(int usage)
        {
            // Act on the press edge only, like a keyboard's media key.
            if (usage != 0 && usage != prevConsumer && ConsumerVk.ContainsKey(usage))
            {
                ushort vk = ConsumerVk[usage];
                Send(new List<INPUT> { Key(vk, false, true), Key(vk, true, true) });
            }
            prevConsumer = usage;
        }

        /// <summary>Lets go of everything, e.g. when the phone disconnects mid-press.</summary>
        public void ReleaseAll()
        {
            lock (gate)
            {
                Keyboard(new byte[8]);
                Mouse(new byte[5]);
                prevConsumer = 0;
            }
        }

        static INPUT Key(ushort vk, bool up, bool ext)
        {
            var i = new INPUT { type = INPUT_KEYBOARD };
            i.u.ki.wVk = vk;
            i.u.ki.wScan = (ushort)MapVirtualKey(vk, 0);
            i.u.ki.dwFlags = (up ? KEYEVENTF_KEYUP : 0) | (ext ? KEYEVENTF_EXTENDEDKEY : 0);
            return i;
        }

        static INPUT Unicode(char c, bool up)
        {
            var i = new INPUT { type = INPUT_KEYBOARD };
            i.u.ki.wScan = c;
            i.u.ki.dwFlags = KEYEVENTF_UNICODE | (up ? KEYEVENTF_KEYUP : 0);
            return i;
        }

        static INPUT MouseEv(uint flags, int dx, int dy, uint data)
        {
            var i = new INPUT { type = INPUT_MOUSE };
            i.u.mi.dx = dx; i.u.mi.dy = dy; i.u.mi.dwFlags = flags; i.u.mi.mouseData = data;
            return i;
        }

        static void Send(List<INPUT> list)
        {
            if (list.Count == 0) return;
            SendInput((uint)list.Count, list.ToArray(), Marshal.SizeOf(typeof(INPUT)));
        }
    }
}
