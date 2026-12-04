package io.github.bags156.messagecenter;

import android.Manifest;
import android.app.AlarmManager;
import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.Gravity;
import android.view.DisplayCutout;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A quiet hourly unread summary. Dismissing it never marks a conversation read. */
public final class HourlyUnread extends BroadcastReceiver {
    static final String OPEN = "io.github.bags156.messagecenter.OPEN_UNREAD";
    static final String CHECK = "io.github.bags156.messagecenter.HOURLY_UNREAD";
    static final String DISMISS = "io.github.bags156.messagecenter.DISMISS_HOURLY_UNREAD";
    static final String EXPIRE = "io.github.bags156.messagecenter.EXPIRE_HOURLY_UNREAD";
    static final String CHANNEL = "hourly-unread";
    private static final int NOTICE = 0x4872, TICK = 0x4873, END = 0x4874;
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final ExecutorService reads = Executors.newSingleThreadExecutor();
    private static Context app;
    private static View pill;
    private static View tapHandle;
    private static WindowManager pillWindows, panelWindows, handleWindows;
    private static View panel;
    private static ScrollView panelScroll;
    private static String panelKey;
    private static TextView label;
    private static boolean expanded, cameraLabel;
    private static List<JSONObject> conversations = new ArrayList<>();
    private static BroadcastReceiver screen;
    private static int unread;
    private static final Runnable timeout = () -> { if (app != null) dismiss(app); };

    private static SharedPreferences state(Context c) { return c.getSharedPreferences("hourly-unread", Context.MODE_PRIVATE); }
    static boolean enabled(Context c) { return c.getSharedPreferences("paired", Context.MODE_PRIVATE).getBoolean("hourly_unread", false); }
    static boolean overlayAllowed(Context c) { return Settings.canDrawOverlays(c)||PillAccessibilityService.active()!=null; }
    static boolean aroundCamera(Context c) { return c.getSharedPreferences("paired", 0).getBoolean("hourly_camera", false); }
    static int style(Context c, String key) {
        int value=c.getSharedPreferences("paired",0).getInt(key, key.equals("hourly_width")?236:key.equals("hourly_height")?48:key.equals("hourly_radius")?24:key.equals("hourly_opacity")?88:0);
        return switch(key){case "hourly_width"->HourlyUnreadLayout.clamp(value,140,360);case "hourly_height"->HourlyUnreadLayout.clamp(value,28,88);
            case "hourly_x"->HourlyUnreadLayout.clamp(value,-160,160);case "hourly_y"->HourlyUnreadLayout.clamp(value,-80,240);case "hourly_radius"->HourlyUnreadLayout.clamp(value,0,44);case "hourly_opacity"->HourlyUnreadLayout.clamp(value,70,100);default->0;};
    }
    static void resetStyle(Context c) {
        SharedPreferences.Editor edit=c.getSharedPreferences("paired",0).edit();
        for(String key:new String[]{"hourly_camera","hourly_width","hourly_height","hourly_x","hourly_y","hourly_radius","hourly_opacity"})edit.remove(key);
        edit.apply();styleChanged(c);
    }
    static void styleChanged(Context context) {
        Context c=context.getApplicationContext();
        Runnable changed=()->{detach();if(state(c).getLong("expires",0)>0)render(c);};
        if(Looper.myLooper()==Looper.getMainLooper())changed.run();else main.post(changed);
    }
    static void accessLayerChanged(Context context) { main.post(()->styleChanged(context)); }
    private static WindowManager windows(Context c) {
        PillAccessibilityService access=PillAccessibilityService.active();
        return access==null?c.getSystemService(WindowManager.class):(WindowManager)access.getSystemService(Context.WINDOW_SERVICE);
    }
    static void setEnabled(Context c, boolean on) {
        c.getSharedPreferences("paired", Context.MODE_PRIVATE).edit().putBoolean("hourly_unread", on).apply();
        if (!on) dismiss(c);
        schedule(c);
    }

