# BellHub SS Checker - wersja na zywo
# Uruchomienie (PowerShell):
#    irm https://raw.githubusercontent.com/Mateoonaw123/bellhub-ss/main/skrypt.ps1 | iex
# Skrypt tylko ODCZYTUJE pamiec procesow Minecrafta. Niczego nie usuwa, nie pobiera i nie wysyla.

$BellHubUrl = 'https://raw.githubusercontent.com/Mateoonaw123/bellhub-ss/main/skrypt.ps1'

& {
# ---- Uprawnienia administratora (zastepuje czesc .bat) ----
$jestAdmin = ([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
if (-not $jestAdmin) {
    Write-Host "Prosze o uprawnienia administratora... Potwierdz okno 'Czy chcesz zezwolic'. Skrypt otworzy sie w nowym oknie." -ForegroundColor Yellow
    $arg = "-NoProfile -ExecutionPolicy Bypass -Command `"[Net.ServicePointManager]::SecurityProtocol='Tls12'; irm '$BellHubUrl' | iex`""
    if ($PSCommandPath) { $arg = "-NoProfile -ExecutionPolicy Bypass -File `"$PSCommandPath`"" }
    try { Start-Process powershell -Verb RunAs -ArgumentList $arg -ErrorAction Stop } catch { Write-Host "Nie uzyskano uprawnien administratora." -ForegroundColor Red }
    return
}
try { $Host.UI.RawUI.WindowTitle = 'BellHub SS Checker - wersja na zywo' } catch {}

# =====================================================================
#  BellHub SS Checker
#  Sprawdza WSZYSTKIE wlaczone Minecrafty (kazdy klient/launcher)
#  i szuka cheatow wstrzyknietych (injectowanych) do gry.
#
#  Co sprawdza w kazdym procesie gry:
#   1. Agenty Javy podlaczone w trakcie gry (runtime attach)
#   2. Agenty Javy w parametrach uruchomienia (-javaagent / -agentpath)
#   3. Obce biblioteki DLL wstrzykniete do procesu
#   4. Ukryte DLL w pamieci (manual map - DLL bez wpisu na liscie modulow)
#   5. Stringi cheatow w pamieci (z pliku sygnatury.txt)
#
#  Skrypt NICZEGO nie usuwa, nie pobiera i nie wysyla do internetu.
# =====================================================================

# ---------------- USTAWIENIA ----------------
# Wklej tutaj link webhooka z Discorda (Ustawienia kanalu -> Integracje -> Webhooki)
$WebhookUrl     = ''   # WERSJA NA ZYWO: wynik pokazuje sie na ekranie, nic nie jest wysylane
$MinLen         = 6    # stringi krotsze niz tyle znakow sa pomijane
$StrongLen      = 10   # string od tylu znakow = 2 pkt, krotszy = 1 pkt
$PointsDetected = 4    # od tylu punktow za stringi jednego cheata = WYKRYTO
# --------------------------------------------

$ScriptDir = $null; if ($env:BH_SELF) { $ScriptDir = Split-Path -Parent $env:BH_SELF }
$Report    = New-Object System.Collections.Generic.List[string]

# Szczegoly trafiaja tylko do raportu (wysylanego na Discorda), gracz ich nie widzi
function Log {
    param([string]$Text = '', [string]$Color = 'Gray')
    $Report.Add($Text)
}

# ---------------- Czesc w C# (odczyt pamieci) ----------------
$cs = @'
using System;
using System.Collections.Generic;
using System.Runtime.InteropServices;

public static class BHMem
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

    const uint ACCESS = 0x0400 | 0x0010;   // QUERY_INFORMATION | VM_READ
    const uint MEM_COMMIT = 0x1000;
    const uint MEM_PRIVATE = 0x20000;
    const uint PAGE_NOACCESS = 0x01;
    const uint PAGE_GUARD = 0x100;
    const int CHUNK = 16 * 1024 * 1024;
    const long MAX_ADDR = 0x7FFFFFFFFFFF;

    static bool Readable(MBI m)
    {
        return m.State == MEM_COMMIT && m.Protect != 0
            && (m.Protect & PAGE_GUARD) == 0 && (m.Protect & PAGE_NOACCESS) == 0;
    }

    static IntPtr Open(int pid, out string error)
    {
        error = "";
        IntPtr h = OpenProcess(ACCESS, false, pid);
        if (h == IntPtr.Zero)
            error = "Nie mozna otworzyc procesu (kod " + Marshal.GetLastWin32Error() + "). Uruchom jako administrator.";
        return h;
    }

    // Szuka naglowkow plikow DLL/EXE w pamieci prywatnej (tak wyglada DLL wstrzykniety metoda manual map)
    public static string[] FindHiddenPE(int pid, out string error)
    {
        List<string> res = new List<string>();
        IntPtr h = Open(pid, out error);
        if (h == IntPtr.Zero) return res.ToArray();
        try
        {
            byte[] hdr = new byte[0x1000];
            long addr = 0;
            int mbiSize = Marshal.SizeOf(typeof(MBI));
            while (addr < MAX_ADDR)
            {
                MBI m;
                if (VirtualQueryEx(h, new IntPtr(addr), out m, new IntPtr(mbiSize)) == IntPtr.Zero) break;
                long baseA = m.BaseAddress.ToInt64();
                long size = m.RegionSize.ToInt64();
                if (size <= 0) break;
                if (Readable(m) && m.Type == MEM_PRIVATE && m.BaseAddress == m.AllocationBase)
                {
                    IntPtr got;
                    ReadProcessMemory(h, m.BaseAddress, hdr, new IntPtr(Math.Min(size, (long)hdr.Length)), out got);
                    int n = (int)got.ToInt64();
                    if (n >= 0x40 && hdr[0] == 0x4D && hdr[1] == 0x5A)
                    {
                        int lfa = BitConverter.ToInt32(hdr, 0x3C);
                        if (lfa > 0 && lfa + 4 <= n && hdr[lfa] == 0x50 && hdr[lfa + 1] == 0x45 && hdr[lfa + 2] == 0 && hdr[lfa + 3] == 0)
                        {
                            res.Add("adres 0x" + baseA.ToString("X") + ", rozmiar " + (size / 1024) + " KB");
                        }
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

    // Kod wykonywalny w pamieci prywatnej bez pliku na dysku (manual map z usunietym naglowkiem).
    // Wynik: "D|..." = wykryto, "S|..." = podejrzane, "P|..." = poszlaka (maly region RWX, np. hook)
    public static string[] FindUnbackedCode(int pid, out string error)
    {
        List<string> res = new List<string>();
        IntPtr h = Open(pid, out error);
        if (h == IntPtr.Zero) return res.ToArray();
        try
        {
            long addr = 0;
            int mbiSize = Marshal.SizeOf(typeof(MBI));
            while (addr < MAX_ADDR)
            {
                MBI m;
                if (VirtualQueryEx(h, new IntPtr(addr), out m, new IntPtr(mbiSize)) == IntPtr.Zero) break;
                long baseA = m.BaseAddress.ToInt64();
                long size = m.RegionSize.ToInt64();
                if (size <= 0) break;
                if (m.State == MEM_COMMIT && m.Type == MEM_PRIVATE && m.BaseAddress == m.AllocationBase)
                {
                    uint pr = m.Protect & 0xFF;
                    string info = "adres 0x" + baseA.ToString("X") + ", " + (size / 1024) + " KB";
                    if ((pr == 0x10 || pr == 0x20) && size >= 128 * 1024)
                        res.Add("D|" + info + " (kod tylko do wykonania)");
                    else if ((pr == 0x40 || pr == 0x80) && size >= 128 * 1024 && size < 16L * 1024 * 1024)
                        res.Add("S|" + info + " (kod do zapisu i wykonania)");
                    else if ((pr == 0x40 || pr == 0x80) && size < 128 * 1024)
                        res.Add("P|" + info + " (maly kod RWX bez pliku - typowy slad hooka)");
                }
                long next = baseA + size;
                if (next <= addr) break;
                addr = next;
            }
        }
        finally { CloseHandle(h); }
        return res.ToArray();
    }

    // Watki, ktore wystartowaly z pamieci bez pliku DLL/EXE (tak dzialaja ukryte cheaty)
    public static string[] FindUnbackedThreads(int pid, int[] tids, out string error)
    {
        List<string> res = new List<string>();
        IntPtr h = Open(pid, out error);
        if (h == IntPtr.Zero) return res.ToArray();
        try
        {
            int mbiSize = Marshal.SizeOf(typeof(MBI));
            foreach (int tid in tids)
            {
                IntPtr th = OpenThread(0x0040, false, tid);   // THREAD_QUERY_INFORMATION
                if (th == IntPtr.Zero) continue;
                try
                {
                    IntPtr start;
                    if (NtQueryInformationThread(th, 9, out start, IntPtr.Size, IntPtr.Zero) != 0) continue;
                    if (start == IntPtr.Zero) continue;
                    MBI m;
                    if (VirtualQueryEx(h, start, out m, new IntPtr(mbiSize)) == IntPtr.Zero) continue;
                    if (m.Type != 0x1000000)   // nie MEM_IMAGE = brak pliku
                        res.Add("watek " + tid + " startuje z 0x" + start.ToInt64().ToString("X"));
                }
                finally { CloseHandle(th); }
            }
        }
        finally { CloseHandle(h); }
        return res.ToArray();
    }

    // Liczy wystapienia podanych ciagow bajtow w calej pamieci procesu
    public static int[] Scan(int pid, byte[][] patterns, out long scanned, out string error)
    {
        scanned = 0;
        int[] counts = new int[patterns.Length];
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

        IntPtr h = Open(pid, out error);
        if (h == IntPtr.Zero) return counts;
        try
        {
            byte[] buf = new byte[CHUNK + maxLen];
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
                        }
                        off += CHUNK;
                    }
                }
                long next = baseA + size;
                if (next <= addr) break;
                addr = next;
            }
        }
        finally { CloseHandle(h); }
        return counts;
    }

    // true = DLL eksportuje funkcje JNI (Java_...), czyli zostala zaladowana przez kod Javy (np. mod),
    // a nie wstrzyknieta z zewnatrz
    public static bool HasJniExports(string path)
    {
        try
        {
            byte[] f = System.IO.File.ReadAllBytes(path);
            if (f.Length < 0x40 || f[0] != 0x4D || f[1] != 0x5A) return false;
            int pe = BitConverter.ToInt32(f, 0x3C);
            if (pe <= 0 || pe + 24 > f.Length || BitConverter.ToUInt32(f, pe) != 0x00004550) return false;
            int numSec = BitConverter.ToUInt16(f, pe + 6);
            int optSize = BitConverter.ToUInt16(f, pe + 20);
            int opt = pe + 24;
            int dd = (BitConverter.ToUInt16(f, opt) == 0x20b) ? opt + 112 : opt + 96;
            if (dd + 8 > f.Length) return false;
            uint expRva = BitConverter.ToUInt32(f, dd);
            if (expRva == 0) return false;
            int secTab = opt + optSize;
            int eo = RvaToOff(f, secTab, numSec, expRva);
            if (eo < 0 || eo + 40 > f.Length) return false;
            uint numNames = BitConverter.ToUInt32(f, eo + 24);
            int no = RvaToOff(f, secTab, numSec, BitConverter.ToUInt32(f, eo + 32));
            if (no < 0) return false;
            string[] pre = new string[] { "Java_", "_Java_", "JNI_OnLoad", "_JNI_OnLoad" };
            for (uint i = 0; i < numNames && i < 100000; i++)
            {
                int ptr = no + (int)i * 4;
                if (ptr + 4 > f.Length) break;
                int o = RvaToOff(f, secTab, numSec, BitConverter.ToUInt32(f, ptr));
                if (o < 0) continue;
                foreach (string x in pre)
                {
                    if (o + x.Length > f.Length) continue;
                    bool ok = true;
                    for (int k = 0; k < x.Length; k++) { if (f[o + k] != (byte)x[k]) { ok = false; break; } }
                    if (ok) return true;
                }
            }
        }
        catch { }
        return false;
    }

    static int RvaToOff(byte[] f, int secTab, int n, uint rva)
    {
        for (int i = 0; i < n; i++)
        {
            int s = secTab + i * 40;
            if (s + 40 > f.Length) break;
            uint vsz = BitConverter.ToUInt32(f, s + 8);
            uint va = BitConverter.ToUInt32(f, s + 12);
            uint rsz = BitConverter.ToUInt32(f, s + 16);
            uint raw = BitConverter.ToUInt32(f, s + 20);
            uint size = Math.Max(vsz, rsz);
            if (rva >= va && rva < va + size)
            {
                long off = (long)raw + (rva - va);
                if (off < f.Length) return (int)off;
                return -1;
            }
        }
        return -1;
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
if (-not ('BHMem' -as [type])) { Add-Type -TypeDefinition $cs -Language CSharp }

# ---------------- Pomocnicze ----------------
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

function Read-Signatures([string]$Path) {
    $list = @()
    $client = 'Nieznany'
    foreach ($raw in ($SigText -split "`n")) {
        $line = $raw.Trim()
        if ($line.Length -eq 0 -or $line.StartsWith('//')) { continue }
        if ($line -match '^\[(.+)\]$') { $client = $Matches[1].Trim(); continue }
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
    if ($c.Contains('minecraft'))      { return 'Minecraft (inny klient)' }
    return $null
}

function Get-Arg([string]$cmd, [string]$name) {
    $m = [regex]::Match($cmd, '--' + $name + '\s+("[^"]+"|\S+)')
    if ($m.Success) { return $m.Groups[1].Value.Trim('"') }
    return '?'
}

# Biblioteki, ktore normalnie laduje Minecraft / launchery / nakladki
$OkDllNames = @('lwjgl', 'glfw', 'openal', 'jinput', 'jemalloc', 'jnidispatch', 'jna', 'netty', 'sqlite',
                'zstd', 'lz4', 'snappy', 'jansi', 'jcef', 'libcef', 'chrome_elf', 'icu', 'discord',
                'gameoverlayrenderer', 'graphics-hook', 'rtsshooks', 'overwolf', 'medal', 'nvspcap')
# Foldery launcherow (niepodpisane DLL stad sa traktowane jako normalne)
$LauncherDirs = @('\.lunarclient\', '\badlion client\', '\.feather\', '\feather\', '\.minecraft\', '\labymod',
                  '\curseforge\', '\modrinth', '\prismlauncher\', '\multimc', '\.tlauncher\', '\tlauncher\', '\atlauncher\')
# Miejsca, z ktorych zwykle laduja sie injectory
$BadDirs = @('\appdata\local\temp\', '\downloads\', '\desktop\', '\documents\', '\pobrane\', '\pulpit\',
             '\dokumenty\', '\$recycle.bin\', '\users\public\', '\programdata\')

function Test-Contains([string]$path, $list) {
    foreach ($x in $list) { if ($path.Contains($x)) { return $true } }
    return $false
}

# ---------------- WYGLAD OKNA ----------------
try { [Console]::OutputEncoding = [System.Text.Encoding]::UTF8 } catch { }
try { [Console]::CursorVisible = $false } catch { }
$CHK = [string][char]0x2714
$DOT = [string][char]0x2022
$ARR = [string][char]0x25B6
$BLK = [string][char]0x2588
$HL  = [string][char]0x2550
$VL  = [string][char]0x2551
$script:StepText = $null
$E_R2 = [char]::ConvertFromUtf32(0x1F534)

function Show-Banner {
    $art = @(
        '####   #####  #      #      #   #  #   #  ####',
        '#   #  #      #      #      #   #  #   #  #   #',
        '####   ####   #      #      #####  #   #  ####',
        '#   #  #      #      #      #   #  #   #  #   #',
        '####   #####  #####  #####  #   #   ###   ####'
    )
    $cols = @('Cyan', 'Cyan', 'DarkCyan', 'DarkCyan', 'Blue')
    Write-Host ''
    for ($i = 0; $i -lt $art.Count; $i++) { Write-Host ('    ' + $art[$i].Replace('#', $BLK)) -ForegroundColor $cols[$i] }
    Write-Host ''
    Write-Host '    S C R E E N S H A R E   C H E C K E R' -ForegroundColor White
    Write-Host ('    ' + ($HL * 47)) -ForegroundColor DarkGray
    Write-Host '    Program sprawdza TYLKO uruchomionego Minecrafta' -ForegroundColor Gray
    Write-Host '    (jego pamiec i biblioteki) pod katem cheatow.' -ForegroundColor Gray
    Write-Host '    Nie przeglada Twoich plikow ani danych osobistych.' -ForegroundColor Gray
    Write-Host '    Do administracji trafia tylko raport ze skanu gry.' -ForegroundColor Gray
    Write-Host ('    ' + ($HL * 47)) -ForegroundColor DarkGray
    Write-Host '    Nie zamykaj okna i nie wylaczaj Minecrafta.' -ForegroundColor Yellow
    Write-Host ''
}

function Step-Done {
    if (-not $script:StepText) { return }
    Write-Host ("`r" + ('      ' + $CHK + '  ' + $script:StepText).PadRight(64)) -ForegroundColor Green
    $script:StepText = $null
}

function Step-Start([string]$t) {
    Step-Done
    $script:StepText = $t
    Write-Host ('      ' + $DOT + '  ' + $t + '...') -NoNewline -ForegroundColor DarkGray
}

function Show-Box([string[]]$lines, [string]$color) {
    $w = 54
    Write-Host ''
    Write-Host ('    ' + [char]0x2554 + ($HL * $w) + [char]0x2557) -ForegroundColor $color
    foreach ($l in $lines) { Write-Host ('    ' + $VL + '  ' + $l.PadRight($w - 2) + $VL) -ForegroundColor $color }
    Write-Host ('    ' + [char]0x255A + ($HL * $w) + [char]0x255D) -ForegroundColor $color
    Write-Host ''
}

# =====================================================================
#  START
# =====================================================================
Clear-Host
try { $Host.UI.RawUI.WindowTitle = 'BellHub SS Checker' } catch { }
Show-Banner
$start = Get-Date
Log '  BellHub SS Checker - sprawdzanie injectowanych cheatow' 'Green'
Log ("  " + $start.ToString('yyyy-MM-dd HH:mm:ss') + "   Komputer: " + $env:COMPUTERNAME + "   Konto Windows: " + $env:USERNAME)

$isAdmin = ([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
if (-not $isAdmin) { Log '  UWAGA: brak uprawnien administratora - wynik moze byc niepelny.' 'Yellow' }

$sigs = @(Read-Signatures '' | Where-Object { $_.Text.Length -ge $MinLen })
$latin1 = [System.Text.Encoding]::GetEncoding(28591)
$utf16  = [System.Text.Encoding]::Unicode
$patList = New-Object 'System.Collections.Generic.List[byte[]]'
foreach ($s in $sigs) { $patList.Add($latin1.GetBytes($s.Text)); $patList.Add($utf16.GetBytes($s.Text)) }
$patterns = $patList.ToArray()

# Wszystkie procesy Javy + kazdy proces z Minecraftem w parametrach (np. Java o zmienionej nazwie)
Write-Host '    Przygotowanie' -ForegroundColor White
Step-Start 'Wyszukiwanie wlaczonego Minecrafta'
$procs = @(Get-CimInstance Win32_Process -ErrorAction SilentlyContinue | Where-Object {
    $n = ([string]$_.Name).ToLower()
    $c = ([string]$_.CommandLine).ToLower()
    $n -eq 'javaw.exe' -or $n -eq 'java.exe' -or $c.Contains('net.minecraft')
})

Step-Done
$results = @()
if ($procs.Count -eq 0) {
    Log ''
    Log '  Nie znaleziono wlaczonego Minecrafta.' 'Yellow'
    Log '  Popros gracza, zeby wlaczyl gre i wszedl na serwer, potem uruchom skan ponownie.' 'Yellow'
}

$idx = 0
foreach ($p in $procs) {
    $idx++
    $procId = [int]$p.ProcessId
    $cmd = [string]$p.CommandLine
    $client = Get-ClientName $cmd
    if (-not $client) { $client = 'Java (nie wyglada na Minecrafta)' }
    Write-Host ''
    Write-Host ('    ' + $ARR + ' Klient ' + $idx + '/' + $procs.Count + ': ' + $client) -ForegroundColor Cyan
    $nick = Get-Arg $cmd 'username'
    $ver  = Get-Arg $cmd 'version'
    $level = 0                       # 0 = czysto, 1 = podejrzane, 2 = wykryto
    $reasons = New-Object System.Collections.Generic.List[string]
    $hints = New-Object System.Collections.Generic.List[string]   # poszlaki - nie wplywaja na werdykt
    $cheats  = New-Object System.Collections.Generic.List[string]

    Log ''
    Log ('=' * 70) 'DarkCyan'
    Log ("  " + $client + "   |   Nick: " + $nick + "   |   Wersja: " + $ver + "   |   PID " + $procId) 'Cyan'
    Log ("  Plik: " + $p.ExecutablePath) 'DarkGray'
    Log ('=' * 70) 'DarkCyan'

    Step-Start 'Odczyt procesu gry'
    # --- lista modulow (DLL) ---
    $mods = @()
    try { $mods = @((Get-Process -Id $procId -ErrorAction Stop).Modules) } catch { }
    if ($mods.Count -eq 0) { Log '  Nie udalo sie odczytac listy DLL procesu.' 'Yellow' }
    $modNames = @($mods | ForEach-Object { ([string]$_.ModuleName).ToLower() })

    Step-Start 'Agenty Javy'
    # --- 1 i 2: agenty Javy ---
    $agentFlag = $cmd -match '-javaagent|-agentpath|-agentlib'
    if ($modNames -contains 'instrument.dll' -and -not $agentFlag) {
        $level = 2
        $reasons.Add('Agent Javy podlaczony w trakcie gry (runtime attach) - typowy sposob injectowania cheatow')
        Log '  [WYKRYTO] Agent Javy podlaczony w trakcie gry - tak dziala wiekszosc injectowanych cheatow.' 'Red'
    }
    if ($modNames -contains 'jdwp.dll') {
        Log '  [info] Debugger Javy (jdwp.dll) - sam w sobie nie przesadza, pomijam w werdykcie.' 'DarkGray'
    }
    foreach ($m in [regex]::Matches($cmd, '-(javaagent|agentpath):("[^"]+"|\S+)')) {
        $ap = $m.Groups[2].Value.Trim('"')
        $apl = $ap.ToLower()
        if ((Test-Contains $apl $LauncherDirs) -or $apl.Contains('authlib')) {
            Log ("  [info] Agent z launchera (zwykle normalne): " + $ap) 'DarkGray'
        } else {
            $level = 2
            $reasons.Add('Agent Javy wstrzykniety spoza launchera: ' + $ap)
            Log ("  [WYKRYTO] Agent Javy spoza launchera (typowy inject cheata): " + $ap) 'Red'
        }
    }
    if (-not $agentFlag -and -not ($modNames -contains 'instrument.dll')) {
        Log '  Agenty Javy: brak.' 'Green'
    }

    Step-Start 'Biblioteki DLL'
    # --- 3: obce DLL ---
    $javaHome = ''
    if ($p.ExecutablePath) { $javaHome = (Split-Path (Split-Path $p.ExecutablePath -Parent) -Parent).ToLower() }
    $winDir = $env:windir.ToLower()
    $dllBad = 0
    foreach ($mod in $mods) {
        $fp = [string]$mod.FileName
        $lp = $fp.ToLower()
        $nm = ([string]$mod.ModuleName).ToLower()
        if (-not $lp) { continue }
        if ($lp.StartsWith($winDir)) { continue }
        if ($javaHome -and $lp.StartsWith($javaHome)) { continue }
        $known = $false
        foreach ($k in $OkDllNames) { if ($nm.StartsWith($k)) { $known = $true; break } }
        if ($known) { continue }
        $signed = $false
        try { $signed = ((Get-AuthenticodeSignature -LiteralPath $fp -ErrorAction Stop).Status -eq 'Valid') } catch { }
        if ($signed) { continue }
        if ([BHMem]::HasJniExports($fp)) {
            Log ("  [info] Natywna biblioteka moda/Javy (zaladowana przez gre): " + $fp) 'DarkGray'
            continue
        }
        if (Test-Contains $lp $BadDirs) {
            $level = 2
            $reasons.Add('Wstrzyknieta niepodpisana DLL: ' + $fp)
            Log ("  [WYKRYTO] Niepodpisana DLL wstrzyknieta z podejrzanego miejsca: " + $fp) 'Red'
            $dllBad++
        } elseif (Test-Contains $lp $LauncherDirs) {
            Log ("  [info] DLL z folderu launchera: " + $fp) 'DarkGray'
        } else {
            Log ("  [info] Niepodpisana DLL (moze byc mod) - pomijam w werdykcie: " + $fp) 'DarkGray'
        }
    }
    if ($dllBad -eq 0 -and $mods.Count -gt 0) { Log '  Biblioteki DLL: nic obcego.' 'Green' }

    Step-Start 'Ukryte DLL w pamieci'
    # --- 4: ukryte DLL (manual map) ---
    $err = ''
    $hidden = [BHMem]::FindHiddenPE($procId, [ref]$err)
    if ($err) {
        Log ("  [info] Nie udalo sie odczytac pamieci gry (brak uprawnien?) - pomijam w werdykcie.") 'DarkGray'
    } elseif ($hidden.Length -gt 0) {
        $level = 2
        $reasons.Add('Ukryta DLL w pamieci (manual map): ' + $hidden.Length + ' szt.')
        Log ("  [WYKRYTO] Ukryte DLL w pamieci (manual map) - " + $hidden.Length + " szt.:") 'Red'
        foreach ($x in $hidden) { Log ("        " + $x) 'Red' }
    } else {
        Log '  Ukryte DLL w pamieci: brak.' 'Green'
    }

    Step-Start 'Ukryty kod w pamieci'
    # --- 4b: kod w pamieci bez pliku (manual map z usunietym naglowkiem) ---
    if (-not $err) {
        $e3 = ''
        $code = [BHMem]::FindUnbackedCode($procId, [ref]$e3)
        $dCode = @($code | Where-Object { $_.StartsWith('D|') })
        $sCode = @($code | Where-Object { $_.StartsWith('S|') })
        $pCode = @($code | Where-Object { $_.StartsWith('P|') })
        foreach ($x in $dCode) {
            $level = 2
            $reasons.Add('Ukryty kod w pamieci bez pliku: ' + $x.Substring(2))
            Log ("  [WYKRYTO] Ukryty kod w pamieci bez pliku (manual map): " + $x.Substring(2)) 'Red'
        }
        foreach ($x in $sCode) {
            Log ("  [info] Kod RWX w pamieci (robi to tez zwykla Java) - pomijam w werdykcie: " + $x.Substring(2)) 'DarkGray'
        }
        # Poszlaka: male prywatne regiony RWX bez pliku (tak wyglada hook cheata, ale robi to tez
        # Java/LWJGL i nakladki typu Discord) - pokazujemy, NIE wplywa na werdykt
        if ($pCode.Count -gt 0) {
            $hints.Add('Male regiony kodu RWX bez pliku: ' + $pCode.Count + ' szt. (typowy slad hooka, ale robi to tez Java)')
            Log ("  [poszlaka] Male regiony kodu RWX bez pliku (" + $pCode.Count + ") - nie wplywa na werdykt:") 'Yellow'
            foreach ($x in ($pCode | Select-Object -First 10)) { Log ("        " + $x.Substring(2)) 'Yellow' }
        }
        if ($code.Length -eq 0) { Log '  Ukryty kod w pamieci: brak.' 'Green' }

        Step-Start 'Watki gry'
        # --- 4c: watki uruchomione z ukrytego kodu ---
        $tids = @()
        try { $tids = @((Get-Process -Id $procId -ErrorAction Stop).Threads | ForEach-Object { [int]$_.Id }) } catch { }
        $e4 = ''
        $thr = [BHMem]::FindUnbackedThreads($procId, [int[]]$tids, [ref]$e4)
        if ($thr.Length -gt 0) {
            $level = 2
            $reasons.Add('Watki uruchomione z ukrytego kodu: ' + $thr.Length + ' szt.')
            Log ("  [WYKRYTO] Watki uruchomione z ukrytego kodu (" + $thr.Length + "):") 'Red'
            foreach ($x in $thr) { Log ("        " + $x) 'Red' }
        } else {
            Log ("  Watki (" + $tids.Count + "): wszystkie startuja z normalnych plikow.") 'Green'
        }
    }

    Step-Start 'Skan pamieci (stringi cheatow)'
    # --- 5: stringi cheatow ---
    if (-not $err -and $patterns.Length -gt 0) {
        Log '  Skanuje pamiec w poszukiwaniu stringow cheatow... (do kilku minut)' 'Gray'
        $scanned = [long]0
        $err2 = ''
        $counts = [BHMem]::Scan($procId, $patterns, [ref]$scanned, [ref]$err2)
        $byClient = @{}
        for ($i = 0; $i -lt $sigs.Count; $i++) {
            $hits = $counts[2 * $i] + $counts[2 * $i + 1]
            if ($hits -le 0) { continue }
            $s = $sigs[$i]
            if (-not $byClient.ContainsKey($s.Client)) { $byClient[$s.Client] = @{ Pts = 0; Items = @() } }
            $pts = 1
            if ($s.Text.Length -ge $StrongLen) { $pts = 2 }
            $byClient[$s.Client].Pts += $pts
            $byClient[$s.Client].Items += ("'" + $s.Text + "' x" + $hits)
        }
        if ($byClient.Count -eq 0) {
            Log ("  Stringi cheatow: brak trafien (przeskanowano " + [math]::Round($scanned / 1MB) + " MB).") 'Green'
        }
        # Sekcje "slabe" (haki/poszlaki) - tylko do wiadomosci, nie wplywaja na werdykt
        $weakSections = @('Hooki cheatow', 'Poszlaki')
        foreach ($c in $byClient.Keys) {
            $e = $byClient[$c]
            $isWeak = $weakSections -contains $c
            # Nazwa klienta (np. 'venturaclient') to pewna sygnatura: juz 2 pkt = WYKRYTO.
            # Nazwa klienta (np. venturaclient) = pewne. Reszta: tylko info.
            if (-not $isWeak -and $e.Pts -ge 2) {
                $level = 2
                if (-not $cheats.Contains($c)) { $cheats.Add($c) }
                $reasons.Add('Stringi cheata ' + $c + ' w pamieci (' + $e.Pts + ' pkt): ' + ($e.Items -join ', '))
                Log ("  [WYKRYTO] Stringi cheata " + $c + " (" + $e.Pts + " pkt): " + ($e.Items -join ', ')) 'Red'
            } else {
                $label = 'Slabe stringi ' + $c
                Log ("  [info] " + $label + " (" + $e.Pts + " pkt) - za slabe na werdykt: " + ($e.Items -join ', ')) 'DarkGray'
            }
        }
    }

    Step-Done
    # --- werdykt dla tego klienta ---
    Log ''
    if ($level -eq 2) { Log '  >>> WYNIK: WYKRYTO CHEATY <<<' 'Red' }
    else { Log '  >>> WYNIK: CZYSTO <<<' 'Green' }
    $results += [pscustomobject]@{ Client = $client; Nick = $nick; Pid = $procId; Level = $level; Reasons = $reasons; Hints = $hints; Cheats = $cheats }
}

# ---------------- PODSUMOWANIE ----------------
Log ''
Log ('#' * 70) 'White'
Log '  PODSUMOWANIE' 'White'
Log ('#' * 70) 'White'
$worst = 0
foreach ($r in $results) {
    if ($r.Level -gt $worst) { $worst = $r.Level }
    $txt = 'CZYSTO'; $col = 'Green'

    if ($r.Level -eq 2) { $txt = 'WYKRYTO INJECT'; $col = 'Red' }
    Log ("  " + $r.Client + " (nick: " + $r.Nick + ", PID " + $r.Pid + "): " + $txt) $col
    foreach ($why in $r.Reasons) { Log ("      - " + $why) $col }
    foreach ($h in $r.Hints) { Log ("      ? poszlaka: " + $h) 'Yellow' }
}
Log ''
if ($results.Count -eq 0) {
    Log '  BRAK WLACZONEGO MINECRAFTA - nie bylo czego sprawdzic.' 'Yellow'
} elseif ($worst -ge 2) {
    Log '  GRACZ GRA NA INJECTOWANYM CHEACIE (lub ma go wstrzyknietego do gry).' 'Red'
} else {
    Log '  NIE ZNALEZIONO INJECTOWANYCH CHEATOW.' 'Green'
}
Log '  (Skaner nie wykrywa wszystkiego, np. cheatow na poziomie sterownika - decyzje o banie podejmij sam.)' 'DarkGray'

# ---------------- WYSYLANIE NA DISCORDA ----------------
function Cut([string]$t, [int]$max) {
    if ($t.Length -gt $max) { return $t.Substring(0, $max - 3) + '...' }
    return $t
}

$E_G = [char]::ConvertFromUtf32(0x1F7E2); $E_Y = [char]::ConvertFromUtf32(0x1F7E1)
$E_R = [char]::ConvertFromUtf32(0x1F534); $E_W = [char]::ConvertFromUtf32(0x26AA)
$E_S = [char]::ConvertFromUtf32(0x1F6E1) + [char]0xFE0F
$verdict = 'CZYSTY'; $color = 3066993; $vEmoji = $E_G
if ($results.Count -eq 0) { $verdict = 'BRAK WLACZONEGO MINECRAFTA'; $color = 9807270; $vEmoji = $E_W }
elseif ($worst -ge 2) { $verdict = 'WYKRYTO CHEATY'; $color = 15158332; $vEmoji = $E_R }

$firstNick = '?'
if ($results.Count -gt 0) { $firstNick = ($results | Select-Object -First 1).Nick }

$fields = @()
foreach ($r in ($results | Select-Object -First 20)) {
    $txt = $E_G + ' CZYSTO'
    if ($r.Level -ge 2) { $txt = $E_R + ' WYKRYTO CHEATY' }
    $val = '**' + $txt + '**'
    if ($r.Reasons.Count -gt 0) {
        $BT = ([string][char]96) * 3
        $val += "`n" + $BT
        $rs = ''
        foreach ($why in $r.Reasons) { $rs += "`n- " + $why }
        $val += (Cut $rs 900) + "`n" + $BT
    }
    if ($r.Hints.Count -gt 0) {
        $val += "`n" + $E_Y + ' Poszlaki (nie dowod): ' + ($r.Hints -join '; ')
    }
    $fields += @{ name = (Cut ($r.Client + '  |  ' + $r.Nick + '  |  PID ' + $r.Pid) 250); value = (Cut $val 1000); inline = $false }
}

# Nazwy rozpoznanych cheatow (tylko te wykryte po stringach z listy)
$allCheats = @()
foreach ($r in $results) { foreach ($cc in $r.Cheats) { if ($allCheats -notcontains $cc) { $allCheats += $cc } } }
if ($allCheats.Count -gt 0) {
    $cheatLine = ($allCheats -join ', ')
} elseif ($worst -ge 2) {
    $cheatLine = 'Nieznany (wstrzykniety cheat bez stringow z listy)'
} else {
    $cheatLine = '-'
}

$desc = '**Gracz:** ' + $firstNick + "`n"
$desc += '**Wykryty cheat:** ' + $cheatLine + "`n"
$desc += '**Klientow sprawdzonych:** ' + $results.Count

$embed = @{
    author      = @{ name = ($E_S + ' BellHub SS Checker') }
    title       = (Cut ($vEmoji + '  ' + $verdict) 250)
    description = (Cut $desc 4000)
    color       = $color
    fields      = $fields
    footer      = @{ text = (Cut ('Komputer: ' + $env:COMPUTERNAME + ' | Konto Windows: ' + $env:USERNAME + ' | Czas skanu: ' + [math]::Round(((Get-Date) - $start).TotalSeconds) + ' s') 2000) }
    timestamp   = (Get-Date).ToUniversalTime().ToString('yyyy-MM-ddTHH:mm:ssZ')
}
$json = @{ username = 'BellHub SS'; embeds = @($embed) } | ConvertTo-Json -Depth 8

Write-Host ''
Write-Host ''
Write-Host '    Wynik' -ForegroundColor White

if ($results.Count -eq 0) {
    Show-Box @('BRAK WLACZONEGO MINECRAFTA', '', 'Wlacz gre, wejdz na serwer', 'i uruchom program jeszcze raz.') 'Yellow'
} elseif ($worst -ge 2) {
    $cheatTxt = '-'
    $allC = @()
    foreach ($r in $results) { foreach ($cc in $r.Cheats) { if ($allC -notcontains $cc) { $allC += $cc } } }
    if ($allC.Count -gt 0) { $cheatTxt = ($allC -join ', ') } else { $cheatTxt = 'nieznany klient' }
    Show-Box @(($E_R2 + ' WYKRYTO CHEATY'), '', ('Cheat: ' + $cheatTxt), 'Pokaz ten ekran administracji.') 'Red'
    Write-Host '    Szczegoly:' -ForegroundColor DarkGray
    foreach ($r in $results) {
        if ($r.Level -lt 2) { continue }
        foreach ($why in $r.Reasons) { Write-Host ('      - ' + $why) -ForegroundColor Red }
    }
} else {
    Show-Box @(($CHK + '  CZYSTO'), '', 'Nie znaleziono cheatow.', 'Pokaz ten ekran administracji.') 'Green'
}
$anyHint = $false
foreach ($r in $results) { if ($r.Hints.Count -gt 0) { $anyHint = $true } }
if ($anyHint) {
    Write-Host '    Poszlaki (nie dowod, nie wplywaja na wynik):' -ForegroundColor Yellow
    foreach ($r in $results) { foreach ($h in $r.Hints) { Write-Host ('      ? ' + $h) -ForegroundColor Yellow } }
}
Write-Host ''
Write-Host '    (Skaner nie wykrywa wszystkiego - decyzje podejmuje administracja.)' -ForegroundColor DarkGray
try { [Console]::CursorVisible = $true } catch { }

Write-Host ''
[void](Read-Host '    Nacisnij Enter, aby zamknac')
}
