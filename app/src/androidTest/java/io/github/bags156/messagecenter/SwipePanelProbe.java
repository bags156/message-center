package io.github.bags156.messagecenter;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.Instrumentation;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Rect;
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
import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.Callable;

/** Separate offline run with Android's real edge Back gestures enabled. No accessibility service. */
final class SwipePanelProbe {
    private final Instrumentation test;private final Context c;
    private SwipePanelProbe(Instrumentation test){this.test=test;c=test.getTargetContext();}
    static void run(Instrumentation test){new SwipePanelProbe(test).run();}
    private void check(boolean yes,String message){if(!yes)throw new AssertionError(message);}
    private String shell(String command)throws Exception{try(ParcelFileDescriptor.AutoCloseInputStream in=new ParcelFileDescriptor.AutoCloseInputStream(test.getUiAutomation().executeShellCommand(command))){return new String(in.readAllBytes()).trim();}}
    private Object field(String name)throws Exception{Field f=SwipeInbox.class.getDeclaredField(name);f.setAccessible(true);return f.get(null);}
    private boolean until(Callable<Boolean> condition,long timeout)throws Exception{long end=SystemClock.uptimeMillis()+timeout;do{boolean[] done={false};Throwable[] error={null};test.runOnMainSync(()->{try{done[0]=condition.call();}catch(Throwable e){error[0]=e;}});if(error[0]!=null)throw new AssertionError(error[0]);if(done[0])return true;Thread.sleep(100);}while(SystemClock.uptimeMillis()<end);return false;}
    private int dp(int n){return Math.round(n*c.getResources().getDisplayMetrics().density);}
    private Rect bounds(View v){Rect b=new Rect();test.runOnMainSync(()->{int[] at=new int[2];v.getLocationOnScreen(at);b.set(at[0],at[1],at[0]+v.getWidth(),at[1]+v.getHeight());});return b;}
    private void event(long down,int action,float x,float y){MotionEvent e=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,x,y,0);e.setSource(InputDevice.SOURCE_TOUCHSCREEN);check(test.getUiAutomation().injectInputEvent(e,true),"Touch injection failed");e.recycle();}
    private void swipe(float x,float y,float dx,float dy)throws Exception{long down=SystemClock.uptimeMillis();event(down,MotionEvent.ACTION_DOWN,x,y);for(int n=1;n<=12;n++){Thread.sleep(18);event(down,MotionEvent.ACTION_MOVE,x+dx*n/12,y+dy*n/12);}event(down,MotionEvent.ACTION_UP,x+dx,y+dy);test.waitForIdleSync();Thread.sleep(300);}
    private void tap(float x,float y)throws Exception{long down=SystemClock.uptimeMillis();event(down,MotionEvent.ACTION_DOWN,x,y);Thread.sleep(60);event(down,MotionEvent.ACTION_UP,x,y);test.waitForIdleSync();}
    private View readyHandle()throws Exception{check(until(()->field("handle")!=null&&((View)field("handle")).isLaidOut(),5000),"Swipe handle didn't appear");Thread.sleep(150);return (View)field("handle");}
    private void openFromEdge(boolean right)throws Exception{View h=readyHandle();Rect b=bounds(h);swipe(right?b.right-2:b.left+2,b.exactCenterY(),dp(right?-100:100),0);check(until(()->field("panel")!=null&&((View)field("panel")).isLaidOut(),3000),"The "+(right?"right":"left")+" edge swipe was stolen by Back or failed to open the panel");Thread.sleep(300);}
    private void capture(String name)throws Exception{test.waitForIdleSync();Thread.sleep(300);Bitmap b=test.getUiAutomation().takeScreenshot();check(b!=null,"Screenshot unavailable");try(FileOutputStream out=new FileOutputStream(new File(c.getCacheDir(),name+".png"))){b.compress(Bitmap.CompressFormat.PNG,100,out);}finally{b.recycle();}try(FileOutputStream index=new FileOutputStream(new File(c.getCacheDir(),"shots.txt"),true)){index.write((name+"\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));}}
    private void run(){Bundle result=new Bundle();SharedPreferences prefs=c.getSharedPreferences("paired",0);Map<String,?> saved=prefs.getAll();String oldNavigation="";PairedActivity activity=null;
        String[] keys={"swipe_inbox","swipe_side","swipe_position","swipe_length","swipe_width","swipe_opacity","swipe_count"};
        try{
            check(!PairedService.ready(),"Swipe probe must run offline");
            test.getUiAutomation().grantRuntimePermission(c.getPackageName(),android.Manifest.permission.POST_NOTIFICATIONS);
            shell("appops set "+c.getPackageName()+" SYSTEM_ALERT_WINDOW allow");check(until(()->SwipeInbox.allowed(c),3000),"Couldn't grant overlay permission");
            for(String line:shell("cmd overlay list").split("\n"))if(line.trim().startsWith("[x]")&&line.contains("com.android.internal.systemui.navbar."))oldNavigation=line.trim().substring(4).trim();
            shell("cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.gestural");Thread.sleep(1000);
            check(shell("cmd overlay list").contains("[x] com.android.internal.systemui.navbar.gestural"),"Couldn't enable Android's gesture navigation");
            activity=(PairedActivity)test.startActivitySync(new Intent(c,PairedActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            // Upgrade from an enabled pill must cancel its alarms/notification and keep the replacement off.
            prefs.edit().remove("swipe_inbox").putBoolean("hourly_unread",true).commit();c.getSharedPreferences("hourly-unread",0).edit().putLong("expires",System.currentTimeMillis()+300000).commit();
            AlarmManager alarms=c.getSystemService(AlarmManager.class);String[] actions={"HOURLY_UNREAD","EXPIRE_HOURLY_UNREAD"};int[] requests={0x4873,0x4874};
            for(int n=0;n<2;n++){Intent i=new Intent().setClassName(c,c.getPackageName()+".HourlyUnread").setAction("io.github.bags156.messagecenter."+actions[n]);PendingIntent pending=PendingIntent.getBroadcast(c,requests[n],i,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);alarms.set(AlarmManager.RTC_WAKEUP,System.currentTimeMillis()+3600000,pending);}
            NotificationManager nm=c.getSystemService(NotificationManager.class);nm.createNotificationChannel(new NotificationChannel("hourly-unread","Old hourly summary",NotificationManager.IMPORTANCE_LOW));nm.notify(0x4872,new Notification.Builder(c,"hourly-unread").setSmallIcon(R.drawable.ic_notification).setContentTitle("Old summary").build());
            test.runOnMainSync(()->SwipeInbox.initialize(c));check(until(()->!SwipeInbox.enabled(c)&&field("handle")==null&&field("panel")==null,3000),"Upgrade opted into the swipe panel automatically");
            for(int n=0;n<2;n++){Intent i=new Intent().setClassName(c,c.getPackageName()+".HourlyUnread").setAction("io.github.bags156.messagecenter."+actions[n]);check(PendingIntent.getBroadcast(c,requests[n],i,PendingIntent.FLAG_NO_CREATE|PendingIntent.FLAG_IMMUTABLE)==null,"Old hourly alarm survived replacement");}
            check(c.getSharedPreferences("hourly-unread",0).getLong("expires",0)==0&&!prefs.contains("hourly_unread")&&nm.getNotificationChannel("hourly-unread")==null,"Old pill state or notification channel survived replacement");
            try{c.getPackageManager().getServiceInfo(new ComponentName(c,c.getPackageName()+".PillAccessibilityService"),0);throw new AssertionError("Pill accessibility service remains registered");}catch(android.content.pm.PackageManager.NameNotFoundException expected){}
            try(PairedStore store=new PairedStore(c)){store.clear();}
            prefs.edit().putString("swipe_side","right").putInt("swipe_position",55).putInt("swipe_length",96).putInt("swipe_opacity",55).commit();test.runOnMainSync(()->SwipeInbox.setEnabled(c,true));
            View h=readyHandle();Rect hb=bounds(h);check(hb.width()<=dp(32)&&hb.height()<=dp(180),"Swipe trigger takes too much of the screen edge");
            swipe(hb.exactCenterX(),hb.exactCenterY(),0,dp(80));check(field("panel")==null,"A vertical scroll opened the panel");
            openFromEdge(true);View p=(View)field("panel");java.util.ArrayList<View> empty=new java.util.ArrayList<>();test.runOnMainSync(()->p.findViewsWithText(empty,"All caught up",View.FIND_VIEWS_WITH_TEXT));check(!empty.isEmpty(),"An empty inbox doesn't show All caught up");capture("shot-swipe-empty");
            shell("input keyevent 4");check(until(()->field("panel")==null&&field("handle")!=null,3000),"Back didn't close the unread panel");
            long now=System.currentTimeMillis();try(PairedStore store=new PairedStore(c)){store.chat(new JSONObject().put("conversationID","swipe-probe").put("name","Panel Example").put("unread",true).put("status","ACTIVE").put("lastMessageTimestamp",now*1000));}new ChatSettings(c).setMarkedUnread("swipe-probe",true);SwipeInbox.refresh(c);Thread.sleep(350);
            prefs.edit().putBoolean("swipe_count",true).commit();test.runOnMainSync(()->SwipeInbox.styleChanged(c));readyHandle();capture("shot-swipe-count");
            openFromEdge(true);capture("shot-swipe-right");Rect pb=bounds((View)field("panel"));swipe(pb.right-dp(100),pb.exactCenterY(),-dp(80),0);check(field("panel")!=null&&!FloatingChatActivity.showing,"An inward drag inside the panel accidentally opened a chat");tap(pb.left-dp(6),pb.exactCenterY());check(until(()->field("panel")==null,3000),"Outside tap didn't close the panel");
            prefs.edit().putString("swipe_side","left").commit();test.runOnMainSync(()->SwipeInbox.styleChanged(c));openFromEdge(false);capture("shot-swipe-left");
            pb=bounds((View)field("panel"));swipe(pb.left+dp(100),pb.exactCenterY(),-dp(90),0);check(until(()->field("panel")==null,3000),"Swiping toward the edge didn't dismiss the panel");
            // Back from an area outside the short trigger remains Android's normal Back gesture.
            PairedActivity behind=activity;Method settings=PairedActivity.class.getDeclaredMethod("settings");settings.setAccessible(true);test.runOnMainSync(()->{try{settings.invoke(behind);}catch(Exception e){throw new RuntimeException(e);}});test.waitForIdleSync();Thread.sleep(300);
            Rect full=c.getSystemService(WindowManager.class).getCurrentWindowMetrics().getBounds();swipe(full.right-2,dp(110),-dp(100),0);Field screen=PairedActivity.class.getDeclaredField("screen");screen.setAccessible(true);check(until(()->"inbox".equals(screen.get(behind)),3000),"The handle interfered with Back outside its short trigger");
            // A real different app stays underneath until a conversation is selected.
            c.startActivity(new Intent(android.provider.Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));Thread.sleep(700);readyHandle();openFromEdge(false);capture("shot-swipe-over-settings");
            android.app.Instrumentation.ActivityMonitor floating=test.addMonitor(FloatingChatActivity.class.getName(),null,false);
            java.util.ArrayList<View> chats=new java.util.ArrayList<>();View menu=(View)field("panel");test.runOnMainSync(()->menu.findViewsWithText(chats,"Panel Example",View.FIND_VIEWS_WITH_TEXT));check(!chats.isEmpty(),"Unread row missing over another app");Rect row=bounds(chats.get(0));tap(row.exactCenterX(),row.exactCenterY());
            FloatingChatActivity reply=(FloatingChatActivity)test.waitForMonitorWithTimeout(floating,6000);check(reply!=null,"Selecting a conversation over another app didn't open its floating reply");
            check(until(()->reply.getWindow().getDecorView().isLaidOut()&&FloatingChatActivity.showing&&field("handle")==null&&field("panel")==null,4000),"The swipe handle stayed over the floating reply");capture("shot-swipe-reply-over-settings");test.runOnMainSync(reply::finish);check(until(()->!FloatingChatActivity.showing,3000),"Floating reply didn't close");readyHandle();
            openFromEdge(false);shell("appops set "+c.getPackageName()+" SYSTEM_ALERT_WINDOW deny");check(until(()->field("panel")==null&&field("handle")==null,4000),"Revoking overlay access left views attached");
            shell("appops set "+c.getPackageName()+" SYSTEM_ALERT_WINDOW allow");readyHandle();
            openFromEdge(false);shell("input keyevent 223");check(until(()->!c.getSystemService(android.os.PowerManager.class).isInteractive()&&field("panel")==null&&field("handle")==null,4000),"Locking the screen left a message preview visible");
            shell("input keyevent 224");shell("wm dismiss-keyguard");shell("input keyevent 82");readyHandle();check(field("panel")==null,"Unlocking reopened private message previews automatically");
            // Old wall-clock reminder deadlines have no effect on an always-available swipe handle.
            c.getSharedPreferences("hourly-unread",0).edit().putLong("expires",System.currentTimeMillis()-1).commit();SwipeInbox.refresh(c);readyHandle();
            for(String side:new String[]{"left","right"})for(int position:new int[]{0,100}){prefs.edit().putString("swipe_side",side).putInt("swipe_position",position).putInt("swipe_length",10000).commit();test.runOnMainSync(()->SwipeInbox.styleChanged(c));Rect b=bounds(readyHandle());android.graphics.Insets safe=c.getSystemService(WindowManager.class).getCurrentWindowMetrics().getWindowInsets().getInsetsIgnoringVisibility(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());check(b.top>=safe.top&&b.bottom<=full.bottom-safe.bottom&&b.height()<=dp(180),"Extreme handle settings overlap system bars or exceed gesture limits");}
            test.runOnMainSync(()->SwipeInbox.setEnabled(c,false));SwipeInbox.refresh(c);check(until(()->field("panel")==null&&field("handle")==null,3000),"Disabled swipe panel returned after refresh");
            result.putString("stream","SWIPE_PANEL_SMOKE_PASS: old pill/alarm/accessibility removal, default off, real left/right edge swipes with gesture navigation, vertical-scroll rejection, unread/empty panel, outside/Back/swipe close, reply popup over another app, permission revoke/regrant, lock/unlock privacy and bounded live controls\n");test.finish(Activity.RESULT_OK,result);
        }catch(Throwable e){result.putString("stream","SWIPE_PANEL_SMOKE_FAIL: "+e+"\n");test.finish(Activity.RESULT_CANCELED,result);}
        finally{try{test.runOnMainSync(()->SwipeInbox.setEnabled(c,false));SharedPreferences.Editor restore=prefs.edit();for(String key:keys){Object value=saved.get(key);if(value instanceof Boolean)restore.putBoolean(key,(Boolean)value);else if(value instanceof Integer)restore.putInt(key,(Integer)value);else if(value instanceof String)restore.putString(key,(String)value);else restore.remove(key);}restore.commit();new ChatSettings(c).setMarkedUnread("swipe-probe",false);try(PairedStore store=new PairedStore(c)){store.deleteChat("swipe-probe");}c.getSharedPreferences("hourly-unread",0).edit().clear().commit();if(!oldNavigation.isEmpty()&&oldNavigation.matches("[A-Za-z0-9_.]+"))shell("cmd overlay enable-exclusive --category "+oldNavigation);if(activity!=null){PairedActivity close=activity;test.runOnMainSync(close::finish);}SwipeInbox.refresh(c);}catch(Exception ignored){}}
    }
}
