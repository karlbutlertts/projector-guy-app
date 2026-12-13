package com.projectorguy.app;
import android.app.*;import android.content.*;import android.content.pm.*;import android.os.*;import android.widget.*;import org.json.*;import java.util.*;import java.util.concurrent.atomic.AtomicBoolean;
/** 360-only shell-authorised optimisations. No root, helper, Wi-Fi, store or Home-route changes. */
final class Projector360Optimisation {
 private static final AtomicBoolean busy=new AtomicBoolean();
 private static final String[] ANIM={"window_animation_scale","transition_animation_scale","animator_duration_scale"};
 final Activity activity;final SharedPreferences prefs;
 Projector360Optimisation(Activity a){activity=a;prefs=a.getSharedPreferences("optimisation_360",0);}
 static boolean matches(String device,String hardware,int api,String firmware,String home){return api==34&&"sun50iw15p1".equals(hardware)&&"com.mylove.ui".equals(home)&&("uiw4068pxm".equals(device)||("adt3".equals(device)&&firmware.startsWith("BL360_H723_")));}
 static boolean supported(Context c){try{ResolveInfo r=c.getPackageManager().resolveActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),PackageManager.MATCH_DEFAULT_ONLY);String firmware=SystemProperty.get("ro.product.firmware");return r!=null&&r.activityInfo!=null&&matches(Build.DEVICE,Build.HARDWARE,Build.VERSION.SDK_INT,firmware,r.activityInfo.packageName);}catch(Exception e){return false;}}
 static final class SystemProperty{static String get(String k){try{return (String)Class.forName("android.os.SystemProperties").getMethod("get",String.class).invoke(null,k);}catch(Exception e){return "";}}}
 private String key(){return "original_"+Build.FINGERPRINT;}
 private String run(LocalAdb adb,String cmd)throws Exception{String r=adb.shell(cmd+"; printf '\\nPG360_EXIT=%s\\n' $?");java.util.regex.Matcher m=java.util.regex.Pattern.compile("PG360_EXIT=(\\d+)").matcher(r);if(!m.find()||!"0".equals(m.group(1)))throw new Exception("Projector did not accept: "+r);return r.substring(0,m.start()).trim();}
 private void setting(LocalAdb adb,String table,String k,String value)throws Exception{run(adb,"settings "+("null".equals(value)?"delete "+table+" "+k:"put "+table+" "+k+" "+value));if(!value.equals(run(adb,"settings get "+table+" "+k)))throw new Exception("Setting could not be verified: "+k);}
 private JSONObject snapshot(LocalAdb adb)throws Exception{if(prefs.contains(key()))return new JSONObject(prefs.getString(key(),"{}"));JSONObject j=new JSONObject();for(String k:ANIM)j.put(k,run(adb,"settings get global "+k));j.put("sound_effects_enabled",run(adb,"settings get system sound_effects_enabled"));if(!prefs.edit().putString(key(),j.toString()).commit())throw new Exception("Could not save original settings");return j;}
 void applySetup(JSONObject choices,ProjectorOptimisation.SetupProgress progress)throws Exception{
  if(!supported(activity))throw new Exception("This 360 firmware is not supported; no settings changed");
  if(!busy.compareAndSet(false,true))throw new Exception("Optimisation is already running");
  try(LocalAdb adb=new LocalAdb(activity)){
   JSONObject before=new JSONObject();for(String k:ANIM)before.put(k,run(adb,"settings get global "+k));before.put("sound_effects_enabled",run(adb,"settings get system sound_effects_enabled"));
   JSONObject original=snapshot(adb);
   try{
    boolean speed=choices.optBoolean("speed"),sounds=choices.optBoolean("sounds");
    for(String k:ANIM)setting(adb,"global",k,speed?"0":original.getString(k));
    setting(adb,"system","sound_effects_enabled",sounds?"0":original.getString("sound_effects_enabled"));
    if(speed)compile(adb,progress);
    progress.update("Preparing ITVX for landscape viewing…",1,1);
    Projector360Display.apply(activity,adb);
    if(!prefs.edit().putBoolean("speed",speed).putBoolean("sounds",sounds).putBoolean("complete_"+Build.FINGERPRINT,speed).commit())throw new Exception("Could not save optimisation choices");
    activity.getSharedPreferences("projector_optimisation",0).edit().putBoolean("close_apps_on_exit",choices.optBoolean("closeBackgroundOnExit")).commit();
    progress.update("360 settings verified and saved",1,1);
   }catch(Exception e){for(String k:ANIM)try{setting(adb,"global",k,before.getString(k));}catch(Exception ignored){}try{setting(adb,"system","sound_effects_enabled",before.getString("sound_effects_enabled"));}catch(Exception ignored){}throw e;}
  }finally{busy.set(false);}
 }
 private void compile(LocalAdb adb,ProjectorOptimisation.SetupProgress progress)throws Exception{
  TreeSet<String> packages=new TreeSet<>();packages.add("com.mylove.ui");
  String list=run(adb,"pm list packages -3; for c in LAUNCHER LEANBACK_LAUNCHER; do cmd package query-activities --brief --components -a android.intent.action.MAIN -c android.intent.category.$c; done");
  for(String line:list.split("\\r?\\n")){String p=line.trim();if(p.startsWith("package:"))p=p.substring(8);else if(p.contains("/"))p=p.substring(0,p.indexOf('/'));else continue;if(p.matches("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+"))packages.add(p);}
  int done=0,accepted=0;ArrayList<String> skipped=new ArrayList<>();
  for(String p:packages){if(new StatFs(Environment.getDataDirectory().getAbsolutePath()).getAvailableBytes()<400L*1048576)throw new Exception("App preparation stopped to keep 400 MiB free. Settings were restored; free storage and retry.");progress.update("Preparing "+p,done,packages.size());String result=adb.shell("timeout 45 cmd package compile -m "+(p.equals("com.mylove.ui")?"speed":"speed-profile")+" "+p).trim();if(result.equals("Success"))accepted++;else skipped.add(p);done++;progress.update("Preparing apps",done,packages.size());}
  prefs.edit().putInt("compiled",accepted).putString("skipped",android.text.TextUtils.join(", ",skipped)).commit();
  if(!skipped.isEmpty())throw new Exception(accepted+" apps prepared. Android could not prepare: "+android.text.TextUtils.join(", ",skipped)+". Settings restored; retry to finish.");
 }
 void restore()throws Exception{if(!supported(activity))throw new Exception("Unsupported projector");try(LocalAdb adb=new LocalAdb(activity)){if(!prefs.contains(key()))return;JSONObject j=new JSONObject(prefs.getString(key(),"{}"));for(String k:ANIM)setting(adb,"global",k,j.getString(k));setting(adb,"system","sound_effects_enabled",j.getString("sound_effects_enabled"));Projector360Display.restore(activity,adb);prefs.edit().putBoolean("speed",false).putBoolean("sounds",false).remove("complete_"+Build.FINGERPRINT).commit();}}
 void show(){LinearLayout panel=new LinearLayout(activity);panel.setPadding(26,16,26,16);panel.setOrientation(1);
  Switch speed=toggle("Improve projector speed",prefs.getBoolean("speed",false)),sounds=toggle("Remove Android navigation sounds",prefs.getBoolean("sounds",false)),exit=toggle("Close background apps on exit",activity.getSharedPreferences("projector_optimisation",0).getBoolean("close_apps_on_exit",false));panel.addView(speed);panel.addView(sounds);panel.addView(exit);
  TextView note=new TextView(activity);note.setText("Prepares apps and removes animation delays. Android system sounds only. No touchscreen or unsupported gaming controls. Choices survive reboot.");note.setTextSize(16);note.setPadding(0,14,0,4);panel.addView(note);
  AlertDialog d=new AlertDialog.Builder(activity).setTitle("Optimise XBJ 360").setView(panel).setPositiveButton("Apply",null).setNeutralButton("Restore saved settings",null).setNegativeButton("Close",null).create();d.show();if(d.getWindow()!=null)d.getWindow().setLayout((int)(activity.getResources().getDisplayMetrics().widthPixels*.80),-2);
  d.getButton(-1).setOnClickListener(v->{JSONObject j=new JSONObject();try{j.put("speed",speed.isChecked()).put("sounds",sounds.isChecked()).put("closeBackgroundOnExit",exit.isChecked());}catch(Exception ignored){}d.dismiss();work(j,false);});d.getButton(-3).setOnClickListener(v->{d.dismiss();work(new JSONObject(),true);});
 }
 private Switch toggle(String label,boolean on){Switch s=new Switch(activity);s.setText(label);s.setTextSize(20);s.setPadding(10,17,10,17);s.setChecked(on);s.setShowText(true);s.setTextOn("ON");s.setTextOff("OFF");return s;}
 private void work(JSONObject choices,boolean restore){ProgressDialog p=new ProgressDialog(activity);p.setTitle("Optimise XBJ 360");p.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);p.setCancelable(false);p.show();new Thread(()->{String message;try{if(restore){restore();message="Your saved settings are restored. Compiled app code is retained.";}else{applySetup(choices,(m,n,t)->activity.runOnUiThread(()->{p.setMessage(m);p.setMax(Math.max(1,t));p.setProgress(n);}));message=prefs.getInt("compiled",0)+" apps accepted by Android for preparation. Settings verified and saved; app code normally survives reboot. Apps already prepared may remain unchanged.";}}catch(Exception e){message=String.valueOf(e.getMessage());}String result=message;activity.runOnUiThread(()->{p.dismiss();new AlertDialog.Builder(activity).setMessage(result).setPositiveButton("Mate... I know",null).show();});},"360Optimise").start();}
}
