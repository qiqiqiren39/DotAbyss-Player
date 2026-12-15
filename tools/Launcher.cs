using System;
using System.Diagnostics;
using System.IO;
class Launcher {
 static void Main(string[] args){
  string dir=AppDomain.CurrentDomain.BaseDirectory;
  try{
   Process.Start(new ProcessStartInfo(Path.Combine(dir,@"tools\runtime\pythonw.exe"),@"-B tools\server.py"){WorkingDirectory=dir,UseShellExecute=false});
  }catch(Exception e){System.Windows.Forms.MessageBox.Show(e.Message);}
 }
}
