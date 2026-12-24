@echo off
setlocal
title NetScan - USB receive test
echo Use only on your own test LAN. Connect PC and Realtek to the same router.
powershell.exe -NoProfile -Command "$ErrorActionPreference='Stop'; $code=Get-Random -Minimum 100000 -Maximum 1000000; $bytes=[Text.Encoding]::ASCII.GetBytes('NETSCAN-RX-13/'+$code); $udp=New-Object System.Net.Sockets.UdpClient; try { $udp.EnableBroadcast=$true; Write-Host ('NetScan code: '+$code); Write-Host 'Start the Realtek test now (30 seconds).'; for($i=0;$i -lt 60;$i++){[void]$udp.Send($bytes,$bytes.Length,'255.255.255.255',49173); Start-Sleep -Milliseconds 500}; Write-Host 'Done.' } finally { $udp.Dispose() }"
if errorlevel 1 echo Send failed.
pause
