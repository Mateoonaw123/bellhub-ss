# BellHub SS - Snapshot i porownanie procesu Minecrafta (narzedzie dla administracji)
# Uruchomienie (PowerShell, najlepiej jako administrator):
#    irm https://raw.githubusercontent.com/Mateoonaw123/bellhub-ss/main/snapshot.ps1 | iex
# albo z pliku:
#    .\snapshot.ps1                      (menu)
#    .\snapshot.ps1 przed                (snapshot PRZED injectem)
#    .\snapshot.ps1 po                   (snapshot PO injecie)
#    .\snapshot.ps1 diff A.json B.json   (porownanie dwoch plikow)
#
# Do czego to jest: robisz snapshot czystej gry, wstrzykujesz cheata na SWOIM komputerze
# testowym, robisz drugi snapshot i porownujesz. Raport pokazuje, co sie pojawilo
# (DLL, watki, kod w pamieci, nowe klasy Javy, trafienia sygnatur) - z tego bierzesz
# nowe sygnatury do checkera (skrypt.ps1).
#
# Skrypt tylko ODCZYTUJE proces gry. Niczego nie zmienia, nie wstrzykuje i nic nie wysyla.

& {
$ErrorActionPreference = 'Continue'
$Wersja = '1.0'

# ---------------- USTAWIENIA ----------------
$MinLen       = 6        # sygnatury krotsze niz tyle znakow sa pomijane (jak w checkerze)
$MaxKlas      = 400000   # maksymalnie tyle unikalnych nazw klas zapisujemy na proces
$HashModulow  = $true    # liczyc SHA256 plikow DLL (troche wolniej)
$Folder       = Join-Path ([Environment]::GetFolderPath('Desktop')) 'BellHub-Snapshoty'
# --------------------------------------------

try { $Host.UI.RawUI.WindowTitle = 'BellHub SS - Snapshot i porownanie' } catch { }
$jestAdmin = ([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)

# ---------------- Czesc w C# (tylko odczyt pamieci) ----------------
$cs = @'
using System;
using System.Collections.Generic;
using System.Runtime.InteropServices;
using System.Text;

public class BHRegion
{
    public long Base;
    public long Size;
    public long AllocBase;
    public uint Protect;
    public uint Type;
    public bool PE;
    public string File;
}

public class BHThread
{
    public int Tid;
    public long Start;
    public bool Image;
    public string File;
}

public static class BHSnap
{
    [StructLayout(LayoutKind.Sequential)]
    public struct MBI
    {
        public IntPtr BaseAddress;
        public IntPtr AllocationBase;
        public uint AllocationProtect;
        public IntPtr RegionSize;
        public uint State;
        public uint Protect;
        public uint Type;
    }

    [DllImport("kernel32.dll", SetLastError = true)]
    static extern IntPtr OpenProcess(uint access, bool inherit, int pid);
    [DllImport("kernel32.dll", SetLastError = true)]
    static extern bool CloseHandle(IntPtr h);
    [DllImport("kernel32.dll", SetLastError = true)]
    static extern IntPtr VirtualQueryEx(IntPtr h, IntPtr addr, out MBI info, IntPtr length);
    [DllImport("kernel32.dll", SetLastError = true)]
    static extern bool ReadProcessMemory(IntPtr h, IntPtr addr, byte[] buffer, IntPtr size, out IntPtr read);
    [DllImport("kernel32.dll", SetLastError = true)]
    static extern IntPtr OpenThread(uint access, bool inherit, int tid);
    [DllImport("ntdll.dll")]
    static extern int NtQueryInformationThread(IntPtr h, int cls, out IntPtr info, int len, IntPtr retLen);
    [DllImport("psapi.dll", CharSet = CharSet.Unicode, SetLastError = true)]
    static extern uint GetMappedFileNameW(IntPtr h, IntPtr addr, StringBuilder name, uint size);
    [DllImport("kernel32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
    static extern uint QueryDosDeviceW(string device, StringBuilder target, int max);

    const uint ACCESS = 0x0400 | 0x0010;   // QUERY_INFORMATION | VM_READ (tylko odczyt)
    const uint MEM_COMMIT = 0x1000;
    const uint MEM_IMAGE = 0x1000000;
    const uint MEM_MAPPED = 0x40000;
    const uint MEM_PRIVATE = 0x20000;
    const int CHUNK = 16 * 1024 * 1024;
    const long MAX_ADDR = 0x7FFFFFFFFFFF;

    static Dictionary<string, string> devMap;

    static bool Readable(MBI m)
    {
        return m.State == MEM_COMMIT && m.Protect != 0
            && (m.Protect & 0x100) == 0 && (m.Protect & 0x01) == 0;
    }

    public static bool IsExec(uint p)
    {
        uint x = p & 0xFF;
        return x == 0x10 || x == 0x20 || x == 0x40 || x == 0x80;
    }

    static bool IsWrite(uint p)
    {
        uint x = p & 0xFF;
        return x == 0x04 || x == 0x08 || x == 0x40 || x == 0x80;
    }

    static IntPtr Open(int pid, out string error)
    {
        error = "";
        IntPtr h = OpenProcess(ACCESS, false, pid);
        if (h == IntPtr.Zero)
            error = "Nie mozna otworzyc procesu (kod " + Marshal.GetLastWin32Error() + "). Uruchom jako administrator.";
        return h;
    }

    // \Device\HarddiskVolume3\... -> C:\...
    public static string DosPath(string dev)
    {
        if (string.IsNullOrEmpty(dev)) return dev;
        if (devMap == null)
        {
            devMap = new Dictionary<string, string>();
            for (char c = 'A'; c <= 'Z'; c++)
            {
                StringBuilder sb = new StringBuilder(1024);
                if (QueryDosDeviceW(c + ":", sb, sb.Capacity) > 0)
                {
                    string t = sb.ToString();
                    if (!devMap.ContainsKey(t)) devMap[t] = c + ":";
                }
            }
        }
        foreach (KeyValuePair<string, string> kv in devMap)
        {
            if (dev.StartsWith(kv.Key + "\\", StringComparison.OrdinalIgnoreCase))
                return kv.Value + dev.Substring(kv.Key.Length);
        }
        return dev;
    }

    static string MappedFile(IntPtr h, IntPtr addr)
    {
        StringBuilder sb = new StringBuilder(1024);
        if (GetMappedFileNameW(h, addr, sb, (uint)sb.Capacity) == 0) return "";
        return DosPath(sb.ToString());
    }

    // Lista ciekawych regionow + sumy pamieci wg typu (obraz/zmapowane/prywatne) i ochrony (kod/zapis/reszta)
    public static BHRegion[] Regions(int pid, out long[] totals, out string error)
    {
        totals = new long[9];
        List<BHRegion> res = new List<BHRegion>();
        IntPtr h = Open(pid, out error);
        if (h == IntPtr.Zero) return res.ToArray();
        try
        {
            byte[] hdr = new byte[0x400];
            long addr = 0;
            int mbiSize = Marshal.SizeOf(typeof(MBI));
            while (addr < MAX_ADDR)
            {
                MBI m;
                if (VirtualQueryEx(h, new IntPtr(addr), out m, new IntPtr(mbiSize)) == IntPtr.Zero) break;
                long baseA = m.BaseAddress.ToInt64();
                long size = m.RegionSize.ToInt64();
                if (size <= 0) break;
                if (m.State == MEM_COMMIT)
                {
                    int t = m.Type == MEM_IMAGE ? 0 : (m.Type == MEM_MAPPED ? 1 : 2);
                    int c = IsExec(m.Protect) ? 0 : (IsWrite(m.Protect) ? 1 : 2);
                    totals[t * 3 + c] += size;

                    bool allocStart = m.BaseAddress == m.AllocationBase;
                    bool pe = false;
                    if (allocStart && m.Type != MEM_IMAGE && Readable(m))
                    {
                        IntPtr got;
                        ReadProcessMemory(h, m.BaseAddress, hdr, new IntPtr(Math.Min(size, (long)hdr.Length)), out got);
                        int n = (int)got.ToInt64();
                        if (n >= 0x40 && hdr[0] == 0x4D && hdr[1] == 0x5A)
                        {
                            int lfa = BitConverter.ToInt32(hdr, 0x3C);
                            if (lfa > 0 && lfa + 4 <= n && hdr[lfa] == 0x50 && hdr[lfa + 1] == 0x45 && hdr[lfa + 2] == 0 && hdr[lfa + 3] == 0)
                                pe = true;
                        }
                    }
                    bool keep = pe
                        || (m.Type != MEM_IMAGE && IsExec(m.Protect))
                        || (m.Type == MEM_IMAGE && allocStart);
                    if (keep)
                    {
                        BHRegion r = new BHRegion();
                        r.Base = baseA; r.Size = size; r.AllocBase = m.AllocationBase.ToInt64();
                        r.Protect = m.Protect; r.Type = m.Type; r.PE = pe;
                        r.File = (m.Type == MEM_PRIVATE) ? "" : MappedFile(h, m.BaseAddress);
                        res.Add(r);
                    }
                }
                long next = baseA + size;
                if (next <= addr) break;
                addr = next;
            }
        }
        finally { CloseHandle(h); }
        return res.ToArray();
    }

    // Adres startowy kazdego watku i plik, z ktorego pochodzi (pusty = watek z pamieci bez pliku)
    public static BHThread[] Threads(int pid, int[] tids, out string error)
    {
        List<BHThread> res = new List<BHThread>();
        IntPtr h = Open(pid, out error);
        if (h == IntPtr.Zero) return res.ToArray();
        try
        {
            int mbiSize = Marshal.SizeOf(typeof(MBI));
            foreach (int tid in tids)
            {
                BHThread t = new BHThread();
                t.Tid = tid; t.File = "";
                IntPtr th = OpenThread(0x0040, false, tid);   // THREAD_QUERY_INFORMATION
                if (th != IntPtr.Zero)
                {
                    try
                    {
                        IntPtr start;
                        if (NtQueryInformationThread(th, 9, out start, IntPtr.Size, IntPtr.Zero) == 0 && start != IntPtr.Zero)
                        {
                            t.Start = start.ToInt64();
                            MBI m;
                            if (VirtualQueryEx(h, start, out m, new IntPtr(mbiSize)) != IntPtr.Zero)
                            {
                                t.Image = m.Type == MEM_IMAGE;
                                if (m.Type != MEM_PRIVATE) t.File = MappedFile(h, start);
                            }
                        }
                    }
                    finally { CloseHandle(th); }
                }
                res.Add(t);
            }
        }
        finally { CloseHandle(h); }
        return res.ToArray();
    }

    // Jeden przebieg po pamieci: liczy trafienia sygnatur i zbiera nazwy klas/pakietow Javy
    // (np. net/wurstclient/Foo albo net.wurstclient.Foo)
    public static string[] Scan(int pid, byte[][] patterns, int maxClasses, out int[] counts, out long scanned, out string error)
    {
        scanned = 0;
        counts = new int[patterns.Length];
        HashSet<string> classes = new HashSet<string>(StringComparer.Ordinal);
        int maxLen = 1;
        List<int>[] buckets = new List<int>[256];
        for (int k = 0; k < patterns.Length; k++)
        {
            byte[] p = patterns[k];
            if (p == null || p.Length == 0) continue;
            if (p.Length > maxLen) maxLen = p.Length;
            if (buckets[p[0]] == null) buckets[p[0]] = new List<int>();
            buckets[p[0]].Add(k);
        }
        int[][] fast = new int[256][];
        for (int b = 0; b < 256; b++)
            if (buckets[b] != null) fast[b] = buckets[b].ToArray();

        bool[] cc = new bool[256];
        for (int b = 'a'; b <= 'z'; b++) cc[b] = true;
        for (int b = 'A'; b <= 'Z'; b++) cc[b] = true;
        for (int b = '0'; b <= '9'; b++) cc[b] = true;
        cc['_'] = true; cc['$'] = true; cc['/'] = true; cc['.'] = true; cc['-'] = true;

        IntPtr h = Open(pid, out error);
        if (h == IntPtr.Zero) return new string[0];
        try
        {
            byte[] buf = new byte[CHUNK + maxLen];
            byte[] run = new byte[256];
            long addr = 0;
            int mbiSize = Marshal.SizeOf(typeof(MBI));
            while (addr < MAX_ADDR)
            {
                MBI m;
                if (VirtualQueryEx(h, new IntPtr(addr), out m, new IntPtr(mbiSize)) == IntPtr.Zero) break;
                long baseA = m.BaseAddress.ToInt64();
                long size = m.RegionSize.ToInt64();
                if (size <= 0) break;
                if (Readable(m))
                {
                    int rl = 0; bool over = false;
                    long off = 0;
                    while (off < size)
                    {
                        long want = Math.Min((long)CHUNK + maxLen - 1, size - off);
                        IntPtr got;
                        ReadProcessMemory(h, new IntPtr(baseA + off), buf, new IntPtr(want), out got);
                        int n = (int)got.ToInt64();
                        if (n > 0)
                        {
                            int limit = (int)Math.Min((long)CHUNK, (long)n);
                            scanned += limit;
                            Search(buf, n, limit, patterns, fast, counts);
                            for (int i = 0; i < limit; i++)
                            {
                                byte c = buf[i];
                                if (cc[c])
                                {
                                    if (rl < run.Length) run[rl++] = c; else over = true;
                                }
                                else
                                {
                                    if (rl >= 8 && !over && classes.Count < maxClasses) AddClass(run, rl, classes);
                                    rl = 0; over = false;
                                }
                            }
                        }
                        else { rl = 0; over = false; }
                        off += CHUNK;
                    }
                    if (rl >= 8 && !over && classes.Count < maxClasses) AddClass(run, rl, classes);
                }
                long next = baseA + size;
                if (next <= addr) break;
                addr = next;
            }
        }
        finally { CloseHandle(h); }
        string[] outp = new string[classes.Count];
        classes.CopyTo(outp);
        Array.Sort(outp, StringComparer.Ordinal);
        return outp;
    }

    static void AddClass(byte[] run, int len, HashSet<string> set)
    {
        int s = 0;
        if (run[0] == (byte)'L' && len > 1 && run[1] >= 'a' && run[1] <= 'z') s = 1;   // deskryptor Lnet/...
        if (run[s] < 'a' || run[s] > 'z') return;
        int e = len;
        while (e > s && (run[e - 1] == '/' || run[e - 1] == '.')) e--;
        if (e - s >= 6 && run[e - 6] == '.' && run[e - 5] == 'c' && run[e - 4] == 'l' && run[e - 3] == 'a' && run[e - 2] == 's' && run[e - 1] == 's') e -= 6;
        if (e - s < 8) return;
        int slashes = 0, dots = 0;
        for (int i = s; i < e; i++)
        {
            byte c = run[i];
            if (c == '/') { slashes++; if (i > s && run[i - 1] == '/') return; }
            else if (c == '.') { dots++; if (i > s && run[i - 1] == '.') return; }
        }
        char[] ch = new char[e - s];
        if (slashes >= 2)
        {
            for (int i = s; i < e; i++) ch[i - s] = (char)run[i];
        }
        else if (slashes == 0 && dots >= 2)
        {
            for (int i = s; i < e; i++) ch[i - s] = run[i] == '.' ? '/' : (char)run[i];
        }
        else return;
        set.Add(new string(ch));
    }

    static void Search(byte[] buf, int n, int limit, byte[][] patterns, int[][] fast, int[] counts)
    {
        for (int i = 0; i < limit; i++)
        {
            int[] cand = fast[buf[i]];
            if (cand == null) continue;
            for (int c = 0; c < cand.Length; c++)
            {
                byte[] p = patterns[cand[c]];
                int len = p.Length;
                if (i + len > n) continue;
                int j = 1;
                while (j < len && buf[i + j] == p[j]) j++;
                if (j == len) counts[cand[c]]++;
            }
        }
    }
}
'@
if (-not ('BHSnap' -as [type])) { Add-Type -TypeDefinition $cs -Language CSharp }

# ---------------- Sygnatury (kopia listy z checkera skrypt.ps1) ----------------
$SigText = @'
// =====================================================================
//  BellHub - stringi cheatow do skanu pamieci (opcjonalne)
//  - jeden string w linii, [Nazwa] zaczyna nowy cheat
//  - linie od // to komentarze, stringi krotsze niz 6 znakow sa pomijane
//  - NIESPRAWDZONE: przetestuj na czystym Minecrafcie i usun to, co trafi
// =====================================================================

[Doomsday]
BucAv@7NaJeb!oNH10
OV$@jgxo&q1Wv\EW(
YS<3]$],4 1_dNp&q
8\cW!0voReLAd;
xiO_kZEdFglDch
#@_]D$f7+:!s
hn#^K=9e52ijC
:b_feVh8WbFW
CkN^dlN32F
xVl,#WK
Dwm2V[Kw
]yBU]Ick
+$s&BL P
^DkgZblK
![D'W7&
HOEHv3xZ
i2nkhYbY
pkohge
// 16.12: loader Doomsday podszyty pod addon "Full Bright" (L3nnart_), klasy net/java/a..y,
// zaszyfrowany ladunek w pliku o losowej nazwie. NIESPRAWDZONE na czystym kliencie.
64FV7OQUIMC8I

// ---- Doomsday: zaciemnione pakiety z porownania przed/po injecie (15.12) ----
// NIESPRAWDZONE: pojawily sie dopiero po injecie Doomsday na Fabric. Moga sie zmieniac
// miedzy wersjami cheata, a czesc moze byc przypadkowymi danymi (base64). Potwierdz
// porownaniem bez cheata i drugim injectem w nowej grze, potem usun to, co nie wraca.
zhD1muU9lY3qnpxsyn0Qm5iiDSHydC6q8/3bI5ze353flLHFvrhCeTS
ygW3S6EY7TO1X6U5Ppg/fJj84F
wW8nOIiQzA1h/ui9ZqaMGg359wrg
dt4YkMm4bZ/kjSIpMEoWhGsvEgdsjluLUs9
jzsvDL7BpeeW5hI7ZOEWYjnqT63P/JUs8IUrSSqP0
eYIP5lxWEbl5Y/OF
k5eNVqqf3NN8dq5E3Cd69bOZaUTevo4Y/LOqjhDIvll64GsuOsSVW
k7HvlLeTN56tDBiOeXPqY/IbvS
k0wrqOjlpKg0x/bH1cvci4I
ds5CBYYBUxZnu47lHvBgE5M/1hdMTzq72PtxZ1
k/LGpnli2Rsc9JtEhFU7hQ7JOgcqrxDfpvK7
vjbVKjyLYnshK4ko7X/6IOqtSqO9AJ2HtMBfzFqZGMLOSHV7
ptBS77YBeUXa7woZLpem/MDeCK5nFXyTUH
eGe3gjIJ4Y/wLlmhP4QDCrx7hO95
q77/slsutb
vFevx83rgDaj5xd4hOwXKitO/ZRleTObTn6m
jj1/D1jiXDviWcTz46VI7BcZFTeicwLyDBQEawO5Yrk94DMZiwwoH
jlJaXlq4ATWOa1Jkzdxsslurdcug2mABG/OlrVAgQ8Kq4oLxgq7DKeNLorzQ
eDAlKhw6Su32nYVU8C5KlFl/vNVqUtTKyM
jkpVAZvKroxBo29hm/WYqkL1AcAupWe2
vJnPKzdi/c39QQlrq8ECzMa9rDqQf
eK/XyLqYeGjbn0GfOx0b60JzkfnoE0AiHolfg5MOSOnB
eVwzQoDvhg0G7wZUrFG/mUHWBfwLF1LW9UxCSMMyXP
v5JvKAgqBYDfk5arB4Ek1Bvcd8acI2IybzB0fkUrILIbO9d/Y0GZt
jbH/KotJOwZEERZ6ujguqROIZsghnXmrxWKH0MtnRW
jbHpzOS/Ni9iIDMHkY
v6P5bkzGUz/YIsqUPrnYvj5rpHPlXBECaV
eO0hRP1/MJl1V40PuCEH1YPwYuaef3
jfqFoKhAJN35G6wo/uEatmywgkE
v8a86wbnsv/9oR
eOJc0UR1ydhJawK0K/w1J4jq1dKIoEoH7f
vKS/0KUTA
e1LqpI0b3ucE7RT7tkbu6IQJ004bnqdEq/4AxN8b1ipt3Jwb2L

// ---- Dodane z analizy innego skanera (krabmc) - NIESPRAWDZONE, przetestuj na czystym kliencie ----

[Ventura]
venturaclient
candyman/

[Vanadium]
nl/vanadium
vanahui

[Catlean]
su/catlean

[Grim (cheat)]
sixfive/
// 16.12: Grim client 5.0 / 4.4 (tru3club, "recovered client") - NIESPRAWDZONE
tru3club/
BundledRecovery
memory_recovered

[Meteor]
meteor-client
meteordevelopment

[ThunderHack]
thunderhack

[Aristois]
aristois

[BleachHack]
bleachhack

[Wurst]
net/wurstclient

[Nursultan]
nursultan

[Nerith]
nerith

// ---- RWD (Feather/Fabric): cheat udaje moda "healthindicators" - porownanie przed/po 15.12 ----
// Pelne nazwy klas modulow cheata (sam "healthindicators" to tez nazwa zwyklego moda, wiec go nie dodajemy)
[RWD]
healthindicators/features/AimAssistModule
thindicators/features/AutoSoupModule
thindicators/features/AutoWebModule
thindicators/features/CommandMacroModule
healthindicators/injection/ClientBootstrap
thindicators/gui/AiAssistantPanel
thindicators/gui/StudioCanvasRenderer
healthindicators/ui/CompactTargetHud
healthindicators/utils/AiChatHistoryStore
assets/auravisuals
subtitles/auravisuals
key/categories/auravisuals

// Haki / mixiny spotykane w wielu cheatach (moga, ale rzadko, trafic falszywie)
[Hooki cheatow]
GUI_BEFORE_PRE_BLUR0v
setWasTouchingWaterH
uv_quad_color

// Slabe poszlaki - NIE banuj tylko na tej podstawie
[Poszlaki]
dev/jnic/
// natywne biblioteki imgui (RWD je laduje, ale uzywaja ich tez zwykle mody)
imgui-java-natives
'@

function Read-Signatures {
    $list = @()
    $client = 'Nieznany'
    $text = $SigText
    # Dodatkowe sygnatury do testow: plik sygnatury.txt obok snapshotow (ten sam format)
    $extra = Join-Path $Folder 'sygnatury.txt'
    if (Test-Path -LiteralPath $extra) { $text += "`n" + (Get-Content -LiteralPath $extra -Raw) }
    foreach ($raw in ($text -split "`n")) {
        $line = $raw.Trim()
        if ($line.Length -eq 0 -or $line.StartsWith('//')) { continue }
        if ($line -match '^\[(.+)\]$') { $client = $Matches[1].Trim(); continue }
        if ($line.Length -lt $MinLen) { continue }
        $list += [pscustomobject]@{ Client = $client; Text = $line }
    }
    return $list
}

function Get-ClientName([string]$cmd) {
    $c = $cmd.ToLower()
    if ($c.Contains('lunar'))          { return 'Lunar Client' }
    if ($c.Contains('badlion'))        { return 'Badlion Client' }
    if ($c.Contains('feather'))        { return 'Feather Client' }
    if ($c.Contains('labymod'))        { return 'LabyMod' }
    if ($c.Contains('tlauncher'))      { return 'TLauncher' }
    if ($c.Contains('net.fabricmc'))   { return 'Fabric' }
    if ($c.Contains('forge') -or $c.Contains('cpw.mods')) { return 'Forge' }
    if ($c.Contains('optifine'))       { return 'OptiFine' }
    if ($c.Contains('net.minecraft'))  { return 'Minecraft (vanilla / inny launcher)' }
    return 'Java (nie wyglada na Minecrafta)'
}

function Get-Arg([string]$cmd, [string]$name) {
    $m = [regex]::Match($cmd, '--' + $name + '\s+("[^"]+"|\S+)')
    if ($m.Success) { return $m.Groups[1].Value.Trim('"') }
    return '?'
}

function Hex([long]$v) { return '0x' + $v.ToString('X') }
function MB([double]$b) { return [math]::Round($b / 1MB, 1) }
function Prot([uint32]$p) {
    switch ($p -band 0xFF) {
        0x02 { 'R' } 0x04 { 'RW' } 0x08 { 'WC' } 0x10 { 'X' } 0x20 { 'RX' } 0x40 { 'RWX' } 0x80 { 'WCX' } default { '0x' + $p.ToString('X') }
    }
}
function TypName([uint32]$t) { switch ($t) { 0x1000000 { 'obraz' } 0x40000 { 'zmapowane' } 0x20000 { 'prywatne' } default { '?' } } }

# =====================================================================
#  SNAPSHOT
# =====================================================================
function New-Snapshot([string]$Label) {
    if (-not (Test-Path -LiteralPath $Folder)) { New-Item -ItemType Directory -Path $Folder -Force | Out-Null }
    $now = Get-Date
    $stamp = $now.ToString('yyyyMMdd-HHmmss')
    $base = Join-Path $Folder ("snapshot-" + $Label + "-" + $stamp)

    Write-Host ''
    Write-Host ("  Snapshot '" + $Label + "' - " + $now.ToString('HH:mm:ss')) -ForegroundColor Cyan
    if (-not $jestAdmin) { Write-Host '  UWAGA: brak uprawnien administratora - czesc danych moze byc niepelna.' -ForegroundColor Yellow }

    $sigs = @(Read-Signatures)
    $latin1 = [System.Text.Encoding]::GetEncoding(28591)
    $utf16  = [System.Text.Encoding]::Unicode
    $patList = New-Object 'System.Collections.Generic.List[byte[]]'
    foreach ($s in $sigs) { $patList.Add($latin1.GetBytes($s.Text)); $patList.Add($utf16.GetBytes($s.Text)) }
    $patterns = $patList.ToArray()

    $procs = @(Get-CimInstance Win32_Process -ErrorAction SilentlyContinue | Where-Object {
        $n = ([string]$_.Name).ToLower()
        $c = ([string]$_.CommandLine).ToLower()
        $n -eq 'javaw.exe' -or $n -eq 'java.exe' -or $c.Contains('net.minecraft')
    })
    if ($procs.Count -eq 0) {
        Write-Host '  Nie znaleziono wlaczonego Minecrafta (javaw.exe / java.exe). Wlacz gre i sprobuj ponownie.' -ForegroundColor Yellow
        return $null
    }

    $outProcs = @()
    foreach ($p in $procs) {
        $procId = [int]$p.ProcessId
        $cmd = [string]$p.CommandLine
        $client = Get-ClientName $cmd
        Write-Host ("    PID " + $procId + " - " + $client) -ForegroundColor White
        $gp = $null
        try { $gp = Get-Process -Id $procId -ErrorAction Stop } catch { }

        # --- moduly (DLL) ---
        Write-Host '      moduly DLL...' -ForegroundColor DarkGray
        $mods = @()
        if ($gp) { try { $mods = @($gp.Modules) } catch { } }
        $modOut = @()
        foreach ($m in $mods) {
            $fp = [string]$m.FileName
            $size = $null; $hash = ''; $sig = ''; $company = ''
            try { $fi = Get-Item -LiteralPath $fp -ErrorAction Stop; $size = $fi.Length; $company = [string]$fi.VersionInfo.CompanyName } catch { }
            if ($HashModulow) { try { $hash = (Get-FileHash -LiteralPath $fp -Algorithm SHA256 -ErrorAction Stop).Hash } catch { } }
            try { $sig = [string](Get-AuthenticodeSignature -LiteralPath $fp -ErrorAction Stop).Status } catch { }
            $modOut += [ordered]@{
                Nazwa = [string]$m.ModuleName; Sciezka = $fp
                Baza = [long]$m.BaseAddress; RozmiarPamieci = [long]$m.ModuleMemorySize
                RozmiarPliku = $size; SHA256 = $hash; Podpis = $sig; Firma = $company
            }
        }
        $modNames = @($mods | ForEach-Object { ([string]$_.ModuleName).ToLower() })

        # --- watki ---
        Write-Host '      watki...' -ForegroundColor DarkGray
        $thrOut = @()
        $tlist = @()
        if ($gp) { try { $tlist = @($gp.Threads) } catch { } }
        $tids = [int[]]@($tlist | ForEach-Object { [int]$_.Id })
        $err = ''
        $tinfo = @{}
        foreach ($t in [BHSnap]::Threads($procId, $tids, [ref]$err)) { $tinfo[$t.Tid] = $t }
        foreach ($t in $tlist) {
            $state = ''; $wait = ''; $cpu = 0
            try { $state = [string]$t.ThreadState } catch { }
            try { if ($state -eq 'Wait') { $wait = [string]$t.WaitReason } } catch { }
            try { $cpu = [long]$t.TotalProcessorTime.TotalMilliseconds } catch { }
            $i = $tinfo[[int]$t.Id]
            $start = 0; $file = ''; $img = $false
            if ($i) { $start = $i.Start; $file = $i.File; $img = $i.Image }
            $modName = ''
            foreach ($m in $modOut) { if ($start -ge $m.Baza -and $start -lt ($m.Baza + $m.RozmiarPamieci)) { $modName = $m.Nazwa; break } }
            if (-not $modName -and $file) { $modName = Split-Path $file -Leaf }
            $thrOut += [ordered]@{
                Tid = [int]$t.Id; Start = $start; Modul = $modName; ZPliku = [bool]$img
                Stan = $state; Czekanie = $wait; CzasCPUms = $cpu
            }
        }

        # --- regiony pamieci ---
        Write-Host '      mapa pamieci...' -ForegroundColor DarkGray
        $tot = $null; $e2 = ''
        $regs = [BHSnap]::Regions($procId, [ref]$tot, [ref]$e2)
        $regOut = @()
        foreach ($r in $regs) {
            $regOut += [ordered]@{
                Baza = $r.Base; Rozmiar = $r.Size; Alokacja = $r.AllocBase
                Typ = (TypName $r.Type); Ochrona = (Prot $r.Protect); PE = $r.PE; Plik = [string]$r.File
            }
        }
        # Obrazy DLL w pamieci, ktorych nie ma na liscie modulow (odpiete z listy = typowe ukrywanie)
        $modPaths = @{}
        foreach ($m in $modOut) { $modPaths[([string]$m.Nazwa).ToLower()] = $true }
        $orphan = @()
        foreach ($r in $regOut) {
            if ($r.Typ -eq 'obraz' -and $r.Baza -eq $r.Alokacja -and $r.Plik) {
                $leaf = (Split-Path $r.Plik -Leaf).ToLower()
                if (-not $modPaths.ContainsKey($leaf)) { $orphan += $r.Plik }
            }
        }
        $pamiec = [ordered]@{ Uchwyty = 0; Watki = $tlist.Count; WorkingSetMB = 0; PrywatnaMB = 0; WirtualnaMB = 0 }
        if ($gp) {
            $pamiec.Uchwyty = $gp.HandleCount
            $pamiec.WorkingSetMB = MB $gp.WorkingSet64
            $pamiec.PrywatnaMB = MB $gp.PrivateMemorySize64
            $pamiec.WirtualnaMB = MB $gp.VirtualMemorySize64
        }
        if ($tot) {
            $names = 'obraz', 'zmapowane', 'prywatne'
            $cls = 'kod', 'zapis', 'odczyt'
            $pt = [ordered]@{}
            for ($a = 0; $a -lt 3; $a++) { for ($b = 0; $b -lt 3; $b++) { $pt[$names[$a] + '_' + $cls[$b] + '_MB'] = MB $tot[$a * 3 + $b] } }
            $pamiec.PoTypie = $pt
        }

        # --- skan stringow ---
        Write-Host '      skan pamieci (sygnatury + nazwy klas, chwile potrwa)...' -ForegroundColor DarkGray
        $counts = $null; $scanned = 0; $e3 = ''
        $classes = [BHSnap]::Scan($procId, $patterns, $MaxKlas, [ref]$counts, [ref]$scanned, [ref]$e3)
        if ($e3) { Write-Host ('      ' + $e3) -ForegroundColor Yellow }
        $sigOut = @()
        for ($k = 0; $k -lt $sigs.Count; $k++) {
            $c = 0
            if ($counts) { $c = $counts[2 * $k] + $counts[2 * $k + 1] }
            if ($c -gt 0) { $sigOut += [ordered]@{ Klient = $sigs[$k].Client; Tekst = $sigs[$k].Text; Trafienia = $c } }
        }
        $klasyPlik = $base + '.klasy-' + $procId + '.txt'
        [System.IO.File]::WriteAllLines($klasyPlik, [string[]]$classes, (New-Object System.Text.UTF8Encoding($false)))

        $outProcs += [ordered]@{
            Pid = $procId; Nazwa = [string]$p.Name; Sciezka = [string]$p.ExecutablePath; Komenda = $cmd
            Klient = $client; Nick = (Get-Arg $cmd 'username'); WersjaGry = (Get-Arg $cmd 'version')
            Uruchomiony = $(if ($gp) { try { $gp.StartTime.ToString('yyyy-MM-dd HH:mm:ss') } catch { '' } } else { '' })
            Agent = [ordered]@{
                Instrument = ($modNames -contains 'instrument.dll'); Jdwp = ($modNames -contains 'jdwp.dll')
                FlagiAgenta = @([regex]::Matches($cmd, '-(javaagent|agentpath|agentlib):("[^"]+"|\S+)') | ForEach-Object { $_.Value })
            }
            Pamiec = $pamiec
            Moduly = $modOut; Watki = $thrOut; Regiony = $regOut; ObrazyBezModulu = $orphan
            Sygnatury = $sigOut; ZeskanowanoMB = (MB $scanned); LiczbaKlas = $classes.Length
            PlikKlas = (Split-Path $klasyPlik -Leaf); BladOdczytu = $e3
        }
        Write-Host ("      gotowe: " + $modOut.Count + " DLL, " + $thrOut.Count + " watkow, " + (MB $scanned) + " MB pamieci, " + $classes.Length + " nazw klas, " + $sigOut.Count + " trafionych sygnatur") -ForegroundColor Green
    }

    $snap = [ordered]@{
        Narzedzie = 'BellHub-SS-Snapshot'; Wersja = $Wersja; Etykieta = $Label
        Czas = $now.ToString('yyyy-MM-dd HH:mm:ss'); Komputer = $env:COMPUTERNAME; Admin = $jestAdmin
        Procesy = $outProcs
    }
    $json = $base + '.json'
    [System.IO.File]::WriteAllText($json, ($snap | ConvertTo-Json -Depth 8), (New-Object System.Text.UTF8Encoding($false)))
    Write-Host ("  Zapisano: " + $json) -ForegroundColor Green
    return $json
}

# =====================================================================
#  POROWNANIE
# =====================================================================
function Read-Classes([string]$jsonPath, $proc) {
    $set = New-Object 'System.Collections.Generic.HashSet[string]' ([StringComparer]::Ordinal)
    if (-not $proc.PlikKlas) { return $set }
    $f = Join-Path (Split-Path $jsonPath -Parent) $proc.PlikKlas
    if (Test-Path -LiteralPath $f) { foreach ($l in [System.IO.File]::ReadAllLines($f)) { [void]$set.Add($l) } }
    return $set
}

function Pkg([string]$cls, [int]$depth) {
    $parts = $cls.Split('/')
    if ($parts.Count -le $depth) { return ($parts[0..($parts.Count - 2)] -join '/') }
    return ($parts[0..($depth - 1)] -join '/')
}

function Compare-Snapshots([string]$A, [string]$B) {
    $sa = Get-Content -LiteralPath $A -Raw | ConvertFrom-Json
    $sb = Get-Content -LiteralPath $B -Raw | ConvertFrom-Json
    $stamp = (Get-Date).ToString('yyyyMMdd-HHmmss')
    $dir = Split-Path $B -Parent
    $Raport = New-Object System.Collections.Generic.List[object]
    function Out([string]$t = '', [string]$c = 'Gray') { $Raport.Add(@($t, $c)) }

    $sum = New-Object System.Collections.Generic.List[object]
    $detail = New-Object System.Collections.Generic.List[object]
    function S([string]$t, [string]$c) { $sum.Add(@($t, $c)) }
    function D([string]$t = '', [string]$c = 'Gray') { $detail.Add(@($t, $c)) }
    $allNewClasses = New-Object System.Collections.Generic.List[string]
    $suggest = New-Object System.Collections.Generic.List[string]

    foreach ($pb in @($sb.Procesy)) {
        $pa = @($sa.Procesy) | Where-Object { $_.Pid -eq $pb.Pid } | Select-Object -First 1
        $note = ''
        if (-not $pa -and @($sa.Procesy).Count -eq 1 -and @($sb.Procesy).Count -eq 1) {
            $pa = @($sa.Procesy)[0]
            $note = 'UWAGA: inny PID (' + $pa.Pid + ' -> ' + $pb.Pid + ') - gra byla restartowana, porownanie mniej dokladne.'
        }
        $title = $pb.Klient + ' | Nick: ' + $pb.Nick + ' | PID ' + $pb.Pid
        S '' 'Gray'
        S ('  ' + $title) 'Cyan'
        D ''
        D ('=' * 70) 'DarkCyan'
        D ('  ' + $title) 'Cyan'
        D ('=' * 70) 'DarkCyan'
        if (-not $pa) { S '    Tego procesu nie bylo w snapshocie PRZED - nie ma z czym porownac.' 'Yellow'; continue }
        if ($note) { S ('    ' + $note) 'Yellow' }
        $found = 0

        # --- agent Javy ---
        if ($pb.Agent.Instrument -and -not $pa.Agent.Instrument) {
            S '    [!] Pojawil sie instrument.dll - agent Javy podlaczony w trakcie gry (runtime attach)' 'Red'; $found++
        }
        if ($pb.Agent.Jdwp -and -not $pa.Agent.Jdwp) { S '    [!] Pojawil sie jdwp.dll - debugger Javy' 'Yellow'; $found++ }

        # --- moduly ---
        $ma = @{}; foreach ($m in @($pa.Moduly)) { $ma[([string]$m.Sciezka).ToLower()] = $m }
        $mb = @{}; foreach ($m in @($pb.Moduly)) { $mb[([string]$m.Sciezka).ToLower()] = $m }
        $newMods = @(@($pb.Moduly) | Where-Object { -not $ma.ContainsKey(([string]$_.Sciezka).ToLower()) })
        $goneMods = @(@($pa.Moduly) | Where-Object { -not $mb.ContainsKey(([string]$_.Sciezka).ToLower()) })
        $chgMods = @(@($pb.Moduly) | Where-Object { $o = $ma[([string]$_.Sciezka).ToLower()]; $o -and $o.SHA256 -and $_.SHA256 -and $o.SHA256 -ne $_.SHA256 })
        D ''
        D ('  MODULY DLL: ' + @($pa.Moduly).Count + ' -> ' + @($pb.Moduly).Count) 'White'
        foreach ($m in $newMods) {
            $col = 'Yellow'; if ($m.Podpis -ne 'Valid') { $col = 'Red' }
            D ('    + ' + $m.Sciezka) $col
            D ('        podpis: ' + $m.Podpis + ' | firma: ' + $m.Firma + ' | ' + $m.RozmiarPliku + ' B | baza ' + (Hex $m.Baza)) 'DarkGray'
            if ($m.SHA256) { D ('        SHA256: ' + $m.SHA256) 'DarkGray' }
        }
        foreach ($m in $goneMods) { D ('    - ' + $m.Sciezka + ' (zniknal)') 'DarkGray' }
        foreach ($m in $chgMods) { D ('    * ' + $m.Sciezka + ' (zmienil sie plik na dysku)') 'Yellow' }
        if ($newMods.Count -gt 0) {
            $uns = @($newMods | Where-Object { $_.Podpis -ne 'Valid' })
            $c = 'Yellow'; if ($uns.Count -gt 0) { $c = 'Red' }
            S ('    [!] Nowe DLL: ' + $newMods.Count + ' (niepodpisane: ' + $uns.Count + ') - ' + ((@($newMods | Select-Object -First 4 | ForEach-Object { $_.Nazwa })) -join ', ')) $c
            $found++
        }

        # --- obrazy DLL ukryte z listy modulow ---
        $oa = @{}; foreach ($x in @($pa.ObrazyBezModulu)) { $oa[([string]$x).ToLower()] = $true }
        $newOrphan = @(@($pb.ObrazyBezModulu) | Where-Object { $_ -and -not $oa.ContainsKey(([string]$_).ToLower()) })
        if ($newOrphan.Count -gt 0) {
            S ('    [!] DLL w pamieci, ale ukryta z listy modulow: ' + $newOrphan.Count) 'Red'; $found++
            D ''
            D '  DLL ZALADOWANE, ALE NIEWIDOCZNE NA LISCIE MODULOW (odpiete):' 'White'
            foreach ($x in $newOrphan) { D ('    + ' + $x) 'Red' }
        }

        # --- regiony pamieci ---
        $ra = @{}; foreach ($r in @($pa.Regiony)) { $ra[[string]$r.Baza] = $r }
        $newRegs = @(@($pb.Regiony) | Where-Object { $_.Typ -ne 'obraz' -and -not $ra.ContainsKey([string]$_.Baza) })
        $newPE = @(@($pb.Regiony) | Where-Object { $_.PE -and -not ($ra.ContainsKey([string]$_.Baza) -and $ra[[string]$_.Baza].PE) })
        $newExec = @($newRegs | Where-Object { $_.Ochrona -match 'X' })
        D ''
        D ('  KOD W PAMIECI BEZ PLIKU (nowe regiony wykonywalne): ' + $newExec.Count) 'White'
        foreach ($r in ($newExec | Sort-Object { [long]$_.Rozmiar } -Descending | Select-Object -First 40)) {
            D ('    + ' + (Hex $r.Baza) + '  ' + [math]::Round($r.Rozmiar / 1KB) + ' KB  ' + $r.Typ + ' ' + $r.Ochrona + $(if ($r.Plik) { '  ' + $r.Plik } else { '' })) 'Yellow'
        }
        if ($newExec.Count -gt 40) { D ('    ... i ' + ($newExec.Count - 40) + ' mniejszych') 'DarkGray' }
        if ($newPE.Count -gt 0) {
            S ('    [!] Ukryty plik DLL/EXE w pamieci prywatnej (manual map): ' + $newPE.Count) 'Red'; $found++
            D ''
            D '  NAGLOWKI MZ/PE W PAMIECI PRYWATNEJ (manual map):' 'White'
            foreach ($r in $newPE) { D ('    + ' + (Hex $r.Baza) + '  ' + [math]::Round($r.Rozmiar / 1KB) + ' KB  ' + $r.Ochrona) 'Red' }
        }
        $bigExec = @($newExec | Where-Object { [long]$_.Rozmiar -ge 128KB })
        if ($bigExec.Count -gt 0) {
            $kb = [math]::Round((($bigExec | Measure-Object -Property Rozmiar -Sum).Sum) / 1KB)
            S ('    [i] Nowe duze regiony kodu bez pliku (>=128 KB): ' + $bigExec.Count + ', razem ' + $kb + ' KB (JIT Javy tez to robi - porownaj z testem bez cheata)') 'Yellow'
        }

        # --- watki ---
        $ta = @{}; foreach ($t in @($pa.Watki)) { $ta[[int]$t.Tid] = $t }
        $tb = @{}; foreach ($t in @($pb.Watki)) { $tb[[int]$t.Tid] = $t }
        $newThr = @(@($pb.Watki) | Where-Object { -not $ta.ContainsKey([int]$_.Tid) })
        $goneThr = @(@($pa.Watki) | Where-Object { -not $tb.ContainsKey([int]$_.Tid) })
        $unbacked = @($newThr | Where-Object { [long]$_.Start -ne 0 -and -not $_.ZPliku })
        D ''
        D ('  WATKI: ' + @($pa.Watki).Count + ' -> ' + @($pb.Watki).Count + '  (nowe: ' + $newThr.Count + ', zakonczone: ' + $goneThr.Count + ')') 'White'
        foreach ($g in ($newThr | Group-Object { if ($_.Modul) { $_.Modul } elseif ([long]$_.Start -eq 0) { '(brak dostepu)' } else { '(BEZ PLIKU)' } } | Sort-Object Count -Descending)) {
            $col = 'Gray'; if ($g.Name -eq '(BEZ PLIKU)') { $col = 'Red' }
            D ('    + ' + $g.Count + ' x start w ' + $g.Name) $col
            foreach ($t in ($g.Group | Select-Object -First 5)) {
                D ('        TID ' + $t.Tid + '  start ' + (Hex $t.Start) + '  ' + $t.Stan + ' ' + $t.Czekanie + '  CPU ' + $t.CzasCPUms + ' ms') 'DarkGray'
            }
        }
        if ($unbacked.Count -gt 0) { S ('    [!] Nowe watki startujace z pamieci bez pliku: ' + $unbacked.Count) 'Red'; $found++ }
        S ('    [i] Watki: ' + @($pa.Watki).Count + ' -> ' + @($pb.Watki).Count + ' (nowe ' + $newThr.Count + ')') 'Gray'

        # --- sygnatury ---
        $sgA = @{}; foreach ($s in @($pa.Sygnatury)) { $sgA[$s.Klient + '|' + $s.Tekst] = [int]$s.Trafienia }
        $sigNew = @()
        foreach ($s in @($pb.Sygnatury)) {
            $before = 0; if ($sgA.ContainsKey($s.Klient + '|' + $s.Tekst)) { $before = $sgA[$s.Klient + '|' + $s.Tekst] }
            if ([int]$s.Trafienia -gt $before) { $sigNew += [pscustomobject]@{ Klient = $s.Klient; Tekst = $s.Tekst; Przed = $before; Po = [int]$s.Trafienia } }
        }
        D ''
        D ('  SYGNATURY Z CHECKERA - wiecej trafien niz przed: ' + $sigNew.Count) 'White'
        foreach ($s in $sigNew) { D ('    + [' + $s.Klient + '] ' + $s.Tekst + '   ' + $s.Przed + ' -> ' + $s.Po) $(if ($s.Przed -eq 0) { 'Red' } else { 'Yellow' }) }
        $sigFresh = @($sigNew | Where-Object { $_.Przed -eq 0 })
        if ($sigFresh.Count -gt 0) {
            $cl = @($sigFresh | ForEach-Object { $_.Klient } | Select-Object -Unique)
            S ('    [!] Nowe trafienia sygnatur: ' + $sigFresh.Count + ' (' + ($cl -join ', ') + ')') 'Red'; $found++
        }

        # --- nowe klasy Javy ---
        $ca = Read-Classes $A $pa
        $cb = Read-Classes $B $pb
        $newCls = New-Object System.Collections.Generic.List[string]
        foreach ($x in $cb) { if (-not $ca.Contains($x)) { $newCls.Add($x) } }
        $pkgA = New-Object 'System.Collections.Generic.HashSet[string]' ([StringComparer]::Ordinal)
        foreach ($x in $ca) { [void]$pkgA.Add((Pkg $x 2)) }
        $groups = @($newCls | Group-Object { Pkg $_ 2 } | Sort-Object Count -Descending)
        $freshPkgs = @($groups | Where-Object { -not $pkgA.Contains($_.Name) })
        D ''
        D ('  NOWE NAZWY KLAS/PAKIETOW JAVY W PAMIECI: ' + $newCls.Count + '  (' + $ca.Count + ' -> ' + $cb.Count + ')') 'White'
        D '  Pakiety, ktorych w ogole nie bylo przed (najlepsi kandydaci na sygnatury):' 'White'
        foreach ($g in ($freshPkgs | Select-Object -First 40)) {
            D ('    + ' + $g.Name + '/   (' + $g.Count + ' nazw)') 'Red'
            foreach ($x in ($g.Group | Select-Object -First 4)) { D ('        ' + $x) 'DarkGray' }
            if ($g.Name.Length -ge $MinLen -and $g.Count -ge 3) { $suggest.Add($g.Name + '/') }
        }
        D '  Najwiecej nowych nazw w pakietach, ktore juz byly (zwykle normalna praca gry):' 'White'
        foreach ($g in (@($groups | Where-Object { $pkgA.Contains($_.Name) }) | Select-Object -First 15)) {
            D ('    ~ ' + $g.Name + '/   (+' + $g.Count + ')') 'DarkGray'
        }
        foreach ($x in $newCls) { $allNewClasses.Add($pb.Pid.ToString() + "`t" + $x) }
        if ($freshPkgs.Count -gt 0) {
            S ('    [!] Nowe pakiety klas Javy: ' + $freshPkgs.Count + ' - ' + ((@($freshPkgs | Select-Object -First 5 | ForEach-Object { $_.Name })) -join ', ')) 'Red'; $found++
        }

        # --- pamiec ---
        $wa = $pa.Pamiec; $wb = $pb.Pamiec
        D ''
        D '  PAMIEC:' 'White'
        D ('    Working set: ' + $wa.WorkingSetMB + ' -> ' + $wb.WorkingSetMB + ' MB') 'Gray'
        D ('    Prywatna:    ' + $wa.PrywatnaMB + ' -> ' + $wb.PrywatnaMB + ' MB') 'Gray'
        D ('    Uchwyty:     ' + $wa.Uchwyty + ' -> ' + $wb.Uchwyty) 'Gray'
        if ($wa.PoTypie -and $wb.PoTypie) {
            foreach ($prop in $wb.PoTypie.PSObject.Properties) {
                $va = [double]$wa.PoTypie.($prop.Name); $vb = [double]$prop.Value
                if ([math]::Abs($vb - $va) -ge 0.1) { D ('    ' + $prop.Name.PadRight(22) + $va + ' -> ' + $vb + ' MB') 'Gray' }
            }
        }
        S ('    [i] Pamiec prywatna: ' + $wa.PrywatnaMB + ' -> ' + $wb.PrywatnaMB + ' MB, uchwyty ' + $wa.Uchwyty + ' -> ' + $wb.Uchwyty) 'Gray'

        if ($found -eq 0) { S '    Nic podejrzanego sie nie pojawilo.' 'Green' }
    }

    # --- sklejenie raportu ---
    Out ('=' * 70) 'DarkCyan'
    Out '  BellHub SS - porownanie snapshotow' 'Green'
    Out ('  PRZED: ' + $sa.Czas + '  (' + (Split-Path $A -Leaf) + ')') 'Gray'
    Out ('  PO:    ' + $sb.Czas + '  (' + (Split-Path $B -Leaf) + ')') 'Gray'
    Out ('=' * 70) 'DarkCyan'
    Out '  PODSUMOWANIE - co pojawilo sie po injecie' 'White'
    foreach ($x in $sum) { $Raport.Add($x) }
    if ($suggest.Count -gt 0) {
        Out ''
        Out '  PROPOZYCJE SYGNATUR (sprawdz na czystym kliencie zanim dodasz do checkera):' 'White'
        Out '  [Nowy cheat]' 'Yellow'
        foreach ($x in ($suggest | Select-Object -Unique)) { Out ('  ' + $x) 'Yellow' }
    }
    Out ''
    Out '  SZCZEGOLY' 'White'
    foreach ($x in $detail) { $Raport.Add($x) }

    foreach ($x in $Raport) { Write-Host $x[0] -ForegroundColor $x[1] }
    $rep = Join-Path $dir ('raport-porownanie-' + $stamp + '.txt')
    $utf8 = New-Object System.Text.UTF8Encoding($false)
    [System.IO.File]::WriteAllLines($rep, [string[]]@($Raport | ForEach-Object { $_[0] }), $utf8)
    $nk = Join-Path $dir ('nowe-klasy-' + $stamp + '.txt')
    [System.IO.File]::WriteAllLines($nk, [string[]]$allNewClasses, $utf8)
    Write-Host ''
    Write-Host ('  Raport: ' + $rep) -ForegroundColor Green
    Write-Host ('  Wszystkie nowe nazwy klas: ' + $nk) -ForegroundColor Green
}

function Get-Latest([string]$label) {
    if (-not (Test-Path -LiteralPath $Folder)) { return $null }
    $f = Get-ChildItem -LiteralPath $Folder -Filter ('snapshot-' + $label + '-*.json') -ErrorAction SilentlyContinue | Sort-Object LastWriteTime -Descending | Select-Object -First 1
    if ($f) { return $f.FullName }
    return $null
}

# =====================================================================
#  START
# =====================================================================
$a0 = ''; if ($args.Count -gt 0) { $a0 = ([string]$args[0]).ToLower() }
if ($a0 -eq 'przed' -or $a0 -eq 'before') { [void](New-Snapshot 'przed'); return }
if ($a0 -eq 'po' -or $a0 -eq 'after')     { [void](New-Snapshot 'po'); return }
if ($a0 -eq 'diff') {
    if ($args.Count -ge 3) { Compare-Snapshots ([string]$args[1]) ([string]$args[2]) }
    else {
        $x = Get-Latest 'przed'; $y = Get-Latest 'po'
        if ($x -and $y) { Compare-Snapshots $x $y } else { Write-Host '  Brak snapshotow przed/po.' -ForegroundColor Yellow }
    }
    return
}

while ($true) {
    Write-Host ''
    Write-Host '  ==================================================' -ForegroundColor DarkCyan
    Write-Host ('   BellHub SS - Snapshot i porownanie (v' + $Wersja + ')') -ForegroundColor Green
    Write-Host '  ==================================================' -ForegroundColor DarkCyan
    Write-Host ('   Folder: ' + $Folder) -ForegroundColor DarkGray
    if (-not $jestAdmin) { Write-Host '   Brak uprawnien administratora - najlepiej uruchom PowerShell jako admin.' -ForegroundColor Yellow }
    Write-Host '   1  Snapshot PRZED injectem (czysta gra)'
    Write-Host '   2  Snapshot PO injecie'
    Write-Host '   3  Porownaj ostatni PRZED z ostatnim PO'
    Write-Host '   4  Porownaj dwa wybrane pliki .json'
    Write-Host '   5  Otworz folder ze snapshotami'
    Write-Host '   0  Wyjscie'
    $ch = Read-Host '  Wybierz'
    switch ($ch) {
        '1' { [void](New-Snapshot 'przed') }
        '2' { [void](New-Snapshot 'po') }
        '3' {
            $x = Get-Latest 'przed'; $y = Get-Latest 'po'
            if ($x -and $y) { Compare-Snapshots $x $y } else { Write-Host '  Najpierw zrob snapshot PRZED (1) i PO (2).' -ForegroundColor Yellow }
        }
        '4' {
            $x = (Read-Host '  Sciezka pliku PRZED').Trim('"', ' ')
            $y = (Read-Host '  Sciezka pliku PO').Trim('"', ' ')
            if ((Test-Path -LiteralPath $x) -and (Test-Path -LiteralPath $y)) { Compare-Snapshots $x $y } else { Write-Host '  Nie ma takiego pliku.' -ForegroundColor Yellow }
        }
        '5' { if (-not (Test-Path -LiteralPath $Folder)) { New-Item -ItemType Directory -Path $Folder -Force | Out-Null }; Start-Process explorer.exe $Folder }
        '0' { return }
        default { }
    }
}
} @args
