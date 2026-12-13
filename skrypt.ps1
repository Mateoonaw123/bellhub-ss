<#
=====================================================================
  BellHub SS Checker  v2.2
  Serwer: BellHub.pl   |   https://github.com/Mateoonaw123/bellhub-ss
---------------------------------------------------------------------
  CO ROBI:
  Zbiera slady z systemu, tak jak admin robi to recznie przy SS
  (System Informer -> Memory -> Strings, USN Journal, BAM, Prefetch,
  pliki .jar, uslugi, logi zdarzen) i zapisuje czytelny raport .txt
  na Pulpicie. Na gorze raportu jest PODSUMOWANIE trafien:
     [MOCNE]  - konkretny slad cheata lub zacierania sladow
     [SLABE]  - podpowiedz do sprawdzenia, moze byc niewinna
  Werdykt zawsze wydaje admin. Zaden skrypt nie jest nieomylny.

  CZEGO NIE ROBI:
  - nie zapisuje niczego do pamieci innych procesow (tylko odczyt)
  - nie usuwa ani nie zmienia plikow, rejestru ani ustawien
  - nie wysyla niczego do internetu (raport zostaje na Pulpicie)
  - nie czyta hasel, ciasteczek ani plikow kont
  - z pamieci do raportu trafiaja tylko trafienia z list sygnatur
    oraz sciezki uruchamianych programow (jak w System Informer)
  - nie jest spakowany ani zaciemniony

  URUCHOMIENIE (PowerShell, najlepiej jako administrator):
     irm https://raw.githubusercontent.com/Mateoonaw123/bellhub-ss/main/skrypt.ps1 | iex
  albo z pliku:
     powershell -NoProfile -ExecutionPolicy Bypass -File .\skrypt.ps1
=====================================================================
#>

$BellHubUrl  = 'https://raw.githubusercontent.com/Mateoonaw123/bellhub-ss/main/skrypt.ps1'
$BellHubPlik = $PSCommandPath

