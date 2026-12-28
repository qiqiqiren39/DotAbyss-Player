import os,subprocess
def browse():
 code="""Add-Type -AssemblyName System.Windows.Forms
$f=New-Object System.Windows.Forms.FolderBrowserDialog
$f.ShowNewFolderButton=$false
$f.Description='Select dotabyss_x_cl'
if ($f.ShowDialog() -eq 'OK'){[Console]::OutputEncoding=[Text.Encoding]::UTF8;[Console]::Write($f.SelectedPath)}"""
 exe=Path(os.environ['SystemRoot'])/'System32/WindowsPowerShell/v1.0/powershell.exe'
 r=subprocess.run([exe,'-NoProfile','-STA','-Command',code],capture_output=True,creationflags=subprocess.CREATE_NO_WINDOW,check=True)
 return dict(game=r.stdout.decode('utf-8-sig').strip())
