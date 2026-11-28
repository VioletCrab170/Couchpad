using System;
using System.Collections.Generic;
using System.IO;
using System.Security.Cryptography;
using System.Text;

namespace Couchpad.Agent
{
    /// <summary>Agent identity and pairing code, kept in %APPDATA%\Couchpad\agent.json.</summary>
    public class Config
    {
        public string Id;
        public string Code;
        static string Dir { get { return Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "Couchpad"); } }
        static string FilePath { get { return Path.Combine(Dir, "agent.json"); } }

        public static Config Load()
        {
            var c = new Config();
            try
            {
                var m = Json.Read(File.ReadAllText(FilePath));
                c.Id = Json.Str(m, "id");
                c.Code = Json.Str(m, "code");
            }
            catch { }
            if (string.IsNullOrEmpty(c.Id)) c.Id = Guid.NewGuid().ToString("N").Substring(0, 12);
            if (string.IsNullOrEmpty(c.Code) || c.Code.Length != 6) c.Code = NewCode();
            c.Save();
            return c;
        }

        public void Save()
        {
            Directory.CreateDirectory(Dir);
            File.WriteAllText(FilePath, Json.Write(Json.Obj("id", Id, "code", Code)));
        }

        public static string NewCode()
        {
            var b = new byte[4];
            using (var r = RandomNumberGenerator.Create()) r.GetBytes(b);
            return (BitConverter.ToUInt32(b, 0) % 1000000).ToString("D6");
        }
    }

    public static class Log
    {
        static readonly object gate = new object();
        public static bool ToConsole;
        static string FilePath { get { return Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "Couchpad", "agent.log"); } }

        public static void Write(string msg)
        {
            string line = DateTime.Now.ToString("yyyy-MM-dd HH:mm:ss.fff") + "  " + msg;
            lock (gate)
            {
                if (ToConsole) Console.WriteLine(line);
                try
                {
                    var fi = new FileInfo(FilePath);
                    if (fi.Exists && fi.Length > 2 * 1024 * 1024) fi.Delete();
                    File.AppendAllText(FilePath, line + Environment.NewLine);
                }
                catch { }
            }
        }
    }

    public static class Crypto
    {
        public static string Hmac(string code, string nonce)
        {
            using (var h = new HMACSHA256(Encoding.UTF8.GetBytes(code)))
            {
                var mac = h.ComputeHash(Encoding.UTF8.GetBytes(nonce));
                var sb = new StringBuilder();
                foreach (var b in mac) sb.Append(b.ToString("x2"));
                return sb.ToString();
            }
        }

        public static string Nonce()
        {
            var b = new byte[16];
            using (var r = RandomNumberGenerator.Create()) r.GetBytes(b);
            var sb = new StringBuilder();
            foreach (var x in b) sb.Append(x.ToString("x2"));
            return sb.ToString();
        }

        /// <summary>Compares in constant time so the code can't be guessed by timing.</summary>
        public static bool SameText(string a, string b)
        {
            if (a == null || b == null || a.Length != b.Length) return false;
            int diff = 0;
            for (int i = 0; i < a.Length; i++) diff |= a[i] ^ b[i];
            return diff == 0;
        }
    }
}
