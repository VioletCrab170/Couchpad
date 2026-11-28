// Small helpers around the .NET Framework JSON serializer (C# 5, no packages).
using System;
using System.Collections.Generic;
using System.Web.Script.Serialization;

namespace Couchpad.Agent
{
    public static class Json
    {
        static readonly JavaScriptSerializer S = new JavaScriptSerializer { MaxJsonLength = 16 * 1024 * 1024 };

        public static string Write(object o) { return S.Serialize(o); }

        public static Dictionary<string, object> Read(string line)
        {
            try { return S.Deserialize<Dictionary<string, object>>(line); }
            catch { return null; }
        }

        public static string Str(Dictionary<string, object> m, string key)
        {
            object v;
            return m != null && m.TryGetValue(key, out v) && v != null ? Convert.ToString(v, System.Globalization.CultureInfo.InvariantCulture) : null;
        }

        public static long Num(Dictionary<string, object> m, string key, long fallback)
        {
            object v;
            if (m == null || !m.TryGetValue(key, out v) || v == null) return fallback;
            try { return Convert.ToInt64(v, System.Globalization.CultureInfo.InvariantCulture); } catch { return fallback; }
        }

        public static bool Bool(Dictionary<string, object> m, string key)
        {
            object v;
            return m != null && m.TryGetValue(key, out v) && v is bool && (bool)v;
        }

        public static Dictionary<string, object> Obj(params object[] kv)
        {
            var d = new Dictionary<string, object>();
            for (int i = 0; i + 1 < kv.Length; i += 2) d[(string)kv[i]] = kv[i + 1];
            return d;
        }
    }
}