    /** A single exact alarm, re-armed after each hour, restart, update or clock change. */
    static void schedule(Context context) {
        Context c = context.getApplicationContext();
        AlarmManager alarms = c.getSystemService(AlarmManager.class);
        if (!enabled(c) || !new SessionVault(c).exists()) {
            alarms.cancel(tick(c, 0));
            return;
        }
        long at = HourlyUnreadPlan.nextHour(System.currentTimeMillis(), TimeZone.getDefault());
        setAlarm(alarms, at, tick(c, at), true);
    }

    private static PendingIntent tick(Context c, long at) {
        return PendingIntent.getBroadcast(c, TICK, new Intent(c, HourlyUnread.class).setAction(CHECK).putExtra("at", at),
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static PendingIntent end(Context c, long slot) {
        return PendingIntent.getBroadcast(c, END, new Intent(c, HourlyUnread.class).setAction(EXPIRE).putExtra("slot", slot),
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static void setAlarm(AlarmManager alarms, long at, PendingIntent pending, boolean idle) {
        try {
            if (alarms.canScheduleExactAlarms()) {
                if (idle) alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending);
                else alarms.setExact(AlarmManager.RTC_WAKEUP, at, pending);
            } else if (idle) alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending);
            else alarms.set(AlarmManager.RTC_WAKEUP, at, pending);
        } catch (SecurityException e) { alarms.set(AlarmManager.RTC_WAKEUP, at, pending); }
    }

    static Intent openIntent(Context c) {
        return new Intent(c, PairedActivity.class).setAction(OPEN).setData(Uri.parse("messagecenter://unread"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
    }

    private static List<JSONObject> unreadChats(Context c) {
        ChatSettings settings = new ChatSettings(c);
        PairedStore shared = PairedService.sharedStore(), own = shared == null ? new PairedStore(c) : null;
        PairedStore store = shared == null ? own : shared;
        try {
            List<JSONObject> result = new ArrayList<>();
            // A chat snoozed privately (visitors around, say) stays out of the count and the panel entirely.
            for (JSONObject chat : store.chats("", 1)) if (settings.unread(chat) && !settings.snoozedPrivately(chat.optString("conversationID"))) result.add(chat);
            return result;
        } finally { if (own != null) own.close(); }
    }

    /** Refresh counts only; new messages never start a pill outside its hourly window. */
    static void refresh(Context context) {
        Context c = context.getApplicationContext();
        long expires = state(c).getLong("expires", 0);
        if (expires == 0) return;
        reads.execute(() -> {
            List<JSONObject> chats;
            try { chats = unreadChats(c); } catch (Exception e) { return; }
            main.post(() -> {
                if (state(c).getLong("expires", 0) != expires) return;
                conversations = chats; unread = chats.size(); render(c);
            });
        });
    }

    /** Settings preview uses real unread conversations and does not consume the next hourly reminder. */
    static void preview(Context context) {
        Context c = context.getApplicationContext();
        reads.execute(() -> {
            List<JSONObject> chats;
            try { chats = unreadChats(c); } catch (Exception e) { return; }
            main.post(() -> { if (!chats.isEmpty()) begin(c, -System.currentTimeMillis(), chats, false);
                else if(enabled(c))Toast.makeText(c,"You're all caught up. No unread conversations to preview.",Toast.LENGTH_SHORT).show(); });
        });
    }

    private static void begin(Context c, long slot, List<JSONObject> chats, boolean rememberSlot) {
        if (!enabled(c)) return;
        long expires = System.currentTimeMillis() + HourlyUnreadPlan.VISIBLE_MS;
        SharedPreferences.Editor edit = state(c).edit().putLong("slot", slot).putLong("expires", expires);
        if (rememberSlot) edit.putLong("last_slot", slot);
        edit.apply(); conversations = chats; unread = chats.size(); expanded=false; detach();
        setAlarm(c.getSystemService(AlarmManager.class), expires, end(c, slot), false);
        watchScreen(c); render(c);
    }

    static void dismiss(Context context) {
        Context c = context.getApplicationContext();
        // Write immediately, so a queued count refresh cannot bring a dismissed pill back.
        state(c).edit().remove("expires").remove("slot").apply();
        c.getSystemService(AlarmManager.class).cancel(end(c, 0));
        Runnable clean = () -> {
            if (state(c).getLong("expires", 0) != 0) return;
            main.removeCallbacks(timeout); expanded=false; detach(); conversations=new ArrayList<>();
            c.getSystemService(NotificationManager.class).cancel(NOTICE);
            if (screen != null) { try { c.unregisterReceiver(screen); } catch (Exception ignored) {} screen = null; }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) clean.run(); else main.post(clean);
    }

    private static void watchScreen(Context c) {
        app = c;
        if (screen != null) return;
        screen = new BroadcastReceiver() { @Override public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_SCREEN_OFF.equals(intent.getAction())) { expanded=false; detach(); fallback(c); }
            else { if (Intent.ACTION_CONFIGURATION_CHANGED.equals(intent.getAction())) detach(); refresh(c); }
        }};
        IntentFilter f = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_USER_PRESENT); f.addAction(Intent.ACTION_CONFIGURATION_CHANGED);
        c.registerReceiver(screen, f, Context.RECEIVER_NOT_EXPORTED);
    }

    private static boolean unlocked(Context c) {
        return c.getSystemService(PowerManager.class).isInteractive()
            && !c.getSystemService(KeyguardManager.class).isKeyguardLocked();
    }

    private static String heading(int n) { return n == 0 ? "All caught up" : n + (n == 1 ? " unread conversation" : " unread conversations"); }

    private static boolean notificationsAllowed(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel channel = new NotificationChannel(CHANNEL, "Hourly unread summary", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("A five-minute reminder at the top of each hour when conversations are unread");
            channel.setShowBadge(false); nm.createNotificationChannel(channel);
        }
        return c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            && nm.areNotificationsEnabled() && nm.getNotificationChannel(CHANNEL).getImportance() != NotificationManager.IMPORTANCE_NONE;
    }

    private static void render(Context c) {
        app = c;
        long left = HourlyUnreadPlan.remaining(state(c).getLong("expires", 0), System.currentTimeMillis());
        // The pill over other apps doesn't need notifications; only the fallback notification does.
        if (!enabled(c) || left == 0) { dismiss(c); return; }
        main.removeCallbacks(timeout); main.postDelayed(timeout, left);
        if (!overlayAllowed(c) || !unlocked(c)) { expanded=false; detach(); fallback(c); return; }
        if(expanded){
            if(panel==null||!snapshot().equals(panelKey)){
                int scroll=panelScroll==null?0:panelScroll.getScrollY();removePanel();
                if(!attachPanel(c,scroll)){expanded=false;fallback(c);return;}
            }
        }else{
            if (pill == null && !attach(c)) { fallback(c); return; }
            label.setText(unread == 0 ? "All caught up" : cameraLabel ? String.valueOf(unread) : unread + " unread");
            pill.setContentDescription(heading(unread) + ". Tap to expand unread conversations, or swipe to dismiss.");
        }
        c.getSystemService(NotificationManager.class).cancel(NOTICE);
    }

    private static void fallback(Context c) {
        long left = HourlyUnreadPlan.remaining(state(c).getLong("expires", 0), System.currentTimeMillis());
        if (left == 0) { dismiss(c); return; }
        // No notification allowed: nothing shows while locked, and the pill comes back on unlock if it can.
        if (!notificationsAllowed(c)) { if (!overlayAllowed(c)) dismiss(c); return; }
        PendingIntent tap = PendingIntent.getActivity(c, NOTICE, openIntent(c), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent close = PendingIntent.getBroadcast(c, NOTICE, new Intent(c, HourlyUnread.class).setAction(DISMISS), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(heading(unread)).setContentText("Tap to see unread conversations")
            .setCategory(Notification.CATEGORY_REMINDER).setVisibility(Notification.VISIBILITY_PRIVATE)
            .setContentIntent(tap).setDeleteIntent(close).setAutoCancel(true).setOnlyAlertOnce(true)
            .setTimeoutAfter(left).setShowWhen(false).addAction(new Notification.Action.Builder(null, "Dismiss", close).build()).build();
        c.getSystemService(NotificationManager.class).notify(NOTICE, n);
    }

    private static boolean attach(Context c) {
        WindowManager wm=windows(c);
        android.view.WindowMetrics metrics=wm.getCurrentWindowMetrics();
        android.graphics.Insets safe=metrics.getWindowInsets().getInsetsIgnoringVisibility(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
        DisplayCutout cutout=metrics.getWindowInsets().getDisplayCutout();int[] camera=null;
        if(cutout!=null){Rect top=cutout.getBoundingRectTop();if(!top.isEmpty())camera=new int[]{top.left,top.top,top.right,top.bottom};}
        // Respect larger system text even when the chosen visual height is very small.
        TextView measure=copy(c,"",14,Color.WHITE,true);
        int height=Math.max(dp(c,style(c,"hourly_height")),Math.round(measure.getPaint().getFontSpacing())+dp(c,8));
        HourlyUnreadLayout.Box box=HourlyUnreadLayout.place(metrics.getBounds().width(),metrics.getBounds().height(),safe.top,safe.bottom,
            dp(c,6),dp(c,48),camera,aroundCamera(c),dp(c,style(c,"hourly_width")),height,dp(c,style(c,"hourly_x")),dp(c,style(c,"hourly_y")));
        FrameLayout row=new FrameLayout(c);row.setClipChildren(false);
        View background=new View(c);background.setBackground(pillBackground(c,Math.min(style(c,"hourly_radius"),Math.round(box.height/c.getResources().getDisplayMetrics().density/2))));
        row.addView(background,new FrameLayout.LayoutParams(-1,box.height));row.setElevation(dp(c,2));
        LinearLayout content=new LinearLayout(c);content.setGravity(Gravity.CENTER_VERTICAL);
        ImageView icon = new ImageView(c); icon.setImageResource(R.drawable.ic_chat); icon.setColorFilter(0xff8eb8ff);
        if(box.contentWidth>=dp(c,64)){content.addView(icon,new LinearLayout.LayoutParams(dp(c,20),dp(c,20)));icon.setPadding(0,0,0,0);}
        label=copy(c,"",14,0xffeef0f4,false);label.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));label.setGravity(content.getChildCount()==0?Gravity.CENTER:Gravity.CENTER_VERTICAL|Gravity.START);label.setSingleLine(true);label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams text=new LinearLayout.LayoutParams(0,-2,1);if(content.getChildCount()>0)text.setMarginStart(dp(c,8));content.addView(label,text);
        FrameLayout.LayoutParams contentAt=new FrameLayout.LayoutParams(box.contentWidth,box.height,Gravity.TOP|Gravity.LEFT);contentAt.leftMargin=box.contentX;row.addView(content,contentAt);
        ImageView close=control(c,R.drawable.ic_close,"Dismiss hourly unread reminder",()->dismiss(c));
        int iconTop=Math.max(0,(box.height-dp(c,18))/2);
        close.setPadding(dp(c,15),iconTop,dp(c,15),Math.max(0,box.touchHeight-iconTop-dp(c,18)));
        FrameLayout.LayoutParams closeAt=new FrameLayout.LayoutParams(box.closeWidth,box.touchHeight,Gravity.TOP|Gravity.LEFT);closeAt.leftMargin=box.closeX;row.addView(close,closeAt);
        cameraLabel=box.camera;
        row.setOnClickListener(v -> expand(c));
        row.setOnTouchListener(swipeToDismiss(c));
        row.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            if(pill!=row||expanded)return;
            int[] at=new int[2];row.getLocationOnScreen(at);
            if(PillAccessibilityService.active()==null&&(box.y<safe.top||at[1]<safe.top))attachHandle(c,at[0]+row.getWidth()/2,Math.max(safe.top,at[1]+box.height),metrics.getBounds().width());
            else removeHandle();
        });
        WindowManager.LayoutParams p=overlay(box.width,box.touchHeight);p.x=box.x;p.y=box.y;
        p.setTitle("Message Center hourly unread reminder");
        try { wm.addView(row, p); pill = row; pillWindows=wm;return true; }
        catch (RuntimeException e) { label = null; Diagnostics.note("Hourly unread overlay unavailable: " + e.getClass().getSimpleName()); return false; }
    }

