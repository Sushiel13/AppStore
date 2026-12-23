[Setup]
AppId={{6C1B6E0B-8B1F-4B53-9C0B-DA17ADE5DE5C}
AppName=Day Trader Desk
AppVersion=2.0.1
AppPublisher=AppBucket
DefaultDirName={localappdata}\Programs\DayTraderDesk
DisableProgramGroupPage=yes
DisableDirPage=yes
PrivilegesRequired=lowest
ArchitecturesAllowed=x64compatible
ArchitecturesInstallIn64BitMode=x64compatible
MinVersion=10.0
OutputDir=out
OutputBaseFilename=DayTraderDesk-Setup-2.0.1
SetupIconFile=icon.ico
UninstallDisplayIcon={app}\DayTraderDesk.exe
Compression=lzma2/max
SolidCompression=yes
WizardStyle=modern
CloseApplications=yes

[Tasks]
Name: desktopicon; Description: "Create a desktop shortcut"

[Files]
Source: "dist\DayTraderDesk\*"; DestDir: "{app}"; Flags: recursesubdirs ignoreversion

[InstallDelete]
Type: filesandordirs; Name: "{app}\_internal"
Type: filesandordirs; Name: "{localappdata}\DayTraderDesk\webview"

[Icons]
Name: "{autoprograms}\Day Trader Desk"; Filename: "{app}\DayTraderDesk.exe"
Name: "{autodesktop}\Day Trader Desk"; Filename: "{app}\DayTraderDesk.exe"; Tasks: desktopicon

[Run]
Filename: "{app}\DayTraderDesk.exe"; Description: "Open Day Trader Desk"; Flags: nowait postinstall skipifsilent
