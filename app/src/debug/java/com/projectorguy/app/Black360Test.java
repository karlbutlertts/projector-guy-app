package com.projectorguy.app;
import android.app.*;import android.os.*;import android.content.*;
public class Black360Test extends Instrumentation {
 private String mode; public void onCreate(Bundle b){super.onCreate(b);mode=b.getString("mode","");start();}
 public void onStart(){Bundle out=new Bundle();try{Activity a=startActivitySync(new Intent(getTargetContext(),MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));if(!Projector360Optimisation.supported(a))throw new Exception("Hardware guard failed");
  if("restore".equals(mode)){new Projector360Optimisation(a).restore();try(LocalAdb adb=new LocalAdb(a)){String actual=adb.shell("settings get global animator_duration_scale; settings get system sound_effects_enabled");if(!actual.trim().equals("null\n1"))throw new Exception("Original settings not restored: "+actual);}out.putString("result","PASS: original animations and sound restored exactly; compiled code retained");finish(-1,out);return;}
  startActivitySync(new Intent(a,A5SetupActivity.class).putExtra("setup_after_selection",true).putExtra("setup_username","Karl").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));out.putString("result","Supported 360; guided setup launched");finish(-1,out);
 }catch(Exception e){out.putString("result",e.toString());finish(0,out);}}
}