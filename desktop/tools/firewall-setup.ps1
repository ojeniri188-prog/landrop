param(
    [Parameter(Mandatory = $true)][string]$Exe
)

$log = Join-Path $env:TEMP 'landrop-firewall.log'
"$(Get-Date -Format s) exe=$Exe" | Out-File $log -Encoding utf8

# Windows creates explicit Block rules when the first firewall prompt is
# cancelled. Block takes precedence over Allow, so remove them first.
Get-NetFirewallApplicationFilter |
    Where-Object { $_.Program -eq $Exe } |
    Get-NetFirewallRule |
    Where-Object { $_.Action -eq 'Block' } |
    Remove-NetFirewallRule -ErrorAction SilentlyContinue

Remove-NetFirewallRule -DisplayName 'LAN Drop Desktop TCP','LAN Drop Desktop UDP' -ErrorAction SilentlyContinue

New-NetFirewallRule -DisplayName 'LAN Drop Desktop TCP' -Direction Inbound -Program $Exe -Protocol TCP -LocalPort 45889 -Action Allow -Profile Any -ErrorAction Stop | Out-Null
New-NetFirewallRule -DisplayName 'LAN Drop Desktop UDP' -Direction Inbound -Program $Exe -Protocol UDP -LocalPort 45888 -Action Allow -Profile Any -ErrorAction Stop | Out-Null

$left = @(Get-NetFirewallApplicationFilter |
    Where-Object { $_.Program -eq $Exe } |
    Get-NetFirewallRule |
    Where-Object { $_.Action -eq 'Block' })

if ($left.Count -gt 0) {
    "failed: $($left.Count) block rule(s) left" | Out-File $log -Append -Encoding utf8
    exit 2
}

"ok" | Out-File $log -Append -Encoding utf8
exit 0
