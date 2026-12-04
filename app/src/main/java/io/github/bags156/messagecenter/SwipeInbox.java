package io.github.bags156.messagecenter;

import android.app.AlarmManager;
import android.app.KeyguardManager;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.AppOpsManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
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
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Optional edge handle and unread drawer. It never starts a timed reminder or reads other apps. */
final class SwipeInbox {
    // Keep old notification taps useful during an upgrade, without retaining the old reminder.
    static final String OPEN = "io.github.bags156.messagecenter.OPEN_UNREAD";
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final ExecutorService reads = Executors.newSingleThreadExecutor();
    private static View handle, panel;
    private static WindowManager handleWindows, panelWindows;
    private static ScrollView panelScroll;
    private static TextView count;
    private static String panelKey;
    private static boolean expanded;
    private static int revision;
    private static List<JSONObject> conversations = new ArrayList<>();
    private static BroadcastReceiver screen;
    private static AppOpsManager.OnOpChangedListener access;

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("paired",0); }
    static boolean enabled(Context c) { return prefs(c).getBoolean("swipe_inbox",false); }
    static boolean allowed(Context c) { return Settings.canDrawOverlays(c); }
    static boolean right(Context c) { return !"left".equals(prefs(c).getString("swipe_side","right")); }
    static boolean showCount(Context c) { return prefs(c).getBoolean("swipe_count",false); }
    static int style(Context c,String key) {
        return switch(key) {
            case "swipe_position" -> clamp(prefs(c).getInt(key,55),0,100);
            case "swipe_length" -> clamp(prefs(c).getInt(key,96),48,180);
            case "swipe_width" -> clamp(prefs(c).getInt(key,5),3,14);
            case "swipe_opacity" -> clamp(prefs(c).getInt(key,55),15,100);
            default -> 0;
        };
    }
    static void setEnabled(Context context,boolean on) {
        Context c=context.getApplicationContext();prefs(c).edit().putBoolean("swipe_inbox",on).apply();
        if(!on)ui(()->stop(c));else refresh(c);
    }
    static void initialize(Context context) { retireHourly(context);refresh(context); }
    /** Cancel the old PendingIntents themselves, including one already queued by Android. No opt-in migration. */
    static void retireHourly(Context context) {
        Context c=context.getApplicationContext();AlarmManager alarms=c.getSystemService(AlarmManager.class);
        String prefix="io.github.bags156.messagecenter.";
        String[] actions={"HOURLY_UNREAD","EXPIRE_HOURLY_UNREAD","DISMISS_HOURLY_UNREAD"};int[] requests={0x4873,0x4874,0x4872};
        for(int n=0;n<actions.length;n++) {
            PendingIntent pending=PendingIntent.getBroadcast(c,requests[n],new Intent().setClassName(c,c.getPackageName()+".HourlyUnread").setAction(prefix+actions[n]),PendingIntent.FLAG_NO_CREATE|PendingIntent.FLAG_IMMUTABLE);
            if(pending!=null){alarms.cancel(pending);pending.cancel();}
        }
        NotificationManager nm=c.getSystemService(NotificationManager.class);nm.cancel(0x4872);nm.deleteNotificationChannel("hourly-unread");
        c.getSharedPreferences("hourly-unread",0).edit().clear().apply();SharedPreferences.Editor edit=prefs(c).edit();
        for(String key:new String[]{"hourly_unread","hourly_camera","hourly_width","hourly_height","hourly_x","hourly_y","hourly_radius","hourly_opacity"})edit.remove(key);
        edit.apply();
    }
    static Intent openIntent(Context c) {
        return new Intent(c,PairedActivity.class).setAction(OPEN).setData(Uri.parse("messagecenter://unread"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_CLEAR_TOP);
    }
    static void refresh(Context context) {
        Context c=context.getApplicationContext();
        ui(()->{
            int request=++revision;
            if(!enabled(c)){stop(c);return;}
            watch(c);render(c);
            reads.execute(()->{
                List<JSONObject> chats=new ArrayList<>();
                try(PairedStore store=new PairedStore(c)) {
                    ChatSettings settings=new ChatSettings(c);
                    for(JSONObject chat:store.chats("",1))if(settings.unread(chat))chats.add(chat);
                }catch(Exception e){Diagnostics.note("Swipe inbox refresh: "+e.getClass().getSimpleName());return;}
                main.post(()->{if(request!=revision||!enabled(c))return;conversations=chats;render(c);});
            });
        });
    }
    static void preview(Context c) { ui(()->open(c.getApplicationContext())); }
    static void close(Context c) { ui(()->collapse(c.getApplicationContext())); }
    static void styleChanged(Context context) {
        Context c=context.getApplicationContext();ui(()->{detach();if(enabled(c)){watch(c);render(c);}});
    }
    static void resetStyle(Context c) {
        SharedPreferences.Editor e=prefs(c).edit();
        for(String key:new String[]{"swipe_side","swipe_position","swipe_length","swipe_width","swipe_opacity","swipe_count"})e.remove(key);
        e.apply();styleChanged(c);
    }
    private static void watch(Context c) {
        if(screen==null) {
            screen=new BroadcastReceiver(){@Override public void onReceive(Context context,Intent intent){
                if(Intent.ACTION_SCREEN_OFF.equals(intent.getAction())){expanded=false;detach();}
                else {if(Intent.ACTION_CONFIGURATION_CHANGED.equals(intent.getAction())){expanded=false;detach();}refresh(c);}
            }};
            IntentFilter f=new IntentFilter(Intent.ACTION_SCREEN_OFF);f.addAction(Intent.ACTION_USER_PRESENT);f.addAction(Intent.ACTION_SCREEN_ON);f.addAction(Intent.ACTION_CONFIGURATION_CHANGED);
            c.registerReceiver(screen,f,Context.RECEIVER_NOT_EXPORTED);
        }
        if(access==null) {
            access=(op,pkg)->ui(()->{expanded=false;detach();if(enabled(c))render(c);});
            try{c.getSystemService(AppOpsManager.class).startWatchingMode(AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW,c.getPackageName(),access);}catch(RuntimeException e){access=null;}
        }
    }
    private static void stop(Context c) {
        ++revision;expanded=false;detach();conversations=new ArrayList<>();
        if(screen!=null){try{c.unregisterReceiver(screen);}catch(RuntimeException ignored){}screen=null;}
        if(access!=null){try{c.getSystemService(AppOpsManager.class).stopWatchingMode(access);}catch(RuntimeException ignored){}access=null;}
    }
    private static boolean unlocked(Context c) {
        return c.getSystemService(PowerManager.class).isInteractive()&&!c.getSystemService(KeyguardManager.class).isKeyguardLocked();
    }
    private static void render(Context c) {
        if(!enabled(c)||!allowed(c)||!unlocked(c)||FloatingChatActivity.showing){expanded=false;detach();return;}
        if(expanded) {
            removeHandle();String key=snapshot();
            if(panel==null||!key.equals(panelKey)){int y=panelScroll==null?0:panelScroll.getScrollY();removePanel();attachPanel(c,y);}
        }else {
            removePanel();if(handle==null)attachHandle(c);
            if(count!=null){int n=conversations.size();count.setText(n>99?"99+":String.valueOf(n));count.setVisibility(showCount(c)&&n>0?View.VISIBLE:View.GONE);}
            if(handle!=null)handle.setContentDescription("Unread conversations: "+conversations.size()+". Swipe inward or tap to open.");
        }
    }
    private static void open(Context c) {
        if(!enabled(c)||!allowed(c)||!unlocked(c)||FloatingChatActivity.showing)return;
        expanded=true;removeHandle();render(c);refresh(c);
    }
    private static void collapse(Context c) { expanded=false;removePanel();render(c); }
    private static String snapshot() {
        StringBuilder key=new StringBuilder();for(JSONObject chat:conversations)key.append(chat.optString("conversationID")).append('\n').append(PairedProtocol.title(chat)).append('\n').append(PairedProtocol.string(chat.optJSONObject("latestMessage"),"displayContent")).append('\n');return key.toString();
    }
    private static void attachHandle(Context c) {
        WindowManager wm=c.getSystemService(WindowManager.class);android.view.WindowMetrics metrics=wm.getCurrentWindowMetrics();
        android.graphics.Insets safe=metrics.getWindowInsets().getInsetsIgnoringVisibility(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
        int width=dp(c,28),height=Math.min(dp(c,style(c,"swipe_length")),metrics.getBounds().height()-safe.top-safe.bottom-dp(c,24));
        if(height<dp(c,24)||metrics.getBounds().width()-safe.left-safe.right<width)return;
        FrameLayout target=new FrameLayout(c);View grip=new View(c);GradientDrawable bg=new GradientDrawable();bg.setColor(0xff8996aa);bg.setCornerRadius(dp(c,8));grip.setBackground(bg);
        FrameLayout.LayoutParams line=new FrameLayout.LayoutParams(dp(c,style(c,"swipe_width")),-1,Gravity.TOP|(right(c)?Gravity.RIGHT:Gravity.LEFT));line.setMargins(dp(c,2),dp(c,4),dp(c,2),dp(c,4));target.addView(grip,line);
        target.setAlpha(style(c,"swipe_opacity")/100f);count=copy(c,"",10,Color.WHITE,true);count.setGravity(Gravity.CENTER);count.setBackground(background(c,12));
        FrameLayout.LayoutParams badge=new FrameLayout.LayoutParams(dp(c,24),dp(c,22),Gravity.TOP|Gravity.CENTER_HORIZONTAL);badge.topMargin=dp(c,6);target.addView(count,badge);
        target.setOnClickListener(v->open(c));target.setOnTouchListener(new View.OnTouchListener(){float x,y;
            @Override public boolean onTouch(View v,MotionEvent e){switch(e.getActionMasked()){
                case MotionEvent.ACTION_DOWN:x=e.getRawX();y=e.getRawY();return true;
                case MotionEvent.ACTION_UP:float dx=e.getRawX()-x,dy=e.getRawY()-y;
                    if(SwipePanelGesture.opens(right(c),dx,dy,dp(c,28)))open(c);
                    else if(Math.hypot(dx,dy)<ViewConfiguration.get(c).getScaledTouchSlop())v.performClick();return true;
                default:return true;
            }}
        });
        target.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->v.setSystemGestureExclusionRects(Collections.singletonList(new Rect(0,0,r-l,b-t))));
        WindowManager.LayoutParams p=overlay(width,height,false);p.x=right(c)?metrics.getBounds().width()-safe.right-width:safe.left;
        p.y=handleY(c,metrics,safe,height);p.setTitle("Message Center swipe handle");
        try{wm.addView(target,p);handle=target;handleWindows=wm;}catch(RuntimeException e){count=null;Diagnostics.note("Swipe handle unavailable: "+e.getClass().getSimpleName());}
    }
    private static int handleY(Context c,android.view.WindowMetrics metrics,android.graphics.Insets safe,int height) {
        int top=safe.top+dp(c,12),room=Math.max(0,metrics.getBounds().height()-safe.bottom-dp(c,12)-height-top);
        return top+room*style(c,"swipe_position")/100;
    }
    private static void attachPanel(Context c,int scrollY) {
        WindowManager wm=c.getSystemService(WindowManager.class);android.view.WindowMetrics metrics=wm.getCurrentWindowMetrics();
        android.graphics.Insets safe=metrics.getWindowInsets().getInsetsIgnoringVisibility(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
        int width=Math.min(dp(c,340),metrics.getBounds().width()-safe.left-safe.right-dp(c,24));
        int height=Math.min(dp(c,112+Math.max(1,Math.min(5,conversations.size()))*56),Math.min(dp(c,420),metrics.getBounds().height()-safe.top-safe.bottom-dp(c,24)));
        if(width<dp(c,160)||height<dp(c,140)){expanded=false;render(c);return;}
        Drawer card=new Drawer(c,()->collapse(c));card.setBackground(background(c,24));card.setElevation(dp(c,6));
        LinearLayout content=new LinearLayout(c);content.setOrientation(LinearLayout.VERTICAL);content.setPadding(dp(c,6),dp(c,4),dp(c,6),dp(c,6));card.addView(content,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout top=new LinearLayout(c);top.setGravity(Gravity.CENTER_VERTICAL);top.setPadding(dp(c,12),0,0,0);
        TextView title=copy(c,"Unread · "+conversations.size(),16,Color.WHITE,true);top.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        top.addView(control(c,R.drawable.ic_close,"Close unread panel",()->collapse(c)),new LinearLayout.LayoutParams(dp(c,48),dp(c,48)));content.addView(top);
        ScrollView list=new ScrollView(c);list.setFillViewport(true);LinearLayout rows=new LinearLayout(c);rows.setOrientation(LinearLayout.VERTICAL);list.addView(rows);
        if(conversations.isEmpty()){TextView empty=copy(c,"All caught up",14,0xffaeb8c9,false);empty.setGravity(Gravity.CENTER);empty.setPadding(dp(c,12),dp(c,24),dp(c,12),dp(c,24));rows.addView(empty);}
        for(JSONObject chat:conversations) {
            String id=chat.optString("conversationID"),name=PairedProtocol.title(chat);LinearLayout row=new LinearLayout(c);row.setGravity(Gravity.CENTER_VERTICAL);row.setMinimumHeight(dp(c,56));row.setPadding(dp(c,10),dp(c,7),dp(c,10),dp(c,7));row.setBackground(selectable(c));
            TextView avatar=copy(c,name.isEmpty()?"?":name.substring(0,name.offsetByCodePoints(0,1)).toUpperCase(java.util.Locale.ROOT),14,Color.WHITE,true);avatar.setGravity(Gravity.CENTER);
            GradientDrawable face=new GradientDrawable();face.setColor(0xff32466c);face.setShape(GradientDrawable.OVAL);avatar.setBackground(face);row.addView(avatar,new LinearLayout.LayoutParams(dp(c,32),dp(c,32)));
            LinearLayout words=new LinearLayout(c);words.setOrientation(LinearLayout.VERTICAL);words.setPadding(dp(c,10),0,0,0);TextView who=copy(c,name,14,Color.WHITE,true);who.setSingleLine(true);who.setEllipsize(android.text.TextUtils.TruncateAt.END);words.addView(who);
            String preview=ChatText.withoutMediaEmoji(PairedProtocol.string(chat.optJSONObject("latestMessage"),"displayContent"));TextView snippet=copy(c,preview.isEmpty()?"Open conversation":preview,12,0xffaeb8c9,false);snippet.setSingleLine(true);snippet.setEllipsize(android.text.TextUtils.TruncateAt.END);words.addView(snippet);row.addView(words,new LinearLayout.LayoutParams(0,-2,1));
            row.setOnClickListener(v->{if(!unlocked(c)){expanded=false;detach();return;}try{c.startActivity(FloatingChatActivity.panelIntent(c,id));collapse(c);}catch(Exception e){Toast.makeText(c,"Conversation couldn't be opened.",Toast.LENGTH_SHORT).show();}});rows.addView(row);
        }
        content.addView(list,new LinearLayout.LayoutParams(-1,0,1));TextView inbox=copy(c,"Open unread inbox",14,0xff8eb8ff,true);inbox.setGravity(Gravity.CENTER);inbox.setMinimumHeight(dp(c,48));inbox.setBackground(selectable(c));
        inbox.setOnClickListener(v->{if(!unlocked(c)){expanded=false;detach();return;}try{c.startActivity(openIntent(c));collapse(c);}catch(Exception e){Toast.makeText(c,"Inbox couldn't be opened.",Toast.LENGTH_SHORT).show();}});content.addView(inbox);
        card.setFocusableInTouchMode(true);card.setOnKeyListener((v,key,event)->{if(key!=KeyEvent.KEYCODE_BACK)return false;if(event.getAction()==KeyEvent.ACTION_UP)collapse(c);return true;});
        card.setOnTouchListener((v,event)->{if(event.getActionMasked()==MotionEvent.ACTION_OUTSIDE){collapse(c);return true;}return false;});
        WindowManager.LayoutParams p=overlay(width,height,true);p.x=right(c)?metrics.getBounds().width()-safe.right-dp(c,12)-width:safe.left+dp(c,12);
        p.y=clamp(handleY(c,metrics,safe,dp(c,style(c,"swipe_length")))+dp(c,style(c,"swipe_length"))/2-height/2,safe.top+dp(c,12),metrics.getBounds().height()-safe.bottom-dp(c,12)-height);p.setTitle("Message Center unread panel");
        try{wm.addView(card,p);panel=card;panelWindows=wm;panelScroll=list;panelKey=snapshot();card.requestFocus();list.post(()->list.scrollTo(0,scrollY));card.setTranslationX((right(c)?1:-1)*width);card.animate().translationX(0).setDuration(180).start();}
        catch(RuntimeException e){expanded=false;Diagnostics.note("Swipe panel unavailable: "+e.getClass().getSimpleName());render(c);}
    }
    private static final class Drawer extends FrameLayout {
        private final Runnable close;private float x,y;private boolean dragging;
        private android.window.OnBackInvokedDispatcher back;
        private final android.window.OnBackInvokedCallback backAction;
        Drawer(Context c,Runnable close){super(c);this.close=close;this.backAction=close::run;}
        @Override protected void onAttachedToWindow(){super.onAttachedToWindow();back=findOnBackInvokedDispatcher();if(back!=null)back.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT,backAction);}
        @Override protected void onDetachedFromWindow(){if(back!=null){back.unregisterOnBackInvokedCallback(backAction);back=null;}super.onDetachedFromWindow();}
        @Override public boolean onInterceptTouchEvent(MotionEvent e) {
            if(e.getActionMasked()==MotionEvent.ACTION_DOWN){x=e.getRawX();y=e.getRawY();dragging=false;}
            else if(e.getActionMasked()==MotionEvent.ACTION_MOVE&&Math.abs(e.getRawX()-x)>ViewConfiguration.get(getContext()).getScaledTouchSlop()&&Math.abs(e.getRawX()-x)>Math.abs(e.getRawY()-y)*1.5f){dragging=true;return true;}
            return super.onInterceptTouchEvent(e);
        }
        @Override public boolean onTouchEvent(MotionEvent e) {
            if(!dragging)return super.onTouchEvent(e);float dx=e.getRawX()-x;
            if(e.getActionMasked()==MotionEvent.ACTION_MOVE)setTranslationX(right(getContext())?Math.max(0,dx):Math.min(0,dx));
            else if(e.getActionMasked()==MotionEvent.ACTION_UP){if(SwipePanelGesture.closes(right(getContext()),dx,e.getRawY()-y,dp(getContext(),48)))close.run();else animate().translationX(0).setDuration(120).start();dragging=false;}
            else if(e.getActionMasked()==MotionEvent.ACTION_CANCEL){animate().translationX(0).setDuration(120).start();dragging=false;}return true;
        }
    }
    private static WindowManager.LayoutParams overlay(int width,int height,boolean focusable) {
        int flags=WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN|WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH|WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL;
        if(!focusable)flags|=WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE;
        WindowManager.LayoutParams p=new WindowManager.LayoutParams(width,height,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,flags,PixelFormat.TRANSLUCENT);
        p.gravity=Gravity.TOP|Gravity.LEFT;p.setFitInsetsTypes(0);p.softInputMode=WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN;return p;
    }
    private static void removeHandle(){if(handle!=null&&handleWindows!=null)try{handleWindows.removeView(handle);}catch(RuntimeException ignored){}handle=null;handleWindows=null;count=null;}
    private static void removePanel(){if(panel!=null&&panelWindows!=null){panel.animate().cancel();try{panelWindows.removeView(panel);}catch(RuntimeException ignored){}}panel=null;panelWindows=null;panelScroll=null;panelKey=null;}
    private static void detach(){removeHandle();removePanel();}
    private static int clamp(int n,int min,int max){return Math.max(min,Math.min(max,n));}
    private static int dp(Context c,int n){return Math.round(n*c.getResources().getDisplayMetrics().density);}
    private static void ui(Runnable work){if(Looper.myLooper()==Looper.getMainLooper())work.run();else main.post(work);}
    private static GradientDrawable background(Context c,int radius){GradientDrawable bg=new GradientDrawable();bg.setColor(0xff171b22);bg.setCornerRadius(dp(c,radius));bg.setStroke(1,0x18ffffff);return bg;}
    private static TextView copy(Context c,String words,int size,int color,boolean bold){TextView t=new TextView(c);t.setText(words);t.setTextSize(size);t.setTextColor(color);if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return t;}
    private static ImageView control(Context c,int drawable,String description,Runnable action){ImageView v=new ImageView(c);v.setImageResource(drawable);v.setColorFilter(0xffb4bdca);v.setPadding(dp(c,15),dp(c,15),dp(c,15),dp(c,15));v.setContentDescription(description);v.setBackground(selectable(c));v.setOnClickListener(view->action.run());return v;}
    private static android.graphics.drawable.Drawable selectable(Context c){android.util.TypedValue value=new android.util.TypedValue();c.getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless,value,true);return value.resourceId==0?null:c.getDrawable(value.resourceId);}
}