    private static View.OnTouchListener swipeToDismiss(Context c){return new View.OnTouchListener() {
            float x, y;
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { x = e.getRawX(); y = e.getRawY(); }
                if (e.getActionMasked() == MotionEvent.ACTION_UP && (Math.abs(e.getRawX() - x) > dp(c, 56) || e.getRawY() - y < -dp(c, 24))) {
                    dismiss(c); return true;
                }
                return false;
            }
        };}

    /** A small visible grip with a full touch target outside System UI's touch region. */
    private static void attachHandle(Context c,int center,int safeTop,int screenWidth){
        if(tapHandle!=null)return;
        FrameLayout target=new FrameLayout(c);View grip=new View(c);GradientDrawable ink=new GradientDrawable();ink.setColor(0xcc343a44);ink.setCornerRadius(dp(c,3));ink.setStroke(1,0x44ffffff);grip.setBackground(ink);
        FrameLayout.LayoutParams gl=new FrameLayout.LayoutParams(dp(c,26),dp(c,4),Gravity.TOP|Gravity.CENTER_HORIZONTAL);gl.topMargin=dp(c,8);target.addView(grip,gl);
        target.setContentDescription("Open unread panel. Swipe or hold to dismiss.");target.setOnClickListener(v->expand(c));target.setOnTouchListener(swipeToDismiss(c));target.setOnLongClickListener(v->{dismiss(c);return true;});
        WindowManager wm=windows(c);WindowManager.LayoutParams p=overlay(dp(c,64),dp(c,48));p.x=HourlyUnreadLayout.clamp(center-dp(c,32),0,screenWidth-dp(c,64));p.y=safeTop+dp(c,2);p.setTitle("Message Center unread tap handle");
        try{wm.addView(target,p);tapHandle=target;handleWindows=wm;}catch(RuntimeException e){Diagnostics.note("Unread tap handle unavailable: "+e.getClass().getSimpleName());}
    }

    private static WindowManager.LayoutParams overlay(int width,int height){
        WindowManager.LayoutParams p=new WindowManager.LayoutParams(width,height,PillAccessibilityService.active()==null?WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY:WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN|WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,PixelFormat.TRANSLUCENT);
        p.gravity=Gravity.TOP|Gravity.LEFT;p.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        p.setFitInsetsTypes(0);return p;
    }
    private static GradientDrawable pillBackground(Context c,int radius){
        int alpha=Math.round(style(c,"hourly_opacity")*2.55f);
        GradientDrawable bg=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{(alpha<<24)|0x252a32,(alpha<<24)|0x191d24});
        bg.setCornerRadius(dp(c,radius));bg.setStroke(1,0x18ffffff);return bg;
    }
    private static GradientDrawable background(Context c,int radius){
        GradientDrawable bg=new GradientDrawable();bg.setColor(0xff171b22);bg.setCornerRadius(dp(c,radius));bg.setStroke(1,0x18ffffff);return bg;
    }
    private static TextView copy(Context c,String words,int size,int color,boolean bold){
        TextView t=new TextView(c);t.setText(words);t.setTextSize(size);t.setTextColor(color);
        if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return t;
    }
    private static ImageView control(Context c,int drawable,String description,Runnable action){
        ImageView v=new ImageView(c);v.setImageResource(drawable);v.setColorFilter(0xffb4bdca);v.setPadding(dp(c,15),dp(c,15),dp(c,15),dp(c,15));
        v.setContentDescription(description);v.setBackground(selectable(c));v.setOnClickListener(view->action.run());return v;
    }
    private static void expand(Context c){if(state(c).getLong("expires",0)<=System.currentTimeMillis()){dismiss(c);return;}expanded=true;detach();render(c);refresh(c);}
    private static void collapse(Context c){expanded=false;detach();render(c);}
    private static String snapshot(){StringBuilder key=new StringBuilder();for(JSONObject chat:conversations)key.append(chat.optString("conversationID")).append('\n').append(PairedProtocol.title(chat)).append('\n').append(PairedProtocol.string(chat.optJSONObject("latestMessage"),"displayContent")).append('\n');return key.toString();}

    /** A bounded, non-modal overlay. No activity opens until a conversation or Open inbox is tapped. */
    private static boolean attachPanel(Context c,int scrollY){
        WindowManager wm=windows(c);android.view.WindowMetrics metrics=wm.getCurrentWindowMetrics();
        android.graphics.Insets safe=metrics.getWindowInsets().getInsetsIgnoringVisibility(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
        int width=Math.min(dp(c,360),metrics.getBounds().width()-safe.left-safe.right-dp(c,24));
        int available=metrics.getBounds().height()-safe.top-safe.bottom-dp(c,24),height=Math.min(Math.min(dp(c,420),dp(c,112+Math.max(1,Math.min(5,conversations.size()))*56)),available);
        if(width<dp(c,160)||height<dp(c,160))return false;
        LinearLayout card=new LinearLayout(c);card.setOrientation(LinearLayout.VERTICAL);card.setPadding(dp(c,6),dp(c,4),dp(c,6),dp(c,6));
        card.setBackground(background(c,24));card.setElevation(dp(c,6));
        LinearLayout top=new LinearLayout(c);top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(control(c,R.drawable.ic_back,"Collapse unread panel",()->collapse(c)),new LinearLayout.LayoutParams(dp(c,48),dp(c,48)));
        TextView title=copy(c,"Unread · "+unread,16,Color.WHITE,true);top.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        top.addView(control(c,R.drawable.ic_close,"Dismiss hourly unread reminder",()->dismiss(c)),new LinearLayout.LayoutParams(dp(c,48),dp(c,48)));
        card.addView(top);
        ScrollView list=new ScrollView(c);list.setFillViewport(true);LinearLayout rows=new LinearLayout(c);rows.setOrientation(LinearLayout.VERTICAL);list.addView(rows);
        if(conversations.isEmpty()){TextView empty=copy(c,"All caught up",14,0xffaeb8c9,false);empty.setGravity(Gravity.CENTER);empty.setPadding(dp(c,12),dp(c,24),dp(c,12),dp(c,24));rows.addView(empty);}
        for(JSONObject chat:conversations){
            // The chat's own notification privacy decides what shows here too: its name, its words, or neither.
            String id=chat.optString("conversationID");boolean showName=NotificationPrivacy.showName(c,id),showText=NotificationPrivacy.showText(c,id);
            String name=showName?PairedProtocol.title(chat):"Conversation";
            LinearLayout row=new LinearLayout(c);row.setGravity(Gravity.CENTER_VERTICAL);row.setMinimumHeight(dp(c,56));row.setPadding(dp(c,10),dp(c,7),dp(c,10),dp(c,7));row.setBackground(selectable(c));
            TextView avatar=copy(c,!showName?"\u2022":name.isEmpty()?"?":name.substring(0,name.offsetByCodePoints(0,1)).toUpperCase(java.util.Locale.ROOT),14,Color.WHITE,true);
            avatar.setGravity(Gravity.CENTER);GradientDrawable face=new GradientDrawable();face.setColor(0xff32466c);face.setShape(GradientDrawable.OVAL);avatar.setBackground(face);row.addView(avatar,new LinearLayout.LayoutParams(dp(c,32),dp(c,32)));
            LinearLayout words=new LinearLayout(c);words.setOrientation(LinearLayout.VERTICAL);words.setPadding(dp(c,10),0,0,0);
            TextView who=copy(c,name,14,Color.WHITE,true);who.setSingleLine(true);who.setEllipsize(android.text.TextUtils.TruncateAt.END);words.addView(who);
            String preview=showText?ChatText.withoutMediaEmoji(PairedProtocol.string(chat.optJSONObject("latestMessage"),"displayContent")):"New message";
            TextView snippet=copy(c,preview.isEmpty()?"Open conversation":preview,12,0xffaeb8c9,false);snippet.setSingleLine(true);snippet.setEllipsize(android.text.TextUtils.TruncateAt.END);words.addView(snippet);
            row.addView(words,new LinearLayout.LayoutParams(0,-2,1));row.setOnClickListener(v->{
                if(!unlocked(c)){expanded=false;detach();fallback(c);return;}
                try{c.startActivity(FloatingChatActivity.hourlyIntent(c,id));dismiss(c);}catch(Exception e){Toast.makeText(c,"Conversation couldn't be opened.",Toast.LENGTH_SHORT).show();}
            });rows.addView(row);
        }
        card.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        TextView inbox=copy(c,"Open unread inbox",14,0xff8eb8ff,true);inbox.setGravity(Gravity.CENTER);inbox.setMinimumHeight(dp(c,48));inbox.setBackground(selectable(c));
        inbox.setOnClickListener(v->{if(!unlocked(c)){expanded=false;detach();fallback(c);return;}try{c.startActivity(openIntent(c));dismiss(c);}catch(Exception e){Toast.makeText(c,"Inbox couldn't be opened.",Toast.LENGTH_SHORT).show();}});card.addView(inbox);
        card.setOnTouchListener((v,event)->{if(event.getActionMasked()==MotionEvent.ACTION_OUTSIDE){collapse(c);return true;}return false;});
        WindowManager.LayoutParams p=overlay(width,height);p.x=safe.left+(metrics.getBounds().width()-safe.left-safe.right-width)/2;p.y=safe.top+dp(c,8);
        p.setTitle("Message Center unread panel");
        try{wm.addView(card,p);panel=card;panelWindows=wm;panelScroll=list;panelKey=snapshot();list.post(()->list.scrollTo(0,scrollY));return true;}
        catch(RuntimeException e){Diagnostics.note("Unread panel unavailable: "+e.getClass().getSimpleName());return false;}
    }

    private static void removePanel(){if(panel!=null&&panelWindows!=null)try{panelWindows.removeView(panel);}catch(RuntimeException ignored){}panel=null;panelWindows=null;panelScroll=null;panelKey=null;}
    private static void removeHandle(){if(tapHandle!=null&&handleWindows!=null)try{handleWindows.removeView(tapHandle);}catch(RuntimeException ignored){}tapHandle=null;handleWindows=null;}

    private static android.graphics.drawable.Drawable selectable(Context c) {
        android.util.TypedValue value = new android.util.TypedValue();
        c.getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, value, true);
        return value.resourceId == 0 ? null : c.getDrawable(value.resourceId);
    }
    private static int dp(Context c, int n) { return Math.round(n * c.getResources().getDisplayMetrics().density); }
    private static void detach() {
        removePanel();removeHandle();
        if (pill != null && pillWindows != null) try { pillWindows.removeView(pill); } catch (RuntimeException ignored) {}
        pill = null; pillWindows=null; label = null;
    }

    @Override public void onReceive(Context context, Intent intent) {
        Context c = context.getApplicationContext(); String action = intent.getAction();
        if (DISMISS.equals(action)) { dismiss(c); return; }
        if (EXPIRE.equals(action)) {
            if (state(c).getLong("slot", 0) == intent.getLongExtra("slot", 0)) dismiss(c);
            return;
        }
        if (!CHECK.equals(action)) { dismiss(c); schedule(c); return; }
        long at = intent.getLongExtra("at", 0);
        schedule(c);
        if (!enabled(c)) return;
        PendingResult pending = goAsync();
        reads.execute(() -> {
            try {
                List<JSONObject> chats = unreadChats(c);
                main.post(() -> {
                    try {
                        if (HourlyUnreadPlan.shouldShow(System.currentTimeMillis(), at, state(c).getLong("last_slot", 0), chats.size())) begin(c, at, chats, true);
                    } finally { pending.finish(); }
                });
            } catch (Exception e) { Diagnostics.note("Hourly unread check failed: " + e.getClass().getSimpleName()); pending.finish(); }
        });
    }
}
