#!/usr/bin/env bash
# Times the registry edits of one game start (WineRegistryEditor) on real hives.
# usage: regedit-bench.sh <folder with system.reg and user.reg> [repo root]
set -euo pipefail
data="$(cd "$1" && pwd)"
repo="$(cd "${2:-$(dirname "$0")/../../..}" && pwd)"
work="$(mktemp -d)"; trap 'rm -rf "$work"' EXIT
src="$work/src/com/winlator/cmod"; mkdir -p "$src/core" "$src/math"
python3 -I - "$repo/app/src/main/java/com/winlator/cmod/core/WineRegistryEditor.java" "$src/core/WineRegistryEditor.java" <<'PY'
import re, sys
s = re.sub(r'import org.json.*\n', '', open(sys.argv[1]).read())
open(sys.argv[2], 'w').write(s[:s.index('    public void importReg')] + '}\n')
PY
cat > "$src/core/FileUtils.java" <<'J'
package com.winlator.cmod.core;
import java.io.File;
public class FileUtils {
  public static boolean copy(File a, File b){ try{ java.nio.file.Files.copy(a.toPath(), b.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING); return true;}catch(Exception e){return false;} }
  public static String getBasename(String p){ return new File(p).getName().replaceFirst("\\.[^\\.]+$", ""); }
  public static File createTempFile(File parent, String prefix){ return new File(parent, prefix+"-"+java.util.UUID.randomUUID().toString().replace("-","")+".tmp"); }
}
J
echo 'package com.winlator.cmod.core; public class StreamUtils { public static final int BUFFER_SIZE = 64*1024; }' > "$src/core/StreamUtils.java"
echo 'package com.winlator.cmod.math; public class Mathf { public static float roundTo(float x,float step){ return (float)(Math.floor(x/step)*step);} }' > "$src/math/Mathf.java"
cat > "$work/Bench.java" <<'J'
import com.winlator.cmod.core.WineRegistryEditor;
import java.io.File;
import java.nio.file.*;
public class Bench {
  public static void main(String[] a) throws Exception {
    String[] services={"BITS:3","Eventlog:2","HTTP:3","LanmanServer:3","NDIS:2","PlugPlay:4","RpcSs:4","scardsvr:3","Schedule:3","Spooler:3","StiSvc:3","TermService:3","winebus:2","winehid:2","Winmgmt:3","wuauserv:3"};
    for(int run=0;run<5;run++){
      for(String f:new String[]{"system.reg","user.reg"}) Files.copy(Paths.get(a[0],f),Paths.get(a[1],f),StandardCopyOption.REPLACE_EXISTING);
      long t0=System.nanoTime();
      try(WineRegistryEditor r=new WineRegistryEditor(new File(a[1],"system.reg"))){
        r.setCreateKeyIfNotExist(false);
        for(String s:services){String name=s.split(":")[0]; int v=s.charAt(s.length()-1)-'0';
          for(String cs:new String[]{"CurrentControlSet","ControlSet001","ControlSet002"}){String key="System\\"+cs+"\\Services\\"+name;
            if(r.getDwordValue(key,"Start",-1)!=v) r.setDwordValue(key,"Start",v);}}
      }
      long t1=System.nanoTime();
      try(WineRegistryEditor r=new WineRegistryEditor(new File(a[1],"user.reg"))){
        for(int i=0;i<120;i++){String n="Font name "+i; if(!"Ume Gothic".equals(r.getStringValue("Software\\Wine\\Fonts\\Replacements",n))) r.setStringValue("Software\\Wine\\Fonts\\Replacements",n,"Ume Gothic");}
      }
      long t2=System.nanoTime();
      System.out.printf("services (system.reg) %.0f ms, 120 font names (user.reg) %.0f ms%n",(t1-t0)/1e6,(t2-t1)/1e6);
    }
  }
}
J
mkdir "$work/data"
javac -encoding utf8 -d "$work/out" $(find "$work/src" -name '*.java') "$work/Bench.java"
java -cp "$work/out" Bench "$data" "$work/data"
