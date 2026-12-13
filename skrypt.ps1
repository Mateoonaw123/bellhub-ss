<#
=====================================================================
  BellHub SS Checker  (wersja 1.2 - skan stringow w pamieci)
  Autor / serwer: Dark_Bobas / BellHub
---------------------------------------------------------------------
  CO ROBI TEN SKRYPT:
  Tylko ODCZYTUJE informacje, ktore i tak sa w systemie, i zapisuje
  je do czytelnego raportu .txt. Admin czyta raport i ocenia sam.

  Sekcja 13 przeszukuje (tylko odczyt) pamiec procesow javaw/java,
  explorer oraz uslug DPS i PcaSvc - tak jak admin robi to recznie
  w System Informer (Memory -> Strings). Do raportu trafiaja tylko
  stringi zawierajace nazwy cheatow z listy $memHints.

  CZEGO NIE ROBI:
  - nie zapisuje niczego do pamieci innych procesow (tylko odczyt)
  - nie wstrzykuje sie nigdzie, nie hookuje, nie modyfikuje plikow
  - nie usuwa ani nie zmienia niczego
  - sam skrypt nie wysyla niczego do internetu (raport zostaje na Pulpicie)
  - nie jest spakowany ani zaciemniony (caly kod jest jawny)

  JAK URUCHOMIC JEDNA KOMENDA (na komputerze sprawdzanego gracza):
  Otworz PowerShell (najlepiej jako administrator) i wklej:

     irm https://raw.githubusercontent.com/Mateoonaw123/bellhub-ss/main/skrypt.ps1 | iex

  Jesli PowerShell nie jest uruchomiony jako administrator, skrypt sam
  poprosi o uprawnienia (okno UAC) - sekcje 6, 10 i 12 tego wymagaja.

  Mozna tez uruchomic z pliku:
     powershell -NoProfile -ExecutionPolicy Bypass -File .\BellHub-SS-Checker.ps1
=====================================================================
#>

# >>> USTAW TO RAZ: adres "Raw" tego pliku na GitHubie (potrzebny do auto-admina) <<<
$BellHubUrl = 'https://raw.githubusercontent.com/Mateoonaw123/bellhub-ss/main/skrypt.ps1'
$BellHubPlik = $PSCommandPath

