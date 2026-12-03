package io.github.bags156.messagecenter;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import org.json.JSONObject;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Map;
import java.util.concurrent.Callable;

/** Separate run so UiAutomation does not suppress the optional service being tested. Offline only. */
final class PillTapProbe {
    private final Instrumentation test;
    private final UiAutomation ui;
    private final Context c;
    private PillTapProbe(Instrumentation test){this.test=test;ui=test.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);c=test.getTargetContext();}
    static void run(Instrumentation test){new PillTapProbe(test).run();}
    private void check(boolean yes,String message){if(!yes)throw new AssertionError(message);}
    private String shell(String command)throws Exception{try(ParcelFileDescriptor.AutoCloseInputStream in=new ParcelFileDescriptor.AutoCloseInputStream(ui.executeShellCommand(command))){return new String(in.readAllBytes()).trim();}}
    // UiAutomation executes argv directly, not through a shell; shell quote marks become data.
    private void restoreSetting(String key,String value)throws Exception{
        if(value.equals("null")||value.isEmpty()){shell("settings delete secure "+key);return;}
        check(value.matches("[A-Za-z0-9_.$/:\\-]+"),"Unexpected secure-setting value");shell("settings put secure "+key+" "+value);
    }
    private Object field(String name)throws Exception{Field f=HourlyUnread.class.getDeclaredField(name);f.setAccessible(true);return f.get(null);}
    private boolean until(Callable<Boolean> condition,long timeout)throws Exception{
        long end=SystemClock.uptimeMillis()+timeout;
        do{boolean[] done={false};Throwable[] error={null};test.runOnMainSync(()->{try{done[0]=condition.call();}catch(Throwable e){error[0]=e;}});if(error[0]!=null)throw new AssertionError(error[0]);if(done[0])return true;Thread.sleep(100);}while(SystemClock.uptimeMillis()<end);return false;
    }
    private int dp(int n){return Math.round(n*c.getResources().getDisplayMetrics().density);}
    private int[] bounds(View view){int[] b=new int[4];test.runOnMainSync(()->{view.getLocationOnScreen(b);b[2]=view.getWidth();b[3]=view.getHeight();});return b;}
    private void event(long down,int action,float x,float y){MotionEvent e=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,x,y,0);e.setSource(InputDevice.SOURCE_TOUCHSCREEN);check(ui.injectInputEvent(e,true),"Touch injection failed");e.recycle();}
    private void tap(float x,float y)throws Exception{long down=SystemClock.uptimeMillis();event(down,MotionEvent.ACTION_DOWN,x,y);Thread.sleep(70);event(down,MotionEvent.ACTION_UP,x,y);test.waitForIdleSync();}
    private void capture(String name)throws Exception{test.waitForIdleSync();Thread.sleep(300);Bitmap b=ui.takeScreenshot();check(b!=null,"Screenshot unavailable");try(FileOutputStream out=new FileOutputStream(new File(c.getCacheDir(),name+".png"))){b.compress(Bitmap.CompressFormat.PNG,100,out);}finally{b.recycle();}
        try(FileOutputStream index=new FileOutputStream(new File(c.getCacheDir(),"shots.txt"),true)){index.write((name+"\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));}}
    private void run(){
        Bundle result=new Bundle();SharedPreferences prefs=c.getSharedPreferences("paired",0),state=c.getSharedPreferences("hourly-unread",0);
        Map<String,?> saved=prefs.getAll();String[] keys={"hourly_unread","hourly_camera","hourly_width","hourly_height","hourly_x","hourly_y","hourly_radius","hourly_opacity"};
        String oldServices="null",oldEnabled="null";boolean settingsSaved=false;
        SessionVault vault=new SessionVault(c);boolean paired=vault.exists();PairedActivity activity=null;
        try(PairedStore store=new PairedStore(c)){
            check(!PairedService.ready(),"Pill tap checks require an offline, unpaired app");
            oldServices=shell("settings get secure enabled_accessibility_services");oldEnabled=shell("settings get secure accessibility_enabled");settingsSaved=true;
            String component=c.getPackageName()+"/"+PillAccessibilityService.class.getName();
            ArrayList<String> other=new ArrayList<>();if(!oldServices.equals("null"))for(String service:oldServices.split(":"))if(!service.isEmpty()&&!service.endsWith("PillAccessibilityService"))other.add(service);
            String base=String.join(":",other);restoreSetting("enabled_accessibility_services",base);
            check(until(()->PillAccessibilityService.active()==null,10000),"Pill access service did not disconnect");
            ui.grantRuntimePermission(c.getPackageName(),android.Manifest.permission.POST_NOTIFICATIONS);shell("appops set "+c.getPackageName()+" SYSTEM_ALERT_WINDOW allow");
            if(!paired)vault.save("synthetic session for offline pill tap check only");
            long now=System.currentTimeMillis();store.chat(new JSONObject().put("conversationID","pill-tap-probe").put("name","Pill Tap Check").put("status","ACTIVE").put("unread",true).put("lastMessageTimestamp",now*1000)
                .put("latestMessage",new JSONObject().put("displayContent","A softer pill, with taps that reach the unread panel.")));
            new ChatSettings(c).setMarkedUnread("pill-tap-probe",true);
            prefs.edit().putBoolean("hourly_unread",true).putBoolean("hourly_camera",false).putInt("hourly_width",180).putInt("hourly_height",36).putInt("hourly_x",0).putInt("hourly_y",-80).putInt("hourly_opacity",88).commit();
            activity=(PairedActivity)test.startActivitySync(new Intent(c,PairedActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK));test.waitForIdleSync();
            HourlyUnread.preview(c);check(until(()->field("pill")!=null&&field("tapHandle")!=null&&((View)field("tapHandle")).isLaidOut(),6000),"A top-positioned pill has no safe tap handle");
            long expires=state.getLong("expires",0);capture("shot-hourly-soft-handle");
            View handle=(View)field("tapHandle");int[] h=bounds(handle);tap(h[0]+h[2]/2f,h[1]+dp(10));
            check(until(()->field("panel")!=null&&((View)field("panel")).isLaidOut()&&field("tapHandle")==null,3000),"The safe handle did not open the unread panel");
            check(state.getLong("expires",0)==expires,"The safe handle restarted the reminder deadline");
            capture("shot-hourly-soft-panel");
            test.runOnMainSync(()->HourlyUnread.dismiss(c));
            check(until(()->field("panel")==null&&field("tapHandle")==null,2000),"Dismissing left an overlay behind");

            // Enable only this service on the isolated emulator, retaining all other configured services.
            restoreSetting("enabled_accessibility_services",base.isEmpty()?component:base+":"+component);restoreSetting("accessibility_enabled","1");
            check(until(()->PillAccessibilityService.active()!=null,10000),"Optional pill accessibility service did not connect");
            check(PillAccessibilityService.active().getServiceInfo().getCapabilities()==0,"Pill service requested screen, screenshot, gesture or other accessibility capabilities");
            check(PillAccessibilityService.active().getServiceInfo().eventTypes==0,"Pill service requested accessibility events");
            HourlyUnread.preview(c);check(until(()->field("pill")!=null&&((View)field("pill")).isLaidOut(),5000),"Direct-tap pill did not attach");
            View pill=(View)field("pill");check(((WindowManager.LayoutParams)pill.getLayoutParams()).type==WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,"Direct-tap pill used the ordinary overlay layer");
            check(field("tapHandle")==null,"Direct notch taps still showed a fallback handle");
            int[] text=bounds((View)field("label"));int status=c.getSystemService(WindowManager.class).getCurrentWindowMetrics().getWindowInsets().getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top;
            int tapY=text[1]+text[3]/2;check(tapY<status,"Direct-tap test did not put the tap inside the status bar ("+tapY+" vs "+status+")");
            expires=state.getLong("expires",0);capture("shot-hourly-direct-notch");tap(text[0]+text[2]/2f,tapY);
            check(until(()->field("panel")!=null&&((View)field("panel")).isLaidOut()&&field("pill")==null,3000),"A real tap inside the status bar did not open the unread panel");
            check(state.getLong("expires",0)==expires,"Direct notch tapping restarted the reminder deadline");
            capture("shot-hourly-direct-panel");
            int screenHeight=c.getSystemService(WindowManager.class).getCurrentWindowMetrics().getBounds().height();tap(dp(3),screenHeight/2f);
            check(until(()->field("panel")==null&&field("pill")!=null,3000),"Touching outside did not collapse the direct-tap panel");
            // Revoking access while visible must replace the old window and recover the reachable handle.
            restoreSetting("enabled_accessibility_services",base);
            check(until(()->PillAccessibilityService.active()==null&&field("tapHandle")!=null,10000),"Revoking direct notch access did not restore the safe handle");
            check(state.getLong("expires",0)==expires,"Changing overlay layers restarted the reminder deadline");
            state.edit().putLong("expires",System.currentTimeMillis()-1).commit();HourlyUnread.refresh(c);
            check(until(()->field("pill")==null&&field("panel")==null&&field("tapHandle")==null,3000),"An overlay survived the reminder deadline");
            result.putString("stream","PILL_TAP_SMOKE_PASS: soft capsule, safe handle, real status-bar tap through optional overlay, outside collapse, no accessibility capabilities/events, revocation recovery and unchanged deadline\n");
        }catch(Throwable e){try{capture("shot-hourly-tap-failure");}catch(Throwable ignored){}
            try(FileOutputStream diagnostics=new FileOutputStream(new File(c.getCacheDir(),"pill-tap-diagnostics.txt"))){String detail="Enabled services: "+shell("settings get secure enabled_accessibility_services")+"\n"+shell("dumpsys accessibility")+"\n"+shell("logcat -d -v brief -s AccessibilityManagerService:V AccessibilityServiceConnection:V AccessibilityService:V ActivityManager:W AndroidRuntime:E");diagnostics.write(detail.getBytes(java.nio.charset.StandardCharsets.UTF_8));}catch(Throwable ignored){}
            StringBuilder where=new StringBuilder();for(StackTraceElement frame:e.getStackTrace())if(frame.getClassName().contains("PillTapProbe")&&where.length()<220)where.append(" at ").append(frame.getMethodName()).append(':').append(frame.getLineNumber());
            result.putString("stream","PILL_TAP_SMOKE_FAIL: "+e.getClass().getSimpleName()+": "+e.getMessage()+where+"\n");
        }finally{
            test.runOnMainSync(()->HourlyUnread.dismiss(c));new ChatSettings(c).setMarkedUnread("pill-tap-probe",false);try(PairedStore store=new PairedStore(c)){store.deleteChat("pill-tap-probe");}catch(Exception ignored){}
            SharedPreferences.Editor restore=prefs.edit();for(String key:keys){Object value=saved.get(key);if(value instanceof Boolean)restore.putBoolean(key,(Boolean)value);else if(value instanceof Integer)restore.putInt(key,(Integer)value);else restore.remove(key);}restore.commit();
            if(settingsSaved)try{restoreSetting("enabled_accessibility_services",oldServices);restoreSetting("accessibility_enabled",oldEnabled);}catch(Exception ignored){}
            if(!paired)vault.clear();if(activity!=null){PairedActivity closing=activity;test.runOnMainSync(closing::finish);}HourlyUnread.schedule(c);
        }
        test.finish(result.getString("stream","").startsWith("PILL_TAP_SMOKE_PASS")?Activity.RESULT_OK:Activity.RESULT_CANCELED,result);
    }
}
