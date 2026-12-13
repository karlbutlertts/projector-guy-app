package com.projectorguy.app;
import android.app.*;import android.os.*;import android.content.*;import android.webkit.*;import java.util.concurrent.*;
public class SetupActivationTest extends Instrumentation {
 public void onCreate(Bundle b){super.onCreate(b);start();}
 public void onStart(){Bundle result=new Bundle();try{
  getTargetContext().getSharedPreferences("360_setup",0).edit().putBoolean("complete",false).commit();
  Activity main=startActivitySync(new Intent(getTargetContext(),MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
  WebView web=main.findViewById(R.id.webView);boolean ready=false;
  for(int i=0;i<40&&!ready;i++){CountDownLatch latch=new CountDownLatch(1);String[] value={"false"};runOnMainSync(()->web.evaluateJavascript("Boolean(window._pgSetupHook && typeof saveSession==='function')",v->{value[0]=v;latch.countDown();}));latch.await(2,TimeUnit.SECONDS);ready="true".equals(value[0]);if(!ready)Thread.sleep(500);}
  if(!ready)throw new Exception("Setup routing did not load");
  ActivityMonitor monitor=addMonitor(A5SetupActivity.class.getName(),null,false);
  runOnMainSync(()->web.evaluateJavascript("localStorage.setItem('xbj_username','Karl');saveSession();selectModel('360');",null));
  Activity guide=waitForMonitorWithTimeout(monitor,12000);if(guide==null)throw new Exception("Activated 360 selection did not open setup");
  if(!guide.getIntent().getBooleanExtra("setup_after_selection",false))throw new Exception("Wrong setup entry route");
  result.putString("result","PASS: actual permanent activation plus 360 selection opened the native 360 setup guide");finish(-1,result);
 }catch(Exception e){result.putString("result","FAIL: "+e);finish(0,result);}}
}