& {
# ---- Uprawnienia administratora (zastepuje plik .bat) ----
$jestAdmin = ([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
if (-not $jestAdmin) {
    $arg = $null
    if ($BellHubPlik) {
        $arg = "-NoProfile -ExecutionPolicy Bypass -File `"$BellHubPlik`""
    } elseif ($BellHubUrl -notmatch 'TWOJ_LOGIN') {
        $arg = "-NoProfile -ExecutionPolicy Bypass -Command `"[Net.ServicePointManager]::SecurityProtocol='Tls12'; irm '$BellHubUrl' | iex`""
    }
    if ($arg) {
        Write-Host "Brak uprawnien administratora. Potwierdz okno 'Czy chcesz zezwolic...' - skrypt otworzy sie w nowym oknie." -ForegroundColor Yellow
        try {
            Start-Process powershell -Verb RunAs -ArgumentList $arg -ErrorAction Stop
            return
        } catch {
            Write-Host "Nie uzyskano administratora - kontynuuje bez niego (sekcje 6, 10, 12 beda niepelne)." -ForegroundColor Red
        }
    } else {
        Write-Host "UWAGA: brak administratora. Uruchom PowerShell jako administrator, inaczej sekcje 6, 10, 12 beda puste." -ForegroundColor Red
    }
}

# ---- LISTA PODEJRZANYCH NAZW (do podswietlania, NIE do oskarzania) ----
# To tylko podpowiedzi. Admin ocenia calosc, nie tylko trafienia.
$cheatHints = @(
    'doomsday','vape','impact','liquidbounce','wurst','meteor','novoline',
    'rise','moon','entropy','augustus','prestige','sigma','future','flux',
    'injector','inject','attach','javaagent','autoclick','autoclicker',
    'clicker','macro','ahk','autohotkey','bloody','xbutton','cheat','hack'
)

# ---- Przygotowanie raportu ----
$czas   = Get-Date -Format "yyyy-MM-dd_HH-mm-ss"
$pulpit = [Environment]::GetFolderPath('Desktop')
$plik   = Join-Path $pulpit "BellHub-SS-raport-$czas.txt"
$raport = [System.Collections.Generic.List[string]]::new()

function Dodaj($tekst) { $raport.Add($tekst); Write-Host $tekst }
function Naglowek($t) {
    Dodaj ""
    Dodaj ("=" * 65)
    Dodaj "  $t"
    Dodaj ("=" * 65)
}
function Oznacz($tekst) {
    # zwraca " <<< SPRAWDZ" jesli tekst pasuje do podpowiedzi
    foreach ($h in $cheatHints) {
        if ($tekst -match [regex]::Escape($h)) { return "   <<< SPRAWDZ ($h)" }
    }
    return ""
}

# ---- Kod sesji: gracz podaje go adminowi, admin widzi ten sam kod w raporcie ----
$kodSesji = -join ((48..57) + (65..90) | Get-Random -Count 8 | ForEach-Object { [char]$_ })
$kodSesji = $kodSesji.Substring(0,4) + '-' + $kodSesji.Substring(4)
Write-Host ""
Write-Host "  KOD SESJI: $kodSesji   (podaj go adminowi na kanale SS)" -ForegroundColor Black -BackgroundColor Yellow
Write-Host ""

Naglowek "BellHub SS Checker - raport"
Dodaj "Kod sesji      : $kodSesji"
Dodaj "Data i godzina : $(Get-Date)"
Dodaj "Komputer       : $env:COMPUTERNAME"
Dodaj "Uzytkownik     : $env:USERNAME"
Dodaj "System         : $((Get-CimInstance Win32_OperatingSystem).Caption)"
try {
    $boot = (Get-CimInstance Win32_OperatingSystem).LastBootUpTime
    Dodaj "Wlaczony od    : $boot"
} catch {}

# ---- 1. Procesy Java (cheaty czesto wstrzykuja sie przez -javaagent) ----
Naglowek "1. Procesy JAVA i ich argumenty"
try {
    $java = Get-CimInstance Win32_Process -ErrorAction Stop |
            Where-Object { $_.Name -match 'java' }
    if (-not $java) { Dodaj "Brak uruchomionych procesow java." }
    foreach ($p in $java) {
        Dodaj ""
        Dodaj "PID $($p.ProcessId) : $($p.Name)"
        $cmd = $p.CommandLine
        if ($cmd) {
            Dodaj "  Linia polecen:"
            Dodaj "  $cmd"
            if ($cmd -match '-javaagent' -or $cmd -match 'attach') {
                Dodaj "  !!! UWAGA: argument moze wskazywac na wstrzykniety klient !!!"
            }
            Dodaj ("  " + (Oznacz $cmd))
        }
    }
} catch { Dodaj "Nie udalo sie odczytac procesow java: $($_.Exception.Message)" }

# ---- 2. Wszystkie procesy ----
Naglowek "2. Wszystkie uruchomione procesy"
try {
    Get-Process | Sort-Object Name | ForEach-Object {
        $linia = "{0,-30} PID {1}" -f $_.ProcessName, $_.Id
        Dodaj ($linia + (Oznacz $_.ProcessName))
    }
} catch { Dodaj "Blad: $($_.Exception.Message)" }

# ---- 3. Pliki .jar zmienione w ostatnich 14 dniach ----
Naglowek "3. Pliki .jar zmienione w ostatnich 14 dniach"
$szukajW = @(
    "$env:APPDATA\.minecraft",
    "$env:USERPROFILE\Downloads",
    "$env:USERPROFILE\Desktop",
    "$env:USERPROFILE\Documents",
    "$env:TEMP"
)
$odkad = (Get-Date).AddDays(-14)
foreach ($folder in $szukajW) {
    if (Test-Path $folder) {
        try {
            Get-ChildItem $folder -Recurse -Filter *.jar -ErrorAction SilentlyContinue |
                Where-Object { $_.LastWriteTime -gt $odkad } |
                ForEach-Object {
                    Dodaj ("{0}  |  {1}" -f $_.LastWriteTime, $_.FullName)
                    $o = Oznacz $_.Name
                    if ($o) { Dodaj $o }
                }
        } catch {}
    }
}

# ---- 4. Kosz (usuniete pliki - cheaty czesto kasuja przed SS) ----
Naglowek "4. Zawartosc Kosza (ostatnio usuniete)"
try {
    $shell = New-Object -ComObject Shell.Application
    $kosz  = $shell.Namespace(0xA)
    if ($kosz.Items().Count -eq 0) { Dodaj "Kosz jest pusty (to tez bywa podejrzane tuz przed SS)." }
    foreach ($i in $kosz.Items()) {
        $nazwa = $i.Name
        $skad  = $kosz.GetDetailsOf($i, 1)   # oryginalna lokalizacja
        $kiedy = $kosz.GetDetailsOf($i, 2)   # data usuniecia
        Dodaj ("{0}  |  usunieto: {1}  |  z: {2}" -f $nazwa, $kiedy, $skad)
        $o = Oznacz $nazwa
        if ($o) { Dodaj $o }
    }
} catch { Dodaj "Nie udalo sie odczytac Kosza: $($_.Exception.Message)" }

# ---- 5. Ostatnio uzywane elementy (skroty w folderze Recent) ----
Naglowek "5. Ostatnio otwierane pliki (folder Recent)"
$recent = "$env:APPDATA\Microsoft\Windows\Recent"
if (Test-Path $recent) {
    try {
        Get-ChildItem $recent -Filter *.lnk -ErrorAction SilentlyContinue |
            Sort-Object LastWriteTime -Descending |
            Select-Object -First 60 |
            ForEach-Object {
                Dodaj ("{0}  |  {1}" -f $_.LastWriteTime, $_.BaseName)
                $o = Oznacz $_.BaseName
                if ($o) { Dodaj $o }
            }
    } catch {}
}

# ---- 6. Prefetch (slady uruchomionych programow, nawet usunietych) ----
Naglowek "6. Prefetch - slady uruchamianych programow"
Dodaj "(wymaga uprawnien administratora; jesli pusto - uruchom jako admin)"
$pf = "C:\Windows\Prefetch"
if (Test-Path $pf) {
    try {
        Get-ChildItem $pf -Filter *.pf -ErrorAction SilentlyContinue |
            Sort-Object LastWriteTime -Descending |
            ForEach-Object {
                $nazwa = $_.Name -replace '-.*',''
                Dodaj ("{0}  |  {1}" -f $_.LastWriteTime, $nazwa)
                $o = Oznacz $nazwa
                if ($o) { Dodaj $o }
            }
    } catch { Dodaj "Brak dostepu do Prefetch (uruchom jako administrator)." }
} else { Dodaj "Folder Prefetch niedostepny." }

# ---- 7. Logi i crash-raporty Minecraft (czasy) ----
Naglowek "7. Logi Minecrafta (ostatnie)"
$mclogs = "$env:APPDATA\.minecraft\logs"
if (Test-Path $mclogs) {
    Get-ChildItem $mclogs -ErrorAction SilentlyContinue |
        Sort-Object LastWriteTime -Descending |
        Select-Object -First 15 |
        ForEach-Object { Dodaj ("{0}  |  {1}" -f $_.LastWriteTime, $_.Name) }
} else { Dodaj "Nie znaleziono folderu .minecraft\logs." }

# ---- 8. Zaladowane moduly/DLL procesow Java (natywne wstrzykniecia) ----
Naglowek "8. Zaladowane moduly (DLL) procesow Java"
Dodaj "(szukamy podejrzanych bibliotek wstrzyknietych do javy)"
try {
    $javaProc = Get-Process | Where-Object { $_.ProcessName -match 'java' }
    if (-not $javaProc) { Dodaj "Brak procesow java." }
    foreach ($jp in $javaProc) {
        Dodaj ""
        Dodaj "Proces $($jp.ProcessName) PID $($jp.Id):"
        try {
            $jp.Modules | ForEach-Object {
                $m = $_.FileName
                $linia = "  $m"
                Dodaj ($linia + (Oznacz $m))
            }
        } catch {
            Dodaj "  Nie udalo sie odczytac modulow (uruchom jako administrator, lub proces jest 64/32-bit inny niz PowerShell)."
        }
    }
} catch { Dodaj "Blad: $($_.Exception.Message)" }

# ---- 9. jcmd - nazwy zaladowanych klas (tylko jesli jest JDK) ----
Naglowek "9. jcmd - zaladowane klasy Javy (jesli dostepne JDK)"
$jcmd = $null
# szukamy jcmd: w JAVA_HOME, w PATH, obok dzialajacego java.exe
$kandydaci = @()
if ($env:JAVA_HOME) { $kandydaci += (Join-Path $env:JAVA_HOME "bin\jcmd.exe") }
$kandydaci += "jcmd.exe"
try {
    Get-Process | Where-Object { $_.ProcessName -match 'java' } | ForEach-Object {
        try {
            $dir = Split-Path $_.Path -Parent
            $kandydaci += (Join-Path $dir "jcmd.exe")
        } catch {}
    }
} catch {}
foreach ($k in $kandydaci) {
    $found = Get-Command $k -ErrorAction SilentlyContinue
    if ($found) { $jcmd = $found.Source; break }
}
if (-not $jcmd) {
    Dodaj "Nie znaleziono jcmd (gracz ma prawdopodobnie samo JRE, nie JDK). Pomijam."
} else {
    Dodaj "Uzywam: $jcmd"
    try {
        $javaPidy = (Get-Process | Where-Object { $_.ProcessName -match 'java' }).Id
        foreach ($pid2 in $javaPidy) {
            Dodaj ""
            Dodaj "--- Klasy w procesie PID $pid2 (szukam podejrzanych) ---"
            $wynik = & $jcmd $pid2 "GC.class_histogram" 2>&1
            # pokazujemy tylko linie pasujace do podpowiedzi, zeby nie zalac raportu
            $trafienia = $wynik | Where-Object {
                $l = $_.ToString().ToLower()
                ($cheatHints | Where-Object { $l -match [regex]::Escape($_) }).Count -gt 0
            }
            if ($trafienia) {
                $trafienia | ForEach-Object { Dodaj ("  " + $_) }
            } else {
                Dodaj "  Brak trafien wsrod nazw klas (to NIE jest dowod czystosci - sprawdz reszte)."
            }
        }
    } catch { Dodaj "jcmd nie zadzialal: $($_.Exception.Message)" }
}

# ---- 10. BAM - co i kiedy bylo uruchamiane (lapie injectory, ktore zniknely) ----
Naglowek "10. BAM - uruchamiane programy i ich czasy (wymaga administratora)"
Dodaj "(widac ze cos ODPALONO i KIEDY, nawet jesli plik potem usunieto - kluczowe na self-destruct)"
$bamPaths = @(
    "HKLM:\SYSTEM\CurrentControlSet\Services\bam\State\UserSettings",
    "HKLM:\SYSTEM\CurrentControlSet\Services\bam\UserSettings"
)
$bamFound = $false
foreach ($bp in $bamPaths) {
    if (Test-Path $bp) {
        $bamFound = $true
        Get-ChildItem $bp -ErrorAction SilentlyContinue | ForEach-Object {
            $sid = $_.PSChildName
            Dodaj ""
            Dodaj "Uzytkownik (SID): $sid"
            $props = Get-ItemProperty $_.PSPath -ErrorAction SilentlyContinue
            if ($props) {
                foreach ($name in $props.PSObject.Properties.Name) {
                    if ($name -in @('SequenceNumber','Version') -or $name -like 'PS*') { continue }
                    $val = $props.$name
                    if ($val -is [byte[]] -and $val.Length -ge 8) {
                        try {
                            $ft = [BitConverter]::ToInt64($val, 0)
                            $t  = [DateTime]::FromFileTime($ft)
                            $linia = "{0}  |  {1}" -f $t, $name
                            Dodaj ($linia + (Oznacz $name))
                        } catch {}
                    }
                }
            }
        }
    }
}
if (-not $bamFound) { Dodaj "Nie znaleziono kluczy BAM (uruchom przez .bat jako administrator)." }

# ---- 11. Slady czyszczenia / anty-SS (self-destruct i reczne sprzatanie) ----
Naglowek "11. Slady czyszczenia (czy ktos sprzatal tuz przed SS)"
$cleanerHints = @('ccleaner','bleachbit','privazer','wise','wipe','eraser',
                  'antiss','anti-ss','cleaner','privacy','bcwipe','sdelete')

# a) Prefetch: ile plikow i jak stary najstarszy
$pf = "C:\Windows\Prefetch"
if (Test-Path $pf) {
    $pfFiles = Get-ChildItem $pf -Filter *.pf -ErrorAction SilentlyContinue
    $cnt = ($pfFiles | Measure-Object).Count
    Dodaj "Prefetch: $cnt plikow .pf"
    if ($cnt -lt 20) { Dodaj "  !!! Prefetch podejrzanie pusty - mogl byc wyczyszczony." }
    if ($pfFiles) {
        $najstarszy = ($pfFiles | Sort-Object CreationTime | Select-Object -First 1).CreationTime
        Dodaj "  Najstarszy wpis Prefetch: $najstarszy"
        Dodaj "  (jesli to sprzed kilku minut, a komputer dziala dluzej - Prefetch wyczyszczono)"
    }
} else { Dodaj "Prefetch niedostepny (uruchom jako administrator)." }

# b) Recent: ile elementow
$recent = "$env:APPDATA\Microsoft\Windows\Recent"
if (Test-Path $recent) {
    $rcnt = (Get-ChildItem $recent -Filter *.lnk -ErrorAction SilentlyContinue | Measure-Object).Count
    Dodaj "Ostatnio uzywane (Recent): $rcnt skrotow"
    if ($rcnt -lt 3) { Dodaj "  !!! Recent prawie pusty - mogl byc wyczyszczony." }
}

# c) znane czyszczarki w Prefetch i procesach
Dodaj ""
Dodaj "Szukam znanych narzedzi czyszczacych..."
$znaleziono = $false
if (Test-Path $pf) {
    Get-ChildItem $pf -Filter *.pf -ErrorAction SilentlyContinue | ForEach-Object {
        $n = $_.Name.ToLower()
        foreach ($c in $cleanerHints) {
            if ($n -match [regex]::Escape($c)) { Dodaj "  Prefetch: $($_.Name) (pasuje: $c)"; $znaleziono = $true }
        }
    }
}
Get-Process -ErrorAction SilentlyContinue | ForEach-Object {
    $n = $_.ProcessName.ToLower()
    foreach ($c in $cleanerHints) {
        if ($n -match [regex]::Escape($c)) { Dodaj "  Proces: $($_.ProcessName) (pasuje: $c)"; $znaleziono = $true }
    }
}
if (-not $znaleziono) { Dodaj "  Nie znaleziono typowych czyszczarek (to NIE wyklucza recznego czyszczenia)." }

# ---- 12. USN Journal - slady plikow .jar (nawet trwale usunietych) ----
Naglowek "12. USN Journal - slady plikow (lapie .jar usuniete NA TRWALE)"
Dodaj "(wymaga administratora; moze chwile potrwac; przeszukuje dysk C:)"
Dodaj "(jesli .minecraft jest na innym dysku, zmien litere w skrypcie)"
# wzorzec: wszystko z .jar oraz nazwy podejrzanych klientow
$usnWzor = '\.jar'
foreach ($h in $cheatHints) { $usnWzor += '|' + [regex]::Escape($h) }
try {
    $trafienia = & fsutil usn readjournal C: 2>$null |
                 Select-String -Pattern $usnWzor |
                 Select-Object -First 300
    if ($trafienia) {
        Dodaj "Znalezione wpisy (nazwa pliku pojawila sie w dzienniku NTFS):"
        $trafienia | ForEach-Object {
            $linia = $_.ToString().Trim()
            Dodaj ("  " + $linia + (Oznacz $linia))
        }
        Dodaj ""
        Dodaj "UWAGA: wpis w USN = plik ISTNIAL na dysku. Jesli teraz go nie ma,"
        Dodaj "a nie ma go tez w Koszu - zostal usuniety na trwale (podejrzane tuz przed SS)."
    } else {
        Dodaj "Brak trafien w USN (albo dziennik wyczyszczony/wylaczony - to tez sygnal)."
    }
} catch {
    Dodaj "Nie udalo sie odczytac USN Journal: $($_.Exception.Message)"
    Dodaj "(uruchom jako administrator; czasem dziennik jest wylaczony)"
}

# ---- 13. Stringi w pamieci procesow (jak System Informer -> Memory -> Strings) ----
# Tylko ODCZYT pamieci (PROCESS_QUERY_INFORMATION + PROCESS_VM_READ). Niczego nie zapisuje
# do procesow. Do raportu trafiaja WYLACZNIE stringi zawierajace nazwy z listy $memHints,
# a nie cala pamiec (zeby nie zbierac prywatnych danych gracza).
Naglowek "13. Stringi w pamieci (javaw, explorer, DPS, PcaSvc) - jak w System Informer"

# Nazwy szukane w pamieci. Dopisuj wlasne (male litery). Unikaj krotkich/ogolnych slow.
$memHints = @(
    'doomsday','vape.gg','vapeclient','vape v4','vape lite','liquidbounce','net.ccbluex',
    'wurst','meteorclient','meteordevelopment','novoline','aristois','impactclient',
    'sigmaclient','augustus','prestige client','thunderhack','nursultan',
    'rusherhack','futureclient','konas','baritone','freecam',
    'killaura','aimassist','aimbot','triggerbot','autoclicker','auto clicker','autoclick',
    'reach hack','velocity hack','xray','x-ray','esp mod','cheat','injector',
    'dllinject','manualmap','manual map'
)

if (-not ('BellHubMem' -as [type])) {
Add-Type -TypeDefinition @'
using System;
using System.Collections.Generic;
using System.Runtime.InteropServices;
using System.Text;

public static class BellHubMem {
    [StructLayout(LayoutKind.Sequential)]
    struct MBI {
        public IntPtr BaseAddress; public IntPtr AllocationBase; public uint AllocationProtect;
        public IntPtr RegionSize; public uint State; public uint Protect; public uint Type;
    }
    [DllImport("kernel32.dll", SetLastError=true)] static extern IntPtr OpenProcess(uint a, bool i, int pid);
    [DllImport("kernel32.dll", SetLastError=true)] static extern bool CloseHandle(IntPtr h);
    [DllImport("kernel32.dll", SetLastError=true)] static extern IntPtr VirtualQueryEx(IntPtr h, IntPtr a, out MBI m, IntPtr len);
    [DllImport("kernel32.dll", SetLastError=true)] static extern bool ReadProcessMemory(IntPtr h, IntPtr a, byte[] b, IntPtr size, out IntPtr read);

    const uint QUERY_INFO = 0x0400, VM_READ = 0x0010;
    const uint MEM_COMMIT = 0x1000, MEM_IMAGE = 0x1000000;
    const uint PAGE_NOACCESS = 0x01, PAGE_GUARD = 0x100;
    const int CHUNK = 16 * 1024 * 1024;

    // Zwraca unikalne stringi (ASCII i UTF-16, min. dlugosc minLen) zawierajace ktores z hints.
    public static List<string> Scan(int pid, string[] hints, int minLen, int maxResults, long maxBytes, bool includeImage, out string error) {
        error = null;
        var found = new List<string>();
        var seen = new HashSet<string>();
        IntPtr h = OpenProcess(QUERY_INFO | VM_READ, false, pid);
        if (h == IntPtr.Zero) { error = "OpenProcess blad " + Marshal.GetLastWin32Error() + " (uruchom jako administrator)"; return found; }
        try {
            long addr = 0, total = 0;
            byte[] buf = new byte[CHUNK];
            MBI m;
            int mbiSize = Marshal.SizeOf(typeof(MBI));
            while (total < maxBytes && found.Count < maxResults &&
                   VirtualQueryEx(h, new IntPtr(addr), out m, new IntPtr(mbiSize)) != IntPtr.Zero) {
                long baseA = m.BaseAddress.ToInt64(), size = m.RegionSize.ToInt64();
                if (size <= 0) break;
                bool ok = m.State == MEM_COMMIT && (m.Protect & PAGE_NOACCESS) == 0 && (m.Protect & PAGE_GUARD) == 0
                          && (includeImage || m.Type != MEM_IMAGE);
                if (ok) {
                    for (long off = 0; off < size && total < maxBytes && found.Count < maxResults; off += CHUNK) {
                        int want = (int)Math.Min(CHUNK, size - off);
                        IntPtr read;
                        if (!ReadProcessMemory(h, new IntPtr(baseA + off), buf, new IntPtr(want), out read)) continue;
                        int n = read.ToInt32();
                        total += n;
                        Extract(buf, n, hints, minLen, maxResults, found, seen);
                    }
                }
                addr = baseA + size;
            }
        } finally { CloseHandle(h); }
        return found;
    }

    static bool Printable(int c) { return c >= 0x20 && c < 0x7F; }

    static void Check(StringBuilder sb, string[] hints, int maxResults, List<string> found, HashSet<string> seen) {
        if (found.Count >= maxResults) return;
        string s = sb.ToString();
        string low = s.ToLowerInvariant();
        foreach (var hint in hints) {
            if (low.IndexOf(hint, StringComparison.Ordinal) >= 0) {
                if (s.Length > 200) s = s.Substring(0, 200) + "...";
                if (seen.Add(s)) found.Add("[" + hint + "] " + s);
                return;
            }
        }
    }

    static void Extract(byte[] b, int n, string[] hints, int minLen, int maxResults, List<string> found, HashSet<string> seen) {
        var sb = new StringBuilder();
        // ASCII
        for (int i = 0; i < n; i++) {
            if (Printable(b[i])) { sb.Append((char)b[i]); }
            else { if (sb.Length >= minLen) Check(sb, hints, maxResults, found, seen); sb.Clear(); }
        }
        if (sb.Length >= minLen) Check(sb, hints, maxResults, found, seen);
        // UTF-16 LE (oba wyrownania)
        for (int start = 0; start < 2; start++) {
            sb.Clear();
            for (int i = start; i + 1 < n; i += 2) {
                if (b[i + 1] == 0 && Printable(b[i])) { sb.Append((char)b[i]); }
                else { if (sb.Length >= minLen) Check(sb, hints, maxResults, found, seen); sb.Clear(); }
            }
            if (sb.Length >= minLen) Check(sb, hints, maxResults, found, seen);
        }
    }
}
'@
}

try { [System.Diagnostics.Process]::EnterDebugMode() } catch {}

# Lista procesow do przeszukania: java/javaw + explorer + svchost z uslugami DPS i PcaSvc
$celeMem = @()
Get-Process -Name javaw, java -ErrorAction SilentlyContinue | ForEach-Object {
    $celeMem += [pscustomobject]@{ Nazwa = "$($_.ProcessName).exe"; PID = $_.Id; Obrazy = $false }
}
Get-Process -Name explorer -ErrorAction SilentlyContinue | ForEach-Object {
    $celeMem += [pscustomobject]@{ Nazwa = 'explorer.exe'; PID = $_.Id; Obrazy = $false }
}
foreach ($usl in 'DPS', 'PcaSvc') {
    try {
        $s = Get-CimInstance Win32_Service -Filter "Name='$usl'" -ErrorAction Stop
        if ($s -and $s.ProcessId -gt 0) {
            $celeMem += [pscustomobject]@{ Nazwa = "svchost.exe ($usl)"; PID = [int]$s.ProcessId; Obrazy = $false }
        } else { Dodaj "Usluga $usl nie dziala (sama w sobie moze byc poszlaka - ktos ja wylaczyl?)" }
    } catch { Dodaj "Nie udalo sie odczytac uslugi ${usl}: $($_.Exception.Message)" }
}

if (-not $celeMem) { Dodaj "Brak procesow do przeszukania (Minecraft nie jest uruchomiony?)" }
$hintsArr = [string[]]($memHints | ForEach-Object { $_.ToLowerInvariant() })
foreach ($c in $celeMem) {
    Dodaj ""
    Dodaj "--- $($c.Nazwa)  PID $($c.PID) ---"
    Write-Host "  Skanuje pamiec $($c.Nazwa) (moze potrwac do kilku minut)..." -ForegroundColor DarkGray
    $err = $null
    $sw = [Diagnostics.Stopwatch]::StartNew()
    # min. 5 znakow, max 300 wynikow na proces, max 4 GB czytania na proces
    $wyn = [BellHubMem]::Scan($c.PID, $hintsArr, 5, 300, 4GB, [bool]$c.Obrazy, [ref]$err)
    $sw.Stop()
    if ($err) { Dodaj "  $err"; continue }
    if ($wyn.Count -eq 0) { Dodaj "  Brak trafien ($([int]$sw.Elapsed.TotalSeconds) s)" }
    else {
        Dodaj "  Trafien: $($wyn.Count) ($([int]$sw.Elapsed.TotalSeconds) s)   <<< SPRAWDZ"
        foreach ($w in $wyn) { Dodaj "  $w" }
    }
}
Dodaj ""
Dodaj "Uwaga: trafienie to podpowiedz, nie dowod. Np. 'xray' moze byc paczka tekstur, a nazwa"
Dodaj "klienta moze byc w historii przegladarki/Discorda. Admin ocenia kontekst."


# ---- Zapis raportu ----
Naglowek "KONIEC RAPORTU"
try {
    $raport | Out-File -FilePath $plik -Encoding UTF8
    Write-Host ""
    Write-Host "Raport zapisany: $plik" -ForegroundColor Green
} catch {
    Write-Host "Nie udalo sie zapisac pliku: $($_.Exception.Message)" -ForegroundColor Red
}

Write-Host ""
Write-Host "WERDYKT WYDAJE ADMIN po przeczytaniu raportu. Nie zamykaj tego okna, dopoki admin nie pozwoli." -ForegroundColor Yellow
Write-Host "Kod sesji: $kodSesji" -ForegroundColor Yellow
Write-Host "Gotowe. Nacisnij Enter, aby zamknac." -ForegroundColor Cyan
[void](Read-Host)
}
