$ErrorActionPreference = 'Stop'

try {
    $springTools = 'C:\Program Files\SpringTools4\sts-5.2.0.RELEASE\SpringToolsForEclipse.exe'
    if (-not (Test-Path -LiteralPath $springTools -PathType Leaf)) {
        throw 'Spring Tools 4 could not be found at its installed location.'
    }
    if (Get-Process -Name 'SpringToolsForEclipse' -ErrorAction SilentlyContinue) {
        throw 'Close Spring Tools completely and open this launcher again so it can pass the new settings.'
    }

    $senderAddress = (Read-Host 'Sender Gmail address').Trim()
    if ($senderAddress -notmatch '^[^\s@]+@gmail\.com$') {
        throw 'Enter the full Gmail address you will use to send OTP emails.'
    }
    $databasePassword = Read-Host 'MySQL password for root' -AsSecureString
    $mailPassword = Read-Host 'New Google App Password' -AsSecureString
    if ($databasePassword.Length -eq 0 -or $mailPassword.Length -eq 0) {
        throw 'Both passwords are required.'
    }

    $gmailCredential = [pscredential]::new($senderAddress, $mailPassword)
    $appPassword = $gmailCredential.GetNetworkCredential().Password -replace '\s', ''
    if ($appPassword -notmatch '^[A-Za-z0-9]{16}$') {
        throw 'Enter the 16-character Google App Password generated for your sender Gmail account.'
    }

    $databaseCredential = [pscredential]::new('root', $databasePassword)
    $springToolsLaunch = [System.Diagnostics.ProcessStartInfo]::new($springTools)
    $springToolsLaunch.UseShellExecute = $false
    $springToolsLaunch.WorkingDirectory = $PSScriptRoot
    $springToolsLaunch.EnvironmentVariables['DB_USER'] = 'root'
    $springToolsLaunch.EnvironmentVariables['DB_PASSWORD'] = $databaseCredential.GetNetworkCredential().Password
    $springToolsLaunch.EnvironmentVariables['SPRING_MAIL_HOST'] = 'smtp.gmail.com'
    $springToolsLaunch.EnvironmentVariables['SPRING_MAIL_PORT'] = '587'
    $springToolsLaunch.EnvironmentVariables['SPRING_MAIL_USERNAME'] = $senderAddress
    $springToolsLaunch.EnvironmentVariables['SPRING_MAIL_PASSWORD'] = $appPassword
    $springToolsLaunch.EnvironmentVariables['APP_MAIL_FROM'] = $senderAddress
    $springToolsLaunch.EnvironmentVariables['APP_MAIL_SMTP_AUTH'] = 'true'
    $springToolsLaunch.EnvironmentVariables['APP_MAIL_STARTTLS'] = 'true'

    [System.Diagnostics.Process]::Start($springToolsLaunch) | Out-Null
} catch {
    Write-Host $_.Exception.Message -ForegroundColor Red
    exit 1
}
