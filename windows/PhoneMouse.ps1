# Phone Mouse - Windows helper for USB cable / Wi-Fi mode.
# Not needed for Bluetooth mode (Windows treats the phone as a normal Bluetooth mouse).
#
# Usage:
#   PhoneMouse.bat                 -> finds the phone automatically:
#                                     1) USB tethering (cable, no extra software)
#                                     2) adb (cable, USB debugging on) if adb.exe is available
#                                     3) otherwise asks for the phone IP (Wi-Fi)
#   PhoneMouse.bat 192.168.1.23    -> connect to that phone IP

param(
    [string]$PhoneIP = "",
    [int]$Port = 5050
)

$ErrorActionPreference = "Continue"

Add-Type -TypeDefinition @"
using System;
using System.Runtime.InteropServices;
public static class PhoneMouseNative {
    [DllImport("user32.dll")]
    public static extern void mouse_event(uint dwFlags, int dx, int dy, int dwData, UIntPtr dwExtraInfo);
}
"@

$MOVE = 0x0001
$LEFTDOWN = 0x0002;   $LEFTUP = 0x0004
$RIGHTDOWN = 0x0008;  $RIGHTUP = 0x0010
$MIDDLEDOWN = 0x0020; $MIDDLEUP = 0x0040
$WHEEL = 0x0800

function Test-PhonePort([string]$ip) {
    $c = New-Object System.Net.Sockets.TcpClient
    try {
        $ok = $c.ConnectAsync($ip, $Port).Wait(700)
        return ($ok -and $c.Connected)
    } catch {
        return $false
    } finally {
        $c.Close()
    }
}

# USB tethering: the phone is the "gateway" of the USB network adapter.
function Find-TetheredPhone {
    $nics = [System.Net.NetworkInformation.NetworkInterface]::GetAllNetworkInterfaces() |
        Where-Object { $_.OperationalStatus -eq "Up" }
    foreach ($nic in $nics) {
        foreach ($gw in $nic.GetIPProperties().GatewayAddresses) {
            $ip = $gw.Address
            if ($ip.AddressFamily -ne [System.Net.Sockets.AddressFamily]::InterNetwork) { continue }
            $s = $ip.ToString()
            if ($s -eq "0.0.0.0") { continue }
            if (Test-PhonePort $s) {
                Write-Host "Found phone on '$($nic.Description)' at $s" -ForegroundColor Green
                return $s
            }
        }
    }
    return $null
}

function Find-Adb {
    $candidates = @(
        (Join-Path $PSScriptRoot "adb.exe"),
        (Join-Path $PSScriptRoot "platform-tools\adb.exe"),
        (Join-Path $env:LOCALAPPDATA "Android\Sdk\platform-tools\adb.exe")
    )
    foreach ($c in $candidates) { if (Test-Path $c) { return $c } }
    $cmd = Get-Command adb.exe -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    return $null
}

function Setup-AdbForward {
    $adb = Find-Adb
    if (-not $adb) { return $false }
    $devices = (& $adb devices 2>&1) | ForEach-Object { "$_" } | Select-String -Pattern "\tdevice$"
    if (-not $devices) { return $false }
    & $adb forward "tcp:$Port" "tcp:$Port" 2>&1 | Out-Null
    Write-Host "USB link ready through adb." -ForegroundColor Green
    return $true
}

function Find-Phone {
    if ($PhoneIP) { return $PhoneIP }
    $t = Find-TetheredPhone
    if ($t) { return $t }
    if (Setup-AdbForward) { return "127.0.0.1" }
    return $null
}

Write-Host "=== Phone Mouse ===" -ForegroundColor Cyan
Write-Host "On the phone: open Phone Mouse and choose 'USB cable / Wi-Fi'."
Write-Host "Cable: plug it in and turn ON 'USB tethering' in the phone's settings."
Write-Host ""

$targetHost = $null
for ($try = 1; $try -le 15 -and -not $targetHost; $try++) {
    Write-Host "Looking for the phone... ($try)"
    $targetHost = Find-Phone
    if (-not $targetHost) { Start-Sleep -Seconds 2 }
}

if (-not $targetHost) {
    Write-Host ""
    Write-Host "Phone not found over the cable." -ForegroundColor Yellow
    Write-Host "Check: 1) cable plugged in  2) USB tethering ON  3) app open in 'USB cable / Wi-Fi' mode."
    Write-Host "For Wi-Fi instead, type the 'Phone IP' shown in the app (wlan0)."
    $targetHost = (Read-Host "Phone IP (or just press Enter to quit)").Trim()
    if (-not $targetHost) { exit 1 }
}

Write-Host ""
Write-Host "Connecting to ${targetHost}:$Port ... (close this window to quit)"

while ($true) {
    $client = $null
    try {
        $client = New-Object System.Net.Sockets.TcpClient
        $client.NoDelay = $true
        $client.Connect($targetHost, $Port)
        $reader = New-Object System.IO.StreamReader($client.GetStream(), [System.Text.Encoding]::ASCII)
        Write-Host "Connected! Use your phone as a mouse." -ForegroundColor Green

        while ($true) {
            $line = $reader.ReadLine()
            if ($null -eq $line) { break }
            $p = $line.Split(' ')
            switch ($p[0]) {
                "M" {
                    [PhoneMouseNative]::mouse_event($MOVE, [int]$p[1], [int]$p[2], 0, [UIntPtr]::Zero)
                }
                "B" {
                    $down = ($p[2] -eq "1")
                    $flag = switch ($p[1]) {
                        "L" { if ($down) { $LEFTDOWN } else { $LEFTUP } }
                        "R" { if ($down) { $RIGHTDOWN } else { $RIGHTUP } }
                        default { if ($down) { $MIDDLEDOWN } else { $MIDDLEUP } }
                    }
                    [PhoneMouseNative]::mouse_event($flag, 0, 0, 0, [UIntPtr]::Zero)
                }
                "W" {
                    [PhoneMouseNative]::mouse_event($WHEEL, 0, 0, ([int]$p[1]) * 120, [UIntPtr]::Zero)
                }
            }
        }
        Write-Host "Phone disconnected. Reconnecting..." -ForegroundColor Yellow
    } catch {
        Write-Host "Waiting for the phone (app open in 'USB cable / Wi-Fi' mode?)..." -ForegroundColor Yellow
    } finally {
        if ($client) { $client.Close() }
    }
    Start-Sleep -Seconds 2
    if (-not $PhoneIP) {
        $again = Find-Phone
        if ($again) { $targetHost = $again }
    }
}
