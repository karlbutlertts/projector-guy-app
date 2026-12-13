package com.projectorguy.app;
import android.app.Activity;import android.content.*;import android.content.pm.PackageInfo;import android.os.Build;import org.json.JSONObject;import java.io.IOException;import java.util.regex.*;import java.util.concurrent.atomic.AtomicBoolean;
/** Verified per-package ITVX landscape policy. Never changes global density or rotation. */
final class Projector360Display {
 private static final String PKG="air.ITVMobilePlayer";
 private static final int[] IDS={265464455,265451093};
 private static final AtomicBoolean busy=new AtomicBoolean();
 static String parseOverride(String dump,int id)throws IOException{
  Matcher line=Pattern.compile("(?m)^ChangeId\\("+id+";.*$").matcher(dump);
  if(!line.find())throw new IOException("ITVX display compatibility is unavailable on this firmware");
  Matcher raw=Pattern.compile("rawOverrides=\\{([^}]*)\\}").matcher(line.group());if(!raw.find())return "default";
  Matcher own=Pattern.compile("(?:^|,)\\s*air\\.ITVMobilePlayer=(true|false)(?:,|$)").matcher(raw.group(1));return own.find()?own.group(1):"default";
 }
 private static SharedPreferences prefs(Context c){return c.getSharedPreferences("optimisation_360",0);}
 private static String key(){return "itvx_display_original_"+Build.FINGERPRINT;}
 private static long version(Context c){try{PackageInfo p=c.getPackageManager().getPackageInfo(PKG,0);return p.getLongVersionCode();}catch(Exception e){return -1;}}
 private static String run(LocalAdb adb,String cmd)throws Exception{String result=adb.shell(cmd+"; printf '\\nDISPLAY_EXIT=%s\\n' $?");Matcher m=Pattern.compile("DISPLAY_EXIT=(\\d+)").matcher(result);if(!m.find()||!m.group(1).equals("0"))throw new IOException("ITVX landscape setting was not accepted: "+result);return result.substring(0,m.start()).trim();}
 private static void set(LocalAdb adb,int id,String state)throws Exception{String verb=state.equals("default")?"reset":state.equals("true")?"enable":"disable";run(adb,"am compat "+verb+" "+id+" "+PKG);String current=parseOverride(run(adb,"dumpsys platform_compat"),id);if(!state.equals(current))throw new IOException("Could not verify ITVX landscape setting");}
 static void apply(Context c,LocalAdb adb)throws Exception{
  if(!Projector360Optimisation.supported(c))throw new IOException("Unsupported projector for ITVX landscape");
  SharedPreferences p=prefs(c);long v=version(c);
  if(v<0){if(!p.edit().putBoolean("itvx_landscape_setup",true).putLong("itvx_landscape_version",-1).commit())throw new IOException("Could not save automatic display setup");return;}
  String dump=run(adb,"dumpsys platform_compat");JSONObject before=new JSONObject();for(int id:IDS)before.put(String.valueOf(id),parseOverride(dump,id));
  if(!p.contains(key())&&!p.edit().putString(key(),before.toString()).commit())throw new IOException("Could not save original ITVX layout settings");
  try{for(int id:IDS)if(!before.getString(String.valueOf(id)).equals("true"))set(adb,id,"true");
   if(!p.edit().putBoolean("itvx_landscape_setup",true).putLong("itvx_landscape_version",v).putString("itvx_landscape_firmware",Build.FINGERPRINT).commit())throw new IOException("Could not save ITVX display result");
  }catch(Exception e){for(int id:IDS)try{set(adb,id,before.getString(String.valueOf(id)));}catch(Exception ignored){}throw e;}
 }
 static void restore(Context c,LocalAdb adb)throws Exception{SharedPreferences p=prefs(c);if(p.contains(key())&&version(c)>=0){JSONObject j=new JSONObject(p.getString(key(),"{}"));for(int id:IDS)set(adb,id,j.getString(String.valueOf(id)));}p.edit().putBoolean("itvx_landscape_setup",false).remove("itvx_landscape_version").commit();}
 static void afterInstall(Activity a){
  if(!Projector360Optimisation.supported(a))return;
  SharedPreferences p=prefs(a);
  // Migrate already-completed 360 setup once; respect an explicit Restore choice.
  if(!p.getBoolean("itvx_landscape_setup",!p.contains("itvx_landscape_setup")&&a.getSharedPreferences("360_setup",0).getBoolean("complete",false)))return;
  long v=version(a);if(v<0||(v==prefs(a).getLong("itvx_landscape_version",-2)&&Build.FINGERPRINT.equals(prefs(a).getString("itvx_landscape_firmware",""))))return;
  if(!busy.compareAndSet(false,true))return;
  new Thread(()->{try(LocalAdb adb=new LocalAdb(a)){apply(a,adb);}catch(Exception e){android.util.Log.w("360Display","ITVX layout setup needs attention: "+e.getMessage());}finally{busy.set(false);}},"360DisplayAfterInstall").start();
 }
}
