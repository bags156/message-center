package io.github.bags156.messagecenter;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.app.Person;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.provider.Settings;
import android.service.notification.StatusBarNotification;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import io.github.bags156.gm.bridge.Bridge;
import io.github.bags156.gm.bridge.Client;

/** Own network connection and notifications; no NotificationListener dependency. */
public final class PairedService extends Service {
    static final String CHANGED="io.github.bags156.messagecenter.PAIRED_CHANGED";
    private static final String OLD_CONNECTION="paired-connection",MESSAGES="paired-messages";
    /** Incoming messages without the pop-up, while the side panel shows them (sound and vibration as on Incoming messages when it was made). */
    static final String MESSAGES_NO_POPUP="paired-messages-no-popup";
    /**
     * Where a chat's notification goes: if you've chosen to hide banners while the side panel is on screen,
     * a new message sounds and waits in the shade without popping up over what you're doing (the panel's
     * handle turns green for it). Not in the car (Android Auto reads out what pops up). A chat with its own
     * notification settings keeps its sound and vibration, without the pop-up.
     */
    /** Whether a chat has its own notification settings (Android answers with the general channel when it doesn't). */
    private static boolean ownChannel(NotificationManager nm,String chatId){NotificationChannel ch=nm.getNotificationChannel(MESSAGES,"chat-"+chatId);return ch!=null&&("chat-"+chatId).equals(ch.getConversationId());}
    static String messageChannel(Context c,String chatId){
        try{NotificationManager nm=c.getSystemService(NotificationManager.class);
            if(!EdgePanel.enabled(c)||!EdgePanel.overlayAllowed(c)||!EdgePanel.hidesBanners(c)||CarLink.connected(c))return MESSAGES;
            if(nm.getNotificationChannel(MESSAGES_NO_POPUP)==null){
                NotificationChannel parent=nm.getNotificationChannel(MESSAGES);
                NotificationChannel quiet=new NotificationChannel(MESSAGES_NO_POPUP,"Incoming messages, no pop-up",NotificationManager.IMPORTANCE_DEFAULT);
                quiet.setDescription("Used while the side panel is on and Hide pop-up banners is turned on: new messages sound and wait in the notification shade without popping up, and the side panel's handle turns green for them.");
                if(parent!=null){quiet.setSound(parent.getSound(),parent.getAudioAttributes());quiet.enableVibration(parent.shouldVibrate());if(parent.getVibrationPattern()!=null)quiet.setVibrationPattern(parent.getVibrationPattern());quiet.setShowBadge(parent.canShowBadge());}
                nm.createNotificationChannel(quiet);}
            if(nm.getNotificationChannel(MESSAGES_NO_POPUP).getImportance()==NotificationManager.IMPORTANCE_NONE)return MESSAGES;
            // A chat with its own settings (marked Priority, or its own sound): one that pops up gets a quiet copy of
            // them under the no-pop-up channel, with its sound and vibration, so it doesn't pop up over the panel either.
            // Android picks a conversation's own channel under the channel it's posted to.
            if(chatId!=null&&!chatId.isEmpty()&&ownChannel(nm,chatId)){NotificationChannel own=nm.getNotificationChannel(MESSAGES,"chat-"+chatId);
                if(own.getImportance()<NotificationManager.IMPORTANCE_HIGH)return MESSAGES; // it doesn't pop up anyway: left as you set it
                String quietId="chat-quiet-"+chatId;
                if(nm.getNotificationChannel(quietId)==null){NotificationChannel copy=new NotificationChannel(quietId,own.getName(),NotificationManager.IMPORTANCE_DEFAULT);
                    copy.setConversationId(MESSAGES_NO_POPUP,"chat-"+chatId);copy.setSound(own.getSound(),own.getAudioAttributes());copy.enableVibration(own.shouldVibrate());
                    if(own.getVibrationPattern()!=null)copy.setVibrationPattern(own.getVibrationPattern());copy.setShowBadge(own.canShowBadge());copy.setBypassDnd(own.canBypassDnd());nm.createNotificationChannel(copy);}
                NotificationChannel copy=nm.getNotificationChannel(quietId);return copy!=null&&copy.getImportance()==NotificationManager.IMPORTANCE_NONE?MESSAGES:MESSAGES_NO_POPUP;}
            return MESSAGES_NO_POPUP;
        }catch(Exception e){return MESSAGES;}
    }
    /** The quiet "running" notification Android requires, and the alert shown only when the connection is lost. */
    static final String RUNNING="paired-running",PROBLEMS="paired-problems";
    private static final int FOREGROUND_ID=100,PROBLEM_ID=101;
    /** How long a dropped connection may try to recover by itself before you are told (network switches are brief). */
    private static final long PROBLEM_GRACE_MS=3*60_000L;
    private static volatile PairedService current;
    private static volatile String pendingCookies;
    /** The line for loading and checking (swapped for a fresh one if a request gets stuck; see stuckCheck). */
    private volatile ExecutorService network=CpuUse.one("bridge");private final ExecutorService events=CpuUse.one("events");
    /** Texts go out on their own line, so a slow load or a reconnect never holds up a message you sent. */
    private final ExecutorService texts=CpuUse.one("texts");
    /** Attachment downloads and uploads run here so a large file never delays sending or loading. */
    /** Downloads: four at a time, in MediaQueue's order (previews, then what's on screen, newest first). */
    private final java.util.concurrent.ThreadPoolExecutor media=new java.util.concurrent.ThreadPoolExecutor(4,4,30,java.util.concurrent.TimeUnit.SECONDS,new java.util.concurrent.PriorityBlockingQueue<>(),r->new Thread(r,"media"));
    private final ExecutorService sending=CpuUse.one("sending"),phoneRequests=CpuUse.one("phone-requests"),readRequests=CpuUse.one("read-requests");
    private final Handler main=new Handler(Looper.getMainLooper());
    private final AtomicInteger generation=new AtomicInteger();
    private volatile Client client;
    private volatile boolean ready;
    private volatile String status="Disconnected",emoji="";
    private PairedStore store; private SessionVault vault; private Outbox outbox; private AutoResend autoResend; private boolean flushing,syncing,inactive;
    /** When mobile data last started working again (0 if not seen): a text the phone couldn't send then goes again. */
    private volatile long cellBackAt;
    private ReadReceiptQueue receipts;private boolean readingReceipt;
    private MediaOutbox attachmentOutbox;private boolean flushingMedia;
    private final java.util.Set<String> mediaRefreshes=new java.util.HashSet<>();
    private final java.util.concurrent.atomic.AtomicBoolean refreshingIcons=new java.util.concurrent.atomic.AtomicBoolean();
    private final Runnable receiptRetry=this::flushReadReceipts;
    private long lastSync;private final Runnable syncTick=()->requestSync(false);
    /** Per chat: the Google chat time already fetched up to, so the same chat isn't fetched again for nothing. */
    private final Map<String,Long> caughtUp=new ConcurrentHashMap<>();
    /**
     * Backstop checks, in case Google quietly stops pushing: every minute while Message Center
     * is on screen, every 5 minutes otherwise, every 30 with the screen off. Unlocking, opening
     * the app and network changes still check right away.
     */
    private static final long SYNC_VISIBLE_MS=60_000,SYNC_SCREEN_ON_MS=5*60_000,SYNC_SCREEN_OFF_MS=30*60_000,SYNC_MIN_GAP_MS=10_000;
    /** Message Center windows on screen (the app and its bubbles). */
    private static int visibleScreens;
    /** For the problem report: background checks and chat saves since the connection started. */
    private static final java.util.concurrent.atomic.AtomicInteger syncs=new java.util.concurrent.atomic.AtomicInteger(),chatWrites=new java.util.concurrent.atomic.AtomicInteger();
    private static final long startedAt=System.currentTimeMillis();
    static void screenVisible(boolean visible){visibleScreens=Math.max(0,visibleScreens+(visible?1:-1));PairedService s=current;
        if(s!=null)s.main.post(()->{s.scheduleSync();if(visible&&!s.ready)s.reconnectSoon("app opened");});}
    /** While the connection's been down only a few seconds, on its way back, the app doesn't say so. Returns how much longer that lasts (0: say it). */
    static long quietFor(){PairedService s=current;if(s==null||s.ready||!ReconnectPlan.recovering(s.status))return 0;return ReconnectPlan.quietLeft(s.problemSince,System.currentTimeMillis());}
    static String backgroundSummary(){long hours=Math.max(1,(System.currentTimeMillis()-startedAt)/3_600_000);
        return "Background: "+syncs.get()+" catch-up checks and "+chatWrites.get()+" chat saves in about "+hours+" h; checking every "+(visibleScreens>0?"minute (app open)":"5 min (screen on) / 30 min (screen off)")+"; rests with the screen off: "+rests.get()+(restingNow()?" (resting now)":"");}
    private static boolean restingNow(){PairedService s=current;return s!=null&&s.resting;}
    private static final AtomicInteger rests=new AtomicInteger();
    private android.content.BroadcastReceiver screenReceiver;private android.net.ConnectivityManager.NetworkCallback networkCallback,cellCallback;
    static final String KEY_REPLY="reply";
    /** Shortcut category matched by res/xml/shortcuts.xml, so recent chats appear in Android's share sheet. */
    static final String SHARE_CATEGORY="io.github.bags156.messagecenter.SHARE_TARGET";
    /** conversationID -> (phone number -> time the typing indicator expires). */
    private static final Map<String,Map<String,Long>> typing=new ConcurrentHashMap<>();
    private static final long TYPING_TIMEOUT_MS=15_000;
    /** Recent incoming messages per chat, shown together in that chat's notification until it is opened. */
    private final Map<String,List<JSONObject>> notified=new HashMap<>();
    interface Operation {String run(Client client) throws Exception;}
    interface Result {void done(String value,String error);}