& {
$ErrorActionPreference = 'SilentlyContinue'
$ProgressPreference    = 'SilentlyContinue'

# =====================================================================
#  0. INTEGRALNOSC SESJI I UPRAWNIENIA
# =====================================================================
# Gracz moze w tym samym oknie podmienic komendy (funkcja/alias o tej samej
# nazwie). Sprawdzamy, czy kluczowe komendy to prawdziwe cmdlety.
$podmienione = @()
foreach ($k in 'Get-Process','Get-ChildItem','Get-ItemProperty','Get-CimInstance','Get-WinEvent',
               'Get-AuthenticodeSignature','Write-Host','Out-File','Select-String','Test-Path','Add-Type','Get-Item') {
    $c = Get-Command $k -ErrorAction SilentlyContinue | Select-Object -First 1
    if (-not $c -or $c.CommandType -ne 'Cmdlet') { $podmienione += $k }
}
if ($podmienione) {
    Write-Host ""
    Write-Host " SESJA POWERSHELL ZOSTALA ZMODYFIKOWANA: $($podmienione -join ', ')" -ForegroundColor White -BackgroundColor Red
    Write-Host " Zamknij WSZYSTKIE okna PowerShell, otworz nowe i wklej komende jeszcze raz." -ForegroundColor Red
    Write-Host " (Admin: to samo w sobie jest powodem do dalszego sprawdzania.)" -ForegroundColor Red
    [void](Read-Host "Enter, aby zamknac")
    return
}

if (-not [Environment]::Is64BitProcess -and [Environment]::Is64BitOperatingSystem) {
    Write-Host "UWAGA: to jest 32-bitowy PowerShell. Otworz zwykly (64-bit) PowerShell, inaczej skan pamieci nie zadziala." -ForegroundColor Red
}

$jestAdmin = ([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
if (-not $jestAdmin) {
    $arg = $null
    if ($BellHubPlik) { $arg = "-NoProfile -ExecutionPolicy Bypass -File `"$BellHubPlik`"" }
    else { $arg = "-NoProfile -ExecutionPolicy Bypass -Command `"[Net.ServicePointManager]::SecurityProtocol='Tls12'; irm '$BellHubUrl' | iex`"" }
    Write-Host "Potrzebne uprawnienia administratora. Potwierdz okno 'Czy chcesz zezwolic...' - skrypt otworzy sie w nowym oknie." -ForegroundColor Yellow
    try { Start-Process powershell -Verb RunAs -ArgumentList $arg -ErrorAction Stop; return }
    catch { Write-Host "Brak administratora - raport bedzie NIEPELNY (pamiec uslug, USN, BAM, logi)." -ForegroundColor Red }
}

# =====================================================================
#  SYGNATURY
#  $sygMocne  - unikalne identyfikatory klientow (nazwy pakietow, domeny).
#               Praktycznie nie wystepuja w czystym Minecrafcie.
#  $sygSlabe  - nazwy modulow i ogolne slowa. Same w sobie NIC nie dowodza.
#  Dopisuj male litery. Unikaj krotkich i ogolnych slow (np. "rise", "moon").
# =====================================================================
$sygMocne = @(
    'net.ccbluex.liquidbounce','net/ccbluex/liquidbounce','liquidbounce',
    'net.wurstclient','net/wurstclient','wurstclient',
    'meteordevelopment.meteorclient','meteordevelopment/meteorclient','meteorclient',
    'net.futureclient','net/futureclient','futureclient.net',
    'org.rusherhack','org/rusherhack','rusherhack',
    'thunderhack','nursultan','aristois','impactclient','sigmaclient','novoline',
    'vape.gg','vapeclient','vape v4','vape lite','vapelite','manthe.dev',
    'doomsdayclient','doomsday client','doomsday.jar',
    'ravenb+','raven b+','raven b4','ravenclient',
    'slinkyclient','slinky.gg','dripclient','drip lite','whiteout client','breeze client',
    'entropy.club','prestigeclient','augustus client','koid client','skilled client',
    'autoclicker.exe','clicker.exe','opautoclicker','op auto clicker','gs auto clicker',
    'cheatengine','cheat engine',
    'extreme injector','xenos injector','dllinjector','javainjector','javaagent injector'
)
$sygSlabe = @(
    'killaura','kill aura','aimassist','aim assist','aimbot','triggerbot','trigger bot',
    'autoclicker','auto clicker','autoclick','rightclicker','leftclicker','jitterclick',
    'reach hack','hitbox expand','velocity hack','antiknockback','anti knockback',
    'noslowdown','fastplace','nofall','scaffold walk','tower module','blink module',
    'baritone','freecam','xray','x-ray','esp module','chestesp','tracers','jnativehook',
    'inject dll','manual map','manualmap','selfdestruct','self destruct','self-destruct',
    'hacked client','ghost client','ghostclient'
)
# Moduly - jesli w pamieci javaw jest ich >= 3 roznych, to traktujemy jako MOCNE
$sygModuly = @('killaura','aimassist','triggerbot','autoclicker','antiknockback','noslowdown','fastplace','nofall','scaffold walk','hitbox expand','reach hack','velocity hack','chestesp','tracers','freecam')

# Pakiety w srodku plikow .jar (wykrywa cheaty o zmienionej nazwie pliku)
$sygJar = @(
    'net/ccbluex/liquidbounce','net/wurstclient','meteordevelopment/meteorclient',
    'net/futureclient','org/rusherhack','thunderhack','nursultan','me/zero/aristois','aristois',
    'impactclient','sigmaclient','novoline','net/vape','vapeclient','doomsdayclient','ravenb','keystrokesmod/module','slinky/','killaura','aimassist',
    'autoclicker','triggerbot'
)

$wszystkieSyg = @($sygMocne + $sygSlabe | ForEach-Object { $_.ToLowerInvariant() } | Select-Object -Unique)

# =====================================================================
#  RAPORT
# =====================================================================
$czas   = Get-Date -Format "yyyy-MM-dd_HH-mm-ss"
$pulpit = [Environment]::GetFolderPath('Desktop')
$plik   = Join-Path $pulpit "BellHub-SS-raport-$czas.txt"
$raport = [System.Collections.Generic.List[string]]::new()
$trafienia = [System.Collections.Generic.List[object]]::new()
$script:sekcja = ''

# Konsola pokazuje tylko krecace sie kolko i nazwe kroku. Wszystko inne idzie do pliku.
$script:znaki = @('|','/','-','\')
$script:zi = 0
$script:krok = 'Przygotowanie...'
$script:zegar = [Diagnostics.Stopwatch]::StartNew()
function Krecenie([switch]$Wymus) {
    if (-not $Wymus -and $script:zegar.ElapsedMilliseconds -lt 120) { return }
    $script:zegar.Restart()
    $z = $script:znaki[$script:zi % 4]; $script:zi++
    $sz = 79; try { $sz = [Console]::WindowWidth - 1 } catch {}; if ($sz -lt 20) { $sz = 79 }
    $t = "  [$z] $($script:krok)"
    if ($t.Length -gt $sz) { $t = $t.Substring(0, $sz) }
    Write-Host ("`r" + $t.PadRight($sz)) -NoNewline -ForegroundColor Cyan
}
function WyczyscLinie { $sz = 79; try { $sz = [Console]::WindowWidth - 1 } catch {}; if ($sz -lt 20) { $sz = 79 }; Write-Host ("`r" + (' ' * $sz) + "`r") -NoNewline }
function Dodaj([string]$t) { $raport.Add($t); Krecenie }
function Naglowek([string]$t) {
    $script:sekcja = $t
    $nr = ($t -split '\.')[0]
    if ($nr -match '^\d+$') { $script:krok = "Krok $nr/8: " + (($t -split '\.', 2)[1]).Trim() + '...' } else { $script:krok = 'Przygotowanie...' }
    Krecenie -Wymus
    Dodaj ""; Dodaj ("=" * 70); Dodaj "  $t"; Dodaj ("=" * 70)
}
function Trafienie([string]$poziom, [string]$opis) {
    # poziom: MOCNE / SLABE
    $trafienia.Add([pscustomobject]@{ Poziom = $poziom; Sekcja = $script:sekcja; Opis = $opis })
    $kolor = 'Yellow'; if ($poziom -eq 'MOCNE') { $kolor = 'Red' }
    $linia = "  [$poziom] $opis"
    $raport.Add($linia); Krecenie
}
function Sygnatura([string]$tekst) {
    # zwraca @('MOCNE'|'SLABE', 'sygnatura') albo $null
    if (-not $tekst) { return $null }
    $l = $tekst.ToLowerInvariant()
    foreach ($s in $sygMocne) { if ($l.Contains($s)) { return @('MOCNE', $s) } }
    foreach ($s in $sygSlabe) { if ($l.Contains($s)) { return @('SLABE', $s) } }
    return $null
}

$kodSesji = -join ((48..57) + (65..90) | Get-Random -Count 8 | ForEach-Object { [char]$_ })
$kodSesji = $kodSesji.Substring(0,4) + '-' + $kodSesji.Substring(4)
Write-Host ""
Write-Host "  BellHub SS Checker - trwa sprawdzanie (2-5 min). Nie zamykaj okna." -ForegroundColor Yellow
Write-Host ""
Krecenie -Wymus

$os = Get-CimInstance Win32_OperatingSystem
$boot = $os.LastBootUpTime
Naglowek "BellHub SS Checker v2.2 - raport"
Dodaj "Kod sesji      : $kodSesji"
Dodaj "Data i godzina : $(Get-Date)"
Dodaj "Komputer       : $env:COMPUTERNAME"
Dodaj "Uzytkownik     : $env:USERNAME"
Dodaj "System         : $($os.Caption) $($os.Version)"
Dodaj "Wlaczony od    : $boot  ($([int]((Get-Date) - $boot).TotalMinutes) min temu)"
Dodaj "Administrator  : $jestAdmin"
if (((Get-Date) - $boot).TotalMinutes -lt 15) {
    Trafienie 'SLABE' "Komputer wlaczony mniej niz 15 min temu - restart czysci pamiec (slady w DPS/PcaSvc/explorer)."
}

# =====================================================================
#  SILNIK: odczyt pamieci + pomocnicze funkcje systemowe (C#)
# =====================================================================
if (-not ('BellHubSS3' -as [type])) {
Add-Type -TypeDefinition @'
using System;
using System.Collections.Generic;
using System.Runtime.InteropServices;
using System.Text;
using System.Text.RegularExpressions;

public class BellHubWynik3 {
    public List<string> Trafienia = new List<string>();
    public List<string> Sciezki = new List<string>();
    public List<string> Dps = new List<string>();
    public long Przeczytane;
    public string Blad;
}

public static class BellHubSS3 {
    [StructLayout(LayoutKind.Sequential)]
    struct MBI {
        public IntPtr BaseAddress; public IntPtr AllocationBase; public uint AllocationProtect;
        public IntPtr RegionSize; public uint State; public uint Protect; public uint Type;
    }
    [DllImport("kernel32.dll", SetLastError=true)] static extern IntPtr OpenProcess(uint a, bool i, int pid);
    [DllImport("kernel32.dll", SetLastError=true)] static extern bool CloseHandle(IntPtr h);
    [DllImport("kernel32.dll", SetLastError=true)] static extern IntPtr VirtualQueryEx(IntPtr h, IntPtr a, out MBI m, IntPtr len);
    [DllImport("kernel32.dll", SetLastError=true)] static extern bool ReadProcessMemory(IntPtr h, IntPtr a, byte[] b, IntPtr size, out IntPtr read);
    [DllImport("kernel32.dll", SetLastError=true, CharSet=CharSet.Unicode)] static extern uint QueryDosDevice(string dev, StringBuilder target, int max);

    const uint QUERY_INFO = 0x0400, VM_READ = 0x0010;
    const uint MEM_COMMIT = 0x1000, MEM_IMAGE = 0x1000000;
    const uint PAGE_NOACCESS = 0x01, PAGE_GUARD = 0x100;
    const int CHUNK = 16 * 1024 * 1024;
    const int OVERLAP = 512;

    static readonly Regex ReSciezka = new Regex(@"[a-zA-Z]:\\(?:[^\\/:*?""<>|\r\n]{1,120}\\){0,20}[^\\/:*?""<>|\r\n]{1,120}?\.(?:exe|jar|dll|ahk|bat|cmd|ps1|vbs|py|zip|rar)(?![a-zA-Z0-9])", RegexOptions.IgnoreCase | RegexOptions.Compiled);
    static readonly Regex ReDps = new Regex(@"!!([^!\\/]{1,200}?\.(?:exe|jar|dll|ahk|bat|cmd))!(\d{4}/\d{2}/\d{2}:\d{2}:\d{2}:\d{2})", RegexOptions.IgnoreCase | RegexOptions.Compiled);

    public static System.Threading.Tasks.Task<BellHubWynik3> SkanujAsync(int pid, string[] hints, bool obrazy, bool sciezki, bool dps, int maxTraf, int maxSciezek, long maxBajtow) {
        return System.Threading.Tasks.Task.Run(() => Skanuj(pid, hints, obrazy, sciezki, dps, maxTraf, maxSciezek, maxBajtow));
    }

    // hints: male litery. sciezki: czy zbierac sciezki plikow wykonywalnych. dps: czy szukac wpisow !!nazwa.exe!data
    public static BellHubWynik3 Skanuj(int pid, string[] hints, bool obrazy, bool sciezki, bool dps, int maxTraf, int maxSciezek, long maxBajtow) {
        var w = new BellHubWynik3();
        var widziane = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        IntPtr h = OpenProcess(QUERY_INFO | VM_READ, false, pid);
        if (h == IntPtr.Zero) { w.Blad = "OpenProcess blad " + Marshal.GetLastWin32Error() + " (brak administratora albo proces chroniony)"; return w; }
        try {
            long addr = 0;
            byte[] buf = new byte[CHUNK];
            MBI m;
            int mbiSize = Marshal.SizeOf(typeof(MBI));
            while (w.Przeczytane < maxBajtow && VirtualQueryEx(h, new IntPtr(addr), out m, new IntPtr(mbiSize)) != IntPtr.Zero) {
                long baseA = m.BaseAddress.ToInt64(), size = m.RegionSize.ToInt64();
                if (size <= 0) break;
                bool ok = m.State == MEM_COMMIT && (m.Protect & PAGE_NOACCESS) == 0 && (m.Protect & PAGE_GUARD) == 0
                          && (obrazy || m.Type != MEM_IMAGE);
                if (ok) {
                    for (long off = 0; off < size && w.Przeczytane < maxBajtow; off += CHUNK - OVERLAP) {
                        int want = (int)Math.Min(CHUNK, size - off);
                        IntPtr read;
                        if (!ReadProcessMemory(h, new IntPtr(baseA + off), buf, new IntPtr(want), out read)) break;
                        int n = read.ToInt32();
                        if (n <= 0) break;
                        w.Przeczytane += n;
                        Wyciagnij(buf, n, hints, sciezki, dps, maxTraf, maxSciezek, w, widziane);
                        if (want < CHUNK) break;
                    }
                }
                addr = baseA + size;
            }
        } finally { CloseHandle(h); }
        return w;
    }

    static bool Druk(int c) { return c >= 0x20 && c < 0x7F; }

    static void Sprawdz(string s, string[] hints, bool sciezki, bool dps, int maxTraf, int maxSciezek, BellHubWynik3 w, HashSet<string> widziane) {
        string low = s.ToLowerInvariant();
        if (w.Trafienia.Count < maxTraf) {
            foreach (var hint in hints) {
                if (low.IndexOf(hint, StringComparison.Ordinal) >= 0) {
                    string t = s.Length > 220 ? s.Substring(0, 220) + "..." : s;
                    if (widziane.Add("T|" + t)) w.Trafienia.Add(hint + "\t" + t);
                    break;
                }
            }
        }
        if (dps && low.IndexOf("!!", StringComparison.Ordinal) >= 0 && w.Dps.Count < maxSciezek) {
            foreach (Match mm in ReDps.Matches(s)) {
                string t = mm.Groups[1].Value + "\t" + mm.Groups[2].Value;
                if (widziane.Add("D|" + t)) w.Dps.Add(t);
            }
        }
        if (sciezki && w.Sciezki.Count < maxSciezek && low.IndexOf(":\\", StringComparison.Ordinal) >= 0 &&
            (low.Contains(".exe") || low.Contains(".jar") || low.Contains(".dll") || low.Contains(".ahk") || low.Contains(".bat") ||
             low.Contains(".cmd") || low.Contains(".ps1") || low.Contains(".vbs") || low.Contains(".py") || low.Contains(".zip") || low.Contains(".rar"))) {
            foreach (Match mm in ReSciezka.Matches(s)) {
                if (widziane.Add("S|" + mm.Value)) w.Sciezki.Add(mm.Value);
            }
        }
    }

    static void Wyciagnij(byte[] b, int n, string[] hints, bool sciezki, bool dps, int maxTraf, int maxSciezek, BellHubWynik3 w, HashSet<string> widziane) {
        const int MIN = 5;
        var sb = new StringBuilder();
        for (int i = 0; i < n; i++) {
            if (Druk(b[i])) { sb.Append((char)b[i]); if (sb.Length > 4096) { Sprawdz(sb.ToString(), hints, sciezki, dps, maxTraf, maxSciezek, w, widziane); sb.Clear(); } }
            else { if (sb.Length >= MIN) Sprawdz(sb.ToString(), hints, sciezki, dps, maxTraf, maxSciezek, w, widziane); sb.Clear(); }
        }
        if (sb.Length >= MIN) Sprawdz(sb.ToString(), hints, sciezki, dps, maxTraf, maxSciezek, w, widziane);
        for (int start = 0; start < 2; start++) {
            sb.Clear();
            for (int i = start; i + 1 < n; i += 2) {
                if (b[i + 1] == 0 && Druk(b[i])) { sb.Append((char)b[i]); if (sb.Length > 4096) { Sprawdz(sb.ToString(), hints, sciezki, dps, maxTraf, maxSciezek, w, widziane); sb.Clear(); } }
                else { if (sb.Length >= MIN) Sprawdz(sb.ToString(), hints, sciezki, dps, maxTraf, maxSciezek, w, widziane); sb.Clear(); }
            }
            if (sb.Length >= MIN) Sprawdz(sb.ToString(), hints, sciezki, dps, maxTraf, maxSciezek, w, widziane);
        }
    }

    // \Device\HarddiskVolume3\Windows\x.exe -> C:\Windows\x.exe
    static Dictionary<string,string> mapa;
    public static string NaDysk(string sciezka) {
        if (sciezka == null || !sciezka.StartsWith(@"\Device\", StringComparison.OrdinalIgnoreCase)) return sciezka;
        if (mapa == null) {
            mapa = new Dictionary<string,string>(StringComparer.OrdinalIgnoreCase);
            for (char c = 'A'; c <= 'Z'; c++) {
                var sb = new StringBuilder(512);
                if (QueryDosDevice(c + ":", sb, 512) > 0) { string d = sb.ToString(); if (!mapa.ContainsKey(d)) mapa[d] = c + ":"; }
            }
        }
        foreach (var kv in mapa) {
            if (sciezka.StartsWith(kv.Key + @"\", StringComparison.OrdinalIgnoreCase)) return kv.Value + sciezka.Substring(kv.Key.Length);
        }
        return sciezka;
    }
}
'@
}

try { [void][System.Diagnostics.Process]::EnterDebugMode() } catch {}
try { Add-Type -AssemblyName System.IO.Compression.FileSystem -ErrorAction Stop } catch {}

# Pamiec podpisow (Authenticode) - zeby nie sprawdzac dwa razy tego samego pliku
$cachePodpis = @{}
function Podpis([string]$p) {
    if ($cachePodpis.ContainsKey($p)) { return $cachePodpis[$p] }
    $r = 'brak pliku'
    if (Test-Path -LiteralPath $p -PathType Leaf) {
        try {
            $s = Get-AuthenticodeSignature -LiteralPath $p -ErrorAction Stop
            if ($s.Status -eq 'Valid') { $r = 'podpisany: ' + ($s.SignerCertificate.GetNameInfo('SimpleName', $false)) }
            else { $r = 'NIEPODPISANY' }
        } catch { $r = 'nie sprawdzono' }
    }
    $cachePodpis[$p] = $r
    return $r
}
function JestSystemowa([string]$p) {
    $l = $p.ToLowerInvariant()
    return ($l.StartsWith(($env:windir).ToLowerInvariant()) -or $l.StartsWith(($env:ProgramFiles).ToLowerInvariant()) -or
            ($env:ProgramW6432 -and $l.StartsWith(($env:ProgramW6432).ToLowerInvariant())) -or
            (${env:ProgramFiles(x86)} -and $l.StartsWith((${env:ProgramFiles(x86)}).ToLowerInvariant())))
}
$script:usuniete = [System.Collections.Generic.List[string]]::new()
# Natywne biblioteki gry i modow (LWJGL, JNA, voicechat, imgui...) - niepodpisane z natury
function JestNatywkaGry([string]$p, [string]$cmd) {
    $l = $p.ToLowerInvariant()
    if ($l -match '\\\.minecraft\\bin\\|\\natives\\|\\imgui-java-natives\\|\\lib[a-z0-9]+4j-[0-9a-f]+\\|\\jna[0-9-]*\\?|\\jna\d+\.dll$|\\lwjgl[^\\]*\\') { return $true }
    if ($cmd -and $cmd -match '-Djava\.library\.path=("[^"]+"|\S+)') {
        $lib = $Matches[1].Trim('"').ToLowerInvariant()
        if ($lib -and $l.StartsWith($lib)) { return $true }
    }
    return $false
}
# Odrzuca typowe falszywe trafienia z pamieci
function SzumPamieci([string]$s, [string]$hint, [bool]$gra, [bool]$mocna) {
    $l = $s.ToLowerInvariant()
    # odwrocone domeny z list blokowania (AV/SmartScreen), np. "tk.liquidbounce", "ml.cheatengine"
    if ($l -match '^-?[0-9]?(com|net|org|info|biz|pro|xyz|site|games|tk|ml|ga|cf|gq|co|io|me|uk|au|ru|de|pl|fr|br|us|online|club|top|app|dev|gg|cc|ws|to|su|ua|in|eu|nl|cz|es|it)\.[a-z0-9._-]+$') { return $true }
    if ($l -match 'resourcepack|_pack\b|voicechat|antixray|anti-xray|easyanticheat|freecam_mode|cloth_config') { return $true }
    if ($gra -and -not $mocna) {
        # w grze: czat, tlumaczenia i alerty anticheata serwera (zawieraja spacje lub nawiasy)
        if ($s.Contains(' ') -or $s.Contains('(') -or $s.Contains(')') -or $s.Contains('%')) { return $true }
    }
    return $false
}
# Ocena sciezki programu: usuniety po uruchomieniu / niepodpisany spoza systemu / sygnatura
function OcenSciezke([string]$p, [string]$skad, [bool]$glosnoBrak = $false) {
    $sy = Sygnatura $p
    if ($sy) { Trafienie $sy[0] "$skad : $p   (sygnatura: $($sy[1]))"; return }
    if (-not (Test-Path -LiteralPath $p)) {
        if ($p -match '\.(exe|jar|dll|ahk|bat|cmd|ps1|vbs)$' -and -not (JestSystemowa $p)) {
            # nazwy DLL systemowych (np. kernel32.dll w folderze gry) to tylko proby wyszukania biblioteki
            if ($p -match '\.dll$' -and (Test-Path -LiteralPath (Join-Path "$env:windir\System32" (Split-Path $p -Leaf)))) { return }
            if ($glosnoBrak) { Trafienie 'SLABE' "$skad : $p   (plik juz NIE ISTNIEJE - uruchomiony dzis i usuniety?)" }
            else { $script:usuniete.Add("$p   <- $skad") }
        }
        return
    }
    if ($p -match '\.(exe|dll)$' -and -not (JestSystemowa $p) -and -not (JestNatywkaGry $p '')) {
        $pd = Podpis $p
        if ($pd -eq 'NIEPODPISANY') { Dodaj "  [info] $skad : $p   (niepodpisany)" }
    }
}

# Sprawdza zawartosc .jar (nazwy klas w srodku) - lapie cheaty ze zmieniona nazwa pliku
function SprawdzJar([string]$p) {
    try {
        $fi = Get-Item -LiteralPath $p -ErrorAction Stop
        if ($fi.Length -gt 150MB) { return }
        $zip = [System.IO.Compression.ZipFile]::OpenRead($p)
        try {
            $znalezione = @{}
            foreach ($e in $zip.Entries) {
                $n = $e.FullName.ToLowerInvariant()
                foreach ($s in $sygJar) { if ($n.Contains($s)) { $znalezione[$s] = $e.FullName } }
            }
            foreach ($k in $znalezione.Keys) {
                $poziom = 'SLABE'
                if ($k -match '/' -or $k -in @('thunderhack','nursultan','aristois','impactclient','sigmaclient','novoline','doomsdayclient','vapeclient','ravenb')) { $poziom = 'MOCNE' }
                Trafienie $poziom "Plik .jar zawiera '$k' : $p  (np. $($znalezione[$k]))"
            }
            $agent = $zip.Entries | Where-Object { $_.FullName -eq 'META-INF/MANIFEST.MF' } | Select-Object -First 1
            if ($agent) {
                $sr = New-Object IO.StreamReader($agent.Open())
                $txt = $sr.ReadToEnd(); $sr.Close()
                if ($txt -match '(?im)^(Premain-Class|Agent-Class|Launcher-Agent-Class)\s*:\s*(.+)$') {
                    $kl = $Matches[2].Trim()
                    if ($kl -match '^(org\.spongepowered\.|net\.fabricmc\.|me\.decce\.|net\.minecraftforge\.|cpw\.mods\.|net\.neoforged\.)' -or $p -match '\\libraries\\') {
                        Dodaj "  [info] Java agent (znany/biblioteka): $kl : $p"
                    } else {
                        Trafienie 'SLABE' "Plik .jar jest JAVA AGENTEM ($($Matches[1]): $kl) : $p"
                    }
                }
            }
        } finally { $zip.Dispose() }
    } catch {}
}

# =====================================================================
#  1. PROCESY JAVA
# =====================================================================
Naglowek "1. Procesy Java (Minecraft)"
$javy = @(Get-CimInstance Win32_Process -Filter "Name='javaw.exe' OR Name='java.exe'" -ErrorAction SilentlyContinue)
if (-not $javy) { Trafienie 'SLABE' "Minecraft (javaw/java) NIE jest uruchomiony - skan pamieci gry niemozliwy." }
foreach ($j in $javy) {
    $start = $null; try { $start = (Get-Process -Id $j.ProcessId -ErrorAction Stop).StartTime } catch {}
    Dodaj "PID $($j.ProcessId)  start: $start  sciezka: $($j.ExecutablePath)"
    Dodaj "  Komenda: $($j.CommandLine)"
    if ($j.CommandLine -match '-javaagent:("[^"]+"|\S+)') {
        $ag = $Matches[1].Trim('"')
        Trafienie 'SLABE' "javaagent w komendzie: $ag (niektore launchery uzywaja agentow legalnie - sprawdz plik)"
        if (Test-Path -LiteralPath $ag) { SprawdzJar $ag }
    }
    if ($j.CommandLine -match '-agentpath:|-agentlib:(?!jdwp)') { Trafienie 'MOCNE' "Natywny agent JVM (-agentpath/-agentlib) w komendzie gry." }
    if ($j.CommandLine -match 'jdwp') { Trafienie 'SLABE' "Debugger JDWP wlaczony w komendzie gry (pozwala zmieniac gre w locie)." }
    # moduly DLL zaladowane do javaw spoza Windows/Javy
    try {
        $mods = (Get-Process -Id $j.ProcessId -ErrorAction Stop).Modules
        foreach ($m in $mods) {
            $p = $m.FileName
            if (-not $p) { continue }
            $l = $p.ToLowerInvariant()
            if (JestSystemowa $p) { continue }
            $javaDir = Split-Path (Split-Path $j.ExecutablePath -Parent) -Parent
            if ($javaDir -and $l.StartsWith($javaDir.ToLowerInvariant())) { continue }
            if (JestNatywkaGry $p $j.CommandLine) { Dodaj "  [info] DLL biblioteki gry: $p"; continue }
            if ($l -match '\\(temp|tmp)\\' ) { $poz = 'SLABE' } else { $poz = $null }
            $pd = Podpis $p
            $sy = Sygnatura $p
            if ($sy) { Trafienie 'MOCNE' "DLL w grze: $p ($pd, sygnatura $($sy[1]))" }
            elseif ($pd -eq 'NIEPODPISANY') { Trafienie 'SLABE' "Niepodpisany DLL spoza systemu zaladowany do gry: $p" }
            elseif ($poz) { Trafienie $poz "DLL w grze z folderu TEMP: $p ($pd)" }
            else { Dodaj "  [info] DLL: $p ($pd)" }
        }
    } catch { Dodaj "  Nie udalo sie odczytac modulow: $($_.Exception.Message)" }
}

# =====================================================================
#  2. USLUGI SYSTEMOWE (czy ktos nie wylaczyl/zrestartowal zrodel sladow)
# =====================================================================
Naglowek "2. Uslugi przechowujace slady (DPS, PcaSvc, SysMain, EventLog, BAM)"
$uslugiPid = @{}
foreach ($u in 'DPS','PcaSvc','SysMain','EventLog','DusmSvc','Appinfo') {
    $s = Get-CimInstance Win32_Service -Filter "Name='$u'" -ErrorAction SilentlyContinue
    if (-not $s) { Dodaj "$u : nie znaleziono"; continue }
    $opis = "$u : $($s.State), start: $($s.StartMode), PID $($s.ProcessId)"
    if ($s.State -ne 'Running') {
        if ($u -in 'DPS','PcaSvc','EventLog','SysMain') { Trafienie 'MOCNE' "Usluga $u NIE DZIALA ($($s.State), $($s.StartMode)) - czesty sposob na ukrycie sladow." }
        else { Dodaj $opis }
        continue
    }
    $uslugiPid[$u] = [int]$s.ProcessId
    $st = $null; try { $st = (Get-Process -Id $s.ProcessId -ErrorAction Stop).StartTime } catch {}
    if ($st) {
        $opis += ", proces od: $st"
        if ($u -in 'DPS','PcaSvc','SysMain','EventLog' -and ($st - $boot).TotalMinutes -gt 10) {
            Trafienie 'MOCNE' "Usluga $u zostala ZRESTARTOWANA $st (system wlaczony $boot) - restart czysci jej pamiec."
            continue
        }
    }
    Dodaj $opis
}
$bam = sc.exe query bam 2>$null | Out-String
if ($bam -and $bam -notmatch 'RUNNING') { Trafienie 'MOCNE' "Sterownik BAM nie dziala." }
$exp = Get-Process explorer -ErrorAction SilentlyContinue | Sort-Object StartTime | Select-Object -First 1
if ($exp -and ($exp.StartTime - $boot).TotalMinutes -gt 10) {
    Trafienie 'SLABE' "Explorer uruchomiony ponownie $($exp.StartTime) (restart explorera czysci jego pamiec)."
}

# =====================================================================
#  3. STRINGI W PAMIECI (jak System Informer -> Memory -> Strings)
# =====================================================================
Naglowek "3. Stringi w pamieci procesow (javaw, explorer, DPS, PcaSvc)"
$hintsArr = [string[]]$wszystkieSyg
$cele = @()
foreach ($j in $javy) { $cele += [pscustomobject]@{ Nazwa = "$($j.Name)"; Id = [int]$j.ProcessId; Sciezki = $true; Dps = $false; Gra = $true } }
if ($exp) { $cele += [pscustomobject]@{ Nazwa = 'explorer.exe'; Id = $exp.Id; Sciezki = $true; Dps = $false; Gra = $false } }
if ($uslugiPid['DPS'])    { $cele += [pscustomobject]@{ Nazwa = 'svchost.exe (DPS)';    Id = $uslugiPid['DPS'];    Sciezki = $true; Dps = $true;  Gra = $false } }
if ($uslugiPid['PcaSvc']) { $cele += [pscustomobject]@{ Nazwa = 'svchost.exe (PcaSvc)'; Id = $uslugiPid['PcaSvc']; Sciezki = $true; Dps = $false; Gra = $false } }

$sciezkiZPamieci = @{}
$dpsNazwy = @{}
foreach ($c in $cele) {
    Dodaj ""
    Dodaj "--- $($c.Nazwa)  PID $($c.Id) ---"
    $script:krok = "Krok 3/8: Pamiec $($c.Nazwa)..."
    $sw = [Diagnostics.Stopwatch]::StartNew()
    $zad = [BellHubSS3]::SkanujAsync($c.Id, $hintsArr, $false, [bool]$c.Sciezki, [bool]$c.Dps, 150, 3000, 6GB)
    while (-not $zad.IsCompleted) { Krecenie; Start-Sleep -Milliseconds 100 }
    $w = $zad.Result
    $sw.Stop()
    if ($w.Blad) { Trafienie 'SLABE' "Nie udalo sie odczytac pamieci $($c.Nazwa): $($w.Blad)"; continue }
    Dodaj "  Przeczytano $([math]::Round($w.Przeczytane/1MB)) MB w $([int]$sw.Elapsed.TotalSeconds) s"

    $moduly = @{}
    $odrzucone = 0
    foreach ($t in $w.Trafienia) {
        $h, $s = $t -split "`t", 2
        $poz = 'SLABE'; if ($sygMocne -contains $h) { $poz = 'MOCNE' }
        if (SzumPamieci $s $h ([bool]$c.Gra) ($poz -eq 'MOCNE')) { $odrzucone++; continue }
        if ($c.Gra -and $sygModuly -contains $h) { $moduly[$h] = $true }
        # w explorer/uslugach sama nazwa w sciezce pliku tez jest wazna
        Trafienie $poz "[$($c.Nazwa)] '$h' : $s"
    }
    if ($odrzucone) { Dodaj "  (pominieto $odrzucone trafien uznanych za szum: czat, alerty anticheata serwera, listy domen, paczki tekstur)" }
    if ($c.Gra -and $moduly.Count -ge 3) {
        Trafienie 'MOCNE' "[$($c.Nazwa)] W pamieci gry jest $($moduly.Count) roznych nazw modulow cheatow: $($moduly.Keys -join ', ')"
    }
    if ($c.Dps -and $w.Dps.Count) {
        Dodaj "  Programy uruchomione od startu systemu (wpisy DPS). Data obok to data KOMPILACJI pliku, nie czas uruchomienia:"
        foreach ($d in $w.Dps) {
            $n, $t = $d -split "`t", 2
            $dpsNazwy[$n.ToLowerInvariant()] = $true
            $sy = Sygnatura $n
            if ($sy) { Trafienie $sy[0] "DPS: uruchomiono $n od startu systemu (data kompilacji $t, sygnatura $($sy[1]))" }
            else { Dodaj "    $t  $n" }
        }
    }
    foreach ($p in $w.Sciezki) { $sciezkiZPamieci[$p] = $c.Nazwa }
}
if ($sciezkiZPamieci.Count) {
    Dodaj ""
    Dodaj "Sciezki programow znalezione w pamieci ($($sciezkiZPamieci.Count)) - sprawdzam czy istnieja i czy sa podpisane:"
    $i = 0
    foreach ($p in $sciezkiZPamieci.Keys) {
        if ($i++ -gt 1500) { Dodaj "  (limit 1500 sciezek)"; break }
        if ($p -match '\.(zip|rar)$') {
            $sy = Sygnatura $p
            if ($sy -and -not (SzumPamieci $p $sy[1] $false ($sy[0] -eq 'MOCNE'))) { Trafienie $sy[0] "Archiwum w pamieci $($sciezkiZPamieci[$p]): $p" }
            continue
        }
        # plik usuniety, a jego nazwa jest w DPS (uruchomiony od startu systemu) -> glosno
        $glosno = $dpsNazwy.ContainsKey((Split-Path $p -Leaf).ToLowerInvariant())
        OcenSciezke $p "pamiec $($sciezkiZPamieci[$p])" $glosno
    }
}
if ($script:usuniete.Count) {
    Dodaj ""
    Dodaj "Pliki widziane w pamieci, ktorych juz nie ma na dysku ($($script:usuniete.Count)) - do recznego przejrzenia:"
    foreach ($u in $script:usuniete) { Dodaj "  [info] $u" }
}

# =====================================================================
#  4. BAM - uruchamiane programy i godziny (rejestr)
# =====================================================================
Naglowek "4. BAM - programy uruchomione od startu systemu"
$bamKlucze = @('HKLM:\SYSTEM\CurrentControlSet\Services\bam\State\UserSettings','HKLM:\SYSTEM\CurrentControlSet\Services\bam\UserSettings')
$bamIle = 0
foreach ($bk in $bamKlucze) {
    if (-not (Test-Path $bk)) { continue }
    foreach ($sid in Get-ChildItem $bk -ErrorAction SilentlyContinue) {
        $props = Get-ItemProperty -LiteralPath $sid.PSPath -ErrorAction SilentlyContinue
        foreach ($pr in $props.PSObject.Properties) {
            if ($pr.Name -notlike '\Device\*') { continue }
            $v = $pr.Value
            if ($v -isnot [byte[]] -or $v.Length -lt 8) { continue }
            $kiedy = [DateTime]::FromFileTime([BitConverter]::ToInt64($v, 0))
            if ($kiedy -lt $boot.AddMinutes(-1)) { continue }
            $p = [BellHubSS3]::NaDysk($pr.Name)
            $bamIle++
            Dodaj "  $kiedy  $p"
            OcenSciezke $p "BAM ($kiedy)" $true
        }
    }
}
if ($bamIle -eq 0) { Dodaj "Brak wpisow BAM od startu systemu (lub brak administratora)." }

# =====================================================================
#  5. USN JOURNAL - usuniete i zmienione pliki
# =====================================================================
Naglowek "5. USN Journal - usuniete / przemianowane pliki (.jar .exe .dll .ahk .pf ...)"
$dyskSys = $env:SystemDrive
$q = fsutil usn queryjournal $dyskSys 2>&1 | Out-String
if ($q -match 'ID\s*:\s*0x([0-9a-fA-F]+)') {
    $utw = [DateTime]::FromFileTime([Convert]::ToInt64($Matches[1], 16))
    Dodaj "Dziennik USN utworzony: $utw"
    if ($utw -gt $boot.AddMinutes(-5)) {
        Trafienie 'MOCNE' "Dziennik USN zostal UTWORZONY PO STARCIE SYSTEMU ($utw) - ktos go usunal (fsutil usn deletejournal)."
    } elseif ($utw -gt (Get-Date).AddDays(-2)) {
        Trafienie 'SLABE' "Dziennik USN jest bardzo mlody ($utw) - mogl byc niedawno usuniety."
    }
} else {
    Trafienie 'MOCNE' "Nie udalo sie odczytac dziennika USN na $dyskSys (wylaczony/usuniety albo brak administratora): $($q.Trim())"
}
try {
    $od = (Get-Date).AddHours(-24)
    if ($boot -lt $od) { $od = $boot }
    $naglowekCsv = $null
    $wiersze = [System.Collections.Generic.List[string]]::new()
    $reRozsz = [regex]'(?i)\.(jar|exe|dll|ahk|bat|cmd|ps1|vbs|pf|zip|rar|7z)("|,)'
    $reAkcja = [regex]'(?i)delete|rename|usuni|nazw'
    fsutil usn readjournal $dyskSys csv 2>$null | ForEach-Object {
        Krecenie
        if (-not $naglowekCsv) { if ($_ -match '^"?Usn"?,') { $naglowekCsv = $_ }; return }
        if ($reRozsz.IsMatch($_) -and $reAkcja.IsMatch($_)) { $wiersze.Add($_); if ($wiersze.Count -gt 20000) { $wiersze.RemoveAt(0) } }
    }
    if ($naglowekCsv -and $wiersze.Count) {
        $rek = @($naglowekCsv) + $wiersze | ConvertFrom-Csv
        $kolCzas = ($rek[0].PSObject.Properties.Name | Where-Object { $_ -match 'time|czas' } | Select-Object -First 1)
        $kolNazwa = ($rek[0].PSObject.Properties.Name | Where-Object { $_ -match '^file name$|nazwa' } | Select-Object -First 1)
        $kolPow = ($rek[0].PSObject.Properties.Name | Where-Object { $_ -match 'reason|przyczyn' } | Select-Object -First 1)
        $ile = 0
        foreach ($r in $rek) {
            $t = $null; try { $t = [DateTime]::Parse($r.$kolCzas) } catch {}
            if ($t -and $t -lt $od) { continue }
            $n = $r.$kolNazwa; $pow = $r.$kolPow
            if ($n -match '(?i)\.pf$' -and $pow -match '(?i)delete|usuni') {
                Trafienie 'MOCNE' "USN: usunieto plik Prefetch $n ($t) - ktos czyscil Prefetch."
                $ile++; continue
            }
            $sy = Sygnatura $n
            if ($sy) { Trafienie $sy[0] "USN: $n - $pow ($t)" ; $ile++; continue }
            if ($n -match '(?i)\.(jar|exe|ahk|dll)$' -and $pow -match '(?i)delete|usuni' -and $n -notmatch '(?i)^(~|tmp|_|[0-9a-f]{8,}|.*\.tmp)') {
                Dodaj "  [info] $t  USUNIETY: $n"
                $ile++
            }
            if ($ile -gt 600) { Dodaj "  (limit wpisow)"; break }
        }
        if ($ile -eq 0) { Dodaj "Brak usunietych podejrzanych plikow od $od." }
    } elseif (-not $naglowekCsv) {
        Dodaj "fsutil nie zwrocil danych (brak administratora?)."
    } else { Dodaj "Brak usunietych/przemianowanych plikow wykonywalnych od $od." }
} catch { Dodaj "Blad odczytu USN: $($_.Exception.Message)" }

# =====================================================================
#  6. PREFETCH
# =====================================================================
Naglowek "6. Prefetch - slady uruchomionych programow"
try {
    $ep = (Get-ItemProperty 'HKLM:\SYSTEM\CurrentControlSet\Control\Session Manager\Memory Management\PrefetchParameters' -ErrorAction Stop).EnablePrefetcher
    if ($ep -eq 0) { Trafienie 'MOCNE' "Prefetch jest WYLACZONY w rejestrze (EnablePrefetcher=0)." } else { Dodaj "EnablePrefetcher = $ep" }
} catch {}
$pfDir = Join-Path $env:windir 'Prefetch'
$pf = @(Get-ChildItem $pfDir -Filter *.pf -ErrorAction SilentlyContinue)
if (-not $pf -and $jestAdmin) { Trafienie 'MOCNE' "Folder Prefetch jest PUSTY - zostal wyczyszczony." }
elseif ($pf.Count -lt 30 -and $jestAdmin) { Trafienie 'SLABE' "W Prefetch jest tylko $($pf.Count) plikow - mogl byc czyszczony." }
$najst = $pf | Sort-Object CreationTime | Select-Object -First 1
if ($najst) { Dodaj "Najstarszy wpis Prefetch: $($najst.CreationTime) ($($pf.Count) plikow)" }
foreach ($f in ($pf | Where-Object { $_.LastWriteTime -ge $boot } | Sort-Object LastWriteTime)) {
    $sy = Sygnatura $f.Name
    if ($sy) { Trafienie $sy[0] "Prefetch: $($f.Name) ostatnio $($f.LastWriteTime)" }
    else { Dodaj "  $($f.LastWriteTime)  $($f.Name)" }
}

# =====================================================================
#  7. PLIKI MINECRAFTA I .JAR (takze ze zmieniona nazwa)
# =====================================================================
Naglowek "7. Mody, launchery i pliki .jar (zawartosc sprawdzana w srodku)"
$foldery = @(
    "$env:APPDATA\.minecraft\mods", "$env:APPDATA\.minecraft\versions",
    "$env:APPDATA\.tlauncher", "$env:APPDATA\.feather", "$env:USERPROFILE\.lunarclient\offline",
    "$env:APPDATA\PrismLauncher\instances", "$env:APPDATA\.minecraft\libraries\net\fabricmc",
    "$env:USERPROFILE\Downloads", "$env:USERPROFILE\Desktop", "$env:TEMP", "$env:LOCALAPPDATA\Temp"
) | Select-Object -Unique
$jary = [System.Collections.Generic.List[object]]::new()
foreach ($f in $foldery) {
    if (-not (Test-Path $f)) { continue }
    $gleb = 4; if ($f -match 'Downloads|Desktop|Temp') { $gleb = 1 }
    Get-ChildItem -LiteralPath $f -Recurse -Depth $gleb -Include *.jar,*.exe,*.dll,*.ahk -File -ErrorAction SilentlyContinue |
        Where-Object { $_.FullName -match '\\mods\\' -or $_.LastWriteTime -gt (Get-Date).AddDays(-14) -or $_.LastAccessTime -gt $boot } |
        ForEach-Object { $jary.Add($_) }
}
Dodaj "Sprawdzam $($jary.Count) plikow..."
$n = 0
foreach ($j in ($jary | Sort-Object FullName -Unique)) {
    if ($n++ -gt 400) { Dodaj "  (limit 400 plikow)"; break }
    $sy = Sygnatura $j.Name
    if ($sy) { Trafienie $sy[0] "Plik: $($j.FullName) (zmieniony $($j.LastWriteTime))" }
    if ($j.Extension -eq '.jar') { SprawdzJar $j.FullName }
    elseif ($j.Extension -eq '.ahk') { Trafienie 'SLABE' "Skrypt AutoHotkey: $($j.FullName) (makra/klikacze)" }
    if ($j.FullName -match '\\mods\\') { Dodaj "  mod: $($j.Name)  ($($j.LastWriteTime))" }
}
# logi gry
$logi = @("$env:APPDATA\.minecraft\logs\latest.log", "$env:APPDATA\.minecraft\launcher_log.txt")
foreach ($l in $logi) {
    if (-not (Test-Path $l)) { continue }
    $sel = Select-String -LiteralPath $l -Pattern ($sygMocne | ForEach-Object { [regex]::Escape($_) }) -SimpleMatch:$false -ErrorAction SilentlyContinue | Select-Object -First 20
    foreach ($s in $sel) { Trafienie 'MOCNE' "Log $([IO.Path]::GetFileName($l)): $($s.Line.Trim())" }
}

# =====================================================================
#  8. ZACIERANIE SLADOW (kosz, logi zdarzen, historia, Recent)
# =====================================================================
Naglowek "8. Zacieranie sladow"
try {
    $ev = Get-WinEvent -FilterHashtable @{ LogName = 'Security'; Id = 1102; StartTime = $boot.AddDays(-1) } -ErrorAction Stop
    foreach ($e in $ev) { Trafienie 'MOCNE' "Wyczyszczono dziennik Zabezpieczen: $($e.TimeCreated)" }
} catch {}
try {
    $ev = Get-WinEvent -FilterHashtable @{ LogName = 'System'; Id = 104; StartTime = $boot.AddDays(-1) } -ErrorAction Stop
    foreach ($e in $ev) { Trafienie 'MOCNE' "Wyczyszczono dziennik zdarzen systemu: $($e.TimeCreated)" }
} catch {}
try {
    # 7036: zmiana stanu uslugi - zatrzymanie DPS/PcaSvc/SysMain od startu
    $ev = Get-WinEvent -FilterHashtable @{ LogName = 'System'; Id = 7036; StartTime = $boot } -ErrorAction Stop
    foreach ($e in $ev) {
        $m = $e.Message
        if ($m -match '(?i)(Diagnostic Policy|Program Compatibility|SysMain|Diagnostyk|Zgodno)' -and $m -match '(?i)(stopped|zatrzym)') {
            Trafienie 'MOCNE' "Zatrzymanie uslugi od startu: $($e.TimeCreated) - $m"
        }
    }
} catch {}
$kosz = "$env:SystemDrive\`$Recycle.Bin"
try {
    $sid = [Security.Principal.WindowsIdentity]::GetCurrent().User.Value
    $kf = Get-Item -LiteralPath (Join-Path $kosz $sid) -Force -ErrorAction Stop
    Dodaj "Kosz ostatnio zmieniony: $($kf.LastWriteTime)"
    if ($kf.LastWriteTime -gt (Get-Date).AddMinutes(-60)) { Trafienie 'SLABE' "Kosz zmieniony w ostatniej godzinie ($($kf.LastWriteTime)) - cos usuwano tuz przed SS?" }
    $sh = New-Object -ComObject Shell.Application
    foreach ($it in $sh.Namespace(10).Items()) {
        $sy = Sygnatura $it.Name
        if ($sy) { Trafienie $sy[0] "W koszu: $($it.Name)" }
        elseif ($it.Name -match '(?i)\.(jar|exe|ahk|dll)$') { Dodaj "  w koszu: $($it.Name)" }
    }
} catch {}
$recent = "$env:APPDATA\Microsoft\Windows\Recent"
$rc = @(Get-ChildItem $recent -Filter *.lnk -ErrorAction SilentlyContinue)
if ($rc.Count -lt 5) { Trafienie 'SLABE' "Folder Recent ma tylko $($rc.Count) wpisow - historia mogla byc wyczyszczona." }
foreach ($r in $rc) { $sy = Sygnatura $r.Name; if ($sy) { Trafienie $sy[0] "Recent: $($r.Name) ($($r.LastWriteTime))" } }
# Historia PowerShell (komendy typu fsutil usn deletejournal, Clear-EventLog, sc stop)
$psh = "$env:APPDATA\Microsoft\Windows\PowerShell\PSReadLine\ConsoleHost_history.txt"
if (Test-Path $psh) {
    Select-String -LiteralPath $psh -Pattern 'deletejournal','wevtutil\s+cl','Clear-EventLog','sc(\.exe)?\s+(stop|config)\s+(dps|pcasvc|sysmain|bam)','Stop-Service.*(dps|pcasvc|sysmain)','Remove-Item.*Prefetch','del .*Prefetch' -ErrorAction SilentlyContinue |
        ForEach-Object { Trafienie 'MOCNE' "Historia PowerShell: $($_.Line.Trim())" }
}

# =====================================================================
#  PODSUMOWANIE + ZAPIS
# =====================================================================
$mocne = @($trafienia | Where-Object Poziom -eq 'MOCNE')
$slabe = @($trafienia | Where-Object Poziom -eq 'SLABE')
$pods = [System.Collections.Generic.List[string]]::new()
$pods.Add("=" * 70)
$pods.Add("  PODSUMOWANIE  (kod sesji $kodSesji)")
$pods.Add("=" * 70)
$pods.Add("  MOCNE trafienia: $($mocne.Count)    SLABE trafienia: $($slabe.Count)")
if ($mocne.Count) { $ocena = "  OCENA SKRYPTU: SA MOCNE SLADY - admin sprawdza ponizsze punkty." }
elseif ($slabe.Count) { $ocena = "  OCENA SKRYPTU: tylko slabe podpowiedzi - admin ocenia kontekst." }
else { $ocena = "  OCENA SKRYPTU: nic nie znaleziono (to nie gwarancja - admin decyduje)." }
$pods.Add($ocena)
$pods.Add("")
foreach ($t in $mocne) { $pods.Add("  [MOCNE] ($($t.Sekcja.Split('.')[0])) $($t.Opis)") }
foreach ($t in $slabe) { $pods.Add("  [SLABE] ($($t.Sekcja.Split('.')[0])) $($t.Opis)") }
$pods.Add("")
$pods.Add("  Numer w nawiasie = sekcja raportu ponizej. Werdykt wydaje ADMIN, nie skrypt.")

WyczyscLinie
Write-Host "  Gotowe." -ForegroundColor Green
Write-Host ""
Write-Host "  KOD SESJI: $kodSesji   (podaj go adminowi na kanale SS)  " -ForegroundColor Black -BackgroundColor Yellow
Write-Host ""
foreach ($l in $pods) {
    $k = 'Gray'; if ($l -like '*MOCNE]*') { $k = 'Red' } elseif ($l -like '*SLABE]*') { $k = 'Yellow' } elseif ($l -like '*OCENA*') { $k = 'Cyan' }
    Write-Host $l -ForegroundColor $k
}
try {
    (@($pods) + @('') + @($raport)) | Out-File -FilePath $plik -Encoding UTF8
    Write-Host ""
    Write-Host "Raport zapisany: $plik" -ForegroundColor Green
} catch { Write-Host "Nie udalo sie zapisac raportu: $($_.Exception.Message)" -ForegroundColor Red }

Write-Host ""
Write-Host "Kod sesji: $kodSesji. Nie zamykaj tego okna, dopoki admin nie pozwoli." -ForegroundColor Yellow
[void](Read-Host "Enter, aby zamknac")
}
