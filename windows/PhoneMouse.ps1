# Phone Mouse - Windows helper for USB cable / Wi-Fi mode.
# Not needed for Bluetooth mode (Windows treats the phone as a normal Bluetooth mouse).
#
# Usage:
#   PhoneMouse.bat                 -> USB cable via adb (USB debugging on), or asks for the phone IP
#   PhoneMouse.bat 192.168.42.129  -> connect to that phone IP (USB tethering or Wi-Fi)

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
    Write-Host "Found adb: $adb"
    $devices = (& $adb devices 2>&1) | ForEach-Object { "$_" } | Select-String -Pattern "\tdevice$"
    if (-not $devices) {
        Write-Host "adb sees no phone. Check: cable plugged in, USB debugging ON, and tap 'Allow' on the phone." -ForegroundColor Yellow
        return $false
    }
    & $adb forward "tcp:$Port" "tcp:$Port" 2>&1 | Out-Null
    Write-Host "USB cable link ready (adb forward tcp:$Port)." -ForegroundColor Green
    return $true
}

$targetHost = $PhoneIP
if (-not $targetHost) {
    if (Setup-AdbForward) {
        $targetHost = "127.0.0.1"
    } else {
        Write-Host ""
        Write-Host "No adb USB link. You can use USB tethering or Wi-Fi instead."
        Write-Host "Look at the Phone Mouse app (USB cable / Wi-Fi mode) for 'Phone IP'."
        $targetHost = Read-Host "Type the phone IP (example 192.168.42.129)"
        $targetHost = $targetHost.Trim()
        if (-not $targetHost) { Write-Host "No IP given. Exiting."; exit 1 }
    }
}

Write-Host ""
Write-Host "Connecting to phone at ${targetHost}:$Port ... (Ctrl+C to quit)"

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
        Write-Host "Phone disconnected. Retrying..." -ForegroundColor Yellow
    } catch {
        Write-Host "Can't reach the phone yet (is the app open in 'USB cable / Wi-Fi' mode?). Retrying..." -ForegroundColor Yellow
    } finally {
        if ($client) { $client.Close() }
    }
    Start-Sleep -Seconds 2
    if ($targetHost -eq "127.0.0.1") { Setup-AdbForward | Out-Null }
}