    static void start(Context context) {context.getSharedPreferences("paired",MODE_PRIVATE).edit().putBoolean("enabled",true).apply();context.startForegroundService(new Intent(context,PairedService.class));}
    static void pair(Context context,String cookies) {pendingCookies=cookies;context.startForegroundService(new Intent(context,PairedService.class).setAction("PAIR"));}
    static String status(Context context) {PairedService s=current;return s==null?"Connection stopped":s.status;}
    static String emoji() {PairedService s=current;return s==null?"":s.emoji;}
    static boolean ready() {PairedService s=current;return s!=null && s.ready;}
    static boolean running() {return current!=null;}
    /**
     * The chat as sent with: an end-to-end encrypted RCS chat is marked so the phone sends it as RCS only, never
     * quietly as SMS (the bridge reads and removes the mark).
     */
    String forSend(JSONObject chat){
        try{if(store!=null&&store.switchedToEncrypted(chat.optString("conversationID")))return new JSONObject(chat.toString()).put("mcForceRCS",true).toString();}
        catch(Exception ignored){}
        return chat.toString();}
    static void execute(Operation work,Result result) {run(work,result,0);}
    static void executeText(Operation work,Result result) {run(work,result,3);}
    static void executeMedia(Operation work,Result result) {executeMedia(work,result,MediaQueue.SHOWN);}
    /** A download at this priority (MediaQueue); the task returned can be moved up while it waits (promote). */
    static MediaQueue.Task executeMedia(Operation work,Result result,int priority) {return run(work,result,1,priority);}
    /** A waiting download is now wanted sooner (a tile on screen asked for what was being fetched ahead). */
    static void promote(MediaQueue.Task task,int priority){PairedService s=current;
        if(task==null||s==null||priority>=task.priority||!s.media.getQueue().remove(task))return;
        task.priority=priority;try{s.media.execute(task);}catch(java.util.concurrent.RejectedExecutionException ignored){}}
    /**
     * Sending a photo or file. It has a line of its own: downloads (every photo in a chat, its
     * thumbnails, voice messages) share the media line two at a time, and a send queued behind
     * them could wait minutes.
     */
    static void executeSend(Operation work,Result result) {run(work,result,2);}
    private static void run(Operation work,Result result,int lane) {run(work,result,lane,MediaQueue.SHOWN);}
    private static MediaQueue.Task run(Operation work,Result result,int lane,int priority) {
        PairedService s=current;
        if(s==null || !s.ready || s.client==null) {result.done("","Connect to Google Messages first.");return null;}
        Runnable job=()-> {
            String value="",error="";if(lane==0)s.laneSince=System.currentTimeMillis();
            try {if(!s.ready||s.client==null)throw new IllegalStateException("The connection is not ready.");value=work.run(s.client);}
            catch(Exception e){error=e.getMessage()==null ? "This operation failed.":e.getMessage();}
            finally{if(lane==0)s.laneSince=0;}
            String v=value,err=error;s.main.post(()->result.done(v,err));
        };
        if(lane==1){MediaQueue.Task task=new MediaQueue.Task(job,priority);
            try{s.media.execute(task);}catch(java.util.concurrent.RejectedExecutionException e){result.done("","Connect to Google Messages first.");return null;}
            return task;}
        (lane==3?s.texts:lane==2?s.sending:s.network).execute(job);
        return null;
    }
    static void disconnect(Context context,boolean forget) {
        context.getSharedPreferences("paired",MODE_PRIVATE).edit().putBoolean("enabled",false).apply();
        if(forget) {new SessionVault(context).clear();try(PairedStore db=new PairedStore(context)){db.clear();}Avatars.clear(context);new ChatSettings(context).clear();new ReadReceiptQueue(context).clear();new MediaOutbox(context).clear();PhotoText.clear(context);}
        PairedService s=current;if(s!=null){s.generation.incrementAndGet();s.ready=false;}
        context.stopService(new Intent(context,PairedService.class));
    }
    @Override public void onCreate() {
        super.onCreate();current=this;Diagnostics.init(this);YouTubePlaylists.kick(this);HevcSandbox.init(this);GivenNames.init(this);Nicknames.load(this);store=new PairedStore(this);vault=new SessionVault(this);outbox=new Outbox(this);OutgoingTranslation.resume(this,null);autoResend=new AutoResend(this);receipts=new ReadReceiptQueue(this);attachmentOutbox=new MediaOutbox(this);attachmentOutbox.recover();outbox.recover();watchWakeAndNetwork();main.postDelayed(stuckCheck,30_000);Arrivals.registerAll(this);QuietPlaces.watchAll(this);queuePlayer=new SharedQueuePlayer(this);queuePlayer.check();watchQueueIdle();
        NotificationManager manager=getSystemService(NotificationManager.class);ChatHeads.refresh(this);
        try{manager.deleteNotificationChannel(OLD_CONNECTION);}catch(Exception ignored){}
        NotificationChannel running=new NotificationChannel(RUNNING,"Running in background",NotificationManager.IMPORTANCE_MIN);
        running.setDescription("Android requires this while Message Center stays connected. You can turn it off; messages keep arriving.");running.setShowBadge(false);manager.createNotificationChannel(running);
        NotificationChannel problems=new NotificationChannel(PROBLEMS,"Connection problems",NotificationManager.IMPORTANCE_DEFAULT);
        problems.setDescription("Only when Message Center loses its connection to Google Messages and can't get it back.");problems.setSound(null,null);manager.createNotificationChannel(problems);
        NotificationChannel messages=new NotificationChannel(MESSAGES,"Incoming messages",NotificationManager.IMPORTANCE_HIGH);
        messages.setDescription("Messages received through your paired Google Messages connection");manager.createNotificationChannel(messages);
        Notification foreground=connectionNotification();
        if(Build.VERSION.SDK_INT>=34)startForeground(FOREGROUND_ID,foreground,ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING);
        else startForeground(FOREGROUND_ID,foreground);
        // A bubble put away while its chat was open comes back if the app was closed before you left the chat.
        ChatBubbles.restoreSoon(this);EdgePanel.migrate(this);EdgePanel.show(this);KeepAlive.schedule(this);
        // Downloads past 30 days are let go of (previews kept); checked now and as chats change, at most twice a day.
        Context tidyFrom=getApplicationContext();new Thread(()->MediaCache.tidy(tidyFrom),"media-tidy").start();
    }
    @Override public int onStartCommand(Intent intent,int flags,int startId) {
        if(intent!=null && "PAIR".equals(intent.getAction())) {
            resting=false;Rest.noCheck(this);String cookies=pendingCookies;pendingCookies=null;
            if(cookies!=null)network.execute(()->open(cookies));
        } else if(resting)wake("started");
        else if(client==null && vault.exists()) network.execute(()->{if(client==null)open(null);});
        else if(client==null && !vault.exists()) {update("Sign in to connect");stopSelf();}
        if(ready)main.post(this::flushMediaOutbox);
        return vault.exists()?START_STICKY:START_NOT_STICKY;
    }
    private void open(String cookies) {
        int token=generation.incrementAndGet();ready=false;emoji="";lastOpenAt=System.currentTimeMillis();opening=true;try{openNow(cookies,token);}finally{opening=false;}}
    private volatile boolean opening;
    private void openNow(String cookies,int token){
        Client previous=client;client=null;if(previous!=null)previous.close();
        try {
            update(cookies==null?"Connecting to Google Messages…":"Starting device pairing…");
            Client fresh=Bridge.newClient(cookies==null?vault.load():"",(kind,payload)->{
                // Attachment stages are saved on the bridge's own thread, before it goes on to submit:
                // after a crash, "never reached submission" is then certain (see MediaOutbox.recover).
                if("MEDIA_PROGRESS".equals(kind)){if(generation.get()==token)mediaProgress(payload);return;}
                if(!events.isShutdown())events.execute(()->{if(generation.get()==token)event(token,kind,payload);});
            });client=fresh;
            if(cookies!=null) {
                fresh.pair(cookies);
                if(generation.get()!=token)return;
                // A newly paired phone/account must not inherit another session's IDs.
                store.clear();receipts.clear();attachmentOutbox.clear();PhotoText.clear(this);Avatars.clear(this);vault.save(fresh.exportSession());emoji="";
                getSharedPreferences("paired",MODE_PRIVATE).edit().putBoolean("enabled",true).apply();
                update("Paired. Connecting…");
            }
            if(generation.get()!=token)return;
            fresh.start();vault.save(fresh.exportSession());
        } catch(Exception e) {
            ready=false;emoji="";
            update(e.getMessage()==null?"Could not open the saved connection. Sign in again.":e.getMessage());
            if(cookies==null&&generation.get()==token)main.post(()->scheduleAutoReconnect("couldn't connect"));
        }
    }
    // ---- Reconnecting on its own ----
    /**
     * While stuck (the connection ended, it couldn't connect, or Google Messages on the phone isn't
     * answering), the connection is opened fresh from the saved session, like tapping Reconnect:
     * quickly at first, then easing off to every 5 minutes (ReconnectPlan). Only while online;
     * recovering cancels it, and the network coming back, the screen turning on or the app opening
     * try again right away.
     */
    private int autoTries;private String autoWhy="";private volatile long lastOpenAt;private long lastWatchdog;private int syncFailures;
    private final Runnable autoReconnect=this::autoReconnectNow;
    /** A send that couldn't reach Google is due to go again. */
    private final Runnable retryDue=()->{flushOutbox();flushMediaOutbox();scheduleRetries();};
    private final Runnable autoResendCheck=()->runAutoResend("waited long enough");
    /** Wakes up for the next send that's waiting to go again (texts and attachments). */
    private void scheduleRetries(){long a=outbox.nextRetryAt(),b=attachmentOutbox.nextRetryAt(),at=a==0?b:b==0?a:Math.min(a,b);main.removeCallbacks(retryDue);
        if(at>0)main.postDelayed(retryDue,Math.max(500,at-System.currentTimeMillis()+200));}
    /** The connection looks better (or is back): sends waiting to go again go now, and texts the phone couldn't send may go again. */
    private void retryWaiting(String why){if(!ready)return;main.postDelayed(()->catchUpPhotos(why),3000);boolean texts=outbox.retryNow(),files=attachmentOutbox.retryNow();
        if(texts)changed("OUTBOX");if(files)changed("MEDIA_OUTBOX");if(texts||files)Diagnostics.note("Sending what was waiting ("+why+")");
        flushOutbox();flushMediaOutbox();scheduleRetries();runAutoResend(why);}
    /** Texts sent from here that the phone couldn't send, whose time to go again has come (see AutoResend): each goes once. */
    private void runAutoResend(String why){if(!ready)return;long now=System.currentTimeMillis();
        for(JSONObject d:autoResend.due(now,cellBackAt)){Diagnostics.note("Sending a text the phone couldn't send again ("+why+")");outbox.addReplacing(d.optString("chat"),d.optString("text"),d.optString("id"));changed("OUTBOX");}
        flushOutbox();long next=autoResend.nextFallbackAt();main.removeCallbacks(autoResendCheck);if(next>0)main.postDelayed(autoResendCheck,Math.max(1000,next-now+500));}
    private void scheduleAutoReconnect(String why){scheduleAutoReconnect(why,0);}
    /** first: the earliest step of ReconnectPlan to start from. */
    private void scheduleAutoReconnect(String why,int first){
        if(resting||main.hasCallbacks(autoReconnect))return;autoWhy=why;
        main.postDelayed(autoReconnect,ReconnectPlan.wait(autoTries,first,Math.random()));}
    private void stopAutoReconnect(){main.removeCallbacks(autoReconnect);autoTries=0;}
    /** A sign the connection can come back now (network back, screen on, app opened): try right away, from the quick end, unless a try just started. */
    private void reconnectSoon(String why){
        // Resting on purpose: a network change alone is no reason to wake.
        if(resting){if(!why.startsWith("network"))wake(why);return;}
        if(ready||inactive||!vault.exists()||!getSharedPreferences("paired",MODE_PRIVATE).getBoolean("enabled",false))return;
        if(opening||System.currentTimeMillis()-lastOpenAt<10_000)return;
        // Google Messages on the phone not answering: the connection's still up and asking by itself; a fresh one
        // wouldn't help, unless the network just changed or came good (the phone's on that network too).
        if(!why.startsWith("network")&&status!=null&&status.startsWith("Waiting for Google Messages"))return;
        Diagnostics.note("Reconnecting now: "+why);main.removeCallbacks(autoReconnect);autoTries=0;autoWhy=why;main.post(autoReconnect);}
    private void autoReconnectNow(){
        if(resting||ready||inactive||!vault.exists()||!getSharedPreferences("paired",MODE_PRIVATE).getBoolean("enabled",false))return;
        // Offline: a new connection can't help yet. Look again in a minute (the network watcher also nudges a sync when it's back).
        if(!online()){main.postDelayed(autoReconnect,60_000);return;}
        if(opening){main.postDelayed(autoReconnect,15_000);return;}
        autoTries++;Diagnostics.note("Reconnecting on its own (try "+autoTries+", "+autoWhy+")");
        network.execute(()->open(null));
        // If this try doesn't connect, the next one comes later; connecting cancels it.
        scheduleAutoReconnect(autoWhy);}
    private boolean online(){try{android.net.ConnectivityManager cm=getSystemService(android.net.ConnectivityManager.class);android.net.Network n=cm.getActiveNetwork();
        android.net.NetworkCapabilities c=n==null?null:cm.getNetworkCapabilities(n);return c!=null&&c.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET);}catch(Exception e){return true;}}
    /** Reconnect (the inbox, chats and Settings): restarts the connection from the saved session, like turning it off and on. */
    static void restart(Context context){Diagnostics.note("Reconnect tapped");disconnect(context,false);new Handler(android.os.Looper.getMainLooper()).postDelayed(()->start(context),300);}
    /** Whether Reconnect would help now: signed in and not connected, and not already connecting or waiting on a sign-in. */
    static boolean canReconnect(Context context){if(ready())return false;String s=status(context);
        if(s==null||s.startsWith("Connecting")||s.startsWith("Sign in")||s.startsWith("Approve")||s.startsWith("Starting device pairing")||s.startsWith("Paired.")||s.startsWith("Google session expired")||s.startsWith("Google Messages for web is open"))return false;
        return new SessionVault(context).exists();}
    private void event(int token,String kind,String payload) {
        BatteryWatch.updates++;
        try {
            switch(kind) {
                case "PAIR_EMOJI" -> {emoji=new JSONObject(payload).optString("emoji");update("Approve the matching emoji in Google Messages");}
                case "READY" -> {
                    BatteryWatch.reconnects++;ready=true;emoji="";stopAutoReconnect();update("Connected to Google Messages");scheduleCodeSweep();main.post(()->{if(!main.hasCallbacks(restNow))restIn(RestPlan.AFTER_MS);});
                    saveSession(token);main.post(this::flushOutbox);main.post(this::flushReadReceipts);main.post(this::flushMediaOutbox);main.postDelayed(this::confirmAllUnsure,5000);
                    // Photos that came while disconnected: once the catch-up has had time to bring their messages.
                    main.postDelayed(()->catchUpPhotos("connected"),20_000);
                    // Catch up on anything that came in while disconnected, right away.
                    main.post(()->requestSync(false));
                    network.execute(()->{if(generation.get()==token)try{chats(client,"",1);refreshConversationIcons();}catch(Exception e){update("Connected • tap Refresh to load conversations");}});
                }
                case "SAVE_SESSION" -> saveSession(token);
                case "SETTINGS" -> {JSONObject rcs=new JSONObject(payload);ChatSettings settings=new ChatSettings(this);int previous=settings.receiptAvailability();
                    settings.setPhoneRcs(rcs.optBoolean("rcsEnabled"));settings.setPhoneReceipts(rcs.optBoolean("sendReadReceipts"));
                    if(previous==0&&settings.receiptAvailability()==1)receipts.googleEnabled();main.post(this::flushReadReceipts);changed(kind);}
                // Google repeats unchanged chats (every reconnect sends them all): only a real change redraws.
                case "CONVERSATION" -> {if(applyChat(new JSONObject(payload)))changed(kind);}
                case "MESSAGE" -> {
                    JSONObject envelope=new JSONObject(payload),message=envelope.getJSONObject("message");
                    // After a rest Google replays what came meanwhile marked as old, but it's new to you.
                    if(envelope.optBoolean("old",true)&&RestPlan.cameWhileResting(PairedProtocol.time(message),justRestedFrom()))envelope.put("old",false);
                    // A copy that can't be saved (no IDs) mustn't clear the "Sending" bubble, or the text would vanish.
                    if(message.optString("messageID").isEmpty()||message.optString("conversationID").isEmpty()){Diagnostics.note("A message arrived without its IDs; not saved");return;}
                    boolean existed=store.message(message,0,true);touch(message);fullArrived(message);prefetchPhotos(message);if(!existed){musicArrived(message);recipeArrived(message);try{SharedQueue.arrived(this,message,store.chat(message.optString("conversationID")));}catch(Exception e){Diagnostics.note("Shared queue: a message couldn't be read: "+e.getClass().getSimpleName());}}
                    else try{JSONObject qc=store.chat(message.optString("conversationID"));SharedQueue.arrived(this,message,qc);SharedQueue.updated(this,message,qc);}catch(Exception e){Diagnostics.note("Shared queue: a message update couldn't be read: "+e.getClass().getSimpleName());}
                    if(attachmentOutbox.reconcile(message)){keepSentCopy(this,attachmentOutbox,message);attachmentOutbox.retireCompleted();changed("MEDIA_OUTBOX");main.post(this::flushMediaOutbox);}
                    long arrivedAt=System.currentTimeMillis();
                    if(PairedProtocol.outgoing(message)&&outbox.copyOfSent(message))autoResend.sentHere(message.optString("messageID"),arrivedAt);
                    if(outbox.arrived(message))changed("OUTBOX");
                    // Sent from here but the phone couldn't send it (no cell signal, usually): it goes again once, when the signal's back.
                    if(PairedProtocol.outgoing(message)&&PairedProtocol.failed(message)&&autoResend.failed(message,arrivedAt)){Diagnostics.note("The phone couldn't send a text; it'll go again when the signal's back");
                        main.post(()->{main.removeCallbacks(autoResendCheck);main.postDelayed(autoResendCheck,AutoResend.FALLBACK_MS+1000);});}
                    if(!PairedProtocol.outgoing(message) && typing.remove(message.optString("conversationID"))!=null){changed("TYPING");EdgePanel.typingChanged(this);}
                    // Answered on the phone: this chat's notification here is no longer needed.
                    if(PairedProtocol.outgoing(message)&&!envelope.optBoolean("old",true)){dismiss(message.optString("conversationID"));EdgeReminders.replied(this,message.optString("conversationID"));EdgePanel.refresh(this);}
                    // Reminders count from when a message reached this app, even if it was sent long before (phone offline, app restarted).
                    if(!existed&&!PairedProtocol.outgoing(message)){Nudges.arrived(this,message);restArrival(message);GoogleCopies.arrived(this,message);}
                    // Text commands (/findme, /urgent, /where, /remind, /help): done (and not notified as a message) when this sender may use them.
                    boolean findMe=!existed&&!PairedProtocol.outgoing(message)&&TextCommands.arrived(this,store,message,store.chat(message.optString("conversationID")));
                    if(!findMe&&PairedProtocol.notifyLive(envelope.optBoolean("old",true),existed,message)){autoCopy(message);notifyMessage(message);maybeAutoReply(message);}
                    if(!existed&&!PairedProtocol.outgoing(message))translateAhead(message);
                    changed(kind);
                }
                case "TYPING" -> {
                    JSONObject t=new JSONObject(payload);String conv=t.optString("conversationID");if(conv.isEmpty())return;
                    typingEvent(this,conv,t.optString("number"),t.optBoolean("typing"));
                    changed(kind);
                }
                case "AUTH_REQUIRED" -> {ready=false;stopAutoReconnect();getSharedPreferences("paired",MODE_PRIVATE).edit().putBoolean("enabled",false).apply();update("Google session expired. Sign in again.");}
                case "RELINK" -> {ready=false;stopAutoReconnect();getSharedPreferences("paired",MODE_PRIVATE).edit().putBoolean("enabled",false).apply();Diagnostics.note("Phone refused this pairing; needs pairing again");update("Your phone stopped accepting this pairing. Sign in again to pair.");}
                case "DISCONNECTED" -> {ready=false;update("Connection ended • reconnecting on its own");main.post(()->scheduleAutoReconnect("connection ended"));}
                // This phone can't reach Google (weak signal, a network change): a fresh connection is tried soon, and
                // again as soon as the network looks better (see the network watcher).
                case "TROUBLE" -> {ready=false;update("Weak connection • reconnecting on its own");main.post(()->scheduleAutoReconnect("weak connection"));}
                // Google Messages on the phone isn't answering: the connection keeps asking by itself, so a fresh one waits a little longer.
                case "RECONNECTING" -> {ready=false;update("Waiting for Google Messages on your phone • reconnecting on its own");main.post(()->scheduleAutoReconnect("waiting for Google Messages",2));}
                case "RECOVERED" -> {ready=true;stopAutoReconnect();update("Connected to Google Messages");scheduleCodeSweep();main.postDelayed(this::confirmAllUnsure,5000);main.post(()->retryWaiting("connection back"));main.post(this::flushReadReceipts);main.post(this::flushMediaOutbox);main.post(()->requestSync(false));}
                case "STALE" -> main.post(()->requestSync(true));
                case "INACTIVE" -> {inactive=true;stopAutoReconnect();update("Google Messages for web is open somewhere else. Open Message Center to switch back.");}
                default -> { }
            }
        }catch(Exception e){update("A Google update could not be saved. Refresh the conversation.");}
    }
    private void saveSession(int token) {
        if(!network.isShutdown())network.execute(()->{if(generation.get()==token && client!=null && ready)try{vault.save(client.exportSession());}catch(Exception e){update("Session could not be saved. Keep the app open and reconnect.");}});
    }
    private void touch(JSONObject message) throws Exception {
        String id=message.optString("conversationID");JSONObject chat=store.chat(id);
        if(chat==null) {chat=new JSONObject().put("conversationID",id).put("status","ACTIVE");
            if(!network.isShutdown())network.execute(()->{try{store.chat(new JSONObject(client.chat(id)));changed("CONVERSATION");}catch(Exception e){Diagnostics.note("A chat couldn't be refreshed: "+e.getClass().getSimpleName());}});}
        if(PairedProtocol.time(message)>=PairedProtocol.time(chat)) {
            chat.put("lastMessageTimestamp",String.valueOf(message.optLong("timestamp")));
            chat.put("latestMessage",new JSONObject().put("displayContent",Effects.INK.equals(PairedProtocol.effect(message))?"Sent with invisible ink":PairedProtocol.body(message)));
            store.chat(chat);
        }
    }
    private String chats(Client source,String cursor,int folder) throws Exception {
        /* app folder 3 = Google's spam & blocked folder (5) */JSONObject response=new JSONObject(source.chats(cursor,folder==3?5:folder));JSONArray chats=response.optJSONArray("conversations");
        if(chats!=null)for(int i=0;i<chats.length();i++)applyChat(chats.getJSONObject(i));
        String next=PairedProtocol.cursor(response),note="";
        if(!next.isEmpty() && next.equals(cursor)){next="";note="Google repeated a history cursor; stopped to prevent a loop.";}
        if(next.isEmpty())note=response.optString("cursorBytes","").isEmpty()?"End of the conversation pages Google supplied.":"Google returned an unsupported conversation cursor. Some older chats may be unavailable.";
        store.page("folder:"+folder,next,note);changed("CONVERSATION");return "";
    }
    /** Saves a chat from Google; once Google says it's read (on the phone or anywhere), this app's notification goes too. */
    /** Saves a chat from Google; true if anything about it changed. */
    private boolean applyChat(JSONObject c) {boolean changed=store.chat(c);if(changed)chatWrites.incrementAndGet();
        // Deleted on another device (or blocked there): it goes from here entirely, bubble and head too.
        int folder=PairedStore.folder(c.optString("status"));if(folder==0||folder==3){String id=c.optString("conversationID");main.post(()->chatGone(this,id));return changed;}
        if(!c.optBoolean("unread")){String id=c.optString("conversationID");ChatHeads.read(this,id);dismiss(id);}return changed;}
    /** Drops a chat's notification if this app posted one (bubbles stay). */
    private void dismiss(String id) {ChatHeads.read(this,id);synchronized(notified){if(notified.remove(id)==null)return;}clearNotification(this,id);}
    /** Called when the app is opened: catch up with Google now (at most every 20 seconds). */
    static void syncNow() {PairedService s=current;if(s==null)return;
        if(s.inactive&&s.ready){s.inactive=false;s.network.execute(()->{try{if(s.client!=null){s.client.reactivate();s.update("Connected to Google Messages");}}catch(Exception e){Diagnostics.note("Taking the connection back failed: "+e.getClass().getSimpleName());}});}
        s.requestSync(true);}
    private void requestSync(boolean throttled) {
        if(!ready||syncing||network.isShutdown())return;long now=System.currentTimeMillis();if(throttled&&now-lastSync<SYNC_MIN_GAP_MS)return;
        syncing=true;lastSync=now;int token=generation.get();
        network.execute(()->{boolean failed=false;laneSince=System.currentTimeMillis();
            try{if(generation.get()==token&&client!=null&&ready)sync(client);}catch(Exception e){failed=generation.get()==token;}finally{laneSince=0;}
            boolean broke=failed;main.post(()->{syncing=false;checkFailed(broke,token);scheduleSync();if(!broke)main.postDelayed(sleepAgain,10_000);});});
    }
    /**
     * The catch-up check doubles as a watchdog. After a network switch the connection can look
     * fine but be dead; asking Google then fails. One failure is checked again in 10 seconds;
     * two in a row reopen the connection (at most every 10 minutes, since if Google Messages on
     * the phone is offline, reopening can't help).
     */
    /** When the request now running on the loading line started (0: none). */
    private volatile long laneSince;
    private final Runnable stuckCheck=this::stuckCheck;
    /**
     * A request to Google that hasn't come back in 90 seconds is stuck (the connection died under
     * it). Everything else would wait behind it, so the line is replaced with a fresh one and the
     * connection reopened, which also ends the stuck request.
     */
    private void stuckCheck(){main.removeCallbacks(stuckCheck);main.postDelayed(stuckCheck,30_000);long since=laneSince;
        if(since==0||System.currentTimeMillis()-since<90_000||opening)return;
        Diagnostics.note("A request to Google was stuck for "+((System.currentTimeMillis()-since)/1000)+" s; starting over");
        ExecutorService old=network;network=CpuUse.one("bridge");laneSince=0;old.shutdownNow();syncing=false;
        ready=false;update("Reconnecting…");network.execute(()->open(null));scheduleAutoReconnect("a request was stuck");}
    private void checkFailed(boolean failed,int token){if(!failed){syncFailures=0;return;}if(generation.get()!=token||!ready)return;
        syncFailures++;Diagnostics.note("A check with Google failed ("+syncFailures+" in a row)");
        if(syncFailures<2){main.postDelayed(()->requestSync(false),10_000);return;}
        syncFailures=0;long now=System.currentTimeMillis();if(now-lastWatchdog<ReconnectPlan.WATCHDOG_GAP_MS)return;lastWatchdog=now;
        Diagnostics.note("The connection went quiet; reopening it");ready=false;update("Reconnecting…");network.execute(()->open(null));scheduleAutoReconnect("went quiet");}
    /**
     * Compares Google's newest chats with what arrived live. Google can stop pushing to a
     * paired session without an error; when that happened, the missed messages are fetched,
     * recent unread ones are notified, and the session is re-armed.
     */
    private void sync(Client source) throws Exception {
        // Only the newest few chats: a missed message always moves its chat to the top.
        JSONObject response=new JSONObject(source.latest(8));JSONArray chats=response.optJSONArray("conversations");if(chats==null)return;
        // Missed means Google's chat is newer than the newest message saved here. (Not the saved chat:
        // after a reconnect Google sends the chat list first, so that already matches.) Chats already
        // fetched up to that time aren't fetched again, in case the time moved for something that
        // isn't a message, like a reaction.
        List<String> missed=new ArrayList<>();Map<String,Long> times=new HashMap<>();boolean anyChanged=false;syncs.incrementAndGet();
        for(int i=0;i<chats.length();i++){JSONObject c=chats.getJSONObject(i);String id=c.optString("conversationID");long at=PairedProtocol.time(c);
            if(at>Math.max(store.newestTime(id),caughtUp.getOrDefault(id,0L))+1500){missed.add(id);times.put(id,at);}anyChanged|=applyChat(c);}
        if(!missed.isEmpty()){
            long recent=System.currentTimeMillis()-30*60_000;if(justRestedFrom()>0)recent=Math.min(recent,justRestedFrom());ChatSettings settings=new ChatSettings(this);
            // Five chats per check; any others are picked up by the next one.
            for(String id:missed.subList(0,Math.min(5,missed.size()))){JSONObject chat=store.chat(id);long version=store.snapshot();
                JSONArray ms=new JSONObject(source.messages(id,"")).optJSONArray("messages");if(ms==null)continue;caughtUp.put(id,times.get(id));
                int fresh=0;
                for(int j=0;j<ms.length();j++){JSONObject m=ms.getJSONObject(j);boolean existed=store.message(m,version,false);
                    if(!existed&&!PairedProtocol.outgoing(m,chat)){fresh++;Nudges.arrived(this,m);restArrival(m);translateAhead(m);recipeArrived(m);}
                    // Only the last half hour is notified, so a long outage doesn't bring a flood of old alerts.
                    boolean findMe=!existed&&!PairedProtocol.outgoing(m,chat)&&TextCommands.arrived(this,store,m,chat);
                    if(!findMe&&!existed&&!PairedProtocol.outgoing(m,chat)&&PairedProtocol.time(m)>recent&&chat!=null&&chat.optBoolean("unread")&&!quiet(id,m)){autoCopy(m);main.post(()->postConversation(id,m,false,false));}
                    // Older ones from the past week aren't alerted one by one, but they're counted for one note saying they came.
                    else if(!existed&&!PairedProtocol.outgoing(m,chat)&&PairedProtocol.time(m)>System.currentTimeMillis()-EdgePanelPlan.MISSED_DAYS_MS&&chat!=null&&chat.optBoolean("unread")&&!settings.muted(id)&&!settings.snoozed(id))lateArrivals.merge(id,1,Integer::sum);}
                if(fresh>0)Diagnostics.note("Caught up "+fresh+" missed message"+(fresh==1?"":"s")+" in a chat");}
            if(!lateArrivals.isEmpty())main.post(this::lateArrivalsNote);EdgePanel.refresh(this);
            try{source.reactivate();}catch(Exception e){Diagnostics.note("Taking the connection back after catching up failed: "+e.getClass().getSimpleName());}
            changed("MESSAGE");
        }
        // Nothing new: no redraw, widget refresh or reminder reschedule.
        if(anyChanged||!missed.isEmpty())changed("CONVERSATION");
    }
    // ---- Resting while the screen's off (RestPlan) ----
    /** The connection is closed on purpose until a new text, the screen, something to send or the hourly check. */
    private volatile boolean resting;
    /** When the latest rest began and ended (0: none since the connection service started). */
    private volatile long restedFrom,wokeAt;
    /** Start of the rest that ended in the last 15 minutes (its texts are still coming in), else 0. */
    private long justRestedFrom(){return restedFrom>0&&wokeAt>=restedFrom&&System.currentTimeMillis()-wokeAt<15*60_000L?restedFrom:0;}
    private String restBlocked="";private android.os.PowerManager.WakeLock awake;
    private final Runnable restNow=this::restIfQuiet;
    private boolean screenOn(){return getSystemService(android.os.PowerManager.class).isInteractive();}
    private void restIn(long wait){main.removeCallbacks(restNow);if(Rest.on(this)&&!resting&&!screenOn())main.postDelayed(restNow,wait);}
    private void restIfQuiet(){
        if(resting||screenOn()||!Rest.on(this))return;
        // Anything saved to send that isn't finished or waiting for you keeps the connection.
        long now=System.currentTimeMillis();
        boolean sending=flushing||flushingMedia||syncing||readingReceipt||outbox.next()!=null||outbox.nextRetryAt()>now||outbox.nextHeldAt()>0||attachmentOutbox.nextRetryAt()>now||autoResend.nextFallbackAt()>now||media.getActiveCount()>0;
        for(JSONObject o:outbox.all())if(!Outbox.FAILED.equals(o.optString("state"))&&!Outbox.UNSURE.equals(o.optString("state"))&&!Outbox.NOT_TRANSLATED.equals(o.optString("state")))sending=true;
        for(JSONObject j:attachmentOutbox.all())if(java.util.Arrays.asList(MediaOutbox.WAITING,MediaOutbox.PREPARING,MediaOutbox.UPLOADING,MediaOutbox.SUBMITTING).contains(j.optString("state"))||MediaOutbox.captionWaiting(j)&&MediaOutbox.captionDue(j)>now)sending=true;
        boolean busy=!SharedQueue.chat(this).isEmpty()||autoReplyUntil(this)>now;
        String why=RestPlan.blocked(true,NowPlaying.allowed(this),Rest.proven(this),false,ready&&!inactive,CarLink.connected(this),sending,busy);
        if(!why.isEmpty()){if(!why.equals(restBlocked))Diagnostics.note("Rest: not now ("+why+")");restBlocked=why;main.postDelayed(restNow,RestPlan.LATER_MS);return;}
        restBlocked="";resting=true;ready=false;restedFrom=now;rests.incrementAndGet();
        generation.incrementAndGet();stopAutoReconnect();main.removeCallbacks(syncTick);
        Client old=client;client=null;
        // On the same line that opens connections, so a wake-up right after always opens a new one last.
        if(old!=null)network.execute(()->{try{vault.save(old.exportSession());}catch(Exception e){Diagnostics.note("Rest: the session couldn't be saved: "+e.getClass().getSimpleName());}old.close();});
        Rest.checkLater(this);letSleep();update("Resting while the screen's off");}
    /** Main thread. Connects again, holding the phone awake only until it has caught up. */
    private void wake(String why){
        if(!resting)return;resting=false;wokeAt=System.currentTimeMillis();Rest.noCheck(this);
        Diagnostics.note("Rest: waking after "+(wokeAt-restedFrom)/60_000+" min ("+why+")");
        try{if(awake==null){awake=getSystemService(android.os.PowerManager.class).newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK,"MessageCenter:wake");awake.setReferenceCounted(false);}main.removeCallbacks(sleepAgain);awake.acquire(RestPlan.AWAKE_MS);}catch(RuntimeException ignored){}
        autoTries=0;autoWhy=why;main.removeCallbacks(autoReconnect);autoReconnectNow();
        restIn(why.equals("hourly check")?RestPlan.AFTER_CHECK_MS:RestPlan.AFTER_MS);}
    private final Runnable sleepAgain=this::letSleep;
    private void letSleep(){try{if(awake!=null&&awake.isHeld())awake.release();}catch(RuntimeException ignored){}}
    /** From any thread; does nothing unless resting. */
    static void wakeFromRest(String why){PairedService s=current;if(s==null)return;
        // At once when already there: an alarm or notification stops holding the phone awake as soon as it returns.
        if(Looper.myLooper()==Looper.getMainLooper())s.wake(why);else s.main.post(()->s.wake(why));}
    /** The setting changed. */
    static void restChanged(){PairedService s=current;if(s!=null)s.main.post(()->{if(!Rest.on(s))s.wake("turned off");s.restIn(RestPlan.AFTER_MS);});}
    /** A new incoming message: more may follow, so resting waits; and it shows whether notifications can be counted on. */
    private void restArrival(JSONObject m){
        long at=PairedProtocol.time(m);
        if(!PairedProtocol.status(m).equals("INCOMING_DISPLAYED")&&RestPlan.unannounced(at,restedFrom,wokeAt,Rest.lastSeen(this)))Rest.missed(this);
        if(Rest.on(this)&&System.currentTimeMillis()-at<RestPlan.CHECK_MS)main.post(()->restIn(RestPlan.AFTER_MS));}
    private void scheduleSync() {main.removeCallbacks(syncTick);if(!ready)return;
        boolean screenOn=getSystemService(android.os.PowerManager.class).isInteractive();
        long wait=!screenOn?SYNC_SCREEN_OFF_MS:visibleScreens>0?SYNC_VISIBLE_MS:SYNC_SCREEN_ON_MS;
        // Already overdue for the new rhythm (say, the app just opened): check now.
        main.postDelayed(syncTick,Math.max(0,Math.min(wait,lastSync+wait-System.currentTimeMillis())));}
    /** Pushes most often stall when the phone wakes or changes networks, so check right then. */
    private void watchWakeAndNetwork() {
        screenReceiver=new android.content.BroadcastReceiver(){@Override public void onReceive(Context c,Intent i){
            // A stricter lock screen choice: chat notifications are redrawn as the screen goes off, and in full once you unlock.
            boolean lockScreen=!NotificationPrivacy.SAME.equals(NotificationPrivacy.lockMode(c));
            if(lockScreen&&(Intent.ACTION_SCREEN_OFF.equals(i.getAction())||Intent.ACTION_USER_PRESENT.equals(i.getAction())))refreshChatNotifications(c);
            if(Intent.ACTION_SCREEN_OFF.equals(i.getAction()))BatteryWatch.screenOff(c);else if(Intent.ACTION_SCREEN_ON.equals(i.getAction()))BatteryWatch.screenOn(c);
            if(Intent.ACTION_SCREEN_OFF.equals(i.getAction())){scheduleSync();restIn(RestPlan.AFTER_MS);}else if(resting)wake("screen on");else if(ready)requestSync(true);else reconnectSoon("screen on");}};
        android.content.IntentFilter filter=new android.content.IntentFilter(Intent.ACTION_SCREEN_ON);filter.addAction(Intent.ACTION_USER_PRESENT);filter.addAction(Intent.ACTION_SCREEN_OFF);
        registerReceiver(screenReceiver,filter,Context.RECEIVER_NOT_EXPORTED);
        networkCallback=new android.net.ConnectivityManager.NetworkCallback(){
            // Give the connection a few seconds to come back on the new network before checking.
            // Down: reconnect as soon as the network's settled (2 s), rather than waiting out the next try.
            @Override public void onAvailable(android.net.Network n){main.postDelayed(()->{if(ready){requestSync(true);retryWaiting("network changed");}else reconnectSoon("network back");},ready?4000:2000);}
            // A network that starts working (weak signal getting through again, Wi-Fi signed in past its welcome page):
            // while not connected, try again right then rather than waiting out the next scheduled try.
            private android.net.Network lastNetwork;private boolean lastWorking;
            @Override public void onCapabilitiesChanged(android.net.Network n,android.net.NetworkCapabilities caps){
                boolean working=caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED);boolean better=working&&(!n.equals(lastNetwork)||!lastWorking);
                lastNetwork=n;lastWorking=working;if(better)main.postDelayed(()->{if(!ready)reconnectSoon("network working again");else retryWaiting("network working again");},1500);}};
        // Mobile data starting to work again is the best sign this phone has cell signal back (texts need it).
        cellCallback=new android.net.ConnectivityManager.NetworkCallback(){private boolean seen,working;
            @Override public void onCapabilitiesChanged(android.net.Network n,android.net.NetworkCapabilities caps){boolean now=caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED);
                if(seen&&now&&!working){cellBackAt=System.currentTimeMillis();main.postDelayed(()->runAutoResend("cell signal back"),3000);}seen=true;working=now;}
            @Override public void onLost(android.net.Network n){working=false;seen=true;}};
        try{getSystemService(android.net.ConnectivityManager.class).registerNetworkCallback(new android.net.NetworkRequest.Builder().addTransportType(android.net.NetworkCapabilities.TRANSPORT_CELLULAR)
            .addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET).build(),cellCallback);}catch(Exception e){cellCallback=null;}
        try{getSystemService(android.net.ConnectivityManager.class).registerDefaultNetworkCallback(networkCallback);}catch(Exception e){networkCallback=null;}
    }
    static void loadChats(String cursor,int folder,Result done) {
        execute(c->current.chats(c,cursor,folder),done);
    }
    static void loadMessages(String id,String cursor,Result done) {
        execute(c->{PairedService s=current;long version=s.store.snapshot();JSONObject response=new JSONObject(c.messages(id,cursor));
            JSONArray messages=response.optJSONArray("messages");if(messages!=null)for(int i=0;i<messages.length();i++){JSONObject m=messages.getJSONObject(i);s.store.message(m,version,false);s.recipeArrived(m);JSONObject saved=s.store.message(m.optString("messageID"));if(saved!=null){if(s.attachmentOutbox.reconcile(saved))keepSentCopy(s,s.attachmentOutbox,saved);s.outbox.arrived(saved);}s.store.page("source-page:"+m.optString("messageID"),cursor,"known");}s.attachmentOutbox.retireCompleted();s.main.post(s::flushMediaOutbox);
            String next=PairedProtocol.cursor(response),note="";
            if(!next.isEmpty() && next.equals(cursor)){next="";note="Google repeated a history cursor; stopped to prevent a loop.";}
            if(next.isEmpty() && note.isEmpty())note=response.optString("someBytes","").isEmpty()?"End of the history pages Google supplied. This does not prove the full phone archive was shared.":"Google returned a history format this version cannot page. More messages may exist in Google Messages.";
            // Refreshing the newest page must not rewind an existing older-page cursor.
            if(!cursor.isEmpty() || s.store.page("messages:"+id,true).isEmpty() && s.store.page("messages:"+id,false).isEmpty())s.store.page("messages:"+id,next,note);
            try{s.store.chat(new JSONObject(c.chat(id)));}catch(Exception e){Diagnostics.note("A chat's details couldn't be refreshed: "+e.getClass().getSimpleName());}s.changed("MESSAGE");return "";
        },done);
    }
    /** Refresh the provider page containing a reply, without rewinding the user's older-history cursor. */
    static void refreshReply(String chat,String message,Result done){execute(c->{PairedService s=current;
        boolean known="known".equals(s.store.page("source-page:"+message,true));String cursor=known?s.store.page("source-page:"+message,false):"";
        java.util.Set<String> visited=new java.util.HashSet<>();
        for(int page=0;page<(known?1:8);page++){if(!visited.add(cursor))break;long version=s.store.snapshot();JSONObject response=new JSONObject(c.messages(chat,cursor));
            JSONArray messages=response.optJSONArray("messages");boolean found=false;
            if(messages!=null)for(int i=0;i<messages.length();i++){JSONObject m=messages.getJSONObject(i);s.store.message(m,version,false);s.store.page("source-page:"+m.optString("messageID"),cursor,"known");if(message.equals(m.optString("messageID")))found=true;}
            if(found){s.changed("MESSAGE");return "";}String next=PairedProtocol.cursor(response);if(next.isEmpty()||next.equals(cursor))break;cursor=next;
        }
        s.changed("MESSAGE");return "";
    },done);}
    /** Downloads contact photos for these participant IDs into the private photo cache. */
    /**
     * Asks the phone to send the full copy of an attachment that arrived without one. The phone
     * answers at once but sends the photo later, as an update to the message. If it hasn't come
     * after a few minutes, the next look at the chat asks again (the phone may have been asleep).
     */
    private static final Map<String,Long> fullAskedAt=new ConcurrentHashMap<>();
    private static final Map<String,Long> fullFailedAt=new ConcurrentHashMap<>();private static final Map<String,String> fullFailure=new ConcurrentHashMap<>();
    static final long ASK_AGAIN_MS=180_000;
    /**
     * Asks the phone answered without ever sending the attachment, saved so it survives restarts. After this
     * many it's taken as not on the phone: one more than a whole round of asking by itself (reaskLater).
     */
    static final int MISSING_AFTER=PhotoPrefetch.REASK_MS.length+2;
    private static SharedPreferences askedPrefs(Context c){return c.getSharedPreferences("phone_media",MODE_PRIVATE);}
    /** The phone was asked for this attachment MISSING_AFTER times and never sent it: it most likely doesn't have it any more. */
    static boolean missingOnPhone(Context c,JSONObject media){return askedPrefs(c).getInt(media.optString("_message")+":"+media.optString("_part"),0)>=MISSING_AFTER;}
    /** When the phone was last asked for this attachment, or 0. */
    static long askedAt(JSONObject media){Long t=fullAskedAt.get(media.optString("_message")+":"+media.optString("_part"));return t==null?0:t;}
    static void requestFullMedia(JSONObject media,boolean again,Result done) {
        String message=media.optString("_message"),part=media.optString("_part");
        if(message.isEmpty()||part.isEmpty()){done.done("","This attachment can't be requested from your phone.");return;}
        String key=message+":"+part;long now=System.currentTimeMillis();Long failed=fullFailedAt.get(key),asked=fullAskedAt.get(key);
        // After a failure, wait a couple of minutes before asking again on its own (Retry asks right away).
        if(!again&&failed!=null&&now-failed<120_000){done.done("",fullFailure.getOrDefault(key,"Your phone didn't send it."));return;}
        // Asked a moment ago: the phone may still be sending it.
        if(!again&&asked!=null&&now-asked<ASK_AGAIN_MS){done.done("","");return;}
        // Its own queue: the phone can take a while to answer, and that must not hold up sending or downloads.
        PairedService s=current;if(s==null||!s.ready||s.client==null){done.done("","Connect to Google Messages first.");return;}
        fullAskedAt.put(key,now);
        s.phoneRequests.execute(()->{String err="";try{s.client.requestFullMedia(message,part);}catch(Exception e){err=e.getMessage()==null?"Your phone didn't respond.":e.getMessage();}
            String fe=err;if(!fe.isEmpty()){fullAskedAt.remove(key);fullFailedAt.put(key,System.currentTimeMillis());fullFailure.put(key,fe);}
            else{fullFailedAt.remove(key);SharedPreferences asks=askedPrefs(s);asks.edit().putInt(key,asks.getInt(key,0)+1).apply();
                // However it was asked (arriving, opening the chat, a tap), it's asked again by itself until it comes.
                if(reasking.putIfAbsent(key,0)==null)s.main.post(()->s.reaskLater(media,key,0));}
            Diagnostics.note(fe.isEmpty()?"Asked phone for attachment "+shortId(key)+(asked!=null?" (again)":""):"Phone refused attachment "+shortId(key)+": "+fe);
            s.main.post(()->done.done("",fe));});
    }
    /** Photos the phone is being asked for again by itself (reaskLater), by attachment. */
    private static final Map<String,Integer> reasking=new ConcurrentHashMap<>();
    /** The phone will be asked for this attachment again by itself: a tile keeps saying it's on the way. */
    static boolean stillAsking(JSONObject media){return reasking.containsKey(media.optString("_message")+":"+media.optString("_part"));}
    /** Main thread. The next ask (PhotoPrefetch.REASK_MS) unless the attachment has come, or the round is over. */
    private void reaskLater(JSONObject media,String key,int reasks){
        long wait=PhotoPrefetch.reaskAfter(reasks);
        if(wait<0){reasking.remove(key);Diagnostics.note("Phone never sent attachment "+shortId(key)+" after "+(reasks+1)+" asks; left for a tap");return;}
        main.postDelayed(()->{
            if(current!=this){reasking.remove(key);return;}
            if(attachmentHere(media)){reasking.remove(key);if(reasks>0)Diagnostics.note("Attachment "+shortId(key)+" came after "+(reasks+1)+" asks");return;}
            if(missingOnPhone(this,media)){reasking.remove(key);return;}
            reasking.put(key,reasks+1);
            // A dropped connection just makes this ask fail; the next one is still on its way.
            requestFullMedia(media,true,(v,e)->{});
            reaskLater(media,key,reasks+1);},wait);}
    /** The full attachment has come: downloaded, or its message now has the download details. */
    private boolean attachmentHere(JSONObject media){
        if(MediaCache.file(this,media,false).isFile())return true;if(store==null)return false;
        JSONObject m=store.message(media.optString("_message"));if(m==null)return false;
        for(JSONObject a:PairedProtocol.media(m))if(a.optString("_part").equals(media.optString("_part"))&&MediaCache.hasFull(a))return true;
        return false;}
    /**
     * Photos start downloading the moment they arrive, so they're ready when you open the chat rather than
     * starting then. One that came without download details (common on linked devices) is asked of the
     * phone right away; when its copy arrives (the message updates), this runs again and downloads it.
     */
    private void prefetchPhotos(JSONObject message){
        boolean full=getSharedPreferences("paired",MODE_PRIVATE).getBoolean("full_photos",true);long now=System.currentTimeMillis();boolean saver=dataSaverOn();
        String messageId=message.optString("messageID");
        for(JSONObject media:PairedProtocol.media(message)){
            if(!PhotoPrefetch.wanted(message,media,now,full,saver)||MediaCache.file(this,media,false).isFile())continue;
            String key=media.optString("_message",messageId)+":"+media.optString("_part");
            if(MediaCache.hasFull(media)){Diagnostics.note("Fetching an arriving photo");
                // A download that fails (the signal dropped, the phone dozed) is tried again, rather than left for a tap.
                long sent=message.optLong("timestamp")/1000;
                MediaCache.fetch(this,media,false,true,(file,error)->{if(file!=null){photoTries.remove(key);
                        long since=System.currentTimeMillis()-sent;if(sent>0&&since>=0&&since<6L*60*60*1000)Diagnostics.note("Arriving photo ready "+MediaCache.seconds(since)+" after it was sent");}
                    else photoAgain(messageId,key,0,"didn't download");});}
            // The phone is asked for it, and again by itself until it comes (reaskLater).
            else if(ready&&!missingOnPhone(this,media))requestFullMedia(media,false,(v,e)->{});}}
    /** Tries for arriving photos that haven't downloaded yet, by attachment. */
    private final java.util.Map<String,Integer> photoTries=new java.util.concurrent.ConcurrentHashMap<>();
    /** Another try at a message's photos, after a wait (30 s, 2 min, 10 min; then it's left for a tap). */
    /** Arriving photos with another try already on its way (a message updates often, and each update mustn't use up a try). */
    private final java.util.Set<String> photoWaiting=java.util.concurrent.ConcurrentHashMap.newKeySet();
    private void photoAgain(String messageId,String key,long atLeastMs,String why){
        if(!photoWaiting.add(key))return;
        int tries=photoTries.getOrDefault(key,0);long wait=PhotoPrefetch.retryAfter(tries,atLeastMs);
        if(wait<0){photoWaiting.remove(key);photoTries.remove(key);Diagnostics.note("Arriving photo "+why+"; left for a tap after "+tries+" tries");return;}
        photoTries.put(key,tries+1);Diagnostics.note("Arriving photo "+why+"; trying again in "+wait/1000+"s");
        main.postDelayed(()->{photoWaiting.remove(key);if(store==null)return;JSONObject m=store.message(messageId);if(m!=null)prefetchPhotos(m);},wait);}
    private long photosCaughtUpAt;
    /**
     * Photos from the last few days that haven't downloaded (they came while the connection was
     * down, or every try failed): fetched now, when the connection or the network comes back.
     */
    private void catchUpPhotos(String why){if(!ready||store==null)return;long now=System.currentTimeMillis();if(now-photosCaughtUpAt<60_000)return;photosCaughtUpAt=now;
        boolean full=getSharedPreferences("paired",MODE_PRIVATE).getBoolean("full_photos",true),saver=dataSaverOn();if(!full||saver)return;
        java.util.List<JSONObject> recent;try{recent=store.recent(400,now-PhotoPrefetch.RECENT_MS);}catch(Exception e){return;}
        int count=0;
        for(JSONObject m:recent){boolean missing=false;
            for(JSONObject media:PairedProtocol.media(m))if(PhotoPrefetch.wanted(m,media,now,true,false)&&!MediaCache.file(this,media,false).isFile()&&!missingOnPhone(this,media))missing=true;
            if(!missing)continue;if(count++>=30)break;
            for(JSONObject media:PairedProtocol.media(m))photoTries.remove(media.optString("_message",m.optString("messageID"))+":"+media.optString("_part"));
            prefetchPhotos(m);}
        if(count>0)Diagnostics.note("Catching up on "+count+" photo message(s) that hadn't downloaded ("+why+")");}
    /** A song (or podcast) link just arrived from someone you know: find it in your app now, so it's ready when you open the chat. */
    /** A recipe someone sent (new, or found in history as it loads) goes in the recipe box. */
    private void recipeArrived(JSONObject message){try{RecipeBox.arrived(this,message);}catch(Exception e){Diagnostics.note("Recipe box: a message couldn't be read: "+e.getClass().getSimpleName());}}
    private void musicArrived(JSONObject message){
        if(PairedProtocol.outgoing(message))return;
        JSONObject chat=store.chat(message.optString("conversationID"));
        // The service of a song they send is the one they use: songs you send them can go as that.
        if(chat!=null&&PairedProtocol.other(chat)!=null)try{MusicApps.learn(new ChatSettings(this),message.optString("conversationID"),PairedProtocol.text(message));}catch(Exception ignored){}
        if(System.currentTimeMillis()-message.optLong("timestamp")/1000>2L*24*60*60*1000)return;
        if(chat==null||!PairedProtocol.allKnown(chat))return;
        try{MusicApps.arrived(this,PairedProtocol.text(message));}catch(Exception ignored){}
        // A song from someone whose songs go to a YouTube playlist.
        try{YouTubePlaylists.arrived(this,chat,message);}catch(Exception ignored){}}
    /** Android's Data Saver is on and this connection is metered: don't download what wasn't asked for. */
    private boolean dataSaverOn(){try{android.net.ConnectivityManager cm=getSystemService(android.net.ConnectivityManager.class);
        return cm.isActiveNetworkMetered()&&cm.getRestrictBackgroundStatus()==android.net.ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED;}catch(Exception e){return false;}}
    /** Notes in the problem report when an attachment the phone was asked for shows up (IDs only, never content). */
    private void fullArrived(JSONObject message){
        for(JSONObject media:PairedProtocol.media(message)){if(!MediaCache.hasFull(media))continue;String key=media.optString("_message")+":"+media.optString("_part");
            if(askedPrefs(this).contains(key))askedPrefs(this).edit().remove(key).apply();
            Long asked=fullAskedAt.remove(key);if(asked!=null)Diagnostics.note("Phone sent attachment "+shortId(key)+" after "+Math.max(0,(System.currentTimeMillis()-asked)/1000)+"s");}
    }
    private static String shortId(String key){String digits=key.replaceAll("[^A-Za-z0-9:]","");return digits.length()>14?"…"+digits.substring(digits.length()-14):digits;}
    static void loadPhotos(java.util.List<String> ids,Result done) {
        execute(c->{JSONObject photos=new JSONObject(c.thumbnails(String.join(",",ids)));
            for(java.util.Iterator<String> keys=photos.keys();keys.hasNext();){String id=keys.next();
                try{Avatars.save(current,id,android.util.Base64.decode(photos.getString(id),android.util.Base64.DEFAULT));}catch(Exception ignored){}}
            return "";},done);
    }
    /** Marks the conversation read on the phone up to this message; Google Messages then sends RCS read receipts if its own setting allows. */
    static void markRead(String conversationID,String messageID,Result done) {
        execute(c->{c.markRead(conversationID,messageID);return "";},done);
    }
    /** Persist the exact message viewed even when disconnected. Read requests are idempotent. */
    static void viewedForReceipts(Context context,JSONObject chat,JSONObject message,boolean force){
        if(chat==null||message==null||!new ChatSettings(context).receipts(chat.optString("conversationID")))return;
        Context app=context.getApplicationContext();
        ReadReceiptQueue queue=new ReadReceiptQueue(app);
        JSONObject previous=queue.get(chat.optString("conversationID"));
        if(previous!=null && previous.optBoolean("withheld")
                && message.optString("messageID").equals(previous.optString("messageID")))return;
        QuietPlaces.checkReceipts(app,verdict->{
            if(!new ChatSettings(app).receipts(chat.optString("conversationID")))return;
            boolean allowed="send".equals(verdict);
            boolean changed=queue.viewed(chat,message,force,!allowed,allowed?"":verdict);
            // Skipped only because where you are can't be known: say so once (the rule otherwise stops receipts silently, everywhere).
            if(changed&&"unknown".equals(verdict)&&!warnedReceiptsBlind){warnedReceiptsBlind=true;
                android.widget.Toast.makeText(app,"Read receipt skipped: Message Center can't confirm you're away from your saved places. Turn on location, or change Settings › Pause read receipts here.",android.widget.Toast.LENGTH_LONG).show();}
            PairedService s=current;
            if(s!=null){if(changed)s.changed("READ_RECEIPT");if(allowed){s.receiptHold=0;s.main.post(s::flushReadReceipts);}}
        });
    }
    private static volatile boolean warnedReceiptsBlind;
    /** Receipt places changed: try held receipts again now rather than at the end of the current wait. */
    static void receiptRulesChanged(){PairedService s=current;if(s==null)return;s.main.post(()->{s.receiptHold=0;s.flushReadReceipts();});}
    /** How long receipts are being held at a saved place (ReadReceiptQueue.nextHold): grows while you stay, so it isn't a location fix every 30 seconds. */
    private long receiptHold;
    static void refreshReceiptSettings(){PairedService s=current;if(s==null||!s.ready)return;
        s.readRequests.execute(()->{try{if(s.client!=null)s.client.reactivate();}catch(Exception e){Diagnostics.note("Refreshing read-receipt settings failed: "+e.getClass().getSimpleName());}s.main.post(s::flushReadReceipts);});}
    private void flushReadReceipts(){
        main.removeCallbacks(receiptRetry);if(readingReceipt||!ready||client==null||readRequests.isShutdown())return;
        ChatSettings settings=new ChatSettings(this);int google=settings.receiptAvailability();
        java.util.function.Predicate<String> enabled=id->settings.receipts(id)&&store.chat(id)!=null;
        JSONObject next=receipts.next(System.currentTimeMillis(),google,enabled);
        if(next==null){long delay=receipts.retryDelay(System.currentTimeMillis(),google,enabled);if(delay>=0)main.postDelayed(receiptRetry,Math.max(500,delay));return;}
        readingReceipt=true;
        QuietPlaces.checkReceipts(this,verdict->{
            readingReceipt=false;
            if(!ready||client==null||readRequests.isShutdown())return;
            if(!"send".equals(verdict)){receiptHold=ReadReceiptQueue.nextHold(receiptHold);main.removeCallbacks(receiptRetry);main.postDelayed(receiptRetry,receiptHold);return;}
            receiptHold=0;
            JSONObject due=receipts.next(System.currentTimeMillis(),settings.receiptAvailability(),enabled);
            if(due==null){main.post(receiptRetry);return;}
            submitReadReceipt(due);
        });
    }
    private void submitReadReceipt(JSONObject next){
        String chat=next.optString("chat"),message=next.optString("messageID");long revision=next.optLong("revision");int token=generation.get();Client source=client;readingReceipt=true;
        readRequests.execute(()->{String error="";try{source.markRead(chat,message);}catch(Exception e){error="Could not deliver the read request to Google Messages.";}
            String failure=error;main.post(()->{readingReceipt=false;if(generation.get()!=token){main.post(receiptRetry);return;}
                if(failure.isEmpty())receipts.accepted(chat,message,revision,System.currentTimeMillis());else receipts.failed(chat,message,revision,failure,System.currentTimeMillis());
                changed("READ_RECEIPT");main.post(receiptRetry);});});
    }
    /** Someone started (or stopped) typing in a chat; an empty number with typing off: everyone stopped. The side panel's handle follows. */
    static void typingEvent(Context context,String conv,String number,boolean on){
        Map<String,Long> people=typing.computeIfAbsent(conv,k->new ConcurrentHashMap<>());
        if(on)people.put(number,System.currentTimeMillis()+TYPING_TIMEOUT_MS);else if(number.isEmpty())people.clear();else people.remove(number);
        EdgePanel.typingChanged(context);
    }
    /** Chats where someone is typing now. */
    static List<String> typingChats(){List<String> out=new ArrayList<>();for(String id:typing.keySet())if(!typing(id).isEmpty())out.add(id);return out;}
    /** Phone numbers currently typing in this conversation; expired entries are dropped. */
    static List<String> typing(String conversationID) {
        List<String> out=new ArrayList<>();Map<String,Long> people=typing.get(conversationID);if(people==null)return out;long now=System.currentTimeMillis();
        for(Map.Entry<String,Long> e:people.entrySet()){if(e.getValue()<now)people.remove(e.getKey());else out.add(e.getKey());}
        return out;
    }
    static void sendTyping(String chatJSON) {PairedService s=current;if(s==null||!s.ready)return;execute(c->{c.setTyping(chatJSON);return "";},(v,e)->{});}
    /** Opening a chat clears its notification and the messages collected in it. */
    /** The running service's database, so background checks don't open a second copy. */
    static PairedStore sharedStore(){PairedService s=current;return s==null?null:s.store;}
    /**
     * A chat that's gone (deleted, here or on another device, or blocked): its notification and
     * bubble, chat head and floating window go, its bubble isn't put back later, and its conversation
     * shortcut is removed (so Android doesn't offer it to share to, or bubble it again).
     */
    static void chatGone(Context context,String id) {
        if(id==null||id.isEmpty())return;
        ChatBubbles.forget(context,id);ChatHeads.remove(context,id);FloatingChatActivity.closeChat(id);
        PairedService s=current;if(s!=null)synchronized(s.notified){s.notified.remove(id);}
        context.getSystemService(NotificationManager.class).cancel("chat:"+id,1);Nudges.cancel(context,id);
        try{ShortcutManager sm=context.getSystemService(ShortcutManager.class);java.util.List<String> ids=java.util.Collections.singletonList("chat-"+id);
            sm.removeLongLivedShortcuts(ids);sm.removeDynamicShortcuts(ids);}catch(Exception ignored){}
    }
    static void clearNotification(Context context,String id) {
        ChatHeads.read(context,id);EdgePanel.refresh(context);PairedService s=current;if(s!=null)synchronized(s.notified){s.notified.remove(id);}
        NotificationManager nm=context.getSystemService(NotificationManager.class);Nudges.cancel(context,id);
        // Cancelling a bubbled chat's notification would also close its bubble; quiet it instead (no dot, out of the shade).
        for(StatusBarNotification n:nm.getActiveNotifications())if(("chat:"+id).equals(n.getTag())&&(n.getNotification().flags&Notification.FLAG_BUBBLE)!=0){
            // Its chat is open: the bubble stays put away (quieting it would post it again and bring it back).
            if(id.equals(ChatBubbles.onScreen()))ChatBubbles.putAway(context,n,id);else if(!ChatBubbles.away(id))quietBubble(context,nm,n);return;}
        nm.cancel("chat:"+id,1);
    }
    /** Re-posts a bubble's notification as "seen": the bubble stays, its red dot goes, and it leaves the notification shade. */
    private static void quietBubble(Context context,NotificationManager nm,StatusBarNotification sbn){
        try{Notification old=sbn.getNotification();Notification.BubbleMetadata meta=old.getBubbleMetadata();if(meta==null||meta.isNotificationSuppressed())return;
            Notification.BubbleMetadata.Builder b=meta.getShortcutId()!=null?new Notification.BubbleMetadata.Builder(meta.getShortcutId()):new Notification.BubbleMetadata.Builder(meta.getIntent(),meta.getIcon());
            if(meta.getDesiredHeight()>0)b.setDesiredHeight(meta.getDesiredHeight());if(meta.getDeleteIntent()!=null)b.setDeleteIntent(meta.getDeleteIntent());
            b.setAutoExpandBubble(false).setSuppressNotification(true);
            nm.notify(sbn.getTag(),sbn.getId(),Notification.Builder.recoverBuilder(context,old).setBubbleMetadata(b.build()).setOnlyAlertOnce(true).build());
        }catch(Exception ignored){}
    }
    /**
     * Floats this conversation as a bubble. Returns "" on success, or what to tell the
     * person when Android's bubble settings are off (and opens those settings).
     */
    static String showBubble(Context context,String id) {
        NotificationManager nm=context.getSystemService(NotificationManager.class);
        if(ChatHeads.off(context))return "Floating chats are off. Turn them on in Settings → Notifications → Floating chats, or use the side panel.";
        if(ChatHeads.on(context)){
            if(!ChatHeads.allowed(context)){try{context.startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+context.getPackageName())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));}catch(Exception ignored){}
                return "Allow Message Center to display over other apps, then try again.";}
            if(!NotificationPrivacy.showName(context,id))return "Floating chats show the chat's name and photo, so they're off while this chat's notifications show nothing. Change it in this chat's Details, or in Settings → Notifications.";
            ChatHeads.add(context,id,true,false);return "";}
        if(context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return "Allow Message Center notifications first; bubbles are a kind of notification.";
        if(!nm.areBubblesEnabled()||nm.getBubblePreference()==NotificationManager.BUBBLE_PREFERENCE_NONE){
            try{context.startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_BUBBLE_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,context.getPackageName()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));}catch(Exception ignored){}
            return "Turn on bubbles for Message Center (and in your phone's notification settings), then try again.";}
        PairedService s=current;if(s==null)return "Connect to Google Messages first, then try again.";
        if(!NotificationPrivacy.showName(context,id))return "Bubbles show the chat's name and photo, so they're off while this chat's notifications show nothing. Change it in this chat's Details, or in Settings → Notifications.";
        s.postConversation(id,null,true,true);return "";
    }
    /**
     * Puts back a chat's bubble that was taken down while the chat was open, when the app was
     * closed in between (so the original notification is gone). False if the connection isn't running yet.
     */
    /**
     * A photo or video you sent shows from the copy already on this phone: it's linked into the
     * media folder under Google's copy before the queued one is cleared. It used to be downloaded
     * back from Google, which made sent photos slow to appear.
     */
    static void keepSentCopy(Context context,MediaOutbox outbox,JSONObject message){List<JSONObject> media=PairedProtocol.media(message);if(media.isEmpty())return;
        java.io.File from=outbox.sentFile(message);if(from==null)return;
        for(JSONObject m:media){if(!MediaCache.hasFull(m))continue;java.io.File to=MediaCache.file(context,m,false);if(to.isFile())return;
            java.io.File temp=new java.io.File(to.getPath()+".sent");temp.delete();
            try{try{android.system.Os.link(from.getPath(),temp.getPath());}catch(Exception e){java.nio.file.Files.copy(from.toPath(),temp.toPath());}
                if(!temp.renameTo(to))temp.delete();}
            catch(Exception e){temp.delete();Diagnostics.note("Couldn't keep the sent attachment: "+e.getClass().getSimpleName());}
            return;}}
    /**
     * Switching how chats float: chats floating as Android's bubbles become chat heads (their
     * notification stays, without the bubble); switching back closes the heads.
     */
    static void floatingStyleChanged(Context context){
        NotificationManager nm=context.getSystemService(NotificationManager.class);
        if(ChatHeads.off(context)){
            // Off: no heads, and chats floating as Android's bubbles go back to plain notifications.
            ChatHeads.clear(context);
            for(StatusBarNotification n:nm.getActiveNotifications()){String tag=n.getTag();if(tag==null||!tag.startsWith("chat:")||(n.getNotification().flags&Notification.FLAG_BUBBLE)==0)continue;
                Notification.BubbleMetadata meta=n.getNotification().getBubbleMetadata();
                try{if(meta!=null&&meta.isNotificationSuppressed())nm.cancel(tag,n.getId());else nm.notify(tag,n.getId(),Notification.Builder.recoverBuilder(context,n.getNotification()).setBubbleMetadata(null).setOnlyAlertOnce(true).build());}catch(Exception ignored){}}
            return;}
        if(!ChatHeads.on(context)){ChatHeads.clear(context);return;}
        for(StatusBarNotification n:nm.getActiveNotifications()){String tag=n.getTag();if(tag==null||!tag.startsWith("chat:")||(n.getNotification().flags&Notification.FLAG_BUBBLE)==0)continue;
            String id=tag.substring(5);ChatHeads.add(context,id,false,false);Notification.BubbleMetadata meta=n.getNotification().getBubbleMetadata();
            try{if(meta!=null&&meta.isNotificationSuppressed())nm.cancel(tag,n.getId());else nm.notify(tag,n.getId(),Notification.Builder.recoverBuilder(context,n.getNotification()).setBubbleMetadata(null).setOnlyAlertOnce(true).build());}catch(Exception ignored){}}
        ChatHeads.refresh(context);
    }
    static boolean restoreBubble(String id) {
        PairedService s=current;if(s==null||s.store==null)return false;if(ChatHeads.on(s)||ChatHeads.off(s))return true;
        if(s.store.chat(id)!=null&&NotificationPrivacy.showName(s,id))s.postConversation(id,null,true,false,true);
        return true;
    }
    /**
     * Each chat gets its own PendingIntent (the chat ID is in the intent data, so
     * Android never merges two chats' intents), and it opens that conversation.
     */
    private PendingIntent openIntent(String id) {
        Intent intent=new Intent(this,PairedActivity.class).setAction(PairedActivity.OPEN_CHAT).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_CLEAR_TOP);
        if(!id.isEmpty())intent.setData(chatUri(id)).putExtra("chat",id);
        return PendingIntent.getActivity(this,id.isEmpty()?0:1,intent,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
    }
    /** The notification Android requires while connected: the same quiet text always, with Hide to turn it off. */
    private Notification connectionNotification() {
        PendingIntent hide=PendingIntent.getActivity(this,0x41de,channelSettings(this,RUNNING),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this,RUNNING).setSmallIcon(R.drawable.ic_notification).setContentTitle("Message Center is running")
            .setContentText("Keeps your messages coming. Tap Hide to turn off this notification.").setContentIntent(openIntent("")).setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false)
            .setCategory(Notification.CATEGORY_SERVICE).addAction(new Notification.Action.Builder(null,"Hide",hide).build()).build();
    }
    /** Android's settings page for one of this app's notification channels. */
    static Intent channelSettings(Context context,String channel){return new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,context.getPackageName()).putExtra(Settings.EXTRA_CHANNEL_ID,channel).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);}
    private long problemSince;
    private final Runnable problemCheck=()->showProblem(false);
    /** Connected: clear any alert. Not connected: alert at once if you need to act, otherwise only if it lasts. */
    private void checkProblem(){
        String now=status==null?"":status;
        if(resting){problemSince=0;main.removeCallbacks(problemCheck);return;}
        if(ready&&!inactive){problemSince=0;main.removeCallbacks(problemCheck);getSystemService(NotificationManager.class).cancel(PROBLEM_ID);return;}
        // Signing in and pairing are things you're doing right now; nothing to warn about.
        if(now.startsWith("Sign in")||now.startsWith("Approve")||now.startsWith("Starting device pairing")||now.startsWith("Paired.")){main.removeCallbacks(problemCheck);problemSince=0;return;}
        boolean act=inactive||now.startsWith("Google session expired")||now.startsWith("Could not open")||now.startsWith("Session could not");
        if(act){showProblem(true);return;}
        if(problemSince==0){problemSince=System.currentTimeMillis();main.removeCallbacks(problemCheck);main.postDelayed(problemCheck,PROBLEM_GRACE_MS);}
        else if(isProblemShowing())showProblem(true); // keep its text current
    }
    private boolean isProblemShowing(){for(StatusBarNotification n:getSystemService(NotificationManager.class).getActiveNotifications())if(n.getId()==PROBLEM_ID)return true;return false;}
    private void showProblem(boolean now){
        if(ready&&!inactive)return;
        if(checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return;
        String text=status==null||status.isEmpty()?"Trying to reconnect…":status;
        getSystemService(NotificationManager.class).notify(PROBLEM_ID,new Notification.Builder(this,PROBLEMS).setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(inactive?"Message Center is paused":"Message Center is disconnected").setContentText(text).setStyle(new Notification.BigTextStyle().bigText(text))
            .setContentIntent(openIntent("")).setOnlyAlertOnce(true).setCategory(Notification.CATEGORY_STATUS).build());
    }
    /** Message IDs whose code was copied automatically, so each code is copied once. */
    private final java.util.Set<String> autoCopied=java.util.Collections.newSetFromMap(new ConcurrentHashMap<>());private volatile String copiedCode="";
    static boolean autoCopyCodes(Context context){return context.getSharedPreferences("paired",MODE_PRIVATE).getBoolean("auto_copy_codes",true);}
    static boolean autoDeleteCodes(Context context){return context.getSharedPreferences("paired",MODE_PRIVATE).getBoolean("auto_delete_codes",true);}
    private final Runnable codeSweep=this::sweepCodes;
    /** A couple of minutes after connecting (once syncing settles), then every 6 hours while connected. */
    private void scheduleCodeSweep(){main.post(()->{main.removeCallbacks(codeSweep);main.postDelayed(codeSweep,2*60_000L);});}
    /**
     * Deletes verification-code texts more than a day old, from Google Messages too. Only from
     * senders who aren't in your contacts, and never in group chats, so a friend's text that
     * happens to contain a code is left alone.
     */
    private void sweepCodes(){
        main.removeCallbacks(codeSweep);if(!ready)return;main.postDelayed(codeSweep,6*3_600_000L);
        if(!autoDeleteCodes(this))return;long cutoff=System.currentTimeMillis()-86_400_000L;
        events.execute(()->{List<String> ids=new ArrayList<>();
            try{for(JSONObject m:store.recent(5000,0)){
                if(PairedProtocol.outgoing(m)||PairedProtocol.time(m)>=cutoff||ChatText.oneTimeCode(PairedProtocol.text(m)).isEmpty())continue;
                JSONObject chat=store.chat(m.optString("conversationID"));JSONObject other=chat==null?null:PairedProtocol.other(chat);
                if(other==null||PairedProtocol.known(other))continue;
                ids.add(m.optString("messageID"));if(ids.size()>=40)break;}}catch(Exception e){Diagnostics.note("Code cleanup failed: "+e);return;}
            if(ids.isEmpty())return;Diagnostics.note("Deleting "+ids.size()+" verification codes older than a day");
            for(String mid:ids)execute(c->{c.deleteMessage(mid);return "";},(v,e)->{if(e.isEmpty()){store.deleteMessage(mid);changed("MESSAGE");}});});
    }
    /** A verification code in a new incoming message goes straight to the clipboard (Settings → Auto-copy verification codes). */
    private void autoCopy(JSONObject m){
        if(!autoCopyCodes(this)||PairedProtocol.outgoing(m)||System.currentTimeMillis()-PairedProtocol.time(m)>10*60_000)return;
        String code=ChatText.oneTimeCode(PairedProtocol.text(m));if(code.isEmpty()||new ChatSettings(this).muted(m.optString("conversationID")))return;
        if(!autoCopied.add(m.optString("messageID")))return;
        copiedCode=code;main.post(()->{try{NotificationActions.copyCode(this,code);}catch(Exception e){copiedCode="";}});}
    /** A conversation-style notification: who sent it, the chat (for groups), the text, and their photo when one is cached. */
    private void notifyMessage(JSONObject m) {String id=m.optString("conversationID");if(quiet(id,m))return;if(!translateForCar(id,m))postConversation(id,m,false,false);EdgePanel.arrived(this,id,m);}
    /**
     * In the car, a message in another language is translated before Android Auto reads it out, into the
     * language you read in. If that takes too long it's read as written, and the notification switches to
     * the translation (without alerting again) when it's ready. False when there's nothing to translate.
     */
    private boolean translateForCar(String id,JSONObject m) {
        try{return CarReading.start(this,id,m,store.chat(id),main,()->postConversation(id,m,false,false),()->{if(chatShowing(id))postConversation(id,null,true,false);});}
        catch(Exception e){Diagnostics.note("Car read-out kept as written: "+e.getClass().getSimpleName());return false;}
    }
    /**
     * A message in another language is translated as it arrives, so the chat already has it in the
     * language you read in; its notification switches to the translation (without alerting again).
     * The chat translates what's on screen itself.
     */
    private void translateAhead(JSONObject m){String id=m.optString("conversationID");if(id.equals(ChatBubbles.onScreen()))return;
        try{ArrivalTranslation.start(this,id,m,store.chat(id),()->main.post(()->{if(store!=null&&chatShowing(id))postConversation(id,null,true,false);EdgePanel.refresh(this);}));}
        catch(Exception e){Diagnostics.note("Arriving message left untranslated: "+e.getClass().getSimpleName());}}
    /** Texts from more than half an hour ago that came in while the connection was down, by chat, for one note about them. */
    private final java.util.Map<String,Integer> lateArrivals=new java.util.concurrent.ConcurrentHashMap<>();
    /**
     * After the connection was down a while, older texts that came in meanwhile aren't alerted one by
     * one (a long outage would bring a flood), but they shouldn't arrive silently either: one note says
     * how many and from whom (as far as notification privacy allows), and opens the unread inbox. They
     * are under Missed in the side panel too.
     */
    private void lateArrivalsNote(){
        if(lateArrivals.isEmpty()||store==null)return;
        java.util.Map<String,Integer> late=new java.util.HashMap<>(lateArrivals);lateArrivals.clear();
        int n=0;java.util.List<String> names=new java.util.ArrayList<>();boolean hidden=false;
        for(java.util.Map.Entry<String,Integer> e:late.entrySet()){n+=e.getValue();JSONObject chat=store.chat(e.getKey());
            if(chat!=null&&NotificationPrivacy.showName(this,e.getKey()))names.add(PairedProtocol.title(chat));else hidden=true;}
        String title=n+(n==1?" text":" texts")+" came in while Message Center was disconnected";
        String who=names.isEmpty()?"Tap to see them.":String.join(", ",names.subList(0,Math.min(3,names.size())))+(names.size()>3||hidden?" and others":"");
        try{NotificationManager nm=getSystemService(NotificationManager.class);
            PendingIntent open=PendingIntent.getActivity(this,0x4876,EdgePanel.openIntent(this),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
            String channel=messageChannel(this,null);
            Notification hide=new Notification.Builder(this,channel).setSmallIcon(R.drawable.ic_notification).setContentTitle(title).setContentIntent(open).setAutoCancel(true).build();
            nm.notify("caught-up",1,new Notification.Builder(this,channel).setSmallIcon(R.drawable.ic_notification).setContentTitle(title).setContentText(who)
                .setContentIntent(open).setAutoCancel(true).setOnlyAlertOnce(true).setVisibility(Notification.VISIBILITY_PRIVATE).setPublicVersion(hide).build());
            Diagnostics.note("Told of "+n+" texts that came in while disconnected");
        }catch(Exception e){Diagnostics.note("Couldn't post the note about texts that came in while disconnected: "+e.getClass().getSimpleName());}
    }
    /** Whether this chat's notification is still up. */
    private boolean chatShowing(String id){for(StatusBarNotification n:getSystemService(NotificationManager.class).getActiveNotifications())if(("chat:"+id).equals(n.getTag()))return true;return false;}
    /** Names that count as an @mention of you: Settings → Mention alerts, plus your name as Google lists it. */
    static List<String> mentionNames(Context context,JSONObject chat) {
        List<String> out=new ArrayList<>();
        for(String n:context.getSharedPreferences("paired",MODE_PRIVATE).getString("mention_name","").split(","))if(!n.trim().isEmpty())out.add(n.trim());
        JSONArray ps=chat==null?null:chat.optJSONArray("participants");
        if(ps!=null)for(int i=0;i<ps.length();i++){JSONObject p=ps.optJSONObject(i);if(p==null||!p.optBoolean("isMe"))continue;
            for(String k:new String[]{"fullName","firstName"}){String v=p.optString(k).trim();if(!v.isEmpty()){out.add(v);out.add(v.split("\\s+")[0]);}}}
        return out;
    }
    /**
     * Muted or snoozed chats stay quiet, unless the message @-mentions you or has one of your alert
     * keywords. Snoozed privately, nothing comes through at all.
     */
    private boolean quiet(String id,JSONObject m) {
        // Snoozed "until it's quiet": every new message keeps it snoozed another half hour.
        // The shared queue's chat stays quiet while the queue's on (its links, commands and replies), same exceptions.
        ChatSettings s=new ChatSettings(this);s.activity(id);if(!s.muted(id)&&!s.snoozed(id)&&!SharedQueue.quiets(this,id)&&!SharedQueue.quietsPrivate(this,store.chat(id),m))return false;
        if(s.snoozedPrivately(id))return true;
        String text=PairedProtocol.text(m);
        if(!SmartText.keyword(text,SmartText.splitList(getSharedPreferences("paired",MODE_PRIVATE).getString("alert_keywords",""))).isEmpty())return false;
        return !ChatText.mentions(text,mentionNames(this,store.chat(id)));
    }
    // ---- Busy auto-reply ----
    static long autoReplyUntil(Context c){return c.getSharedPreferences("paired",MODE_PRIVATE).getLong("autoreply_until",0);}
    static void setAutoReply(Context c,long until){c.getSharedPreferences("paired",MODE_PRIVATE).edit().putLong("autoreply_until",until).apply();BusyTile.changed(c);}
    static String autoReplyText(Context c){return c.getSharedPreferences("paired",MODE_PRIVATE).getString("autoreply_text","Auto-reply: I'm busy right now and will text you back soon.");}
    /**
     * While auto-reply is on: one reply per person per hour, only in one-to-one chats with saved
     * contacts (never groups, short codes, or strangers), and only for messages arriving now.
     */
    private void maybeAutoReply(JSONObject m){
        if(autoReplyUntil(this)<=System.currentTimeMillis())return;
        String id=m.optString("conversationID");JSONObject chat=store.chat(id);JSONObject other=PairedProtocol.other(chat);
        if(other==null||!PairedProtocol.known(other)||SmartText.shortCodeSender(PairedProtocol.number(other)))return;
        if(System.currentTimeMillis()-PairedProtocol.time(m)>10*60_000L)return;
        android.content.SharedPreferences p=getSharedPreferences("autoreply",MODE_PRIVATE);long last=p.getLong(id,0);
        if(System.currentTimeMillis()-last<3_600_000L)return;
        p.edit().putLong(id,System.currentTimeMillis()).apply();
        String reply=autoReplyText(this);main.post(()->sendOrQueue(this,id,reply,"",(v,e)->{}));
    }
    /**
     * Posts (or refreshes) a chat's notification. A new message is added to it; with
     * bubbleNow the chat opens as an expanded bubble without alerting.
     */
    private void postConversation(String id,JSONObject m,boolean quiet,boolean bubbleNow) {postConversation(id,m,quiet,bubbleNow,false);}
    /** With seen, a bubble put back after you left its chat: collapsed, no dot, not in the shade. */
    private void postConversation(String id,JSONObject m,boolean quiet,boolean bubbleNow,boolean seen) {
        if(checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)return;
        // You're looking at this chat in the app: no alert, and no bubble over the message you're reading.
        if(!bubbleNow&&!seen&&(id.equals(ChatBubbles.onScreen())||id.equals(ChatHeads.floatingChat())))return;
        JSONObject chat=store.chat(id);
        String title=chat==null?"New message":PairedProtocol.title(chat);boolean group=chat!=null&&PairedProtocol.other(chat)==null;
        List<JSONObject> recent;
        // Photos sent together (one message each) join into one line, "5 photos", that alerts once.
        boolean joined=false;
        synchronized(notified){List<JSONObject> list=notified.computeIfAbsent(id,k->new ArrayList<>());
            if(m!=null){JSONObject before=list.isEmpty()?null:list.get(list.size()-1);if(PhotoBursts.continues(before,m,chat)){list.set(list.size()-1,PhotoBursts.join(before,m));joined=true;}else list.add(m);}
            while(list.size()>6)list.remove(0);recent=new ArrayList<>(list);}
        if(recent.isEmpty()){List<JSONObject> saved=store.messages(id,3);for(JSONObject r:saved)if(!PairedProtocol.body(r).isEmpty())recent.add(r);}
        // What notifications show (this chat's own choice, or Settings): "Name only" swaps what was said for a count; "Nothing" hides who it's from too.
        boolean showText=NotificationPrivacy.showText(this,id),showName=NotificationPrivacy.showName(this,id)||bubbleNow;drawnPrivacy.put(id,NotificationPrivacy.mode(this,id));
        if(CarLink.connected(this)&&android.os.SystemClock.elapsedRealtime()-carNotedAt>60_000){carNotedAt=android.os.SystemClock.elapsedRealtime();
            Diagnostics.note("Car: a message notification went out showing "+(showText?"the message":showName?"the name only":"nothing")+" (setting "+NotificationPrivacy.chosen(this,id)+", locked "+NotificationPrivacy.locked(this)+", kept off the car "+new ChatSettings(this).hiddenFromCar(id)+")");}
        int incoming=0;JSONObject lastIn=null;for(JSONObject r:recent)if(!PairedProtocol.outgoing(r,chat)){incoming+=PhotoBursts.size(r);lastIn=r;}
        boolean replied=!recent.isEmpty()&&PairedProtocol.outgoing(recent.get(recent.size()-1),chat);
        String hidden=replied?"You replied":NotificationPrivacy.count(incoming);
        if(!showName){postNameless(id,chat,recent,hidden,quiet);return;}
        Notification.MessagingStyle style=new Notification.MessagingStyle(new Person.Builder().setName("You").build());
        if(group){style.setConversationTitle(title);style.setGroupConversation(true);}
        // Kept off Android Auto: the car only takes a notification with the conversation's messages and its
        // Reply and Mark as read buttons marked as such. Those buttons are never marked for this chat, and
        // while the phone's connected to the car it's a plain notification, without the messages either.
        boolean offCar=new ChatSettings(this).hiddenFromCar(id),inCar=offCar&&CarLink.connected(this);
        Bitmap lastPhoto=null;String lastText="";
        if(!showText){
            if(lastIn!=null){String pid=lastIn.optString("participantID"),sender=PairedProtocol.person(chat,pid,lastIn.optJSONObject("senderParticipant"));Bitmap photo=photo(chat,pid,sender);
                Person.Builder who=new Person.Builder().setName(sender).setKey(pid.isEmpty()?sender:pid);if(photo!=null)who.setIcon(Icon.createWithBitmap(photo));
                String count=NotificationPrivacy.count(incoming);style.addMessage(new Notification.MessagingStyle.Message(count,PairedProtocol.time(lastIn),who.build()));lastPhoto=photo;lastText=group?sender+": "+count:count;}
            if(replied||lastIn==null){style.addMessage(new Notification.MessagingStyle.Message(hidden,recent.isEmpty()?System.currentTimeMillis():PairedProtocol.time(recent.get(recent.size()-1)),(Person)null));lastText=hidden;}
        }
        else for(JSONObject r:recent){boolean mine=PairedProtocol.outgoing(r,chat);
            String pid=r.optString("participantID"),sender=PairedProtocol.person(chat,pid,r.optJSONObject("senderParticipant"));
            if(mine){style.addMessage(new Notification.MessagingStyle.Message(notificationText("You",r),PairedProtocol.time(r),(Person)null));lastText="You: "+notificationText("You",r);continue;}
            String text=PhotoBursts.size(r)>1?PhotoBursts.summary(PhotoBursts.labels(r)):CarReading.readOut(notificationText(sender,r),CarReading.text(r));Bitmap photo=photo(chat,pid,sender);
            Person.Builder who=new Person.Builder().setName(sender).setKey(pid.isEmpty()?sender:pid);if(photo!=null)who.setIcon(Icon.createWithBitmap(photo));
            style.addMessage(new Notification.MessagingStyle.Message(text,PairedProtocol.time(r),who.build()));lastPhoto=photo;lastText=group?sender+": "+text:text;
        }
        // Android (and the phone maker) add their own suggested replies and actions unless told not to.
        Notification.Builder builder=new Notification.Builder(this,messageChannel(this,id)).setAllowSystemGeneratedContextualActions(false).setSmallIcon(R.drawable.ic_notification).setStyle(inCar?new Notification.BigTextStyle().bigText(lastText):style).setContentTitle(title).setContentText(lastText)
            .setCategory(Notification.CATEGORY_MESSAGE).setVisibility(Notification.VISIBILITY_PRIVATE).setContentIntent(openIntent(id)).setAutoCancel(true)
            .setWhen(recent.isEmpty()?System.currentTimeMillis():PairedProtocol.time(recent.get(recent.size()-1))).setShowWhen(true).setNumber(m==null?0:recent.size());
        if(!group&&lastPhoto!=null)builder.setLargeIcon(lastPhoto);
        if(!inCar)builder.addAction(replyAction(id,!offCar)).addAction(readAction(id,!offCar));
        // A login or verification code in the newest message gets its own Copy button.
        String code=newestCode(recent,chat);
        if(!code.isEmpty()){builder.addAction(copyAction(id,code,showText));if(code.equals(copiedCode))builder.setSubText(showText?"Code "+code+" copied":"Code copied");}
        // Opening a bubble yourself should not ring. A lone notification in its own group with
        // GROUP_ALERT_SUMMARY never alerts (this is what AndroidX's setSilent does).
        if(quiet)builder.setGroup("quiet-"+id).setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY).setOnlyAlertOnce(true);
        // Another photo in a batch updates the line without alerting again (it does if you'd already swiped the notification away).
        if(joined)builder.setOnlyAlertOnce(true);
        // A long-lived shortcut makes this a "conversation" notification, which Android requires for bubbles.
        Bitmap icon=chatIcon(chat,title);String shortcut=publishShortcut(id,title,icon);
        boolean heads=ChatHeads.on(this);
        if(shortcut!=null){builder.setShortcutId(shortcut);if(!heads&&!ChatHeads.off(this))builder.setBubbleMetadata(bubble(id,icon,bubbleNow,seen));}
        // Floating chat heads instead of Android's bubbles: a new message brings up its chat's head (opening it, from "Open as bubble").
        if(heads&&(bubbleNow||(m!=null&&!PairedProtocol.outgoing(m,chat)&&ChatHeads.floats(this,id,MESSAGES,shortcut))))ChatHeads.add(this,id,bubbleNow,m!=null);
        if(heads&&bubbleNow)return;
        getSystemService(NotificationManager.class).notify("chat:"+id,1,builder.build());
    }
    private Bitmap chatIcon(JSONObject chat,String title) {
        int size=Math.max(216,Math.min(288,Math.round(72*getResources().getDisplayMetrics().density)));
        if(Avatars.isGroup(chat)){List<JSONObject> people=Avatars.groupMembers(chat);for(int i=0;i<Math.min(3,people.size());i++){JSONObject p=people.get(i);Avatars.fromPhone(this,PairedProtocol.participantID(p),PairedProtocol.number(p));}
            Bitmap group=Avatars.group(this,chat,size);return Avatars.adaptive(group,"",0xff334766,size);}
        JSONObject other=PairedProtocol.other(chat);String pid=PairedProtocol.participantID(other);Bitmap photo=null;
        if(!pid.isEmpty()){Avatars.fromPhone(this,pid,PairedProtocol.number(other));java.io.File f=Avatars.best(this,pid);if(f.isFile())photo=BitmapFactory.decodeFile(f.getPath());}
        String hex=other!=null?other.optString("avatarHexColor",""):chat==null?"":chat.optString("avatarHexColor","");
        // Android keeps conversation icons at up to 72dp (adaptive), so match that for the sharpest bubble.
        return Avatars.adaptive(photo,PairedProtocol.initial(title),PairedProtocol.color(hex,Avatars.fallbackColor(title)),size);
    }
    static void refreshConversationIcons(){PairedService s=current;if(s==null||s.media.isShutdown()||!s.refreshingIcons.compareAndSet(false,true))return;
        try{s.media.execute(new MediaQueue.Task(()->{try{s.refreshGroupBubbles();}finally{s.refreshingIcons.set(false);}},MediaQueue.BACKGROUND));}catch(java.util.concurrent.RejectedExecutionException ignored){s.refreshingIcons.set(false);}}
    private void refreshGroupBubbles(){if(NotificationPrivacy.locked(this))return;NotificationManager manager=getSystemService(NotificationManager.class);
        for(StatusBarNotification sbn:manager.getActiveNotifications()){String tag=sbn.getTag();if(tag==null||!tag.startsWith("chat:"))continue;String id=tag.substring(5);if(ChatBubbles.away(id))continue;JSONObject chat=store.chat(id);
            Notification old=sbn.getNotification();Notification.BubbleMetadata meta=old.getBubbleMetadata();if(meta==null||!Avatars.isGroup(chat)||!NotificationPrivacy.showName(this,id))continue;
            try{Bitmap icon=chatIcon(chat,PairedProtocol.title(chat));publishShortcut(id,PairedProtocol.title(chat),icon);
                Notification.BubbleMetadata.Builder bubble=meta.getShortcutId()!=null?new Notification.BubbleMetadata.Builder(meta.getShortcutId()):new Notification.BubbleMetadata.Builder(meta.getIntent(),Icon.createWithAdaptiveBitmap(icon));
                if(meta.getDesiredHeight()>0)bubble.setDesiredHeight(meta.getDesiredHeight());else if(meta.getDesiredHeightResId()!=0)bubble.setDesiredHeightResId(meta.getDesiredHeightResId());
                if(meta.getDeleteIntent()!=null)bubble.setDeleteIntent(meta.getDeleteIntent());bubble.setAutoExpandBubble(false).setSuppressNotification(meta.isNotificationSuppressed());
                manager.notify(tag,sbn.getId(),Notification.Builder.recoverBuilder(this,old).setBubbleMetadata(bubble.build()).setOnlyAlertOnce(true).build());
            }catch(Exception ignored){}}
    }
    private String publishShortcut(String id,String title,Bitmap icon) {
        try {
            Intent open=new Intent(this,PairedActivity.class).setAction(PairedActivity.OPEN_CHAT).setData(chatUri(id)).putExtra("chat",id);
            ShortcutInfo info=new ShortcutInfo.Builder(this,"chat-"+id).setShortLabel(title).setLongLived(true).setIntent(open)
                .setIcon(Icon.createWithAdaptiveBitmap(icon)).setPerson(new Person.Builder().setName(title).setKey(id).build())
                .setCategories(new java.util.HashSet<>(java.util.Arrays.asList(ShortcutInfo.SHORTCUT_CATEGORY_CONVERSATION,SHARE_CATEGORY))).build();
            getSystemService(ShortcutManager.class).pushDynamicShortcut(info);return info.getId();
        } catch(Exception e) {return null;}
    }
    /** The bubble opens the same chat screen in BubbleActivity, which Android can embed in a floating window. */
    private Notification.BubbleMetadata bubble(String id,Bitmap icon,boolean expand,boolean seen) {
        Intent intent=new Intent(this,BubbleActivity.class).setAction(Intent.ACTION_VIEW).setData(chatUri(id)).putExtra("chat",id);
        // Android requires a mutable PendingIntent for bubbles; the intent is explicit to this app.
        PendingIntent pending=PendingIntent.getActivity(this,2,intent,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_MUTABLE);
        return new Notification.BubbleMetadata.Builder(pending,Icon.createWithAdaptiveBitmap(icon)).setDesiredHeight(640).setAutoExpandBubble(expand).setSuppressNotification(expand||seen).build();
    }
    /** Marks an action as working in the background, the extra AndroidX writes and Android Auto reads. */
    private static android.os.Bundle noUi() {android.os.Bundle b=new android.os.Bundle();b.putBoolean("android.support.action.showsUserInterface",false);return b;}
    /**
     * Reply straight from the notification (also what Android Auto reads and answers). No suggested
     * replies, the app's or Android's: one tap on a suggestion sent it, too easily by accident.
     */
    /** forCar: marked as Reply, so Android Auto (and watches) can use it; a chat kept off the car has an unmarked one. */
    private Notification.Action replyAction(String id,boolean forCar) {
        Intent intent=new Intent(this,NotificationActions.class).setAction(NotificationActions.REPLY).setData(chatUri(id)).putExtra("chat",id);
        // The reply text is added to this intent by Android, so it must be mutable; it is explicit to this app.
        PendingIntent pending=PendingIntent.getBroadcast(this,3,intent,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_MUTABLE);
        return new Notification.Action.Builder(Icon.createWithResource(this,R.drawable.ic_send),"Reply",pending)
            .addRemoteInput(new RemoteInput.Builder(KEY_REPLY).setLabel("Reply").build())
            .setSemanticAction(forCar?Notification.Action.SEMANTIC_ACTION_REPLY:Notification.Action.SEMANTIC_ACTION_NONE).addExtras(noUi()).setAllowGeneratedReplies(false).build();
    }
    private Notification.Action copyAction(String id,String code,boolean showCode) {
        Intent intent=new Intent(this,NotificationActions.class).setAction(NotificationActions.COPY).setData(chatUri(id)).putExtra("chat",id).putExtra("code",code);
        PendingIntent pending=PendingIntent.getBroadcast(this,6,intent,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Action.Builder(Icon.createWithResource(this,R.drawable.ic_notification),showCode?"Copy "+code:"Copy code",pending).addExtras(noUi()).build();
    }
    /** The newest login or verification code someone sent in these messages, or "". */
    private static String newestCode(List<JSONObject> recent,JSONObject chat){
        String code="";for(JSONObject r:recent)if(!PairedProtocol.outgoing(r,chat)){String found=ChatText.oneTimeCode(PairedProtocol.text(r));if(!found.isEmpty())code=found;}return code;}
    /**
     * "Nothing" in Settings: a plain "New message" with no name, photo or text. It can't be a
     * conversation notification (Android shows the chat's name and photo on those), so it has no bubble.
     */
    private void postNameless(String id,JSONObject chat,List<JSONObject> recent,String line,boolean quiet) {
        Notification.Builder b=new Notification.Builder(this,messageChannel(this,id)).setAllowSystemGeneratedContextualActions(false).setSmallIcon(R.drawable.ic_notification).setContentTitle(line)
            .setCategory(Notification.CATEGORY_MESSAGE).setVisibility(Notification.VISIBILITY_PUBLIC).setContentIntent(openIntent(id)).setAutoCancel(true)
            .setWhen(recent.isEmpty()?System.currentTimeMillis():PairedProtocol.time(recent.get(recent.size()-1))).setShowWhen(true);
        boolean offCar=new ChatSettings(this).hiddenFromCar(id);if(!(offCar&&CarLink.connected(this)))b.addAction(replyAction(id,!offCar)).addAction(readAction(id,!offCar));
        String code=newestCode(recent,chat);if(!code.isEmpty()){b.addAction(copyAction(id,code,false));if(code.equals(copiedCode))b.setSubText("Code copied");}
        if(quiet)b.setGroup("quiet-"+id).setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY).setOnlyAlertOnce(true);
        getSystemService(NotificationManager.class).notify("chat:"+id,1,b.build());
    }
    /** Redraws the chat notifications already on screen after "What notifications show" changes, without sound. */
    /**
     * Redraws chat notifications whose privacy changed: the phone locked or unlocked with a stricter
     * lock screen choice, or a setting changed. Only those whose shown details have to change: on some
     * phones (OnePlus) redrawing a notification lights the screen, and the screen going off again
     * redrew it again, so a waiting message lit a locked phone every few seconds.
     */
    static void refreshChatNotifications(Context context) {
        PairedService s=current;if(s==null)return;
        s.main.post(()->{for(android.service.notification.StatusBarNotification sbn:s.getSystemService(NotificationManager.class).getActiveNotifications()){
            String tag=sbn.getTag();if(tag==null||!tag.startsWith("chat:"))continue;String id=tag.substring(5);
            if(ChatBubbles.away(id)||NotificationPrivacy.mode(s,id).equals(s.drawnPrivacy.get(id)))continue;
            s.postConversation(id,null,true,false);}});
    }
    /** What each chat's notification was drawn showing (NotificationPrivacy's mode then), so it's only redrawn when that changes. */
    final java.util.Map<String,String> drawnPrivacy=new java.util.concurrent.ConcurrentHashMap<>();
    /**
     * Opens Android's settings for this one conversation (sound, vibration, priority, Do Not
     * Disturb), creating its own channel first so it can differ from other chats.
     */
    static void openConversationSettings(Context context,String id,String title) {
        NotificationManager nm=context.getSystemService(NotificationManager.class);String shortcut="chat-"+id;
        if(!ownChannel(nm,id)){
            NotificationChannel parent=nm.getNotificationChannel(MESSAGES);
            NotificationChannel conv=new NotificationChannel(MESSAGES+":"+id,title,parent==null?NotificationManager.IMPORTANCE_HIGH:parent.getImportance());
            conv.setConversationId(MESSAGES,shortcut);if(parent!=null){conv.setSound(parent.getSound(),parent.getAudioAttributes());conv.enableVibration(parent.shouldVibrate());}
            nm.createNotificationChannel(conv);}
        Intent settings=new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,context.getPackageName())
            .putExtra(Settings.EXTRA_CHANNEL_ID,MESSAGES).putExtra(Settings.EXTRA_CONVERSATION_ID,shortcut).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try{context.startActivity(settings);}catch(Exception e){context.startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,context.getPackageName()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));}
    }
    /** Publishes a chat's conversation shortcut (needed before it can have its own notification settings). */
    static void ensureShortcut(Context context,String id) {PairedService s=current;if(s==null)return;JSONObject chat=s.store.chat(id);if(chat==null)return;
        String title=PairedProtocol.title(chat);s.publishShortcut(id,title,s.chatIcon(chat,title));}
    private Notification.Action readAction(String id,boolean forCar) {
        Intent intent=new Intent(this,NotificationActions.class).setAction(NotificationActions.READ).setData(chatUri(id)).putExtra("chat",id);
        PendingIntent pending=PendingIntent.getBroadcast(this,4,intent,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Action.Builder(Icon.createWithResource(this,R.drawable.ic_ticks),"Mark as read",pending)
            .setSemanticAction(forCar?Notification.Action.SEMANTIC_ACTION_MARK_AS_READ:Notification.Action.SEMANTIC_ACTION_NONE).addExtras(noUi()).build();
    }
    /** Sends a reply typed into a notification, or saves it to send once connected. */
    /** "Sent by voice" note on replies from Android Auto (Settings › Messages), like iPhones' "Sent with Siri". */
    static final String VOICE_NOTE="\n\u2014 sent by voice";
    static boolean voiceNoteOn(Context context){return context.getSharedPreferences("paired",MODE_PRIVATE).getBoolean("voice_note",true);}
    /**
     * A reply from a notification, typed or spoken (an assistant reading your messages, earbuds,
     * Android Auto). It goes in the outbox first, so it's kept whatever happens next, then out on the
     * texts line like any other text (a resting connection wakes for it). The notification says how
     * it went, and one that didn't go says so even if you'd dismissed it, so a reply never fails silently.
     */
    static void replyFromNotification(Context context,String chat,String typed,Runnable done) {
        // A reply from Android Auto was dictated (the car only takes spoken replies): say so, so typos make sense.
        String text=CarLink.connected(context)&&voiceNoteOn(context)?typed+VOICE_NOTE:typed;
        String id=new Outbox(context).addFromNotification(chat,text).optString("id");
        PairedService s=current;boolean screenOn=context.getSystemService(android.os.PowerManager.class).isInteractive();
        Diagnostics.note("Reply from a notification: arrived"+(screenOn?"":" with the screen off")+(s==null?"; the connection wasn't running":s.resting?"; the connection was resting":!s.ready?"; not connected yet":""));
        if(s==null){try{start(context);}catch(Exception e){Diagnostics.note("A reply is waiting but the connection couldn't start: "+e.getClass().getSimpleName());}done.run();return;}
        s.main.post(()->{s.showReply(chat,text,s.ready?"sending":"will send when connected",id,false);s.changed("OUTBOX");s.flushOutbox();done.run();});
    }
    /** How a reply from a notification went (ReplyOutcome), on its notification and in the journal (no text). */
    private void replyOutcome(JSONObject o,String kind,String error){
        String chat=o.optString("chat"),text=o.optString("text"),id=o.optString("id");long secs=Math.max(0,(System.currentTimeMillis()-o.optLong("created"))/1000);
        Diagnostics.note("Reply from a notification: "+ReplyOutcome.journal(kind,secs,error));
        String note=ReplyOutcome.note(kind);
        // One that didn't go rings, too: you may have spoken it with the phone in a pocket.
        if(ReplyOutcome.always(kind)||showing(chat))showReply(chat,text,note,id,ReplyOutcome.always(kind));
    }
    /** This chat's notification is still up (not opened, read or swiped away). */
    private boolean showing(String chat){try{for(android.service.notification.StatusBarNotification n:getSystemService(NotificationManager.class).getActiveNotifications())if(("chat:"+chat).equals(n.getTag()))return true;}catch(Exception ignored){}return false;}
    /**
     * Adds your reply to the chat's notification (Android expects the notification to update after a
     * reply); a later word on the same reply (sent, not sent) takes its line rather than adding one.
     */
    private void showReply(String chat,String text,String note,String outboxId,boolean alert) {
        JSONObject m=new JSONObject();
        try{m.put("conversationID",chat).put("timestamp",System.currentTimeMillis()*1000).put("messageStatus",new JSONObject().put("status","OUTGOING_COMPLETE")).put("outboxID",outboxId)
            .put("messageInfo",new org.json.JSONArray().put(new JSONObject().put("messageContent",new JSONObject().put("content",note==null?text:text+" ("+note+")"))));}catch(Exception ignored){}
        synchronized(notified){List<JSONObject> list=notified.computeIfAbsent(chat,k->new ArrayList<>());int at=-1;
            for(int i=0;i<list.size();i++)if(!outboxId.isEmpty()&&outboxId.equals(list.get(i).optString("outboxID")))at=i;
            if(at>=0)list.set(at,m);else list.add(m);while(list.size()>6)list.remove(0);}
        postConversation(chat,null,!alert,false);
    }
    /** Clears the notification; sends a read receipt only if this chat has receipts turned on. */
    static void markReadFromNotification(Context context,String chat,Runnable done) {
        PairedService s=current;
        if(s!=null)synchronized(s.notified){s.notified.remove(chat);}
        context.getSystemService(NotificationManager.class).cancel("chat:"+chat,1);Nudges.cancel(context,chat);ChatHeads.read(context,chat);
        ChatSettings settings=new ChatSettings(context);settings.setMarkedUnread(chat,false);
        // Clear the unread dot here even when no read receipt goes to the sender.
        PairedStore own=s==null?new PairedStore(context):null,store=own!=null?own:s.store;JSONObject c=store.chat(chat),latest=store.latestIncoming(chat);if(own!=null)own.close();
        long seenAt=Math.max(c==null?0:PairedProtocol.time(c),latest==null?0:PairedProtocol.time(latest));if(seenAt>0)settings.markSeen(chat,seenAt);
        if(settings.receipts(chat)&&latest!=null){viewedForReceipts(context,c,latest,false);if(s==null&&new SessionVault(context).exists())try{start(context);}catch(RuntimeException ignored){}}
        if(s!=null)s.changed("CONVERSATION");done.run();
    }
    /** A saved attachment keeps running independently of any Activity or bubble. */
    static void flushAttachments(Context context){PairedService s=current;if(s!=null)s.main.post(s::flushMediaOutbox);
        else if(new SessionVault(context).exists())try{start(context);}catch(Exception e){Diagnostics.note("Attachments are waiting but the connection couldn't start: "+e.getClass().getSimpleName());}}
    private void mediaProgress(String payload){try{JSONObject p=new JSONObject(payload);String tag=p.optString("job");int split=tag.lastIndexOf('|');if(split<=0)return;
        attachmentOutbox.progress(tag.substring(0,split),Long.parseLong(tag.substring(split+1)),p.optString("phase"),-1,p.optString("tmpID"));changed("MEDIA_OUTBOX");}
        catch(Exception e){Diagnostics.note("Attachment progress couldn't be saved: "+e.getClass().getSimpleName());}}
    /** Wakes the queue when text waiting on its attachment is due to go anyway. */
    private final Runnable captionCheck=this::flushMediaOutbox;
    private void scheduleCaptionCheck(){long now=System.currentTimeMillis(),soonest=0;
        for(JSONObject j:attachmentOutbox.all()){long due=MediaOutbox.captionDue(j);if(due>now&&(soonest==0||due<soonest))soonest=due;}
        main.removeCallbacks(captionCheck);if(soonest>0)main.postDelayed(captionCheck,soonest-now+500);}
    private void flushMediaOutbox(){
        if(resting&&attachmentOutbox.next(System.currentTimeMillis())!=null){wake("an attachment to send");return;}
        if(flushingMedia||!ready||client==null||sending.isShutdown())return;long now=System.currentTimeMillis();JSONObject next=attachmentOutbox.next(now);if(next==null){scheduleCaptionCheck();return;}
        String id=next.optString("id"),chat=next.optString("chat");JSONObject conversation=store.chat(chat);boolean captionOnly=MediaOutbox.captionNext(next,now);
        if(conversation==null){attachmentOutbox.failed(id,next.optLong("attempt"),"This conversation isn't synced. Open it, then retry.",captionOnly);changed("MEDIA_OUTBOX");main.post(this::flushMediaOutbox);return;}
        JSONObject job=attachmentOutbox.begin(id,captionOnly);if(job==null)return;long attempt=job.optLong("attempt");flushingMedia=true;Client source=client;int token=generation.get();changed("MEDIA_OUTBOX");
        sending.execute(()->{try{
            if(captionOnly){
                // The reply link went with the first attachment; the text after it is a plain message.
                attachmentOutbox.captionAccepted(id,attempt,source.sendText(forSend(conversation),job.optString("caption"),""));
            }else{
                java.io.File original=new java.io.File(job.optString("file"));if(!original.isFile())throw new java.io.IOException("The saved attachment is missing. Choose it again.");
                boolean mms=job.optBoolean("forceSmall")||!PairedProtocol.rcs(conversation);PhotoPrep.Ready prepared=null;java.io.File cached=new java.io.File(job.optString("prepared"));
                if(cached.isFile()&&job.optBoolean("mms")==mms)prepared=new PhotoPrep.Ready(cached,job.optString("preparedName"),job.optString("preparedMime"));
                if(prepared==null){if(job.optString("mime").startsWith("video/")){int[] bucket={-1};prepared=VideoPrep.prepare(this,original,job.optString("name"),job.optString("mime"),mms,job.optString("quality"),percent->{
                    if(percent/5!=bucket[0]){bucket[0]=percent/5;attachmentOutbox.progress(id,attempt,MediaOutbox.PREPARING,percent,"");changed("MEDIA_OUTBOX");}});
                }else prepared=PhotoPrep.prepare(original,job.optString("name"),job.optString("mime"),mms,job.optString("quality"));
                    if(!prepared.error.isEmpty())throw new java.io.IOException(prepared.error);attachmentOutbox.prepared(id,attempt,prepared);}
                if(prepared.file.length()>PhotoQuality.bytes(PhotoQuality.FULL,mms))throw new java.io.IOException(mms?"This attachment is too large for MMS. Choose a smaller file or use an RCS chat.":"This attachment is over 100 MB.");
                if(current!=this||generation.get()!=token||!ready)throw new java.io.IOException("Not sent: the connection changed before it went. It goes automatically when the connection's back.");
                // Persist this BEFORE entering JNI. A process death anywhere in upload/submission is reviewed, never blindly resent.
                attachmentOutbox.bridgeStarting(id,attempt);attachmentOutbox.progress(id,attempt,MediaOutbox.UPLOADING,-1,"");changed("MEDIA_OUTBOX");
                // The attachment goes alone; its text follows once your phone has sent it (MediaOutbox.captionReady).
                JSONObject result=new JSONObject(source.sendMediaTracked(forSend(conversation),prepared.file.getPath(),prepared.name,prepared.mime,"",job.optString("reply"),id+"|"+attempt));
                attachmentOutbox.finish(id,attempt,result);
                // Sent again in place of a failed one: the failed copy goes.
                String replaced=job.optString("replaces");
                if(!replaced.isEmpty())try{source.deleteMessage(replaced);store.deleteMessage(replaced);}catch(Exception e){Diagnostics.note("The failed copy couldn't be removed: "+e.getClass().getSimpleName());}
            }
            // A fast echo can precede the submit response. Reconcile exact IDs against the cached messages again.
            for(JSONObject m:store.messages(chat,100))if(attachmentOutbox.reconcile(m))keepSentCopy(this,attachmentOutbox,m);
            attachmentOutbox.retireCompleted();
        }catch(Exception e){attachmentOutbox.failed(id,attempt,e.getMessage()==null?(captionOnly?"The text couldn't be sent.":"This attachment couldn't be sent."):e.getMessage(),captionOnly);}
        finally{main.post(()->{flushingMedia=false;if(current==this){changed("MEDIA_OUTBOX");changed("MESSAGE");scheduleRetries();
            // History checks use the normal network lane, never hold the next attachment behind them.
            if(mediaRefreshes.add(chat))main.postDelayed(()->{mediaRefreshes.remove(chat);if(current==this&&ready)loadMessages(chat,"",(v,e)->{});},1000);
            flushMediaOutbox();}});}});
    }
    /** Sends saved messages one at a time, oldest first, while connected. */
    /**
     * A message held for undo goes when its time is up, from here, whether or not the window it was
     * sent from is still open (the side panel's reply window closes after you send; a translated
     * message can finish translating after you've left). It used to wait for the app to be opened.
     */
    private final Runnable releaseHeld=this::flushOutbox;
    private void scheduleHeld(){long at=outbox.nextHeldAt();main.removeCallbacks(releaseHeld);if(at>0)main.postDelayed(releaseHeld,Math.max(0,at-System.currentTimeMillis())+100);}
    private void flushOutbox() {
        if(resting&&outbox.next()!=null){wake("a text to send");return;}
        if(flushing||!ready)return;JSONObject o=outbox.next();if(o==null){scheduleHeld();return;}
        String id=o.optString("id");JSONObject chat=store.chat(o.optString("chat"));
        if(chat==null){outbox.setState(id,Outbox.FAILED,"This conversation isn't synced yet. Open it, then retry.");if(o.optBoolean("notice"))replyOutcome(o,ReplyOutcome.FAILED,"not synced yet");changed("OUTBOX");main.post(this::flushOutbox);return;}
        flushing=true;outbox.setState(id,Outbox.SENDING,"");changed("OUTBOX");
        String chatId=o.optString("chat");
        executeText(c->c.sendText(forSend(chat),o.optString("text"),o.optString("reply")),(v,e)->{flushing=false;boolean notice=o.optBoolean("notice");
            // Accepted: it stays drawn until Google's copy is in the chat, so the message never vanishes for a moment.
            // Marked first, then checked, so a copy that arrives at any point in between still clears it.
            if(e.isEmpty()){if(notice)replyOutcome(o,ReplyOutcome.SENT,"");if(v==null||v.isEmpty())outbox.remove(id);else{outbox.sent(id,v);JSONObject copy=store.sentCopy(chatId,v);
                    // Its copy beat the reply here: watch it now (the copy's arrival couldn't tell it was sent from here).
                    if(copy!=null){outbox.remove(id);autoResend.sentHere(copy.optString("messageID"),System.currentTimeMillis());if(PairedProtocol.failed(copy)&&autoResend.failed(copy,System.currentTimeMillis()))main.postDelayed(autoResendCheck,AutoResend.FALLBACK_MS+1000);}}
                // Sent again in place of one the phone couldn't send: the failed copy goes.
                String replaced=o.optString("replaces");
                if(!replaced.isEmpty())execute(c->{c.deleteMessage(replaced);return "";},(x,err)->{if(err.isEmpty()){store.deleteMessage(replaced);changed("MESSAGE");}});}
            else if(e.equals("Connect to Google Messages first.")){outbox.setState(id,Outbox.WAITING,"");if(notice)replyOutcome(o,ReplyOutcome.WAITING,"");changed("OUTBOX");return;}
            // It never reached Google (weak or no connection): it goes again by itself, sooner if the connection improves.
            else if(e.startsWith("Not sent:")){long wait=outbox.retryLater(id,e);scheduleRetries();if(notice)replyOutcome(o,wait<0?ReplyOutcome.FAILED:ReplyOutcome.RETRY,wait<0?"no signal, out of tries":"");}
            else{outbox.setState(id,e.startsWith("Send outcome unknown")?Outbox.UNSURE:Outbox.FAILED,e);if(e.startsWith("Send outcome unknown"))checkUnsure(chatId);
                if(notice)replyOutcome(o,e.startsWith("Send outcome unknown")?ReplyOutcome.UNSURE:ReplyOutcome.FAILED,e);}
            changed("OUTBOX");flushOutbox();});
    }
    /**
     * Google didn't answer a send, but it often went anyway: asks Google for the chat's newest
     * messages a little later (and once more after a minute), so its copy settles it.
     */
    private void checkUnsure(String chat){Diagnostics.note("Google didn't answer a send; checking the chat for its copy");
        main.postDelayed(()->{if(current==this&&ready&&outbox.unsure(chat))loadMessages(chat,"",(v,err)->{if(current==this)changed("OUTBOX");});},10_000);
        main.postDelayed(()->confirmUnsure(chat),60_000);}
    /**
     * A minute on: the phone's newest messages for the chat settle it. Its copy there clears it;
     * not there (and the phone answered, so the connection's fine) means it never arrived, and it
     * goes again by itself, once. No answer: asked again when the connection's back.
     */
    /** Back connected: any text Google didn't answer about is checked now (the reconnect is often why). */
    private void confirmAllUnsure(){for(String chat:outbox.unsureChats())confirmUnsure(chat);}
    private void confirmUnsure(String chat){if(current!=this||!ready||!outbox.unsure(chat))return;
        loadMessages(chat,"",(v,err)->{if(current!=this)return;
            if(err.isEmpty()&&outbox.unsure(chat)){int again=outbox.notOnPhone(chat);Diagnostics.note(again>0?"A text Google didn't answer about isn't on the phone; sending it again":"A text Google didn't answer about still isn't on the phone after a second try");main.post(this::flushOutbox);}
            changed("OUTBOX");});}
    private SharedQueuePlayer queuePlayer;
    /** The shared queue changed: redraw it and let the player look again. */
    static void queueChanged() {PairedService s=current;if(s==null)return;s.main.post(()->{s.changed("QUEUE");if(s.queuePlayer!=null)s.queuePlayer.check();s.watchQueueIdle();});}
    /** The queued song playing was voted off. */
    private long carNotedAt;
    static void queueSkip() {PairedService s=current;if(s==null||s.queuePlayer==null)return;s.main.post(()->s.queuePlayer.skip());}
    /** "/pause" and "/play" from you: the queue and the music app pause or go on. */
    static void queuePause() {PairedService s=current;if(s==null||s.queuePlayer==null)return;s.main.post(()->s.queuePlayer.pauseAll());}
    static void queueResume() {PairedService s=current;if(s==null||s.queuePlayer==null)return;s.main.post(()->s.queuePlayer.resumeAll());}
    /** Starts a queued song now (key; "" for the next one waiting). False when the connection service isn't running. */
    /** The shared queue's player (null when the connection service isn't running). */
    static SharedQueuePlayer queuePlayer() {PairedService s=current;return s==null?null:s.queuePlayer;}
    static boolean queuePlay(String key) {PairedService s=current;if(s==null||s.queuePlayer==null)return false;s.main.post(()->s.queuePlayer.start(key));return true;}
    /** A reaction sent for you (the shared queue's 👍 on a song that joined), only when connected; a failure is just noted. */
    static void reactQuietly(String chat,String messageId,String emoji,String action) {PairedService s=current;if(s==null||!s.ready)return;JSONObject c=s.store.chat(chat);if(c==null)return;
        execute(cl->{cl.react(c.toString(),messageId,emoji,action);return "";},(v,e)->{if(!e.isEmpty())Diagnostics.note("Shared queue: a reaction on a song didn't send");});}

    /** Every 10 minutes while the queue's on: after 2 hours with nothing joining or playing, it closes itself. */
    private final Runnable queueIdle=()->{try{checkQueueIdle();}catch(Exception e){Diagnostics.note("Shared queue: the idle check failed: "+e.getClass().getSimpleName());}};
    private void watchQueueIdle(){main.removeCallbacks(queueIdle);if(!SharedQueue.chat(this).isEmpty())main.postDelayed(queueIdle,10*60_000L);}
    private void checkQueueIdle(){
        String id=SharedQueue.chat(this);if(id.isEmpty())return;
        long now=System.currentTimeMillis(),busy=SharedQueue.lastBusy(SharedQueue.items(this),SharedQueue.since(this),now);
        if(now-busy<SharedQueue.IDLE_CLOSE_MS){watchQueueIdle();return;}
        JSONObject c=store.chat(id);boolean group=c==null||PairedProtocol.other(c)==null,tell=SharedQueue.told(this);
        Diagnostics.note("Shared queue: closed itself after 2 hours with nothing playing");
        SharedQueue.close(this,tell,SharedQueue.message(this,false,group),tell&&SharedQueue.recapOn(this),(v,e)->{if(!e.isEmpty())Diagnostics.note("Shared queue: the closing text didn't send");});
    }
    /** Sends now if connected, otherwise saves it for later. The result value is "queued" when saved. */
    /** A conversation as stored here (null when not connected or not known). */
    static JSONObject storedChat(String id){PairedService s=current;return s==null||s.store==null||id==null||id.isEmpty()?null:s.store.chat(id);}
    /** Keeps a conversation Google just made or found (so texts can be sent to it). */
    static void keepChat(JSONObject chat){PairedService s=current;if(s!=null&&s.store!=null&&chat!=null)s.store.chat(chat);}
    static void sendOrQueue(Context context,String chat,String text,String reply,Result done) {
        PairedService s=current;
        if(s==null||!s.ready){new Outbox(context).add(chat,text,reply);if(s!=null){s.changed("OUTBOX");s.main.post(s::flushOutbox);}done.done("queued","");return;}
        JSONObject c=s.store.chat(chat);if(c==null){done.done("","Refresh this conversation before sending.");return;}
        executeText(cl->cl.sendText(s.forSend(c),text,reply),done);
    }
    /** Sends whatever is waiting in the outbox now, starting the connection first if it isn't running. */
    static void flushOutboxNow(Context context) {PairedService s=current;
        if(s!=null){s.main.post(()->{s.changed("OUTBOX");s.flushOutbox();});}else{try{start(context);}catch(Exception e){Diagnostics.note("Texts are waiting but the connection couldn't start: "+e.getClass().getSimpleName());}}}
    /** The outbox changed outside the service (a translation finished): redraw, and send what's ready if connected. */
    static void outboxChanged() {PairedService s=current;if(s!=null)s.main.post(()->{s.changed("OUTBOX");s.flushOutbox();});}
    /** Puts a saved message back in line to send (after the person chose Retry). */
    static void retryOutbox(Context context,String id) {new Outbox(context).setState(id,Outbox.WAITING,"");PairedService s=current;if(s!=null){s.changed("OUTBOX");s.flushOutbox();}}
    private static Uri chatUri(String id) {return new Uri.Builder().scheme("messagecenter").authority("chat").appendPath(id).build();}
    private static String notificationText(String sender,JSONObject m) {
        // Invisible ink stays hidden until it's tapped in the chat.
        String fx=PairedProtocol.effect(m);if(Effects.INK.equals(fx))return "Sent with invisible ink";
        String body=PairedProtocol.body(m),reply=ChatText.replyFallbackBody(body);if(body.isEmpty()&&!fx.isEmpty())return "Sent with "+Effects.label(fx);
        if(reply!=null)return "↩ "+reply;
        String line=ChatText.reactionLine("",body);if(line!=null)return line.trim();
        return m.optJSONObject("replyMessage")!=null&&!PairedProtocol.string(m.optJSONObject("replyMessage"),"messageID").isEmpty()?"↩ "+body:body;
    }
    /** The sender's cached contact photo, or a colored initial like the app shows. */
    private Bitmap photo(JSONObject chat,String participantID,String name) {
        if(!participantID.isEmpty()){java.io.File f=Avatars.best(this,participantID);if(f.isFile()){Bitmap b=BitmapFactory.decodeFile(f.getPath());if(b!=null)return Avatars.circle(b,128);}}
        JSONObject p=PairedProtocol.participant(chat,participantID);
        return Avatars.initial(PairedProtocol.initial(name),PairedProtocol.color(p==null?"":p.optString("avatarHexColor"),Avatars.fallbackColor(name)),128);
    }
    private void update(String value) {if(value!=null&&!value.equals(status))Diagnostics.note("Connection: "+value);status=value;main.post(this::checkProblem);changed("STATUS");}
    private final Runnable widgetRefresh=()->{try{MessagesWidget.update(this);}catch(Exception ignored){}new Thread(()->{Nudges.reschedule(this);EdgePanel.refresh(this);MediaCache.tidy(this);},"nudges").start();};
    private void changed(String kind) {sendBroadcast(new Intent(CHANGED).setPackage(getPackageName()).putExtra("kind",kind));
        // The home screen widget follows chat changes, at most every two seconds.
        if(kind.equals("CONVERSATION")||kind.equals("MESSAGE")){main.removeCallbacks(widgetRefresh);main.postDelayed(widgetRefresh,2000);}}
    @Override public IBinder onBind(Intent intent) {return null;}
    /** Swiped out of Recents: some phones close the whole app with it, so check back in a moment (KeepAlive). */
    @Override public void onTaskRemoved(Intent rootIntent) {super.onTaskRemoved(rootIntent);KeepAlive.soon(this);}
    @Override public void onDestroy() {EdgePanel.hide();if(queuePlayer!=null)queuePlayer.detach();
        generation.incrementAndGet();ready=false;main.removeCallbacks(autoReconnect);main.removeCallbacks(syncTick);main.removeCallbacks(problemCheck);main.removeCallbacks(codeSweep);main.removeCallbacks(receiptRetry);main.removeCallbacks(stuckCheck);main.removeCallbacks(restNow);resting=false;Rest.noCheck(this);letSleep();if(current==this)current=null;
        try{if(screenReceiver!=null)unregisterReceiver(screenReceiver);}catch(Exception ignored){}
        try{if(networkCallback!=null)getSystemService(android.net.ConnectivityManager.class).unregisterNetworkCallback(networkCallback);}catch(Exception ignored){}
        try{if(cellCallback!=null)getSystemService(android.net.ConnectivityManager.class).unregisterNetworkCallback(cellCallback);}catch(Exception ignored){}
        Client old=client;client=null;network.shutdownNow();texts.shutdownNow();events.shutdownNow();media.shutdownNow();sending.shutdownNow();phoneRequests.shutdownNow();readRequests.shutdownNow();
        if(old!=null)new Thread(old::close,"paired-disconnect").start();
        // SQLiteOpenHelper stays alive until in-flight JNI calls return; the process
        // reclaims it. Closing here races with a final incoming update.
        super.onDestroy();
    }
}
