package io.github.bags156.messagecenter;

import android.Manifest;
import android.app.Activity;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.AlertDialog;
import android.app.Dialog;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ContentValues;
import android.os.Environment;
import android.os.PowerManager;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.text.method.LinkMovementMethod;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.ClickableSpan;
import android.text.style.URLSpan;
import android.text.util.Linkify;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.widget.ProgressBar;
import java.util.Date;
import java.util.Locale;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.drawable.ColorDrawable;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.Menu;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import org.json.JSONObject;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;

/** Experimental, phone-hosted paired client. Does not read other apps' notifications. */
public class PairedActivity extends Activity {
    static final String OPEN_CHAT="io.github.bags156.messagecenter.OPEN_CHAT";
    /** From a bubble: the full app, on this conversation (the bubble steps aside while it's open there). */
    private void openInApp(String id){startActivity(new Intent(this,PairedActivity.class).setAction(OPEN_CHAT).putExtra("chat",id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_CLEAR_TOP));if(quickReply())finish();}
    static final int BLUE=0xff2864f0;
    private static final long LOGIN_POLL_MS=1500;
    private static final String[] REACTIONS={"❤️","👍","👎","😂","😮","😢","❓","🎉"};
    int bg,card,ink,muted,surface,fab,onFab,danger,folder=1,limit=WINDOW;
    /**
     * Messages drawn when a chat opens; scrolling to the top draws this many more saved ones.
     * Every redraw lays out each drawn message, so drawing fewer saves battery.
     */
    private static final int WINDOW=120;private boolean moreSaved;
    /**
     * A chat opened at an older message (from search) draws a window around it: messages up to this time,
     * not everything since, which in a long chat took seconds. 0 = drawn up to the newest. Scrolling down
     * draws newer ones (showNewerSaved); ↓, sending or "Show newer messages" goes back to the newest.
     */
    private long drawnUntil;
    boolean dark;
    private PairedStore store;ChatSettings chatSettings;
    FrameLayout frame;LinearLayout root,items,replyPanel,typingRow;private LinearLayout statusRow;private TextView reconnectButton,receiptsMark;private TextView statusView,replyLabel,replyQuote,typingLabel;private ObjectAnimator typingPulse;
    private ScrollView scroll;private EditText composer;private WebView login;private LinearLayout searchRow;private EditText searchField;private TextView receiptStatusView;
    String screen="inbox",chatId="",query="",replyId="";
    private Drafts drafts;
    // Another window (the bubble, or the full app) changed this chat's draft: show it here too.
    private final android.content.SharedPreferences.OnSharedPreferenceChangeListener draftChanged=(prefs,key)->{if(key!=null&&key.equals(chatId)&&!hasWindowFocus())refreshDraft();};
    /**
     * Inbox rows as last drawn, by chat, with what they were drawn from. A row whose chat hasn't
     * changed is put back as it was, so going back from a chat doesn't rebuild the whole inbox.
     */
    private final Map<String,Object[]> rowCache=new HashMap<>();
    private final Set<String> photosRequested=new HashSet<>();
    private volatile boolean resumed;private boolean registered,pairSubmitted,busy,anchorOlder;private String shownEmoji="";
    private long lastInboxRefresh,lastTypingSent;
    /** True while the chat is scrolled to the newest message, so late layout changes keep it there. */
    private boolean pinnedBottom=true;
    /** A place in a chat: a message and how far below the top of the screen it starts. */
    private static final class Spot{final String id;final int offset;Spot(String id,int offset){this.id=id;this.offset=offset;}}
    /** The chat redraw still waiting to be laid out, and where it will put the chat (the bottom, or a spot). */
    private android.view.ViewTreeObserver.OnPreDrawListener placing;private ScrollView placingIn;private boolean placeBottom;private Spot placeSpot;private int placeY,placeBefore;
    /** Where you were in a chat before opening its Details, and a spot the next redraw should go back to. */
    private String backChat="";private Spot backSpot,restoreSpot;private boolean backFromSaved;
    /**
     * While you're scrolled up in a chat: the message at the top of the screen and where it sits.
     * When something above it changes height after it was drawn (a photo or sticker finishing
     * loading, a link preview filling in), the chat shifts by the same amount, so what you're
     * reading stays still. Browsers call this scroll anchoring.
     */
    private Spot keepSpot;private boolean keeperAdded;
    /** iPhone reactions that arrived as text, placed on the messages they're about: message ID → {emoji, participant}. */
    private Map<String,List<String[]>> tapbacks=new HashMap<>();
    private final Map<String,View> messageViews=new HashMap<>();
    /** Each message's bubble (or its photo, when there's no text), for effects that light it up. */
    private final Map<String,View> bubbleViews=new HashMap<>();
    final android.os.Handler ui=new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable typingTick=this::updateTyping;
    /** True when this screen is shown inside an Android conversation bubble (see BubbleActivity). */
    protected boolean bubble(){return false;}
    /** A window opened to start a conversation (the side panel's floating one), not to show a chat. */
    protected boolean startsNewChat(){return false;}
    /** Whether a chat started from here opens in this window (the floating one) rather than the full app. */
    protected boolean opensChatsHere(){return false;}
    /** The hourly reminder's reply popup keeps its header to the conversation, expand and close. */
    protected boolean quickReply(){return false;}
    /** Whether the chat itself is on screen (not its details, a photo…). */
    protected boolean atChat(){return "chat".equals(screen);}
    private TextView loginAddress;private int signedInPolls,loginSkips;
    private final android.os.Handler loginTimer=new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable loginPoll=this::pollLogin;
    private final BroadcastReceiver receiver=new BroadcastReceiver(){@Override public void onReceive(Context c,Intent i){
        if("PHOTO_TEXT".equals(i.getStringExtra("kind"))){searchedFor="";if(screen.equals("inbox")){ui.removeCallbacks(refreshScreen);ui.postDelayed(refreshScreen,REDRAW_BURST_MS);}return;}
        if("TYPING".equals(i.getStringExtra("kind"))){updateTyping();return;}
        if("QUEUE".equals(i.getStringExtra("kind"))){renderQueueBar();return;}
        if(!bubble() && !PairedService.emoji().isEmpty() && !shownEmoji.equals(PairedService.emoji())){destroyLogin();pairing();return;}
        if(screen.equals("pair") && PairedService.ready()){CookieManager.getInstance().removeAllCookies(null);inbox();askNotifications();return;}
        updateStatus();
        updateReceiptStatus();
        // A connection-status change only needs the status line, unless being connected changed (photo tiles, empty states).
        boolean ready=PairedService.ready();if("STATUS".equals(i.getStringExtra("kind"))&&ready==drawnReady)return;drawnReady=ready;
        // Updates come in bursts (sending one message brings several within a moment): redraw once per burst.
        ui.removeCallbacks(refreshScreen);ui.postDelayed(refreshScreen,REDRAW_BURST_MS);
    }};
    private static final long REDRAW_BURST_MS=80;private boolean drawnReady;
    private final Runnable refreshScreen=()->{if(screen.equals("inbox"))renderInbox();else if(screen.equals("chat")){renderMessages(false);markReadIfAllowed();updateTyping();}};
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);decoder.execute(()->HeardSongs.warm(this));Diagnostics.init(this);KeepAlive.schedule(this);HevcSandbox.init(this);GivenNames.init(this);drafts=new Drafts(this);drafts.prefs().registerOnSharedPreferenceChangeListener(draftChanged);store=new PairedStore(this);chatSettings=new ChatSettings(this);outbox=new Outbox(this);starred=new Starred(this);recipeBox=new RecipeBox(this);decoder.execute(()->{try{recipeBox.tidy();RecipeBox.scanOnce(this,store);}catch(Exception e){Diagnostics.note("Recipe box: the history couldn't be looked through: "+e.getClass().getSimpleName());}});pins=new ChatPins(this);Nicknames.load(this);
        if(state!=null){unreadOnly=state.getBoolean("unread_only",false);String shot=state.getString("capture");if(shot!=null)pendingCapture=new File(shot);chatId=state.getString("chat","");replyId=state.getString("reply","");if(drafts.getOrDefault(chatId,"").isEmpty())drafts.put(chatId,state.getString("draft",""));}
        String target=getIntent().getStringExtra("chat");if(target!=null&&!target.isEmpty())chatId=target;
        // Android closed this screen in the background (or the theme changed): reopen the chat where you were reading.
        if(state!=null&&state.getString("spot")!=null&&!chatId.isEmpty()&&chatId.equals(state.getString("chat",""))){backChat=chatId;backSpot=new Spot(state.getString("spot"),state.getInt("spot_offset"));backFromSaved=true;}
        if(bubble()&&chatId.isEmpty()&&!startsNewChat()){finish();return;}
        if(startsNewChat()&&chatId.isEmpty())startNewChat();
        else if(!chatId.isEmpty()){thread(chatId);showFromIntent(getIntent());}else if(state!=null&&"settings".equals(state.getString("screen"))&&!bubble()){pendingSettingsY=state.getInt("settings_y",0);settingsScreen.settingsPage=state.getString("settings_page","");settingsScreen.keepSettingsPage=true;settings();}else inbox();
        if(state==null&&!bubble()&&!receiveTextLink(getIntent()))receiveShare(getIntent());
        if(state==null&&!bubble()&&"settings".equals(getIntent().getStringExtra("open")))openSettings();
        if(state==null&&!bubble()&&"recipes".equals(getIntent().getStringExtra("open")))recipeBoxScreen(getIntent().getStringExtra("recipe_chat"));
        if(state==null&&!bubble()&&"shared".equals(getIntent().getStringExtra("open"))&&getIntent().getStringExtra("shared_chat")!=null){thread(getIntent().getStringExtra("shared_chat"));sharedScreen(0);}
        if(state==null&&MessagesWidget.NEW_CHAT.equals(getIntent().getAction()))newMessage();
        // Only a fresh launch from the pill opens Unread; when Android restores the app, you're put back where you were.
        if(state==null&&EdgePanel.OPEN.equals(getIntent().getAction()))openUnread();
        if(state==null&&EdgePanel.SEARCH.equals(getIntent().getAction()))openSearch();
        EdgePanel.migrate(this);
        if(new SessionVault(this).exists() && getSharedPreferences("paired",MODE_PRIVATE).getBoolean("enabled",true))PairedService.start(this);
    }
    /** A tapped notification (or bubble) delivers its chat here when this screen is already open. */
    @Override protected void onNewIntent(Intent intent){super.onNewIntent(intent);setIntent(intent);if(!bubble()&&"recipes".equals(intent.getStringExtra("open"))){recipeBoxScreen(intent.getStringExtra("recipe_chat"));return;}
        if(!bubble()&&"shared".equals(intent.getStringExtra("open"))&&intent.getStringExtra("shared_chat")!=null){thread(intent.getStringExtra("shared_chat"));sharedScreen(0);return;}if(EdgePanel.OPEN.equals(intent.getAction())){openUnread();return;}if(EdgePanel.SEARCH.equals(intent.getAction())){openSearch();return;}if(!bubble()&&receiveTextLink(intent))return;if(!bubble()&&receiveShare(intent))return;if(MessagesWidget.NEW_CHAT.equals(intent.getAction())){if(login!=null)destroyLogin();inbox();newMessage();return;}String id=intent.getStringExtra("chat");if(id!=null&&!id.isEmpty()){if(login!=null)destroyLogin();thread(id);showFromIntent(intent);}}
    /** On screen (started), as opposed to resumed: a permission prompt over the chat doesn't count as leaving it. */
    private boolean started;
    @Override protected void onStart(){super.onStart();started=true;reportChatOnScreen();
        // Back on screen: the voice message's card and the recording's clock catch up (they rest while it's off screen).
        if(player!=null&&!playingId.isEmpty())voiceTick();if(recorder!=null)updateRecordClock();}
    @Override protected void onStop(){started=false;reportChatOnScreen();ui.removeCallbacks(recordTick);super.onStop();}
    /** Tells ChatBubbles which chat you're in (its Details and Shared count), so that chat's bubble steps aside. */
    private void reportChatOnScreen(){if(bubble())return;boolean inChat=screen.equals("chat")||screen.equals("details")||screen.equals("media")||screen.equals("notes")||screen.equals("note");
        ChatBubbles.showing(this,started&&inChat?chatId:"");}
    @Override protected void onResume(){super.onResume();resumed=true;if(EdgePanel.showing())EdgePanel.refresh(this);else EdgePanel.show(this);Arrivals.checkDue(this);OutgoingTranslation.resume(this,()->{if(!isDestroyed()&&screen.equals("chat"))renderMessages(false);});QualityTranslation.check(this);ui.post(qualitySettingsTick);Birthdays.loaded=()->{if(!resumed)return;if(screen.equals("inbox"))renderInbox();else if(screen.equals("chat"))renderBirthday();};MusicApps.updated=()->{if(resumed&&screen.equals("chat"))renderMessages(false);};timeFormat=null;dateFormat=null;PairedService.screenVisible(true);refreshDraft();refreshTranslationSummary(chatId);if(!registered){registerReceiver(receiver,new IntentFilter(PairedService.CHANGED),Context.RECEIVER_NOT_EXPORTED);registered=true;}
        PhotoText.indexDownloaded(this,false);watchCalls(true);if(screen.equals("chat")&&!chatId.isEmpty())loadCalls(chatId);
        if(PairedService.ready()&&screen.equals("pair")){CookieManager.getInstance().removeAllCookies(null);inbox();askNotifications();}
        else if(!bubble()&&!PairedService.emoji().isEmpty()&&login==null)pairing();
        else {updateStatus();PairedService.syncNow();
            // Updates that arrived while this screen was hidden (or a bubble was collapsed) are shown now, then refreshed from Google.
            if(screen.equals("chat")){renderMessages(false);if(PairedService.ready())loadMessages(false);markReadIfAllowed();updateTyping();PairedService.clearNotification(this,chatId);}
            else if(screen.equals("inbox")){if(batteryCard!=null&&!showBatteryCard()){root.removeView(batteryCard);batteryCard=null;}renderInbox();refreshInbox(false);
                if(!bubble()&&PairedService.ready()&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED)askContactPhotos();}}}
    @Override protected void onPause(){ui.removeCallbacks(qualitySettingsTick);ui.removeCallbacks(autoVisibleTranslations);ui.removeCallbacks(translationRedraw);autoTranslationAttempts.clear();if(translationStatus!=null)translationStatus.setVisibility(View.GONE);Translation.release();MusicApps.updated=null;saveNote();watchCalls(false);if(resumed)PairedService.screenVisible(false);resumed=false;if(dictation!=null)stopDictation();remember();if(inline!=null)inline.pause();ui.removeCallbacks(typingTick);if(recorder!=null&&!VoiceRecordService.holding())finishRecording(false);if(registered){unregisterReceiver(receiver);registered=false;}super.onPause();}
    @Override public void onWindowFocusChanged(boolean focused){super.onWindowFocusChanged(focused);if(focused)refreshDraft();if(focused&&store!=null){markReadIfAllowed();updateReceiptStatus();}}
    /** Picks up a draft typed in the other window (bubble or full app) so you carry on where you left off. */
    private void refreshDraft(){if(isFinishing()||isDestroyed()||composer==null||drafts==null||chatId.isEmpty()||!screen.equals("chat"))return;String stored=drafts.getOrDefault(chatId,"");
        if(stored.equals(composer.getText().toString()))return;composer.setText(stored);composer.setSelection(stored.length());}
    @Override protected void onSaveInstanceState(Bundle out){remember();out.putString("screen",screen);out.putBoolean("unread_only",unreadOnly);if(screen.equals("settings")&&settingsScroll!=null){out.putInt("settings_y",settingsScroll.getScrollY());out.putString("settings_page",settingsScreen.settingsPage);}if(pendingCapture!=null)out.putString("capture",pendingCapture.getPath());out.putString("chat",chatId);if(screen.equals("chat")){Spot at=chatSpotNow();if(at!=null){out.putString("spot",at.id);out.putInt("spot_offset",at.offset);}}out.putString("reply",replyId);out.putString("draft",drafts.getOrDefault(chatId,""));super.onSaveInstanceState(out);}
    @Override public void onBackPressed(){if(selecting){stopSelecting();return;}
        if(screen.equals("inbox")&&pickingChats()){stopPickingChats();return;}
        if(screen.equals("inbox")&&searchRow!=null&&searchRow.getVisibility()==View.VISIBLE){closeSearch();return;}
        if(screen.equals("recipes")){if(recipeChat.isEmpty())inbox();else details();return;}
        // A new group: back from naming it goes back to picking people; back from picking leaves the group.
        if(screen.equals("namegroup")){groupMode=true;contactQuery="";newChat();return;}if(screen.equals("newchat")&&groupMode){groupMode=false;picked.clear();pickedHex.clear();groupName="";contactQuery="";newChat();return;}if(screen.equals("note")){leaveNote();return;}if(screen.equals("settings")){settingsBack();return;}if(screen.equals("notes")){leaveNotes();return;}if(screen.equals("media")){details();return;}if(screen.equals("details")){thread(chatId);return;}if(bubble()){super.onBackPressed();return;}if(login!=null){destroyLogin();inbox();}else if(screen.equals("inbox")&&(folder!=1||unknownOnly||promoOnly||needsReplyOnly||unreadOnly)){folder=1;unknownOnly=false;promoOnly=false;needsReplyOnly=false;unreadOnly=false;inbox();}else if(!screen.equals("inbox")){remember();inbox();}else super.onBackPressed();}

    // ---- Shared building blocks ----
    int dp(float n){return Math.round(n*getResources().getDisplayMetrics().density);}
    void base(String name){
        translationEpoch.incrementAndGet();chatNow="";ui.removeCallbacks(translateAhead);ui.removeCallbacks(autoVisibleTranslations);ui.removeCallbacks(translationRedraw);ui.removeCallbacks(qualitySettingsTick);qualityStatusView=null;cancelOutgoingTranslation();outgoingTranslateStatus=null;translationStatus=null;detailTranslationSummary=null;
        if(screen.equals("note"))saveNote();noteField=null;noteTags=null;noteFiles=null;notePin=null;noteStatus=null;editing=null;
        if(!name.equals("chat"))stopInline();
        if(screen.equals("inbox")&&!name.equals("inbox")&&scroll!=null){inboxScrollY=scroll.getScrollY();inboxBack=inboxSpotNow();inboxKey=inboxKey();repliedSinceInbox=false;}
        inboxPlacing=null;inboxSpots=null;keepSpot=null;
        // Leaving a chat for another screen (Details): note where you were, so coming back puts you there instead of at the bottom.
        if(screen.equals("chat")&&!name.equals("chat")&&scroll!=null){backChat=chatId;backSpot=chatSpotNow();}
        placing=null;placingIn=null;
        receiptStatusView=null;
        // Screenshots are always allowed (an older version could leave them blocked after signing in).
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);if(!name.equals("login"))setRecentsScreenshotEnabled(true);
        if(recorder!=null)cancelRecording();if(dictation!=null)stopDictation();recordBar=null;composeRow=null;sendButton=null;recordClock=null;recordWave=null;recordDot=null;screen=name;long perfBubbles=Perf.start();reportChatOnScreen();Perf.end("screen: bubbles",perfBubbles);batteryCard=null;jumpButton=null;statusView=null;statusRow=null;reconnectButton=null;receiptsMark=null;composer=null;items=null;scroll=null;searchRow=null;attachStrip=null;attachScroll=null;replyPanel=null;typingRow=null;messageViews.clear();bubbleViews.clear();playing=null;voiceCards.clear();voiceOrder.clear();ui.removeCallbacks(typingTick);if(typingPulse!=null){typingPulse.cancel();typingPulse=null;}
        dark=(getResources().getConfiguration().uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;
        boolean black=dark&&"black".equals(getSharedPreferences("paired",MODE_PRIVATE).getString("theme","system"));
        if(blackForPictures){dark=true;black=true;}
        textScale=getSharedPreferences("paired",MODE_PRIVATE).getFloat("text_scale",1f);quickRow=null;quickScroll=null;searchChips=null;selecting=false;chosen.clear();selectionBar=null;chatFrame=null;
        int[] colors=palette(dark,black);
        bg=colors[0];card=colors[1];surface=colors[2];ink=colors[3];muted=colors[4];
        fab=dark?0xff3b4766:0xffd3e3fd;onFab=dark?0xffd8e2ff:0xff0b1f3a;danger=dark?0xfff2b8b5:0xffb3261e;
        getWindow().setStatusBarColor(bg);getWindow().setNavigationBarColor(bg);
        if(!name.equals("inbox")){pickedChats.clear();chatPickBar=null;}
        frame=new FrameLayout(this);frame.setBackgroundColor(bg);
        root=vertical();root.setPadding(dp(16),dp(8),dp(16),dp(8));frame.addView(root,new FrameLayout.LayoutParams(-1,-1));
        frame.setOnApplyWindowInsetsListener((v,insets)->{android.graphics.Insets bars=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.ime());v.setPadding(0,bars.top,0,bars.bottom);return insets;});
        setContentView(frame);frame.requestApplyInsets();
        Fonts.follow(this,frame,name.equals("inbox")?"list":name.equals("settings")?"settings":"other");
    }
    LinearLayout vertical(){LinearLayout v=new LinearLayout(this);v.setOrientation(LinearLayout.VERTICAL);return v;}
    LinearLayout row(){LinearLayout v=new LinearLayout(this);v.setGravity(Gravity.CENTER_VERTICAL);return v;}
    GradientDrawable shape(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
    GradientDrawable oval(int color){GradientDrawable d=new GradientDrawable();d.setShape(GradientDrawable.OVAL);d.setColor(color);return d;}
    TextView text(String value,int size,int color,boolean bold){TextView t=new TextView(this);t.setText(value);t.setTextSize(size);t.setTextColor(color);if(bold)t.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));return t;}
    private void gap(LinearLayout target,int h){target.addView(new View(this),new LinearLayout.LayoutParams(1,dp(h)));}
    TextView button(String title,boolean primary,Runnable action){TextView b=text(title,15,primary?Color.WHITE:BLUE,true);b.setGravity(Gravity.CENTER);b.setPadding(dp(14),dp(12),dp(14),dp(12));b.setMinHeight(dp(48));b.setBackground(shape(primary?BLUE:card,16));b.setOnClickListener(v->action.run());return b;}
    /** A search box with an ✕ at its end while there's text in it: tapping it empties the box (the keyboard stays up). */
    View clearable(EditText box){FrameLayout f=new FrameLayout(this);f.addView(box,new FrameLayout.LayoutParams(-1,-2));
        box.setPaddingRelative(box.getPaddingStart(),box.getPaddingTop(),dp(48),box.getPaddingBottom());
        ImageView x=icon(R.drawable.ic_close,muted,"Clear search",()->{box.setText("");box.requestFocus();});
        f.addView(x,new FrameLayout.LayoutParams(dp(44),dp(44),Gravity.END|Gravity.CENTER_VERTICAL));x.setVisibility(box.length()>0?View.VISIBLE:View.GONE);
        box.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence t,int a,int b,int c){}public void onTextChanged(CharSequence t,int a,int b,int c){x.setVisibility(t.length()>0?View.VISIBLE:View.GONE);}public void afterTextChanged(Editable e){}});
        return f;}
    ImageView icon(int drawable,int color,String label,Runnable action){
        ImageView i=new ImageView(this);i.setImageResource(drawable);i.setImageTintList(ColorStateList.valueOf(color));i.setPadding(dp(12),dp(12),dp(12),dp(12));
        i.setContentDescription(label);if(action!=null){i.setOnClickListener(v->action.run());pressable(i);}
        i.setLayoutParams(new LinearLayout.LayoutParams(dp(48),dp(48)));return i;}
    EditText input(String hint){EditText e=new EditText(this);e.setHint(hint);e.setTextColor(ink);e.setHintTextColor(muted);e.setTextSize(16);e.setPadding(dp(16),dp(12),dp(16),dp(12));e.setBackground(shape(card,18));return e;}
    void header(String title,Runnable back){LinearLayout r=row();if(back!=null)r.addView(icon(R.drawable.ic_back,ink,"Back",back));TextView heading=text(title,24,ink,false);heading.setPadding(dp(back==null?4:8),0,dp(8),0);r.addView(heading,new LinearLayout.LayoutParams(0,-2,1));Fonts.area(r,"titles");root.addView(r);gap(root,10);}
    /** The connection line, with a Reconnect button on the inbox and in chats when that would help. */
    void connection(){LinearLayout line=row();line.setGravity(Gravity.CENTER_VERTICAL);line.setPadding(dp(4),0,dp(4),dp(8));statusRow=line;
        statusView=text(PairedService.status(this),13,muted,false);line.addView(statusView,new LinearLayout.LayoutParams(0,-2,1));
        int accent=ChatTheme.of("default").accent(dark);
        reconnectButton=text("Reconnect",14,accent,true);reconnectButton.setPadding(dp(14),dp(7),dp(14),dp(7));reconnectButton.setBackground(shape((accent&0x00FFFFFF)|0x26000000,16));
        reconnectButton.setContentDescription("Reconnect to Google Messages");reconnectButton.setOnClickListener(v->{PairedService.restart(this);reconnectButton.setVisibility(View.GONE);});
        LinearLayout.LayoutParams bl=new LinearLayout.LayoutParams(-2,-2);bl.setMarginStart(dp(10));line.addView(reconnectButton,bl);root.addView(line);updateStatus();}
    /** The connection line only shows while something needs attention. */
    private final Runnable statusRecheck=this::updateStatus;
    private void updateStatus(){if(statusView==null)return;statusView.setText(PairedService.status(this));
        // A drop of a few seconds that's already on its way back isn't mentioned; look again once it's been long enough.
        long blip=PairedService.quietFor();ui.removeCallbacks(statusRecheck);if(blip>0)ui.postDelayed(statusRecheck,blip+200);
        boolean main=screen.equals("inbox")||screen.equals("chat"),quiet=main&&(PairedService.ready()||blip>0);
        if(statusRow!=null)statusRow.setVisibility(quiet?View.GONE:View.VISIBLE);
        if(reconnectButton!=null)reconnectButton.setVisibility(main&&!bubble()&&blip==0&&PairedService.canReconnect(this)?View.VISIBLE:View.GONE);}
    void note(LinearLayout parent,String value){TextView t=text(value,14,muted,false);t.setPadding(dp(15),dp(12),dp(15),dp(12));t.setBackground(shape(card,18));parent.addView(t);gap(parent,10);}
    void toast(String value){Toast.makeText(this,value,Toast.LENGTH_LONG).show();}
    private void error(String value){if(!isFinishing())new AlertDialog.Builder(this).setTitle("Message Center").setMessage(value).setPositiveButton("OK",null).show();}
    void remember(){if(composer!=null&&!chatId.isEmpty())drafts.put(chatId,composer.getText().toString());}
    private void hideKeyboard(View v){getSystemService(InputMethodManager.class).hideSoftInputFromWindow(v.getWindowToken(),0);}

    // ---- Avatars ----
    private int avatarColor(JSONObject chat){
        JSONObject other=PairedProtocol.other(chat);String title=chat==null?"":PairedProtocol.title(chat);
        int fallback=Avatars.fallbackColor(title);
        String hex=other!=null?other.optString("avatarHexColor",""):"";if(hex.isEmpty()&&chat!=null)hex=chat.optString("avatarHexColor","");
        return PairedProtocol.color(hex,fallback);
    }
    /** The other person's photo at the size it's shown (decoded once, then shared; see Avatars.face). */
    private Bitmap photo(JSONObject chat,int px){return Avatars.face(this,PairedProtocol.participantID(PairedProtocol.other(chat)),px);}
    private View avatar(JSONObject chat,int size){
        FrameLayout box=new FrameLayout(this);box.setLayoutParams(new LinearLayout.LayoutParams(dp(size),dp(size)));
        if(Avatars.isGroup(chat)){box.addView(roundImage(Avatars.group(this,chat,dp(size))),new FrameLayout.LayoutParams(-1,-1));box.setContentDescription(Avatars.groupLabel(chat));return box;}
        Bitmap b=photo(chat,dp(size));
        if(b!=null){box.addView(roundImage(b),new FrameLayout.LayoutParams(-1,-1));return box;}
        box.setBackground(oval(avatarColor(chat)));
        if(chat!=null&&PairedProtocol.other(chat)==null&&chat.optBoolean("isGroupChat")){
            ImageView people=new ImageView(this);people.setImageResource(R.drawable.ic_people);people.setImageTintList(ColorStateList.valueOf(Color.WHITE));
            int pad=dp(size/4f);people.setPadding(pad,pad,pad,pad);box.addView(people,new FrameLayout.LayoutParams(-1,-1));return box;}
        TextView letter=text(PairedProtocol.initial(chat==null?"":PairedProtocol.title(chat)),Math.round(size*0.42f),Color.WHITE,false);letter.setGravity(Gravity.CENTER);
        box.addView(letter,new FrameLayout.LayoutParams(-1,-1));return box;
    }
    /** A soft press ripple in the text color (the old list selector flashed yellow on some phones). */
    /** Press feedback without a highlight box: the item dims a little while your finger is on it. */
    static void pressable(View v){v.setBackground(null);pressDim(v);}
    /** The same dimming on press, for something that keeps its own background (a round button). */
    static void pressDim(View v){android.animation.StateListAnimator dim=new android.animation.StateListAnimator();
        dim.addState(new int[]{android.R.attr.state_pressed},android.animation.ObjectAnimator.ofFloat(null,"alpha",0.55f).setDuration(70));
        dim.addState(new int[0],android.animation.ObjectAnimator.ofFloat(null,"alpha",1f).setDuration(160));v.setStateListAnimator(dim);}
    private ImageView roundImage(Bitmap b){ImageView img=new ImageView(this);img.setImageBitmap(b);img.setScaleType(ImageView.ScaleType.CENTER_CROP);
        img.setOutlineProvider(new ViewOutlineProvider(){@Override public void getOutline(View v,Outline o){o.setOval(0,0,v.getWidth(),v.getHeight());}});img.setClipToOutline(true);return img;}
    /** One person's photo, or their initial on their Google color. */
    private View personAvatar(JSONObject p,String name,int size){
        FrameLayout box=new FrameLayout(this);box.setLayoutParams(new LinearLayout.LayoutParams(dp(size),dp(size)));String id=PairedProtocol.participantID(p);Bitmap b=null;
        if(!id.isEmpty())b=Avatars.face(this,id,dp(size));
        if(b!=null){box.addView(roundImage(b),new FrameLayout.LayoutParams(-1,-1));return box;}
        box.setBackground(oval(PairedProtocol.color(p==null?"":p.optString("avatarHexColor"),Avatars.fallbackColor(name))));
        // Known only by their number: a person outline, not the number's first digit.
        if(ContactSearch.numberLike(name)){ImageView who=new ImageView(this);who.setImageResource(R.drawable.ic_person);who.setImageTintList(ColorStateList.valueOf(Color.WHITE));int pad=Math.round(dp(size)*0.22f);who.setPadding(pad,pad,pad,pad);box.addView(who,new FrameLayout.LayoutParams(-1,-1));return box;}
        TextView letter=text(PairedProtocol.initial(name),Math.round(size*0.42f),Color.WHITE,false);letter.setGravity(Gravity.CENTER);box.addView(letter,new FrameLayout.LayoutParams(-1,-1));return box;}
    /** Photos for everyone in a group, for the details screen and reaction lists. */
    private void requestMemberPhotos(JSONObject c,Runnable after){
        if(!PairedService.ready())return;List<String> ids=new ArrayList<>();
        for(JSONObject p:PairedProtocol.members(c)){String id=PairedProtocol.participantID(p);if(id.isEmpty()||photosRequested.contains(id)||Avatars.file(this,id).isFile())continue;photosRequested.add(id);ids.add(id);if(ids.size()==25)break;}
        if(!ids.isEmpty())PairedService.loadPhotos(ids,(v,e)->{if(e.isEmpty())after.run();});}
    /** Full-size photos from the phone's contacts (when allowed), looked up in the background. */
    private final Set<String> phoneChecked=new HashSet<>();
    private void phonePhotos(List<JSONObject> chats){if(!Avatars.canUsePhonePhotos(this))return;List<String[]> todo=new ArrayList<>();
        for(JSONObject c:chats)for(JSONObject p:PairedProtocol.members(c)){String id=PairedProtocol.participantID(p),n=PairedProtocol.number(p);if(!id.isEmpty()&&!n.isEmpty()&&phoneChecked.add(id))todo.add(new String[]{id,n});}
        if(todo.isEmpty())return;
        decoder.execute(()->{boolean changed=false;for(String[] t:todo)changed|=Avatars.fromPhone(this,t[0],t[1]);if(!changed)return;
            ui.post(()->{rowCache.clear();PairedService.refreshConversationIcons();if(screen.equals("inbox"))renderInbox();else if(screen.equals("chat"))renderMessages(false);});});}
    private void askContactPhotos(){android.content.SharedPreferences prefs=getSharedPreferences("paired",MODE_PRIVATE);
        if(Avatars.canUsePhonePhotos(this)||prefs.getBoolean("asked_contacts",false))return;prefs.edit().putBoolean("asked_contacts",true).apply();
        new AlertDialog.Builder(this).setTitle("Sharper contact photos?").setMessage("Google only sends small photos. Message Center can use the full-size photos from your phone's contacts for chats, bubbles, notifications, and the widget. They stay on this phone.")
            .setPositiveButton("Allow",(d,w)->requestPermissions(new String[]{Manifest.permission.READ_CONTACTS},CONTACTS_PERMISSION)).setNegativeButton("Not now",null).show();}
    /** Requests contact photos once per launch for one-to-one chats that do not have one cached. */
    private void requestPhotos(List<JSONObject> chats){
        phonePhotos(chats);
        if(!PairedService.ready())return;List<String> ids=new ArrayList<>();
        outer:for(JSONObject c:chats){List<JSONObject> people=Avatars.isGroup(c)?Avatars.groupMembers(c):java.util.Collections.singletonList(PairedProtocol.other(c));
            for(int i=0;i<Math.min(3,people.size());i++){String id=PairedProtocol.participantID(people.get(i));
                if(id.isEmpty()||photosRequested.contains(id)||Avatars.file(this,id).isFile())continue;photosRequested.add(id);ids.add(id);if(ids.size()==25)break outer;}}
        if(ids.isEmpty())return;
        PairedService.loadPhotos(ids,(v,e)->{if(!e.isEmpty())return;PairedService.refreshConversationIcons();if(screen.equals("inbox"))renderInbox();else if(screen.equals("chat"))renderMessages(false);});
    }

    // ---- Time labels ----
    // Made once per screen: building a date format is slow, and the inbox needs one per row.
    private java.text.DateFormat timeFormat,weekdayFormat,monthDayFormat,dateFormat;
    private String timeOfDay(long t){if(timeFormat==null)timeFormat=DateFormat.getTimeFormat(this);return timeFormat.format(new Date(t));}
    private String inboxStamp(long t){
        switch(InboxOrder.stamp(t,System.currentTimeMillis(),TimeZone.getDefault())){
            case TIME:return timeOfDay(t);
            case WEEKDAY:if(weekdayFormat==null)weekdayFormat=new SimpleDateFormat("EEE",Locale.getDefault());return weekdayFormat.format(new Date(t));
            case MONTH_DAY:if(monthDayFormat==null)monthDayFormat=new SimpleDateFormat(DateFormat.getBestDateTimePattern(Locale.getDefault(),"MMMd"),Locale.getDefault());return monthDayFormat.format(new Date(t));
            default:if(dateFormat==null)dateFormat=DateFormat.getDateFormat(this);return dateFormat.format(new Date(t));
        }
    }
    private String separatorStamp(long t){
        InboxOrder.Stamp s=InboxOrder.stamp(t,System.currentTimeMillis(),TimeZone.getDefault());
        return s==InboxOrder.Stamp.TIME?timeOfDay(t):inboxStamp(t)+" • "+timeOfDay(t);
    }

    // ---- Inbox ----
    private void openUnread(){if(login!=null)destroyLogin();EdgePanel.close();getIntent().setAction(null);folder=1;unknownOnly=false;promoOnly=false;needsReplyOnly=false;unreadOnly=true;query="";inbox();}
    void inbox(){if(bubble()){if(!chatId.isEmpty())thread(chatId);else finish();return;}long perfAll=Perf.start(),perf=perfAll;remember();chatId="";replyId="";base("inbox");searchedFor="";Perf.end("inbox: base",perf);perf=Perf.start();
        if(folder!=1){unknownOnly=false;promoOnly=false;needsReplyOnly=false;unreadOnly=false;}
        LinearLayout bar=row();TextView title=text(folder==2?"Archived":folder==3?"Blocked & spam":unreadOnly?"Unread":unknownOnly?"Unknown senders":promoOnly?"Promotions":needsReplyOnly?"Needs a reply":"Messages",unreadOnly?24:26,ink,false);Fonts.area(title,"titles");title.setPadding(dp(folder!=1||unknownOnly||promoOnly||needsReplyOnly||unreadOnly?8:4),0,0,0);
        if(folder!=1||unknownOnly||promoOnly||needsReplyOnly||unreadOnly)bar.addView(icon(R.drawable.ic_back,ink,"Back",()->{folder=1;unknownOnly=false;promoOnly=false;needsReplyOnly=false;unreadOnly=false;inbox();}));
        // The title, with how many messages are waiting to be read across your conversations beside it.
        LinearLayout heading=row();heading.setGravity(Gravity.CENTER_VERTICAL);heading.addView(title);
        unreadBadge=text("",14,onFab,true);unreadBadge.setGravity(Gravity.CENTER);unreadBadge.setMinWidth(dp(28));unreadBadge.setPadding(dp(9),dp(3),dp(9),dp(3));unreadBadge.setBackground(shape(fab,14));unreadBadge.setVisibility(View.GONE);
        LinearLayout.LayoutParams ubl=new LinearLayout.LayoutParams(-2,-2);ubl.setMarginStart(dp(10));heading.addView(unreadBadge,ubl);
        bar.addView(heading,new LinearLayout.LayoutParams(0,-2,1));updateUnreadBadge();
        if(new SessionVault(this).exists()){bar.addView(icon(R.drawable.ic_search,ink,"Search",this::toggleSearch));bar.addView(icon(R.drawable.ic_more,ink,"More options",null));
            View more=bar.getChildAt(bar.getChildCount()-1);pressable(more);more.setOnClickListener(this::inboxMenu);}
        root.addView(bar,new LinearLayout.LayoutParams(-1,dp(unreadOnly?56:64)));connection();
        if(!new SessionVault(this).exists()){
            note(root,"Connect to Google Messages\n\nSign in with the Google account your phone's Google Messages uses. Your texts come straight from Google to this app; there's no server in between. Google Messages stays your default texting app.");
            root.addView(button("Connect Google Messages",true,this::signIn));gap(root,12);
            note(root,"Your conversations load after you connect. Older history comes in pages, as far back as your phone shares it.");return;
        }
        if(folder==1){TextView follow=text(needsReplyOnly||unreadOnly?"All conversations  ›":"Needs a reply  ›",14,muted,false);follow.setPadding(dp(16),dp(10),dp(16),dp(10));follow.setOnClickListener(v->{needsReplyOnly=unreadOnly?false:!needsReplyOnly;unreadOnly=false;unknownOnly=false;promoOnly=false;inbox();});root.addView(follow);}
        if(hasIncoming())root.addView(shareBanner());
        else if(folder==1&&showBatteryCard())root.addView(batteryCard=batteryBanner());
        searchRow=row();EditText search=input("Search conversations");search.setSingleLine(true);search.setText(query);searchField=search;
        // A back arrow at its start closes the search (so does Back); the ✕ at its end empties it.
        FrameLayout searchBox=(FrameLayout)clearable(search);search.setPaddingRelative(dp(48),search.getPaddingTop(),search.getPaddingEnd(),search.getPaddingBottom());
        searchBox.addView(icon(R.drawable.ic_back,muted,"Close search",this::closeSearch),new FrameLayout.LayoutParams(dp(44),dp(44),Gravity.START|Gravity.CENTER_VERTICAL));
        searchRow.addView(searchBox,new LinearLayout.LayoutParams(-1,-2));
        searchRow.setVisibility(query.isEmpty()?View.GONE:View.VISIBLE);root.addView(searchRow);
        // Search filters: tap to add or remove; they work with or without words.
        searchChips=row();HorizontalScrollView chipScroll=new HorizontalScrollView(this);chipScroll.setHorizontalScrollBarEnabled(false);chipScroll.addView(searchChips);chipScroll.setPadding(0,dp(6),0,dp(2));
        searchRow.setOrientation(LinearLayout.VERTICAL);searchRow.addView(chipScroll);
        String[][] filters={{"Photos","has:photo"},{"Links","has:link"},{"Last 7 days","last:7d"},{"Last 30 days","last:30d"},{"From…","from:"}};
        for(String[] f:filters){TextView chip=text(f[0],14,ink,false);chip.setPadding(dp(14),dp(8),dp(14),dp(8));chip.setBackground(shape(surface,18));
            LinearLayout.LayoutParams cl=new LinearLayout.LayoutParams(-2,-2);cl.setMarginEnd(dp(8));searchChips.addView(chip,cl);
            chip.setOnClickListener(v->{if(f[1].equals("from:")){pickFromFilter(search);return;}String t=search.getText().toString();
                String next=t.contains(f[1])?t.replace(f[1],"").replaceAll("\\s+"," ").trim():(t.replaceAll("last:\\d+d","").trim()+" "+f[1]).trim();search.setText(next);search.setSelection(next.length());});}
        search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int st,int c,int a){}public void onTextChanged(CharSequence s,int st,int b,int c){query=s.toString();ui.removeCallbacks(searchTyped);ui.postDelayed(searchTyped,query.isEmpty()?0:120);}public void afterTextChanged(Editable e){}});
        scroll=new InboxScrollView(this);scroll.setVerticalScrollBarEnabled(false);items=vertical();items.setPadding(0,dp(4),0,dp(96));scroll.addView(items);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        scroll.setOnScrollChangeListener((v,x,y,ox,oy)->{View child=scroll.getChildAt(0);if(child!=null&&y+scroll.getHeight()>=child.getHeight()-dp(200))loadOlderChats();});
        TextView start=new TextView(this);start.setText("Start chat");start.setTextSize(16);start.setTextColor(onFab);start.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        start.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_chat,0,0,0);start.setCompoundDrawableTintList(ColorStateList.valueOf(onFab));start.setCompoundDrawablePadding(dp(12));
        start.setGravity(Gravity.CENTER_VERTICAL);start.setPadding(dp(20),0,dp(24),0);start.setBackground(shape(fab,18));start.setElevation(dp(3));start.setOnClickListener(v->newMessage());
        FrameLayout.LayoutParams fl=new FrameLayout.LayoutParams(-2,dp(56),Gravity.BOTTOM|Gravity.END);fl.setMargins(0,0,dp(16),dp(16));frame.addView(start,fl);
        // Back from a chat (or Settings): the same rows in view, or the top if you replied (that chat moved up).
        if(inboxScrollY>0&&inboxKey.equals(inboxKey())&&!repliedSinceInbox){inboxRestore=inboxBack;inboxRestoreY=inboxScrollY;}
        inboxBack=null;inboxScrollY=-1;repliedSinceInbox=false;Perf.end("inbox: screen",perf);
        renderInbox();refreshInbox(false);if(pickingChats())showChatPickBar();Perf.end("inbox: total",perfAll);
    }
    private int inboxScrollY=-1;private String inboxKey="";private boolean repliedSinceInbox;
    // ---- Inbox: the rows you're looking at stay still when the list changes around them ----
    /** A chat row on screen: its conversation, how far below the top of the list it starts, and its newest message's time when drawn. */
    private static final class RowSpot{final String id;final int offset;final long time;RowSpot(String id,int offset,long time){this.id=id;this.offset=offset;this.time=time;}}
    private String drawnInboxKey="";private android.view.ViewTreeObserver.OnPreDrawListener inboxPlacing;
    private List<RowSpot> inboxSpots,inboxBack,inboxRestore;private int inboxRestoreY;
    /** The chat rows on screen, top first, or null at the top of the list (where a chat that moves up should come into view). */
    private List<RowSpot> inboxRowsNow(){if(scroll==null||items==null)return null;int y=scroll.getScrollY();if(y<=0)return null;List<RowSpot> on=new ArrayList<>();
        for(int i=0;i<items.getChildCount()&&on.size()<4;i++){View v=items.getChildAt(i);Object id=v.getTag(R.id.chat_row);if(id==null||v.getBottom()<=y)continue;if(v.getTop()>=y+scroll.getHeight())break;
            Object t=v.getTag(R.id.chat_time);on.add(new RowSpot((String)id,v.getTop()-y,t instanceof Long?(Long)t:0L));}
        return on.isEmpty()?null:on;}
    /** Where the inbox is now, counting a redraw that hasn't been laid out yet. */
    private List<RowSpot> inboxSpotNow(){return inboxPlacing!=null?inboxSpots:inboxRowsNow();}
    /**
     * After a redraw, puts the first of these rows that's still there back where it was. A row
     * whose chat just got a message is skipped: it moved to the top, and the rows around it are
     * what you were looking at. Nothing to anchor to: fallbackY, if any.
     */
    private void placeInbox(List<RowSpot> keep,int fallbackY){ScrollView sv=scroll;android.view.ViewTreeObserver.OnPreDrawListener[] once=new android.view.ViewTreeObserver.OnPreDrawListener[1];
        once[0]=()->{sv.getViewTreeObserver().removeOnPreDrawListener(once[0]);if(inboxPlacing!=once[0])return true;inboxPlacing=null;inboxSpots=null;
            if(scroll!=sv||!screen.equals("inbox"))return true;Map<String,View> rows=new HashMap<>();
            for(int i=0;i<items.getChildCount();i++){View v=items.getChildAt(i);Object id=v.getTag(R.id.chat_row);if(id!=null)rows.put((String)id,v);}
            for(RowSpot s:keep){View v=rows.get(s.id);Object t=v==null?null:v.getTag(R.id.chat_time);
                if(v==null||(t instanceof Long&&(Long)t!=s.time))continue;moveTo(sv,Math.max(0,v.getTop()-s.offset));return true;}
            if(fallbackY>0)moveTo(sv,fallbackY);return true;};
        inboxSpots=keep;inboxPlacing=once[0];sv.getViewTreeObserver().addOnPreDrawListener(once[0]);}
    /** Moves a list to y. If that's a real move, a fling still running is stopped, since it would pull the list straight back. */
    private static void moveTo(ScrollView sv,int y){int from=sv.getScrollY();sv.scrollTo(0,y);if(Math.abs(sv.getScrollY()-from)>1)sv.fling(0);}
    /** Keeps the message you're reading still while things above it change height (see keepSpot). */
    private boolean keepPlace(){
        if(keepSpot==null||placing!=null||pinnedBottom||!screen.equals("chat")||scroll==null||items==null||!scroll.isLaidOut())return true;
        View v=messageViews.get(keepSpot.id);if(v==null||v.getParent()!=items)return true;
        int want=Math.max(0,v.getTop()-keepSpot.offset);if(Math.abs(want-scroll.getScrollY())>1)scroll.scrollTo(0,want);return true;}
    private boolean needsReplyOnly,unreadOnly;
    private String inboxKey(){return folder+"|"+unknownOnly+"|"+promoOnly+"|"+needsReplyOnly+"|"+unreadOnly+"|"+query;}
    private boolean needsReply(JSONObject c){String id=c.optString("conversationID");return NeedsReply.pending(store.replyBoundary(id,c),c,chatSettings.replyDismissed(id),chatSettings.replySnoozed(id),System.currentTimeMillis());}
    private void replyFollowUp(JSONObject c){String id=c.optString("conversationID");long latest=NeedsReply.incoming(store.replyBoundary(id,c),c);
        String[] choices={"Mark handled","Show in this list in 1 hour","Show tomorrow","Show in 3 days","Clear follow-up snooze / handled mark"};
        List<Runnable> actions=new ArrayList<>();
        for(int i=0;i<choices.length;i++){int which=i;actions.add(()->{long now=System.currentTimeMillis();if(which==0)chatSettings.dismissReply(id,latest);
            else if(which==4){chatSettings.dismissReply(id,0);chatSettings.snoozeReply(id,0);}else chatSettings.snoozeReply(id,now+(which==1?3_600_000L:which==2?86_400_000L:3*86_400_000L));
            if(screen.equals("inbox"))renderInbox();else if(screen.equals("details"))details();});}
        menuSheet("Needs a reply",java.util.Arrays.asList(choices),actions);}
    /** From the side panel's search: the inbox, with its search open and the keyboard up. */
    void openSearch(){if(bubble())return;if(!screen.equals("inbox"))inbox();
        ui.postDelayed(()->{if(searchRow!=null&&searchRow.getVisibility()!=View.VISIBLE)toggleSearch();else if(searchRow!=null&&searchField!=null){EditText field=searchField;field.requestFocus();getSystemService(InputMethodManager.class).showSoftInput(field,0);}},150);}
    private void closeSearch(){if(searchRow!=null&&searchRow.getVisibility()==View.VISIBLE)toggleSearch();}
    private void toggleSearch(){if(searchRow==null||searchField==null)return;boolean show=searchRow.getVisibility()!=View.VISIBLE;searchRow.setVisibility(show?View.VISIBLE:View.GONE);
        EditText field=searchField;if(show){field.requestFocus();getSystemService(InputMethodManager.class).showSoftInput(field,0);}else{field.setText("");hideKeyboard(field);}}
    /**
     * The inbox's ⋮ menu, as a sheet like a chat's: how many conversations and unread up top, the
     * other lists as tiles with their counts (the one you're in is highlighted; tap it to go back
     * to all conversations), then Mark as read and Refresh, and Settings on its own.
     */
    private Dialog inboxMenu(View anchor){Dialog[] d=new Dialog[1];java.util.function.Function<Runnable,Runnable> closing=r->()->{if(d[0]!=null)d[0].dismiss();r.run();};
        List<JSONObject> inboxChats=store.chats("",1);inboxChats.removeIf(c->pendingDeletes.contains(c.optString("conversationID")));
        int unread=0,unknown=0;for(JSONObject c:inboxChats){if(chatSettings.unread(c))unread++;if(unknownSender(c))unknown++;}
        int archived=store.chats("",2).size(),spam=store.chats("",3).size(),stars=starred.all().size();
        LinearLayout content=vertical();
        LinearLayout top=vertical();top.setPadding(dp(6),0,dp(6),dp(16));TextView title=text("Messages",22,ink,true);top.addView(title);
        TextView line=text(inboxChats.size()+(inboxChats.size()==1?" conversation":" conversations")+" \u00b7 "+(unread==0?"all read":unread+" unread"),13,muted,false);line.setPadding(0,dp(2),0,0);top.addView(line);content.addView(top);
        // The other lists, with how much is in each.
        boolean archivedHere=folder==2,spamHere=folder==3,unknownHere=folder==1&&unknownOnly,starredHere=screen.equals("starred");
        Runnable allChats=()->{folder=1;unknownOnly=false;promoOnly=false;needsReplyOnly=false;unreadOnly=false;inbox();};
        LinearLayout tiles=row();
        menuTile(tiles,R.drawable.ic_archive,"Archived",archived,archivedHere,closing.apply(archivedHere?allChats:()->{folder=2;unknownOnly=false;promoOnly=false;needsReplyOnly=false;unreadOnly=false;inbox();}));
        menuTile(tiles,R.drawable.ic_star,"Starred",stars,starredHere,closing.apply(starredHere?allChats:this::starredScreen));
        menuTile(tiles,R.drawable.ic_person,"Unknown",unknown,unknownHere,closing.apply(unknownHere?allChats:()->{folder=1;unknownOnly=true;promoOnly=false;needsReplyOnly=false;unreadOnly=false;inbox();}));
        menuTile(tiles,R.drawable.ic_block,"Spam",spam,spamHere,closing.apply(spamHere?allChats:()->{folder=3;unknownOnly=false;promoOnly=false;needsReplyOnly=false;unreadOnly=false;inbox();}));
        content.addView(tiles,new LinearLayout.LayoutParams(-1,-2));gap(content,14);
        LinearLayout actions=menuGroup(content);
        menuRow(actions,R.drawable.ic_bell,0xff8b5cf6,"Unread conversations",unread+" unread",false,closing.apply(this::openUnread));
        if(unread>0)menuRow(actions,R.drawable.ic_done_all,0xff3b82f6,"Mark all as read",unread+" unread",false,closing.apply(this::markAllRead));
        else{LinearLayout done=menuLine(R.drawable.ic_done_all,0xff3b82f6,"Mark all as read",false);TextView v=text("All read",14,muted,false);done.addView(v);done.setAlpha(0.55f);done.setContentDescription("Mark all as read: all read");addSettingRow(actions,done);}
        menuRow(actions,R.drawable.ic_refresh,0xff14b8a6,"Refresh from Google",null,false,closing.apply(()->{if(!screen.equals("inbox"))allChats.run();refreshInbox(true);}));
        gap(content,12);
        int recipes=recipeBox.count();LinearLayout keep=menuGroup(content);
        menuRow(keep,R.drawable.ic_recipe,0xfff97316,"Recipe box",recipes==0?"Recipes people send you":recipes==1?"1 recipe":recipes+" recipes",false,closing.apply(()->recipeBoxScreen("")));
        gap(content,12);
        LinearLayout more=menuGroup(content);menuRow(more,R.drawable.ic_settings,0xff64748b,"Settings","",false,closing.apply(this::openSettings));
        content.setPadding(dp(3),0,dp(3),dp(8));ScrollView sc=new ScrollView(this);sc.setVerticalScrollBarEnabled(false);sc.addView(content);
        View focused=getCurrentFocus();if(focused!=null)hideKeyboard(focused);
        d[0]=sheet(sc,WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);return d[0];}
    private void refreshInbox(boolean force){if(!PairedService.ready()||isBusy())return;long now=System.currentTimeMillis();if(!force&&now-lastInboxRefresh<30_000)return;lastInboxRefresh=now;loadChats(false);}
    private void loadOlderChats(){if(isBusy()||!PairedService.ready())return;if(store.page("folder:"+folder,false).isEmpty())return;loadChats(true);}
    private void renderInbox(){if(items==null||!screen.equals("inbox"))return;
        // Replacing a touched row cancels Android's gesture; restoring an anchor also stops a fling.
        // Coalesce live updates until the finger is up and scrolling has actually settled.
        if(scroll instanceof InboxScrollView&&((InboxScrollView)scroll).deferUpdate(this::renderInbox))return;
        // Note the rows on screen first, so a chat moving to the top doesn't slide the ones you're looking at.
        boolean same=inboxKey().equals(drawnInboxKey);drawnInboxKey=inboxKey();List<RowSpot> keep=same?inboxSpotNow():null;int fallbackY=0;
        if(inboxPlacing!=null){scroll.getViewTreeObserver().removeOnPreDrawListener(inboxPlacing);inboxPlacing=null;}
        if(inboxRestoreY>0){keep=inboxRestore;fallbackY=inboxRestoreY;inboxRestore=null;inboxRestoreY=0;}
        long perf=Perf.start();items.removeAllViews();Perf.end("inbox: clear",perf);perf=Perf.start();
        SmartText.Search filtered=SmartText.parseSearch(query);boolean filtering=SmartText.hasFilters(filtered);
        List<JSONObject> chats=filtering?new ArrayList<>():InboxOrder.sort(store.chats(query,folder),chatSettings::pinned);
        if(needsReplyOnly)chats.removeIf(c->!needsReply(c));
        if(unreadOnly)chats.removeIf(c->!chatSettings.unread(c));
        chats.removeIf(c->pendingDeletes.contains(c.optString("conversationID")));
        if(unknownOnly){List<JSONObject> unknown=new ArrayList<>();for(JSONObject c:chats)if(unknownSender(c))unknown.add(c);chats=unknown;}
        // Promotions (texts from short codes like 28302) get their own list, unless you turned that off.
        List<JSONObject> promos=new ArrayList<>();
        if(promoOnly){List<JSONObject> only=new ArrayList<>();for(JSONObject c:chats)if(promotion(c))only.add(c);chats=only;}
        else if(folder==1&&!unknownOnly&&!needsReplyOnly&&!unreadOnly&&query.trim().isEmpty()&&promotionsSeparate()){for(JSONObject c:chats)if(promotion(c))promos.add(c);chats.removeAll(promos);}
        noChatHits=chats.isEmpty()&&promos.isEmpty();listedChats.clear();for(JSONObject c:chats)listedChats.add(c.optString("conversationID"));
        // While searching, an empty chat list says nothing: the message results below speak for it.
        if(chats.isEmpty()&&promos.isEmpty()&&!filtering&&query.trim().isEmpty()){TextView empty=text(PairedService.ready()?(query.isEmpty()?(unreadOnly?"No unread conversations.":needsReplyOnly?"All caught up in your synced conversations.":promoOnly?"No promotions.":"No conversations here yet."):"No chats with that name."):"Your conversations will appear once the connection is ready.",15,muted,false);
            empty.setGravity(Gravity.CENTER);empty.setPadding(dp(24),dp(48),dp(24),dp(24));items.addView(empty);}
        Perf.end("inbox: read",perf);perf=Perf.start();
        if(autoReplyActive())items.addView(autoReplyBanner());
        // Pinned chats sit in a grid at the top (three across), like iPhone Messages; the rest are rows.
        boolean grid=folder==1&&!unknownOnly&&!needsReplyOnly&&!unreadOnly&&query.trim().isEmpty();List<JSONObject> pins=new ArrayList<>();
        if(grid)for(JSONObject c:chats)if(chatSettings.pinned(c))pins.add(c);
        if(!pins.isEmpty()){View g=pinnedGrid(pins);g.setTag(R.id.chat_row,"\npinned");items.addView(g);}
        if(!promos.isEmpty())items.addView(promotionsRow(promos));
        for(JSONObject c:chats)if(pins.isEmpty()||!chatSettings.pinned(c)){View row=chatRow(c);row.setTag(R.id.chat_row,c.optString("conversationID"));row.setTag(R.id.chat_time,PairedProtocol.time(c));items.addView(row);}
        Perf.end("inbox: rows",perf);perf=Perf.start();if(!unreadOnly)renderNoteHits();renderMessageHits();updateUnreadBadge();
        String note=store.page("folder:"+folder,true);if(!chats.isEmpty()&&store.page("folder:"+folder,false).isEmpty()&&!note.isEmpty()){TextView end=text(note,12,muted,false);end.setGravity(Gravity.CENTER);end.setPadding(dp(16),dp(16),dp(16),dp(8));items.addView(end);}
        requestPhotos(chats);
        if(keep!=null||fallbackY>0)placeInbox(keep==null?new ArrayList<>():keep,fallbackY);Perf.end("inbox: rest",perf);
    }
    private View inboxRow(JSONObject c){
        String id=c.optString("conversationID");boolean unread=chatSettings.unread(c),pinned=chatSettings.pinned(c);String draft=drafts.getOrDefault(id,"").trim();
        LinearLayout entry=row();entry.setPadding(dp(4),dp(unreadOnly?7:9),dp(4),dp(unreadOnly?7:9));entry.setGravity(Gravity.CENTER_VERTICAL);
        // While picking several, a picked chat shows a check in place of its photo and a tinted row.
        boolean picking=pickingChats(),picked=pickedChats.contains(id);
        if(picked){entry.setBackground(shape((fab&0x00ffffff)|0x59000000,18));pressDim(entry);}else pressable(entry);
        entry.addView(picked?pickedMark(unreadOnly?36:46):avatar(c,unreadOnly?36:46));
        if(picking)entry.setContentDescription(PairedProtocol.title(c)+(picked?", selected":", not selected"));
        LinearLayout middle=vertical();middle.setPadding(dp(unreadOnly?10:14),0,dp(8),0);
        Birthdays.Birthday bday=Birthdays.forChat(this,c);boolean cake=bday!=null&&Birthdays.daysUntil(bday,java.time.LocalDate.now())==0;
        TextView title=text(PairedProtocol.title(c)+(cake?" \uD83C\uDF82":""),16,ink,unread);title.setTextSize(16.5f*textScale);title.setSingleLine(true);title.setEllipsize(TextUtils.TruncateAt.END);middle.addView(title);
        String snippet=Effects.preview(ChatText.withoutMediaEmoji(PairedProtocol.string(c.optJSONObject("latestMessage"),"displayContent")));boolean[] mine={PairedProtocol.latestFromMe(c)};
        // Google leaves the preview empty for some events (drafts, some reactions); fall back to the newest synced message.
        if(snippet.isEmpty()){JSONObject last=latestStored(id);if(last!=null)snippet=previewOf(last,c,mine);}
        // Google's preview of an iPhone reaction is its raw text ("❤️ to “…”"); show it as "Michael reacted ❤️ to “…”".
        else if(ChatText.tapback(snippet)!=null){String line=ChatText.reactionLine(mine[0]?"You":latestSenderFirst(c),snippet);if(line!=null){snippet=line;mine[0]=false;}}
        {String named=linkSnippet(snippet);if(named.equals(snippet))lookUpLinkName(c,snippet);snippet=named;}
        boolean placeholder=snippet.isEmpty()&&draft.isEmpty();if(placeholder){snippet="Open to load messages";mine[0]=false;}
        if(!draft.isEmpty())snippet="You: "+draft;else if(mine[0]&&!snippet.isEmpty())snippet="You: "+snippet;
        TextView preview=text(snippet,14,unread?ink:muted,unread);preview.setTextSize(14*textScale);if(unreadOnly)preview.setSingleLine(true);else preview.setMaxLines(2);preview.setEllipsize(TextUtils.TruncateAt.END);
        if(!draft.isEmpty()||placeholder)preview.setTypeface(Typeface.create(Typeface.DEFAULT,Typeface.ITALIC));
        gap(middle,2);middle.addView(preview);entry.addView(middle,new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout side=vertical();side.setGravity(Gravity.END|Gravity.TOP);
        long when=PairedProtocol.time(c);TextView stamp=text(!draft.isEmpty()?"Draft":(when>0?inboxStamp(when):""),12,unread?ink:muted,unread);
        if(!draft.isEmpty())stamp.setTypeface(Typeface.create(Typeface.DEFAULT,Typeface.ITALIC));
        // The time keeps its own width; a match-parent child here collapsed the column to the pin's width and wrapped the time.
        stamp.setSingleLine(true);LinearLayout.LayoutParams st=new LinearLayout.LayoutParams(-2,-2);st.gravity=Gravity.END;side.addView(stamp,st);
        if(chatSettings.muted(id)||chatSettings.snoozed(id)){boolean z=!chatSettings.muted(id);TextView quiet=text(z?"💤":"🔕",12,muted,false);quiet.setContentDescription(z?"Snoozed":"Muted");LinearLayout.LayoutParams ql=new LinearLayout.LayoutParams(-2,-2);ql.gravity=Gravity.END;ql.topMargin=dp(6);side.addView(quiet,ql);}
        if(pinned){ImageView pin=new ImageView(this);pin.setImageResource(R.drawable.ic_pin);pin.setImageTintList(ColorStateList.valueOf(muted));pin.setContentDescription("Pinned");
            LinearLayout.LayoutParams pl=new LinearLayout.LayoutParams(dp(18),dp(18));pl.gravity=Gravity.END;pl.topMargin=dp(unreadOnly?6:10);side.addView(pin,pl);}
        else if(unread){View dot=new View(this);dot.setBackground(oval(ChatTheme.of("default").accent(dark)));LinearLayout.LayoutParams dl=new LinearLayout.LayoutParams(dp(10),dp(10));dl.gravity=Gravity.END;dl.topMargin=dp(unreadOnly?6:12);side.addView(dot,dl);}
        entry.addView(side,new LinearLayout.LayoutParams(-2,-1));
        entry.setOnClickListener(v->{if(pickingChats())pickChat(id);else thread(id);});entry.setOnLongClickListener(v->{if(pickingChats())pickChat(id);else chatOptions(c);return true;});
        return entry;
    }
    private View pinnedGrid(List<JSONObject> pins){LinearLayout grid=vertical();grid.setPadding(0,dp(4),0,dp(10));
        for(int i=0;i<pins.size();i+=3){LinearLayout line=row();line.setGravity(Gravity.TOP);
            for(int k=i;k<i+3;k++){if(k<pins.size())line.addView(pinnedCell(pins.get(k)),new LinearLayout.LayoutParams(0,-2,1));else line.addView(new View(this),new LinearLayout.LayoutParams(0,1,1));}
            grid.addView(line);}
        View rule=new View(this);rule.setBackgroundColor((muted&0x00ffffff)|0x26000000);LinearLayout.LayoutParams rl=new LinearLayout.LayoutParams(-1,1);rl.setMargins(dp(8),dp(10),dp(8),0);grid.addView(rule,rl);
        return grid;}
    private View pinnedCell(JSONObject c){String id=c.optString("conversationID");boolean unread=chatSettings.unread(c),quiet=chatSettings.muted(id)||chatSettings.snoozed(id);
        LinearLayout cell=vertical();cell.setGravity(Gravity.CENTER_HORIZONTAL);cell.setPadding(dp(4),dp(10),dp(4),dp(8));
        FrameLayout face=new FrameLayout(this);face.addView(pickedChats.contains(id)?pickedMark(74):avatar(c,74),new FrameLayout.LayoutParams(dp(74),dp(74)));
        if(unread){View dot=new View(this);GradientDrawable d=oval(ChatTheme.of("default").accent(dark));d.setStroke(dp(3),bg);dot.setBackground(d);
            FrameLayout.LayoutParams dl=new FrameLayout.LayoutParams(dp(20),dp(20),Gravity.TOP|Gravity.END);face.addView(dot,dl);}
        else if(quiet){TextView q=text(chatSettings.muted(id)?"🔕":"💤",11,muted,false);q.setGravity(Gravity.CENTER);q.setBackground(oval(card));face.addView(q,new FrameLayout.LayoutParams(dp(24),dp(24),Gravity.BOTTOM|Gravity.END));}
        LinearLayout.LayoutParams fl=new LinearLayout.LayoutParams(dp(74),dp(74));cell.addView(face,fl);
        String title=PairedProtocol.title(c);boolean group=PairedProtocol.other(c)==null;String shown=group?title:PairedProtocol.firstName(PairedProtocol.other(c));if(shown.isEmpty())shown=title;
        TextView name=text(shown,13,unread?ink:muted,unread);name.setTextSize(13*textScale);name.setSingleLine(true);name.setEllipsize(TextUtils.TruncateAt.END);name.setGravity(Gravity.CENTER);name.setPadding(0,dp(6),0,0);
        cell.addView(name,new LinearLayout.LayoutParams(-1,-2));
        // Only the round photo opens the chat, and pressing it shrinks and dims the photo itself (no highlight box).
        face.setContentDescription(title+(unread?", unread":"")+", pinned");face.setOnClickListener(v->{if(pickingChats())pickChat(id);else thread(id);});face.setOnLongClickListener(v->{if(pickingChats())pickChat(id);else chatOptions(c);return true;});
        face.setOnTouchListener(roundPress(dp(37)));
        return cell;}
    /**
     * Touch handling for a round photo of the given radius: touches outside the circle do nothing,
     * and a press shrinks and dims the photo slightly instead of drawing a highlight.
     */
    private View.OnTouchListener roundPress(int radius){return (v,e)->{
        switch(e.getActionMasked()){
            case MotionEvent.ACTION_DOWN->{float dx=e.getX()-v.getWidth()/2f,dy=e.getY()-v.getHeight()/2f;
                if(dx*dx+dy*dy>(float)radius*radius)return true;
                v.animate().scaleX(0.92f).scaleY(0.92f).alpha(0.82f).setDuration(90).start();}
            case MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL->v.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(140).start();
            default->{}}
        return false;};}
    private JSONObject latestStored(String id){List<JSONObject> l=store.messages(id,5);for(int i=l.size()-1;i>=0;i--)if(!PairedProtocol.body(l.get(i)).isEmpty())return l.get(i);return null;}
    /** Inbox preview text for a synced message; mine[0] says whether to prefix "You: ". */
    private String previewOf(JSONObject m,JSONObject c,boolean[] mine){String body=PairedProtocol.body(m);boolean out=PairedProtocol.outgoing(m,c);
        String line=ChatText.reactionLine(out?"You":senderFirst(m,c),body);if(line!=null){mine[0]=false;return line;}
        mine[0]=out;String reply=ChatText.replyFallbackBody(body);return reply!=null?reply:body;}
    private String senderName(JSONObject m,JSONObject c){return PairedProtocol.person(c,m.optString("participantID"),m.optJSONObject("senderParticipant"));}
    /** First name of whoever sent a chat's latest message, from Google's chat preview. */
    private static String latestSenderFirst(JSONObject c){JSONObject other=PairedProtocol.other(c);if(other!=null){String f=PairedProtocol.firstName(other);if(!f.isEmpty())return f;}
        String n=PairedProtocol.string(c.optJSONObject("latestMessage"),"displayName").trim();return n.isEmpty()?"Someone":n.split("\\s+")[0];}
    private String senderFirst(JSONObject m,JSONObject c){return PairedProtocol.personFirst(c,m.optString("participantID"),m.optJSONObject("senderParticipant"));}
    /** Message text without an iPhone "Replied to a message:" prefix. */
    private static String displayBody(JSONObject m){String body=PairedProtocol.body(m),reply=ChatText.replyFallbackBody(body);return reply!=null?reply:body;}
    /**
     * Holding a chat in the list: who it is, the four you reach for most as tiles (pin, read or
     * unread, mute, archive), then reminders and where it opens, with Block and Delete set apart in
     * red. Looks like the chat's own ⋮ menu. Theme and read receipts are in Details.
     */
    private void chatOptions(JSONObject c){String id=c.optString("conversationID");boolean pinned=chatSettings.pinned(c),group=PairedProtocol.other(c)==null;
        boolean archived=c.optString("status").contains("ARCHIVED"),blocked=folder==3,unread=chatSettings.unread(c),isMuted=chatSettings.muted(id);
        LinearLayout content=vertical();Dialog[] d=new Dialog[1];java.util.function.Function<Runnable,Runnable> closing=r->()->{if(d[0]!=null)d[0].dismiss();r.run();};
        LinearLayout who=row();who.setPadding(dp(4),0,dp(4),dp(16));who.addView(avatar(c,52));
        LinearLayout names=vertical();names.setPadding(dp(14),0,dp(4),0);TextView title=text(PairedProtocol.title(c),19,ink,true);title.setSingleLine(true);title.setEllipsize(TextUtils.TruncateAt.END);names.addView(title);
        JSONObject other=PairedProtocol.other(c);String number=other==null?"":other.optString("formattedNumber",PairedProtocol.number(other)),kind=PairedProtocol.rcs(c)?"RCS":"SMS";
        TextView line=text(group?"Group \u00b7 "+(PairedProtocol.members(c).size()+1)+" people":(number.isEmpty()||number.equals(PairedProtocol.title(c))?kind:number+" \u00b7 "+kind),13,muted,false);
        line.setPadding(0,dp(2),0,0);names.addView(line);who.addView(names,new LinearLayout.LayoutParams(0,-2,1));content.addView(who);
        // Peek: the latest few messages, without marking the chat read.
        content.addView(peekCard(c,closing.apply(()->thread(id))),new LinearLayout.LayoutParams(-1,-2));gap(content,14);
        if(!blocked){
            LinearLayout tiles=row();
            menuTile(tiles,R.drawable.ic_pin,pinned?"Unpin":"Pin",closing.apply(()->togglePin(c)));
            menuTile(tiles,unread?R.drawable.ic_done_all:R.drawable.ic_chat,unread?"Read":"Unread",closing.apply(()->{if(unread){chatSettings.setMarkedUnread(id,false);chatSettings.markSeen(id,PairedProtocol.time(c));renderInbox();}else toggleUnread(id);}));
            menuTile(tiles,isMuted?R.drawable.ic_volume_on:R.drawable.ic_volume_off,isMuted?"Unmute":"Mute",closing.apply(()->toggleMute(id)));
            menuTile(tiles,R.drawable.ic_archive,archived?"Unarchive":"Archive",closing.apply(()->archive(c,!archived)));
            content.addView(tiles,new LinearLayout.LayoutParams(-1,-2));gap(content,14);
            LinearLayout later=menuGroup(content);JSONObject reminder=Reminders.forChat(this,id);
            if(reminder==null)menuRow(later,R.drawable.ic_clock,0xfff97316,"Remind me in 1 hour",null,false,closing.apply(()->remindChat(c,System.currentTimeMillis()+3_600_000L)));
            else menuRow(later,R.drawable.ic_clock,0xfff97316,"Reminder at "+timeOnly(reminder.optLong("at")),"Remove",false,closing.apply(()->{Reminders.remove(this,reminder.optString("id"));toast("Reminder removed");}));
            menuRow(later,R.drawable.ic_bell,0xff8b5cf6,"Snooze notifications",chatSettings.snoozed(id)?"Until "+snoozeLabel(id):"",false,closing.apply(()->snoozeMenu(id)));
            menuSwitch(later,R.drawable.ic_car,0xff64748b,"Show in Android Auto",!chatSettings.hiddenFromCar(id),on->showInCar(id,on));
            menuRow(later,R.drawable.ic_send,0xff0ea5e9,"Needs a reply","",false,closing.apply(()->replyFollowUp(c)));
            gap(content,12);LinearLayout places=menuGroup(content);
            menuRow(places,R.drawable.ic_check,0xff6366f1,"Select",null,false,closing.apply(()->pickChat(id)));
            menuRow(places,R.drawable.ic_chat,0xff14b8a6,"Open as bubble",null,false,closing.apply(()->openBubble(id)));
            menuRow(places,R.drawable.ic_info,0xff3b82f6,group?"Group details":"Details",null,false,closing.apply(()->{chatId=id;details();}));
            gap(content,12);}
        else{LinearLayout pick=menuGroup(content);menuRow(pick,R.drawable.ic_check,0xff6366f1,"Select",null,false,closing.apply(()->pickChat(id)));gap(content,12);}
        LinearLayout risky=menuGroup(content);
        menuRow(risky,R.drawable.ic_block,0xffef4444,blocked?"Unblock":"Block\u2026",null,!blocked,closing.apply(()->block(c)));
        menuRow(risky,R.drawable.ic_delete,0xffdc2626,"Delete conversation\u2026",null,true,closing.apply(()->deleteChat(c)));
        content.setPadding(dp(3),0,dp(3),dp(8));ScrollView sc=new ScrollView(this);sc.setVerticalScrollBarEnabled(false);sc.addView(content);
        d[0]=sheet(sc,WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);}
    /**
     * Peek: a chat's latest few messages, in the sheet you get by holding it in the list. Reading them
     * here doesn't mark the chat read: nothing is sent, and the unread dot stays. Tap to open the chat.
     */
    private View peekCard(JSONObject c,Runnable open){String id=c.optString("conversationID");boolean group=PairedProtocol.other(c)==null;
        LinearLayout box=vertical();box.setPadding(dp(12),dp(8),dp(12),dp(12));box.setBackground(shape(surface,20));
        List<JSONObject> saved=store.messages(id,12),shown=new ArrayList<>();
        for(int i=saved.size()-1;i>=0&&shown.size()<5;i--){JSONObject m=saved.get(i);if(!peekLine(m,c).isEmpty())shown.add(0,m);}
        if(shown.isEmpty()){String snippet=Effects.preview(ChatText.withoutMediaEmoji(PairedProtocol.string(c.optJSONObject("latestMessage"),"displayContent"))).trim();
            TextView none=text(snippet.isEmpty()?"Open the chat to load its messages.":snippet,14,snippet.isEmpty()?muted:ink,false);none.setPadding(dp(4),dp(4),dp(4),0);none.setMaxLines(4);none.setEllipsize(TextUtils.TruncateAt.END);box.addView(none);}
        String lastSender=null;
        for(JSONObject m:shown){boolean out=PairedProtocol.outgoing(m,c);
            if(group&&!out){String who=senderFirst(m,c);if(!who.equals(lastSender)){TextView name=text(who,12,muted,true);name.setPadding(dp(8),dp(6),0,0);box.addView(name);}lastSender=who;}else lastSender=null;
            TextView bubble=text(peekLine(m,c),14,out?onFab:ink,false);bubble.setTextSize(14*textScale);bubble.setMaxLines(3);bubble.setEllipsize(TextUtils.TruncateAt.END);
            bubble.setPadding(dp(12),dp(7),dp(12),dp(7));bubble.setBackground(shape(out?fab:card,16));
            LinearLayout.LayoutParams bl=new LinearLayout.LayoutParams(-2,-2);bl.gravity=out?Gravity.END:Gravity.START;bl.topMargin=dp(4);if(out)bl.setMarginStart(dp(40));else bl.setMarginEnd(dp(40));box.addView(bubble,bl);}
        if(chatSettings.unread(c)){TextView still=text("Still unread",12,muted,false);still.setPadding(dp(4),dp(8),0,0);box.addView(still);}
        box.setContentDescription("Latest messages from "+PairedProtocol.title(c)+". Tap to open the chat.");pressDim(box);box.setOnClickListener(v->open.run());return box;}
    /** One message's line in a peek: what it says, or what it carries ("📷 Photo") when it's only an attachment. */
    private String peekLine(JSONObject m,JSONObject c){boolean[] mine={false};String body=Effects.preview(ChatText.withoutMediaEmoji(previewOf(m,c,mine))).trim();
        if(!body.isEmpty())return linkSnippet(body);List<JSONObject> media=PairedProtocol.media(m);if(media.isEmpty())return "";String label=PairedProtocol.mediaLabel(media.get(0));
        String icon=label.equals("Photo")?"\uD83D\uDCF7 ":label.equals("Video")?"\uD83C\uDFA5 ":label.equals("Voice message")?"\uD83C\uDFA4 ":label.equals("GIF")?"":"\uD83D\uDCCE ";
        return icon+label+(media.size()>1?" +"+(media.size()-1):"");}
    /** A banner at that time about the chat, with its latest message (what notifications may show permitting). */
    private void remindChat(JSONObject c,long at){String id=c.optString("conversationID");JSONObject last=store.latestIncoming(id);
        String said=last==null?"":displayBody(last),who=last!=null&&PairedProtocol.other(c)==null?senderFirst(last,c)+": ":"";
        Reminders.add(this,id,"",PairedProtocol.title(c),said.isEmpty()?"Tap to open the chat":who+said,at);
        toast(getSystemService(android.app.AlarmManager.class).canScheduleExactAlarms()?"I'll remind you at "+timeOnly(at):"Reminder set. Allow \"Alarms & reminders\" for exact timing.");}
    private void openBubble(String id){String problem=PairedService.showBubble(this,id);if(!problem.isEmpty())toast(problem);}
    private void togglePin(JSONObject c){String id=c.optString("conversationID");boolean now=!chatSettings.pinned(c);chatSettings.setPinned(id,now);decoder.execute(()->Nudges.reschedule(this));
        toast(now?"Pinned to the top of Message Center":"Unpinned");if(screen.equals("inbox"))renderInbox();}
    /**
     * Colors for one chat, or (id "") for every chat. A chat can follow the all-chats colors ("Same as all
     * chats") or have its own, and its own colors can be made everyone's.
     */
    void chooseTheme(String id){boolean all=id.isEmpty();
        LinearLayout list=vertical();Dialog[] dialog=new Dialog[1];TextView heading=text(all?"Color for all chats":"Chat theme",18,ink,true);heading.setPadding(dp(8),0,dp(8),dp(6));list.addView(heading);
        if(all){TextView sub=text("Any chat can still have its own: ⋮ → Theme in that chat.",13,muted,false);sub.setPadding(dp(8),0,dp(8),dp(8));list.addView(sub);}
        boolean own=!all&&chatSettings.ownTheme(id);String current=own||all?chatSettings.theme(id).key:"";
        // This chat follows the colors every chat uses (until you pick its own).
        if(!all){ChatTheme every=ChatTheme.of(chatSettings.allTheme());LinearLayout r=row();r.setPadding(dp(16),dp(10),dp(16),dp(10));pressable(r);
            View swatch=new View(this);GradientDrawable sw=oval(every.bubble(dark));sw.setStroke(dp(3),every.accent(dark));swatch.setBackground(sw);r.addView(swatch,new LinearLayout.LayoutParams(dp(32),dp(32)));
            // Two lines, so the all-chats color ("Default") doesn't read as a second Default row.
            LinearLayout words=vertical();words.setPadding(dp(16),0,0,0);words.addView(text("Same as all chats",16,ink,!own));words.addView(text("Now "+every.label,13,muted,false));r.addView(words,new LinearLayout.LayoutParams(0,-2,1));
            if(!own)r.addView(text("✓",18,every.accent(dark),true));
            r.setOnClickListener(v->{chatSettings.sameAsAll(id);dialog[0].dismiss();themeChanged(id);});list.addView(r);
            TextView ownHeading=text("Or its own",13,muted,false);ownHeading.setPadding(dp(16),dp(10),dp(16),dp(2));list.addView(ownHeading);}
        for(ChatTheme t:ChatTheme.ALL){LinearLayout r=row();r.setPadding(dp(16),dp(10),dp(16),dp(10));pressable(r);
            View swatch=new View(this);GradientDrawable sw=oval(t.bubble(dark));sw.setStroke(dp(3),t.accent(dark));swatch.setBackground(sw);r.addView(swatch,new LinearLayout.LayoutParams(dp(32),dp(32)));
            TextView label=text(t.label,16,ink,t.key.equals(current));label.setPadding(dp(16),0,0,0);r.addView(label,new LinearLayout.LayoutParams(0,-2,1));
            if(t.key.equals(current))r.addView(text("✓",18,t.accent(dark),true));
            r.setOnClickListener(v->{dialog[0].dismiss();if(all)applyThemeToAll(t.key,"");else{chatSettings.setTheme(id,t.key);themeChanged(id);}});list.addView(r);}
        // Custom: any color, picked on the next sheet.
        {ChatTheme mine=chatSettings.theme(id);boolean on=(own||all)&&mine.custom();LinearLayout r=row();r.setPadding(dp(16),dp(10),dp(16),dp(10));pressable(r);
            View swatch=new View(this);GradientDrawable sw;if(on){sw=oval(mine.bubble(dark));sw.setStroke(dp(3),mine.accent(dark));}else{sw=new GradientDrawable();sw.setShape(GradientDrawable.OVAL);sw.setGradientType(GradientDrawable.SWEEP_GRADIENT);sw.setColors(RAINBOW);}
            swatch.setBackground(sw);r.addView(swatch,new LinearLayout.LayoutParams(dp(32),dp(32)));
            TextView label=text("Custom…",16,ink,on);label.setPadding(dp(16),0,0,0);r.addView(label,new LinearLayout.LayoutParams(0,-2,1));if(on)r.addView(text("✓",18,mine.accent(dark),true));
            r.setOnClickListener(v->{dialog[0].dismiss();customTheme(id);});list.addView(r);}
        if(all){dialog[0]=sheet(list);return;}
        // This chat's colors for every chat.
        if(own){ChatTheme mine=chatSettings.theme(id);TextView everyone=text("Use "+mine.label+" for all chats",15,BLUE,true);everyone.setPadding(dp(16),dp(12),dp(16),dp(12));pressable(everyone);
            everyone.setOnClickListener(v->{dialog[0].dismiss();applyThemeToAll(mine.key,id);});list.addView(everyone);}
        TextView bgHeading=text("Background",18,ink,true);bgHeading.setPadding(dp(8),dp(14),dp(8),dp(8));list.addView(bgHeading);
        HorizontalScrollView strip=new HorizontalScrollView(this);strip.setHorizontalScrollBarEnabled(false);LinearLayout tiles=row();tiles.setPadding(dp(8),0,dp(8),dp(8));strip.addView(tiles);list.addView(strip);
        String currentBg=chatSettings.background(id);
        tiles.addView(backgroundTile(null,"None",currentBg.isEmpty(),()->{dialog[0].dismiss();setChatBackground(id,"");}));
        for(String[] stock:STOCK_BACKGROUNDS){String value="stock:"+stock[0];tiles.addView(backgroundTile(stock[0],stock[1],currentBg.equals(value),()->{dialog[0].dismiss();setChatBackground(id,value);}));}
        tiles.addView(backgroundTile("photo:"+id,"Your photo…",currentBg.equals("photo"),()->{dialog[0].dismiss();pickBackgroundPhoto(id);}));
        dialog[0]=sheet(list);}
    /** Redraws what shows a chat's colors after they change ("" = all chats). */
    private void themeChanged(String id){if(screen.equals("chat")&&(id.isEmpty()||chatId.equals(id)))thread(chatId);else if(screen.equals("details"))details();else if(screen.equals("settings"))settings();}
    /**
     * Colors for every chat. If some chats have their own, asks whether those switch too (from a chat's
     * "Use … for all chats", that chat itself just follows along). Any chat can still be changed after.
     */
    private void applyThemeToAll(String key,String fromChat){List<String> others=chatSettings.ownThemes();others.remove(fromChat);String name=ChatTheme.of(key).label;
        Runnable done=()->{if(!fromChat.isEmpty())chatSettings.sameAsAll(fromChat);toast("All chats now use "+name+".");themeChanged("");};
        if(others.isEmpty()){chatSettings.themeAll(key,false);done.run();return;}
        new AlertDialog.Builder(this).setTitle("Use "+name+" for all chats?").setMessage(others.size()+(others.size()==1?" chat has its own colors.":" chats have their own colors.")+" Change "+(others.size()==1?"it":"them")+" to "+name+" too?")
            .setPositiveButton("Change all",(d,w)->{chatSettings.themeAll(key,true);done.run();})
            .setNegativeButton("Keep theirs",(d,w)->{chatSettings.themeAll(key,false);done.run();}).setNeutralButton("Cancel",null).show();}
    private static final int[] RAINBOW={0xffff3b30,0xffffcc00,0xff34c759,0xff00c7be,0xff007aff,0xffaf52de,0xffff2d55,0xffff3b30};
    /** A rounded slider track in these colors, left to right. */
    private GradientDrawable track(int... colors){GradientDrawable d=new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,colors);d.setCornerRadius(dp(7));return d;}
    private android.widget.SeekBar colorSlider(LinearLayout parent,String label,int max,int value){
        TextView name=text(label,13,muted,false);name.setPadding(dp(4),dp(12),0,dp(6));parent.addView(name);
        android.widget.SeekBar bar=new android.widget.SeekBar(this);bar.setMax(max);bar.setProgress(value);bar.setContentDescription(label);bar.setSplitTrack(false);bar.setMinHeight(dp(14));bar.setMaxHeight(dp(14));
        GradientDrawable thumb=oval(Color.WHITE);thumb.setStroke(dp(2),0x66000000);thumb.setSize(dp(26),dp(26));bar.setThumb(thumb);bar.setPadding(dp(14),dp(6),dp(14),dp(6));
        parent.addView(bar,new LinearLayout.LayoutParams(-1,dp(38)));return bar;}
    private static String hexOf(int color){return String.format("#%06X",color&0xffffff);}
    /** "#3366AA", "3366aa" or "#36A" as a color, or 0. */
    static int parseHex(String text){String t=text==null?"":text.trim();if(t.startsWith("#"))t=t.substring(1);
        if(t.length()==3)t=""+t.charAt(0)+t.charAt(0)+t.charAt(1)+t.charAt(1)+t.charAt(2)+t.charAt(2);
        if(!t.matches("[0-9A-Fa-f]{6}"))return 0;return 0xff000000|Integer.parseInt(t,16);}
    private List<Integer> recentCustomColors(){List<Integer> out=new ArrayList<>();for(String h:getSharedPreferences("paired",MODE_PRIVATE).getString("custom_colors","").split(",")){int c=parseHex(h);if(c!=0)out.add(c);}return out;}
    private void rememberCustomColor(int color){List<Integer> recent=recentCustomColors();recent.remove(Integer.valueOf(color|0xff000000));recent.add(0,color|0xff000000);
        StringBuilder b=new StringBuilder();for(int i=0;i<Math.min(6,recent.size());i++){if(b.length()>0)b.append(',');b.append(String.format("%06x",recent.get(i)&0xffffff));}
        getSharedPreferences("paired",MODE_PRIVATE).edit().putString("custom_colors",b.toString()).apply();}
    /**
     * A chat theme in any color: color, intensity and brightness sliders (or a color code), with a sample
     * chat that changes as you drag. Your bubbles are exactly the color picked here; the app works out a
     * matching shade for the other light/dark look, readable words, and a send button that stands out.
     */
    private void customTheme(String id){ChatTheme now=chatSettings.theme(id);int start=now.custom()?ChatTheme.customColor(now.key):now.bubble(dark);
        int[] picked={start};boolean[] syncing={false};Dialog[] dialog=new Dialog[1];
        LinearLayout content=vertical();TextView heading=text(id.isEmpty()?"Custom color for all chats":"Custom color",18,ink,true);heading.setPadding(dp(8),0,dp(8),dp(10));content.addView(heading);
        // A sample chat in this chat's colors: their bubble, yours, and the send button.
        LinearLayout sample=vertical();sample.setPadding(dp(14),dp(14),dp(14),dp(12));sample.setBackground(shape(bg,20));
        TextView theirs=text("What color is this?",15,ink,false);theirs.setPadding(dp(14),dp(9),dp(14),dp(9));theirs.setBackground(shape(surface,18));
        LinearLayout.LayoutParams thl=new LinearLayout.LayoutParams(-2,-2);thl.gravity=Gravity.START;sample.addView(theirs,thl);
        TextView mine=text("My new favorite",15,Color.WHITE,false);mine.setPadding(dp(14),dp(9),dp(14),dp(9));mine.setContentDescription("Preview of your bubble");
        LinearLayout.LayoutParams mil=new LinearLayout.LayoutParams(-2,-2);mil.gravity=Gravity.END;mil.topMargin=dp(8);sample.addView(mine,mil);
        LinearLayout box=row();box.setGravity(Gravity.CENTER_VERTICAL);TextView typing=text("RCS message",14,muted,false);typing.setPadding(dp(14),dp(10),dp(14),dp(10));typing.setBackground(shape(surface,20));
        box.addView(typing,new LinearLayout.LayoutParams(0,-2,1));ImageView send=new ImageView(this);send.setImageResource(R.drawable.ic_send);send.setPadding(dp(10),dp(10),dp(10),dp(10));send.setContentDescription("Preview of the send button");
        LinearLayout.LayoutParams sl=new LinearLayout.LayoutParams(dp(40),dp(40));sl.setMarginStart(dp(8));box.addView(send,sl);
        LinearLayout.LayoutParams bl=new LinearLayout.LayoutParams(-1,-2);bl.topMargin=dp(12);sample.addView(box,bl);content.addView(sample);
        float[] hsl=ChatTheme.hsl(start);
        android.widget.SeekBar hue=colorSlider(content,"Color",360,Math.round(hsl[0])),sat=colorSlider(content,"Intensity",100,Math.round(hsl[1]*100)),light=colorSlider(content,"Brightness",100,Math.round(hsl[2]*100));
        hue.setProgressDrawable(track(RAINBOW));
        EditText code=new EditText(this);code.setSingleLine(true);code.setTextColor(ink);code.setHintTextColor(muted);code.setHint("Color code, like #3366AA");code.setContentDescription("Color code");
        code.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS|InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);code.setTypeface(Typeface.MONOSPACE);code.setBackground(shape(surface,14));code.setPadding(dp(14),dp(10),dp(14),dp(10));
        LinearLayout.LayoutParams cl=new LinearLayout.LayoutParams(-1,-2);cl.topMargin=dp(14);content.addView(code,cl);
        Runnable refresh=()->{int c=picked[0];ChatTheme t=ChatTheme.custom(c,dark);float[] p=ChatTheme.hsl(c);
            mine.setBackground(shape(t.bubble(dark),18));mine.setTextColor(t.onBubble(dark));send.setBackground(oval(t.accent(dark)));send.setImageTintList(ColorStateList.valueOf(t.onAccent(dark)));
            sat.setProgressDrawable(track(ChatTheme.fromHsl(p[0],0f,p[2]),ChatTheme.fromHsl(p[0],1f,p[2])));
            light.setProgressDrawable(track(0xff000000,ChatTheme.fromHsl(p[0],p[1],0.5f),0xffffffff));
            if(!syncing[0]){syncing[0]=true;code.setText(hexOf(c));syncing[0]=false;}};
        android.widget.SeekBar.OnSeekBarChangeListener dragged=new android.widget.SeekBar.OnSeekBarChangeListener(){
            @Override public void onProgressChanged(android.widget.SeekBar b,int v,boolean byYou){if(!byYou||syncing[0])return;picked[0]=ChatTheme.fromHsl(hue.getProgress(),sat.getProgress()/100f,light.getProgress()/100f);refresh.run();}
            @Override public void onStartTrackingTouch(android.widget.SeekBar b){}
            @Override public void onStopTrackingTouch(android.widget.SeekBar b){}};
        hue.setOnSeekBarChangeListener(dragged);sat.setOnSeekBarChangeListener(dragged);light.setOnSeekBarChangeListener(dragged);
        // Sets the sliders to a color typed or tapped (the code box keeps what you typed).
        java.util.function.Consumer<Integer> choose=c->{picked[0]=c;float[] p=ChatTheme.hsl(c);syncing[0]=true;hue.setProgress(Math.round(p[0]));sat.setProgress(Math.round(p[1]*100));light.setProgress(Math.round(p[2]*100));refresh.run();syncing[0]=false;};
        code.addTextChangedListener(new TextWatcher(){@Override public void beforeTextChanged(CharSequence x,int a,int b,int c){}@Override public void onTextChanged(CharSequence x,int a,int b,int c){}
            @Override public void afterTextChanged(Editable e){if(syncing[0])return;int c=parseHex(e.toString());if(c!=0)choose.accept(c);}});
        List<Integer> recent=recentCustomColors();
        if(!recent.isEmpty()){TextView rl=text("Recent",13,muted,false);rl.setPadding(dp(4),dp(14),0,dp(6));content.addView(rl);LinearLayout dots=row();
            for(int c:recent){View dot=new View(this);GradientDrawable d=oval(c);d.setStroke(dp(1),0x33000000|(ink&0xffffff));dot.setBackground(d);dot.setContentDescription("Recent color "+hexOf(c));pressDim(dot);dot.setOnClickListener(v->{choose.accept(c);syncing[0]=true;code.setText(hexOf(c));syncing[0]=false;});
                LinearLayout.LayoutParams dl=new LinearLayout.LayoutParams(dp(34),dp(34));dl.setMarginEnd(dp(10));dots.addView(dot,dl);}
            content.addView(dots);}
        LinearLayout buttons=row();buttons.setGravity(Gravity.END);
        buttons.addView(button("Cancel",false,()->dialog[0].dismiss()));
        LinearLayout.LayoutParams ul=new LinearLayout.LayoutParams(-2,-2);ul.setMarginStart(dp(10));
        buttons.addView(button("Use color",true,()->{String key=ChatTheme.custom(picked[0],dark).key;rememberCustomColor(picked[0]);dialog[0].dismiss();
            if(id.isEmpty())applyThemeToAll(key,"");else{chatSettings.setTheme(id,key);themeChanged(id);}}),ul);
        LinearLayout.LayoutParams bul=new LinearLayout.LayoutParams(-1,-2);bul.topMargin=dp(18);content.addView(buttons,bul);
        refresh.run();ScrollView scroller=new ScrollView(this);scroller.addView(content);
        dialog[0]=sheet(scroller,WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);}
    // ---- Chat backgrounds ----
    /** Built-in backgrounds (made for this app; no outside images): resource name, label. */
    private static final String[][] STOCK_BACKGROUNDS={{"dusk","Dusk"},{"forest","Misty forest"},{"ocean","Ocean"},{"aurora","Aurora"},{"bokeh","City lights"},{"stars","Starry night"}};
    private static final Map<String,Bitmap> backgroundCache=new LinkedHashMap<>();private static final int PICK_BACKGROUND=94;private String backgroundFor="";
    private File backgroundFile(String id){return new File(new File(getFilesDir(),"backgrounds"),MediaCache.hash(id)+".jpg");}
    private int stockRes(String name){return getResources().getIdentifier("chat_bg_"+name,"drawable",getPackageName());}
    /** The picture behind a chat's messages, dimmed a little so timestamps and names stay readable. */
    private void addChatBackground(FrameLayout frame,String id){String value=chatSettings.background(id);if(value.isEmpty())return;
        ImageView bg=new ImageView(this);bg.setScaleType(ImageView.ScaleType.CENTER_CROP);frame.addView(bg,new FrameLayout.LayoutParams(-1,-1));
        View scrim=new View(this);scrim.setBackgroundColor(dark?0x66000000:0x80ffffff);frame.addView(scrim,new FrameLayout.LayoutParams(-1,-1));
        File photo=backgroundFile(id);String key=value.equals("photo")?value+":"+id+":"+photo.lastModified():value;
        synchronized(backgroundCache){Bitmap hit=backgroundCache.get(key);if(hit!=null){bg.setImageBitmap(hit);return;}}
        int w=getResources().getDisplayMetrics().widthPixels,h=getResources().getDisplayMetrics().heightPixels;
        decoder.execute(()->{Bitmap b=null;
            try{if(value.startsWith("stock:")){int res=stockRes(value.substring(6));if(res!=0)b=BitmapFactory.decodeResource(getResources(),res);}
                else if(value.equals("photo")&&photo.isFile())b=MediaCache.decodeToCover(photo,w,h,false);}catch(Throwable ignored){}
            if(b==null)return;Bitmap done=b;synchronized(backgroundCache){backgroundCache.put(key,done);while(backgroundCache.size()>2)backgroundCache.remove(backgroundCache.keySet().iterator().next());}
            bg.post(()->bg.setImageBitmap(done));});}
    private View backgroundTile(String source,String label,boolean current,Runnable pick){LinearLayout tile=vertical();tile.setGravity(Gravity.CENTER_HORIZONTAL);tile.setPadding(dp(4),0,dp(4),0);
        FrameLayout box=new FrameLayout(this);GradientDrawable frameShape=shape(surface,14);if(current)frameShape.setStroke(dp(3),BLUE);box.setBackground(frameShape);box.setPadding(dp(3),dp(3),dp(3),dp(3));
        ImageView img=new ImageView(this);img.setScaleType(ImageView.ScaleType.CENTER_CROP);
        img.setOutlineProvider(new ViewOutlineProvider(){@Override public void getOutline(View v,Outline o){o.setRoundRect(0,0,v.getWidth(),v.getHeight(),dp(11));}});img.setClipToOutline(true);box.addView(img,new FrameLayout.LayoutParams(-1,-1));
        if(source==null){TextView none=text("∅",22,muted,false);none.setGravity(Gravity.CENTER);box.addView(none,new FrameLayout.LayoutParams(-1,-1));}
        else if(source.startsWith("photo:")){File f=backgroundFile(source.substring(6));if(f.isFile())decoder.execute(()->{Bitmap b=MediaCache.decodeToCover(f,dp(64),dp(112),false);if(b!=null)img.post(()->img.setImageBitmap(b));});
            else{TextView plus=text("+",26,muted,false);plus.setGravity(Gravity.CENTER);box.addView(plus,new FrameLayout.LayoutParams(-1,-1));}}
        else{int res=stockRes(source);if(res!=0)decoder.execute(()->{BitmapFactory.Options o=new BitmapFactory.Options();o.inSampleSize=8;Bitmap b=BitmapFactory.decodeResource(getResources(),res,o);if(b!=null)img.post(()->img.setImageBitmap(b));});}
        tile.addView(box,new LinearLayout.LayoutParams(dp(70),dp(118)));TextView name=text(label,12,current?ink:muted,current);name.setPadding(0,dp(4),0,0);tile.addView(name);
        tile.setContentDescription("Background: "+label+(current?", selected":""));tile.setOnClickListener(v->pick.run());return tile;}
    private void setChatBackground(String id,String value){chatSettings.setBackground(id,value);if(!value.equals("photo")){File f=backgroundFile(id);if(f.isFile())f.delete();}
        if(screen.equals("chat")&&chatId.equals(id))thread(id);else if(screen.equals("details"))details();}
    private void pickBackgroundPhoto(String id){backgroundFor=id;try{startActivityForResult(new Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*"),PICK_BACKGROUND);}
        catch(Exception e){try{startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).setType("image/*"),PICK_BACKGROUND);}catch(Exception e2){toast("No photo picker is available.");}}}
    /** Keeps a screen-sized copy of the chosen photo, so the original can be moved or deleted. */
    // ---- Group name (for everyone, RCS groups) and photo (this phone only) ----
    private static final int PICK_GROUP_PHOTO=86;private String groupPhotoFor="";
    /** The group's name, for everyone in it (RCS groups): a sheet with the name ready to change; Save shows it's working, and a problem stays in view. */
    private void renameGroup(String id){JSONObject c=store.chat(id);if(c==null)return;String now=PairedProtocol.string(c,"name");
        LinearLayout content=vertical();content.addView(text("Group name",20,ink,true));gap(content,4);
        content.addView(text("Everyone in the group sees the new name.",14,muted,false));gap(content,16);
        EditText name=input("Group name");name.setSingleLine(true);name.setTextSize(18);name.setBackground(shape(surface,18)); // the sheet is the field's usual colorname.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(100)});
        name.setText(now);name.selectAll();name.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);content.addView(name,new LinearLayout.LayoutParams(-1,-2));
        TextView problem=text("",13,danger,false);problem.setPadding(dp(8),dp(8),dp(8),0);problem.setVisibility(View.GONE);content.addView(problem);gap(content,18);
        Dialog[] d=new Dialog[1];LinearLayout buttons=row();buttons.setGravity(Gravity.END);
        TextView cancel=button("Cancel",false,()->{if(d[0]!=null)d[0].dismiss();});TextView save=button("Save",true,()->{});
        LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(-2,-2);bp.leftMargin=dp(10);buttons.addView(cancel);buttons.addView(save,bp);content.addView(buttons,new LinearLayout.LayoutParams(-1,-2));
        Runnable go=()->{String n=name.getText().toString().trim();
            if(n.isEmpty()){problem.setText("Give the group a name.");problem.setVisibility(View.VISIBLE);return;}
            if(n.equals(now)){d[0].dismiss();return;}
            if(!PairedService.ready()){problem.setText("Not connected to Google Messages. Connect, then rename the group.");problem.setVisibility(View.VISIBLE);return;}
            save.setEnabled(false);save.setText("Saving…");save.setAlpha(0.7f);problem.setVisibility(View.GONE);
            PairedService.execute(cl->{cl.renameGroup(id,n);return "";},(value,e)->{
                if(!e.isEmpty()){save.setEnabled(true);save.setText("Save");save.setAlpha(1f);problem.setText("Couldn't rename it: "+e);problem.setVisibility(View.VISIBLE);return;}
                // Shown right away; Google's own update follows.
                JSONObject latest=store.chat(id);if(latest!=null){try{latest.put("name",n);store.chat(latest);}catch(Exception ignored){}}
                Avatars.forgetGroup(id);if(d[0]!=null)d[0].dismiss();toast("Renamed to “"+n+"”.");if(screen.equals("details")&&chatId.equals(id))details();});};
        save.setOnClickListener(v->go.run());
        name.setOnEditorActionListener((v,action,ev)->{if(action==android.view.inputmethod.EditorInfo.IME_ACTION_DONE){go.run();return true;}return false;});
        d[0]=sheet(content,WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);name.requestFocus();}
    private void groupPhotoMenu(String id){boolean own=Avatars.ownGroupPhoto(this,id).isFile();
        List<String> labels=new ArrayList<>(java.util.Arrays.asList(own?"Choose a different photo":"Choose a photo"));List<Runnable> actions=new ArrayList<>(java.util.Arrays.<Runnable>asList(()->{groupPhotoFor=id;
            try{startActivityForResult(new Intent(MediaStore.ACTION_PICK_IMAGES).setType("image/*"),PICK_GROUP_PHOTO);}catch(Exception e){try{startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).setType("image/*"),PICK_GROUP_PHOTO);}catch(Exception e2){toast("No photo picker is available.");}}}));
        if(own){labels.add("Use members' photos again");actions.add(()->{Avatars.ownGroupPhoto(this,id).delete();Avatars.forgetGroup(id);toast("Back to members' photos.");if(screen.equals("details"))details();});}
        menuSheet("Group photo (only you see it; Google can't change a group's photo from here)",labels,actions);}
    private void saveGroupPhoto(Uri uri){String id=groupPhotoFor;if(id.isEmpty())return;
        decoder.execute(()->{boolean ok=false;File target=Avatars.ownGroupPhoto(this,id);
            try{android.graphics.ImageDecoder.Source src=android.graphics.ImageDecoder.createSource(getContentResolver(),uri);
                Bitmap b=android.graphics.ImageDecoder.decodeBitmap(src,(dec,info,s2)->{int lw=info.getSize().getWidth(),lh=info.getSize().getHeight();float k=Math.min(1f,720f/Math.max(1,Math.min(lw,lh)));
                    dec.setTargetSize(Math.max(1,Math.round(lw*k)),Math.max(1,Math.round(lh*k)));dec.setAllocator(android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE);});
                Bitmap square=Avatars.scaleSquare(b,Math.min(720,Math.min(b.getWidth(),b.getHeight())));
                File dir=target.getParentFile();if(!dir.isDirectory())dir.mkdirs();File part=new File(target.getPath()+".part");
                try(java.io.FileOutputStream out=new java.io.FileOutputStream(part)){square.compress(Bitmap.CompressFormat.JPEG,90,out);}ok=part.renameTo(target);}catch(Exception ignored){}
            boolean saved=ok;ui.post(()->{if(!saved){toast("That photo couldn't be used.");return;}Avatars.forgetGroup(id);toast("Group photo set on this phone.");if(screen.equals("details")&&chatId.equals(id))details();else if(screen.equals("inbox"))renderInbox();});});}
    private void saveBackgroundPhoto(Uri uri){String id=backgroundFor;if(id.isEmpty())return;toast("Setting background…");
        decoder.execute(()->{boolean ok=false;File target=backgroundFile(id);
            try{android.graphics.ImageDecoder.Source src=android.graphics.ImageDecoder.createSource(getContentResolver(),uri);
                Bitmap b=android.graphics.ImageDecoder.decodeBitmap(src,(dec,info,s2)->{int lw=info.getSize().getWidth(),lh=info.getSize().getHeight();float k=Math.min(1f,1800f/Math.max(lw,lh));dec.setTargetSize(Math.max(1,Math.round(lw*k)),Math.max(1,Math.round(lh*k)));dec.setAllocator(android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE);});
                File dir=target.getParentFile();if(!dir.isDirectory())dir.mkdirs();File part=new File(target.getPath()+".part");
                try(java.io.FileOutputStream out=new java.io.FileOutputStream(part)){b.compress(Bitmap.CompressFormat.JPEG,88,out);}ok=part.renameTo(target);}catch(Exception ignored){}
            boolean saved=ok;ui.post(()->{if(!saved){toast("That photo couldn't be used.");return;}setChatBackground(id,"photo");});});}
    private void toggleReceipts(String id){boolean on=!chatSettings.receipts(id);chatSettings.setReceipts(id,on);
        if(!on){new ReadReceiptQueue(this).cancel(id);toast("Read receipts off for this chat.");}
        else {JSONObject latest=store.latestIncoming(id),chat=store.chat(id);
            if(latest!=null&&chatSettings.seen(id)>=PairedProtocol.time(latest))PairedService.viewedForReceipts(this,chat,latest,true);
            PairedService.refreshReceiptSettings();
            if(chatSettings.receiptAvailability()==0)new AlertDialog.Builder(this).setTitle("Google Messages setting required")
                .setMessage("This chat is enabled here. In Google Messages → Messages settings → RCS chats, turn on RCS and Send read receipts. Message Center cannot override Google's master switch.\n\nMessage Center only requests receipts for chats you enable here. Opening a chat in Google Messages itself follows Google's setting.")
                .setPositiveButton("Open Google Messages",(d,w)->openGoogle()).setNegativeButton("Close",null).show();
            else toast("Read receipts enabled. Viewed messages will be requested, including after reconnection.");
            markReadIfAllowed();}
        if(screen.equals("details"))details();else if(screen.equals("chat")){updateReceiptsMark();renderMessages(false);}}
    private void updateReceiptsMark(){if(receiptsMark!=null)receiptsMark.setVisibility(!chatId.isEmpty()&&chatSettings.receipts(chatId)?View.VISIBLE:View.GONE);}
    /** "Read 2:34 PM" under the message a read receipt went out for, or why it hasn't (yet). */
    private View readLine(JSONObject entry){String state=ReadReceiptQueue.state(entry,true,PairedService.ready(),chatSettings.receiptAvailability());long at=entry.optLong("requestedAt");
        String label=switch(state){
            case "accepted"->"Read "+(android.text.format.DateUtils.isToday(at)?timeOnly(at):separatorStamp(at));
            case "google_off"->"Read receipt not sent • Google Messages' “Send read receipts” is off";
            case "withheld"->"unknown".equals(entry.optString("withheldWhy"))?"Read receipt skipped • Couldn't confirm your location":"Read receipt skipped at a saved place";
            case "waiting","queued","retrying"->"Read receipt sending…";
            default->null;};
        if(label==null)return null;TextView t=text(label,11,muted,false);t.setPadding(dp(16),dp(2),dp(16),0);t.setContentDescription(label+". Tap for details.");t.setOnClickListener(v->details());return t;}
    private void loadChats(boolean more){if(isBusy())return;busy=true;busySince=System.currentTimeMillis();int selected=folder;String cursor=more?store.page("folder:"+selected,false):"";
        PairedService.loadChats(cursor,selected,(v,e)->{busy=false;if(!e.isEmpty()&&!more)toast(e);if(screen.equals("inbox"))renderInbox();});}

    // ---- Conversation ----
    private void thread(String id){long perfAll=Perf.start(),perf=perfAll;
        if(!id.equals(chatId))stopInline();
        Spot back=(screen.equals("details")||screen.equals("notes")||screen.equals("note")||backFromSaved)&&id.equals(backChat)?backSpot:null;backChat="";backSpot=null;backFromSaved=false;
        // Opening a chat with unread messages: remember where they start, for the "New messages" line.
        if(!id.equals(chatId)||!screen.equals("chat")){JSONObject before=store.chat(id);unreadSince=before!=null&&chatSettings.unread(before)?chatSettings.seen(id):-1;unreadJump=unreadSince>0;}
        remember();chatId=id;if(back==null){limit=firstWindow(id);drawnUntil=0;}replyId="";base("chat");JSONObject c=store.chat(id);ChatTheme theme=chatSettings.theme(id);loadCalls(id);
        root.setPadding(dp(4),dp(4),dp(4),dp(8));
        LinearLayout bar=row();Fonts.area(bar,"titles");if(!bubble())bar.addView(icon(R.drawable.ic_back,ink,"Back",this::inbox));else bar.setPadding(dp(12),0,0,0);
        LinearLayout who=row();View face=avatar(c,40);who.addView(face);
        TextView name=text(c==null?"Conversation":PairedProtocol.title(c),20,ink,false);name.setSingleLine(true);name.setEllipsize(TextUtils.TruncateAt.END);
        // Chats that send read receipts say so up top, so you know before reading.
        LinearLayout titles=vertical();titles.setGravity(Gravity.CENTER_VERTICAL);titles.setPadding(dp(14),0,dp(8),0);titles.addView(name);
        receiptsMark=text("Read receipts on",12,muted,false);receiptsMark.setSingleLine(true);receiptsMark.setCompoundDrawablePadding(dp(5));
        android.graphics.drawable.Drawable eye=getDrawable(R.drawable.ic_eye);if(eye!=null){eye=eye.mutate();eye.setTint(muted);eye.setBounds(0,0,dp(14),dp(14));receiptsMark.setCompoundDrawablesRelative(eye,null,null,null);}
        titles.addView(receiptsMark);updateReceiptsMark();
        who.addView(titles,new LinearLayout.LayoutParams(0,-2,1));who.setGravity(Gravity.CENTER_VERTICAL);who.setContentDescription("Conversation details");who.setOnClickListener(v->details());
        bar.addView(who,new LinearLayout.LayoutParams(0,-1,1));
        // In a bubble: one tap opens this conversation in the full app.
        if(bubble())bar.addView(icon(R.drawable.ic_open,ink,"Open in Message Center",()->openInApp(id)));
        if(quickReply())bar.addView(icon(R.drawable.ic_close,ink,"Close reply popup",this::finish));
        else {
        // A notes button shows when you've written notes about them (or the group), as a reminder they're there.
        if(c!=null&&new Notes(this).has(notesKeyFor(c)))bar.addView(icon(R.drawable.ic_notes,ink,"Your notes",()->openNotes(store.chat(id),()->thread(id))));
        String number=PairedProtocol.number(PairedProtocol.other(c));
        if(SmartText.shortCodeSender(number)){TextView stop=text("Unsubscribe",14,ink,true);stop.setPadding(dp(12),dp(8),dp(12),dp(8));stop.setBackground(shape(surface,16));stop.setOnClickListener(v->unsubscribe(id,c));
            LinearLayout.LayoutParams ul=new LinearLayout.LayoutParams(-2,-2);ul.gravity=Gravity.CENTER_VERTICAL;ul.setMarginEnd(dp(4));bar.addView(stop,ul);}
        else if(!number.isEmpty())bar.addView(icon(R.drawable.ic_call,ink,"Call",()->callNumber(number)));
        ImageView more=icon(R.drawable.ic_more,ink,"More options",null);pressable(more);more.setOnClickListener(this::chatMenu);bar.addView(more);
        }
        root.addView(bar,new LinearLayout.LayoutParams(-1,dp(64)));connection();
        pinBar=vertical();root.addView(pinBar,new LinearLayout.LayoutParams(-1,-2));pinShown=0;renderPinBar();
        birthdayBar=vertical();root.addView(birthdayBar,new LinearLayout.LayoutParams(-1,-2));renderBirthday();
        queueBar=vertical();root.addView(queueBar,new LinearLayout.LayoutParams(-1,-2));renderQueueBar();
        if(c!=null){View who2=whoIsThisCard(c);if(who2!=null)root.addView(who2);}
        chatZoom=chatSettings.zoom(id);zoomTexts.clear();zoomBadge=null;
        scroll=new ScrollView(this);scroll.setVerticalScrollBarEnabled(false);items=vertical();items.setPadding(dp(12),dp(8),dp(12),dp(8));Fonts.area(items,"messages");
        // A short chat sits at the bottom, just above the message box, like any messaging app.
        scroll.setFillViewport(true);items.setGravity(Gravity.BOTTOM);scroll.addView(items);
        chatFrame=new FrameLayout(this);addChatBackground(chatFrame,id);
        // Dragging left slides the whole list over (one move, so a redraw mid-drag keeps it there) and the
        // times, waiting just past the right edge, come into view. Nothing clips the slide short of the screen's edges.
        items.setClipToPadding(false);items.setClipChildren(false);scroll.setClipChildren(false);LinearLayout listed=items;
        TimeRevealLayout reveal=new TimeRevealLayout(this,dp(TIME_REVEAL_DP),amount->revealTimes(listed,amount));reveal.addView(scroll,new FrameLayout.LayoutParams(-1,-1));
        PinchFrame pinch=new PinchFrame(this,pinchListener());pinch.addView(reveal,new FrameLayout.LayoutParams(-1,-1));chatFrame.addView(pinch,new FrameLayout.LayoutParams(-1,-1));root.addView(chatFrame,new LinearLayout.LayoutParams(-1,0,1));
        jumpButton=text("↓",15,ink,true);jumpButton.setPadding(dp(18),dp(10),dp(18),dp(10));jumpButton.setBackground(shape(card,22));jumpButton.setElevation(dp(4));jumpButton.setVisibility(View.GONE);
        jumpButton.setOnClickListener(v->jumpToLatest());FrameLayout.LayoutParams jl=new FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM|Gravity.END);jl.setMargins(0,0,dp(16),dp(12));chatFrame.addView(jumpButton,jl);
        newWhileAway=0;newestSeenTime=0;
        // Chats never animate on their own; only an explicit jump (search, reply quote) scrolls smoothly.
        scroll.setSmoothScrollingEnabled(false);pinnedBottom=true;keepSpot=null;
        if(!keeperAdded){keeperAdded=true;getWindow().getDecorView().getViewTreeObserver().addOnPreDrawListener(this::keepPlace);}
        scroll.setOnScrollChangeListener((v,x,y,ox,oy)->{View ch=scroll.getChildAt(0);pinnedBottom=drawnUntil==0&&ch!=null&&ch.getHeight()-scroll.getHeight()-y<dp(80);
            translationScrollAt=android.os.SystemClock.uptimeMillis();queueAutoTranslation();if(placing==null)keepSpot=pinnedBottom?null:spotAt(y);updateJumpButton();if(y<oy&&moreSaved&&y<scroll.getHeight())showOlderSaved();else if(drawnUntil>0&&y>oy&&ch!=null&&ch.getHeight()-scroll.getHeight()-y<scroll.getHeight())showNewerSaved();else if(y==0&&oy>0)loadOlderMessages();});
        ScrollView chatScroll=scroll;View.OnLayoutChangeListener keepBottom=(v,l,t,r,b,ol,ot,or,ob)->{if(pinnedBottom&&scroll==chatScroll&&(b-t)!=(ob-ot))chatScroll.scrollTo(0,items.getHeight());};
        items.addOnLayoutChangeListener(keepBottom);scroll.addOnLayoutChangeListener(keepBottom);
        typingRow=row();typingRow.setPadding(dp(14),dp(2),dp(14),dp(6));typingRow.setVisibility(View.GONE);
        TextView dots=text("• • •",13,muted,true);dots.setPadding(dp(14),dp(6),dp(14),dp(6));dots.setBackground(shape(surface,16));typingRow.addView(dots);
        typingLabel=text("",13,muted,false);typingLabel.setPadding(dp(10),0,0,0);typingRow.addView(typingLabel);root.addView(typingRow);
        typingPulse=ObjectAnimator.ofFloat(dots,"alpha",1f,0.35f);typingPulse.setDuration(650);typingPulse.setRepeatCount(ValueAnimator.INFINITE);typingPulse.setRepeatMode(ValueAnimator.REVERSE);
        replyPanel=row();replyPanel.setVisibility(View.GONE);replyPanel.setPadding(dp(16),dp(6),dp(4),dp(6));
        View accentBar=new View(this);accentBar.setBackground(shape(theme.accent(dark),2));replyPanel.addView(accentBar,new LinearLayout.LayoutParams(dp(3),dp(38)));
        LinearLayout replyTexts=vertical();replyTexts.setPadding(dp(10),0,dp(8),0);replyLabel=text("",13,theme.accent(dark),true);replyQuote=text("",14,muted,false);
        replyQuote.setSingleLine(true);replyQuote.setEllipsize(TextUtils.TruncateAt.END);replyTexts.addView(replyLabel);replyTexts.addView(replyQuote);
        replyPanel.addView(replyTexts,new LinearLayout.LayoutParams(0,-2,1));replyPanel.addView(icon(R.drawable.ic_close,muted,"Cancel reply",this::cancelReply));root.addView(replyPanel);
        musicNote=row();musicNote.setVisibility(View.GONE);musicNote.setPadding(dp(16),dp(2),dp(8),dp(2));
        ImageView note=new ImageView(this);note.setImageResource(R.drawable.ic_play);note.setImageTintList(ColorStateList.valueOf(theme.accent(dark)));LinearLayout.LayoutParams nl=new LinearLayout.LayoutParams(dp(16),dp(16));nl.setMarginEnd(dp(8));musicNote.addView(note,nl);
        musicNoteText=text("",13,muted,false);musicNoteText.setMaxLines(2);musicNote.addView(musicNoteText,new LinearLayout.LayoutParams(0,-2,1));
        musicUndo=text("Undo",14,theme.accent(dark),true);musicUndo.setPadding(dp(12),dp(10),dp(12),dp(10));pressable(musicUndo);musicUndo.setOnClickListener(v->undoMusic());musicNote.addView(musicUndo);root.addView(musicNote);
        if(!id.equals(musicChat)){musicChat=id;musicKept.clear();}musicFrom="";musicTo="";musicPending="";sendAfterMusic=false;ui.post(musicCheck);
        if(!id.equals(outgoingChat)){for(Outgoing o:outgoing)if(!o.sending)discardPicked(o);outgoing.removeIf(o->!o.sending);outgoingChat=id;}
        attachStrip=row();attachScroll=new HorizontalScrollView(this);attachScroll.setHorizontalScrollBarEnabled(false);attachScroll.setPadding(dp(16),dp(4),dp(16),dp(6));attachScroll.addView(attachStrip);root.addView(attachScroll);
        // Recording: cancel, a pulsing dot and the time, your voice as it comes in, and send.
        recordBar=row();recordBar.setGravity(Gravity.CENTER_VERTICAL);recordBar.setPadding(dp(4),dp(6),dp(10),dp(6));recordBar.setVisibility(View.GONE);
        recordBar.addView(icon(R.drawable.ic_close,muted,"Cancel recording",this::cancelRecording));
        recordDot=new View(this);recordDot.setBackground(oval(danger));LinearLayout.LayoutParams rd=new LinearLayout.LayoutParams(dp(10),dp(10));rd.setMarginStart(dp(2));rd.setMarginEnd(dp(8));recordBar.addView(recordDot,rd);
        recordClock=text("0:00",16,ink,true);recordClock.setFontFeatureSettings("tnum");recordBar.addView(recordClock);
        recordWave=new Waveform(this);recordWave.liveMode();recordWave.setColors(danger,danger);LinearLayout.LayoutParams rw=new LinearLayout.LayoutParams(0,dp(32),1);rw.setMarginStart(dp(14));rw.setMarginEnd(dp(14));recordBar.addView(recordWave,rw);
        ImageView sendRec=roundIcon(R.drawable.ic_send,theme.accent(dark),theme.onAccent(dark),44);pressDim(sendRec);sendRec.setContentDescription("Send voice message");sendRec.setOnClickListener(v->finishRecording(true));recordBar.addView(sendRec);root.addView(recordBar);
        quickRow=row();quickScroll=new HorizontalScrollView(this);Fonts.area(quickScroll,"composer");quickScroll.setHorizontalScrollBarEnabled(false);quickScroll.setPadding(dp(12),dp(2),dp(12),dp(4));quickScroll.addView(quickRow);quickScroll.setVisibility(View.GONE);root.addView(quickScroll);
        translationStatus=text("",12,muted,false);translationStatus.setPadding(dp(16),dp(3),dp(16),dp(3));translationStatus.setVisibility(View.GONE);
        translationStatus.setOnClickListener(v->{Translation.NeedsData ask=waitingForData;
            if(ask!=null){askMobileData(ask,"Messages stay as written until then.",()->{waitingForData=null;autoTranslationAttempts.clear();queueAutoTranslation();});return;}
            autoTranslationAttempts.clear();queueAutoTranslation();});root.addView(translationStatus);
        outgoingTranslateStatus=text("",12,muted,false);outgoingTranslateStatus.setPadding(dp(16),dp(3),dp(16),dp(3));outgoingTranslateStatus.setMaxLines(2);outgoingTranslateStatus.setVisibility(View.GONE);root.addView(outgoingTranslateStatus);
        LinearLayout compose=row();compose.setPadding(dp(4),dp(4),dp(8),0);composeRow=compose;Fonts.area(compose,"composer");
        compose.addView(icon(R.drawable.ic_add,ink,"Attach photos, videos, or files",this::attach));
        {ImageView gif=icon(R.drawable.ic_gif,ink,"Search GIFs",this::gifSheet);gif.setPadding(dp(8),dp(12),dp(8),dp(12));gif.setLayoutParams(new LinearLayout.LayoutParams(dp(40),dp(48)));gif.setTag("gif-button");compose.addView(gif);}
        composerHint=PairedProtocol.rcs(c)?"RCS message":"Text message";composer=new EditText(this);composer.setHint(composerHint);composer.setTextColor(ink);composer.setHintTextColor(muted);composer.setTextSize(17*textScale);
        composer.setBackground(shape(surface,28));composer.setPadding(dp(22),dp(14),dp(22),dp(14));composer.setMaxLines(5);
        composer.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);composer.setText(drafts.getOrDefault(id,""));composer.setSelection(composer.length());
        composer.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int st,int c,int a){}public void onTextChanged(CharSequence s,int st,int b,int c){cancelOutgoingTranslation();draftChanged(s);remember();maybeSendTyping(s);updateComposeButton();updateQuickRow();ui.removeCallbacks(musicCheck);ui.postDelayed(musicCheck,350);}public void afterTextChanged(Editable e){}});
        composer.setOnFocusChangeListener((v,focused)->updateQuickRow());
        composer.setOnReceiveContentListener(new String[]{"image/*","video/*"},keyboardContent);
        // The box grows with what you write, up to all the room above the keyboard (the conversation makes way),
        // as on an iPhone. Past 5 lines a chevron at its corner minimizes it to 5 lines (scrolling inside) to show
        // the conversation behind it, and brings it back.
        composerMinimized=false;composerBox=new FrameLayout(this);composerBox.addView(composer,new FrameLayout.LayoutParams(-1,-2));
        expandComposer=icon(R.drawable.ic_chevron_down,muted,"Minimize the message box",this::toggleComposer);expandComposer.setPadding(dp(8),dp(8),dp(8),dp(8));expandComposer.setVisibility(View.GONE);
        composerBox.addView(expandComposer,new FrameLayout.LayoutParams(dp(36),dp(36),Gravity.TOP|Gravity.END));
        compose.addView(composerBox,new LinearLayout.LayoutParams(0,-2,1));
        composer.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int st,int c,int a){}public void onTextChanged(CharSequence s,int st,int b,int c){}
            public void afterTextChanged(Editable e){if(e.length()==0)composerMinimized=false;composer.post(PairedActivity.this::fitComposer);}});
        root.addOnLayoutChangeListener((vw,l0,t0,r0,b0,ol0,ot0,or0,ob0)->{if(b0>t0)vw.post(this::fitComposer);});
        sendButton=new ImageView(this);sendButton.setImageResource(R.drawable.ic_send);sendButton.setImageTintList(ColorStateList.valueOf(theme.onAccent(dark)));sendButton.setBackground(oval(theme.accent(dark)));
        sendButton.setPadding(dp(14),dp(14),dp(14),dp(14));sendButton.setContentDescription("Send");sendButton.setOnClickListener(v->sendOrRecord());sendButton.setOnLongClickListener(v->{if(micShowing())startRecording();else if(dictation==null)sendHeld();return true;});
        LinearLayout.LayoutParams sl=new LinearLayout.LayoutParams(dp(52),dp(52));sl.setMarginStart(dp(8));compose.addView(sendButton,sl);root.addView(compose);renderAttachments();updateComposeButton();applyIncoming();Perf.end("open: screen",perf);
        // Read here, in a bubble or a chat head's window too: its notification goes (a bubble's is quieted, so the bubble stays).
        perf=Perf.start();chatSettings.setMarkedUnread(id,false);PairedService.clearNotification(this,id);Perf.end("open: notification",perf);
        if(back!=null){restoreSpot=back;renderMessages(false);}else renderMessages(true);perf=Perf.start();if(PairedService.ready())loadMessages(false);markReadIfAllowed();updateTyping();warmTranslation(id);
        if(c!=null)requestPhotos(java.util.Collections.singletonList(c));Perf.end("open: after",perf);Perf.end("open: total",perfAll);
    }
    /**
     * The chat's ⋮ menu, as a sheet of things you'd do mid-conversation: who the chat is with
     * (tap for Details, where everything else lives), Search, Notes, Mute and Pin as tiles, then
     * Catch me up, Sending language, Shared queue and Text size.
     */
    private Dialog chatMenu(View anchor){JSONObject c=store.chat(chatId);if(c==null)return null;String id=chatId;boolean group=PairedProtocol.other(c)==null;
        // The keyboard goes down, and the sheet takes no notice of it while it does, so it isn't laid out squeezed above it.
        View focused=getCurrentFocus();if(focused!=null)hideKeyboard(focused);
        LinearLayout content=vertical();Dialog[] d=new Dialog[1];
        java.util.function.Function<Runnable,Runnable> closing=r->()->{if(d[0]!=null)d[0].dismiss();r.run();};
        // Who it's with.
        LinearLayout who=row();who.setPadding(dp(4),0,dp(4),dp(16));who.addView(avatar(c,52));
        LinearLayout names=vertical();names.setPadding(dp(14),0,dp(4),0);TextView title=text(PairedProtocol.title(c),19,ink,true);title.setSingleLine(true);title.setEllipsize(TextUtils.TruncateAt.END);names.addView(title);
        JSONObject other=PairedProtocol.other(c);String number=other==null?"":other.optString("formattedNumber",PairedProtocol.number(other));
        String kind=PairedProtocol.rcs(c)?"RCS":"SMS";
        TextView line=text(group?"Group \u00b7 "+(PairedProtocol.members(c).size()+1)+" people \u00b7 "+kind:(number.isEmpty()||number.equals(PairedProtocol.title(c))?"":number+" \u00b7 ")+kind,13,muted,false);
        line.setPadding(0,dp(2),0,0);names.addView(line);who.addView(names,new LinearLayout.LayoutParams(0,-2,1));
        // The name opens Details, where the settings, Archive, Block and Delete live.
        TextView more=text("\u203a",24,muted,false);more.setPadding(dp(8),0,dp(8),0);who.addView(more);who.setGravity(Gravity.CENTER_VERTICAL);
        who.setContentDescription((group?"Group info":"Details")+" for "+PairedProtocol.title(c));pressable(who);who.setOnClickListener(v->closing.apply(this::details).run());content.addView(who);
        // The four you reach for most, the same as the buttons in Details (Mute and Pin lit when on).
        LinearLayout tiles=row();int notes=new Notes(this).list(notesKeyFor(c)).size();boolean isMuted=chatSettings.muted(id),pinned=chatSettings.pinned(c);
        menuTile(tiles,R.drawable.ic_search,"Search",closing.apply(this::searchChat));
        menuTile(tiles,R.drawable.ic_notes,notes>0?"Notes \u00b7 "+notes:"Notes",closing.apply(()->openNotes(store.chat(id),()->thread(id))));
        menuTile(tiles,isMuted?R.drawable.ic_volume_off:R.drawable.ic_bell,isMuted?"Unmute":"Mute",0,isMuted,closing.apply(()->toggleMute(id)));
        tiles.getChildAt(tiles.getChildCount()-1).setContentDescription(isMuted?"Unmute":"Mute");
        menuTile(tiles,R.drawable.ic_pin,pinned?"Unpin":"Pin",0,pinned,closing.apply(()->togglePin(store.chat(id))));
        tiles.getChildAt(tiles.getChildCount()-1).setContentDescription(pinned?"Unpin":"Pin");
        content.addView(tiles,new LinearLayout.LayoutParams(-1,-2));gap(content,14);
        // Things you'd do in the middle of a conversation.
        LinearLayout settings=menuGroup(content);
        menuRow(settings,R.drawable.ic_sparkle,0xffa855f7,"Catch me up",SummaryModel.ready(this)?"":"Set up",false,closing.apply(this::catchUp));
        menuRow(settings,R.drawable.ic_translate,0xff3b82f6,"Sending language",translationSummary(id),false,closing.apply(()->translationSettings(id)));
        float zoom=chatSettings.zoom(id);
        int upNext=SharedQueue.on(this,id)?SharedQueue.waiting(this):0;
        menuRow(settings,R.drawable.ic_music_note,0xffec4899,"Shared queue",SharedQueue.on(this,id)?(upNext>0?"On \u00b7 "+upNext+" up next":"On"):"Off",false,closing.apply(()->{if(SharedQueue.on(this,id))queueSheet();else startQueue(id);}));
        menuRow(settings,R.drawable.ic_text_size,0xff8b5cf6,"Text size",Math.abs(zoom-1f)<0.01f?"Default":Math.round(zoom*100)+"%",false,closing.apply(()->chatTextSize(id)));
        // In a bubble: back to the full app.
        if(bubble()){gap(content,12);LinearLayout places=menuGroup(content);menuRow(places,R.drawable.ic_open,0xff14b8a6,"Open in Message Center",null,false,closing.apply(()->openInApp(id)));}
        content.setPadding(dp(3),0,dp(3),dp(8));ScrollView sc=new ScrollView(this);sc.setVerticalScrollBarEnabled(false);sc.addView(content);
        d[0]=sheet(sc,WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);return d[0];}
    /** Cards in the chat menu: a step lighter than the sheet in dark themes (where shadows don't show), the usual card tint in light. */
    /** Device checks only: draw screens in the black theme to picture them, whatever the phone's set to. */
    static boolean blackForPictures;
    /**
     * Cards that sit on a screen (not on a sheet): in the black theme, the app's near-black card so
     * the screen stays jet black like the inbox and chats; otherwise a step up, like the sheets.
     */
    int pageCard(){return dark&&bg==0xff000000?card:raised();}
    private int raised(){if(!dark)return surface;int r=Color.red(surface),g=Color.green(surface),b=Color.blue(surface);
        return Color.rgb(r+Math.round((Color.red(ink)-r)*0.07f),g+Math.round((Color.green(ink)-g)*0.07f),b+Math.round((Color.blue(ink)-b)*0.07f));}
    /** A tile at the top of the chat menu: a round icon over its name, on a raised card. */
    private void menuTile(LinearLayout tiles,int icon,String label,Runnable action){menuTile(tiles,icon,label,0,false,action);}
    /** A tile with a count on its icon (none for 0), filled in when it's where you are now. */
    private void menuTile(LinearLayout tiles,int icon,String label,int count,boolean here,Runnable action){LinearLayout t=vertical();t.setGravity(Gravity.CENTER_HORIZONTAL);t.setPadding(dp(4),dp(14),dp(4),dp(12));
        t.setBackground(shape(here?fab:raised(),20));t.setElevation(dp(2));pressDim(t);t.setOnClickListener(v->action.run());
        t.setContentDescription(here?label+", showing now: tap for all conversations":count>0?label+", "+count:label);
        FrameLayout face=new FrameLayout(this);ImageView round=roundIcon(icon,here?onFab:fab,here?fab:onFab,44);face.addView(round,new FrameLayout.LayoutParams(dp(44),dp(44),Gravity.CENTER));
        if(count>0){TextView badge=text(count>99?"99+":String.valueOf(count),11,Color.WHITE,true);badge.setGravity(Gravity.CENTER);badge.setPadding(dp(5),0,dp(5),0);badge.setMinWidth(dp(20));badge.setBackground(shape(BLUE,10));
            face.addView(badge,new FrameLayout.LayoutParams(-2,dp(20),Gravity.TOP|Gravity.END));}
        t.addView(face,new LinearLayout.LayoutParams(dp(60),dp(46)));TextView name=text(label,13,here?onFab:ink,true);name.setGravity(Gravity.CENTER);name.setSingleLine(true);name.setEllipsize(TextUtils.TruncateAt.END);name.setPadding(0,dp(8),0,0);t.addView(name);
        LinearLayout.LayoutParams tl=new LinearLayout.LayoutParams(0,-2,1);if(tiles.getChildCount()>0)tl.setMarginStart(dp(8));tiles.addView(t,tl);}
    /** A raised, rounded card holding a few rows of the chat menu. */
    private LinearLayout menuGroup(LinearLayout content){LinearLayout g=vertical();g.setBackground(shape(raised(),20));g.setClipToOutline(true);g.setElevation(dp(2));
        LinearLayout.LayoutParams gl=new LinearLayout.LayoutParams(-1,-2);gl.setMargins(dp(1),0,dp(1),0);content.addView(g,gl);return g;}
    /** A colored icon chip, like the ones in Android's Settings, so rows are told apart at a glance. */
    ImageView menuChip(int icon,int color){ImageView i=new ImageView(this);i.setImageResource(icon);i.setImageTintList(ColorStateList.valueOf(Color.WHITE));i.setBackground(shape(color,10));i.setPadding(dp(6),dp(6),dp(6),dp(6));return i;}
    private LinearLayout menuLine(int icon,int color,String label,boolean red){LinearLayout r=row();r.setPadding(dp(14),dp(10),dp(14),dp(10));r.setMinimumHeight(dp(58));
        r.addView(menuChip(icon,color),new LinearLayout.LayoutParams(dp(32),dp(32)));TextView name=text(label,16,red?danger:ink,false);name.setPadding(dp(14),0,dp(8),0);
        r.addView(name,new LinearLayout.LayoutParams(0,-2,1));r.setContentDescription(label);return r;}
    /** A row that does something (value shows its current setting; a › means it leads to more choices). */
    /** Pinch the chat: its messages' text grows or shrinks around your fingers, and the size stays with this chat. */
    private PinchFrame.Listener pinchListener(){return new PinchFrame.Listener(){String anchor;int offset;
        @Override public void begin(float focusY){anchor=null;if(scroll==null||items==null)return;int y=scroll.getScrollY()+Math.round(focusY);
            for(java.util.Map.Entry<String,View> e:messageViews.entrySet()){View v=e.getValue();
                if(v.getParent()==items&&v.getTop()<=y&&v.getBottom()>y){anchor=e.getKey();offset=v.getTop()-scroll.getScrollY();break;}}
            showZoom();}
        @Override public void scale(float factor){setChatZoom(chatZoom*factor);if(anchor!=null&&!pinnedBottom)keepSpot=new Spot(anchor,offset);showZoom();}
        @Override public void end(){setChatZoom(Math.abs(chatZoom-1f)<0.05f?1f:Math.round(chatZoom*20)/20f);if(!chatId.isEmpty())chatSettings.setZoom(chatId,chatZoom);showZoom();ui.postDelayed(hideZoom,900);}};}
    private void setChatZoom(float z){chatZoom=Math.max(0.8f,Math.min(2f,z));for(TextView t:new ArrayList<>(zoomTexts))t.setTextSize(17*textScale*chatZoom);}
    /** "Text size: 130%" over the chat while you pinch. */
    private void showZoom(){if(chatFrame==null)return;
        if(zoomBadge==null||zoomBadge.getParent()!=chatFrame){zoomBadge=text("",14,ink,true);zoomBadge.setPadding(dp(14),dp(6),dp(14),dp(6));zoomBadge.setBackground(shape(card,16));zoomBadge.setElevation(dp(4));
            FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL);lp.topMargin=dp(12);chatFrame.addView(zoomBadge,lp);}
        ui.removeCallbacks(hideZoom);zoomBadge.animate().cancel();zoomBadge.setAlpha(1f);zoomBadge.setVisibility(View.VISIBLE);
        zoomBadge.setText(Math.abs(chatZoom-1f)<0.01f?"Text size: default":"Text size: "+Math.round(chatZoom*100)+"%");}
    private final Runnable hideZoom=()->{TextView b=this.zoomBadge;if(b!=null)b.animate().alpha(0f).setDuration(200).withEndAction(()->b.setVisibility(View.GONE));};
    /** The chat menu's Text size: the same sizes without pinching. */
    private void chatTextSize(String id){float[] sizes={1f,1.25f,1.5f,1.75f};List<Runnable> actions=new ArrayList<>();
        for(float z:sizes)actions.add(()->{chatSettings.setZoom(id,z);if(id.equals(chatId)&&screen.equals("chat"))setChatZoom(z);toast(z==1f?"Default text size in this chat.":"Text in this chat: "+Math.round(z*100)+"%.");});
        menuSheet("Text size in this chat (or pinch the chat)",java.util.Arrays.asList("Default","125%","150%","175%"),actions);}
    private void menuRow(LinearLayout group,int icon,int color,String label,String value,boolean red,Runnable action){LinearLayout r=menuLine(icon,color,label,red);pressable(r);
        // A long value is cut short (…) rather than squeezing the name onto several lines.
        if(value!=null){TextView v=text((value.isEmpty()?"":value+"  ")+"\u203a",14,muted,false);v.setSingleLine(true);v.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            v.setMaxWidth(Math.round(getResources().getDisplayMetrics().widthPixels*0.45f));r.addView(v);if(!value.isEmpty())r.setContentDescription(label+": "+value);}
        r.setOnClickListener(x->action.run());addSettingRow(group,r);}
    private void menuSwitch(LinearLayout group,int icon,int color,String label,boolean on,java.util.function.Consumer<Boolean> change){LinearLayout r=menuLine(icon,color,label,false);pressable(r);
        android.widget.Switch sw=new android.widget.Switch(this);sw.setChecked(on);sw.setContentDescription(label);int[][] states={{android.R.attr.state_checked},{}};
        sw.setThumbTintList(new ColorStateList(states,new int[]{BLUE,dark?0xffb8bcc6:0xfff4f5f8}));sw.setTrackTintList(new ColorStateList(states,new int[]{(BLUE&0x00ffffff)|0x80000000,(muted&0x00ffffff)|0x60000000}));
        sw.setOnCheckedChangeListener((b,checked)->change.accept(checked));r.setOnClickListener(x->sw.toggle());r.addView(sw);addSettingRow(group,r);}
    /** Mute or snooze this chat's notifications (or turn them back on). */
    private void notificationChoices(String id){boolean muted=chatSettings.muted(id),snoozed=chatSettings.snoozed(id);List<String> labels=new ArrayList<>();List<Runnable> actions=new ArrayList<>();
        labels.add(muted?"Unmute":"Mute");actions.add(()->toggleMute(id));
        if(!muted){labels.add(snoozed?"Snoozed until "+snoozeLabel(id)+": change\u2026":"Snooze\u2026");actions.add(()->snoozeMenu(id));}
        String own=NotificationPrivacy.own(this,id);labels.add("Message previews: "+NotificationPrivacy.label(own.isEmpty()?NotificationPrivacy.mode(this):own));actions.add(()->chatNotificationContent(id));
        boolean offCar=chatSettings.hiddenFromCar(id);labels.add(offCar?"Hidden from Android Auto: show it":"Hide from Android Auto");actions.add(()->showInCar(id,offCar));
        // Sound, vibration and priority are Android's, per conversation: its settings page for this chat.
        JSONObject c=store.chat(id);labels.add("Sound & priority");actions.add(()->{PairedService.ensureShortcut(this,id);PairedService.openConversationSettings(this,id,c==null?"":PairedProtocol.title(c));});
        menuSheet("Notifications",labels,actions);}
    /**
     * Whether a chat shows in Android Auto. Hidden, its messages don't appear or get read out in the car;
     * they still notify on the phone as usual (plain, without Reply, while you're connected to the car).
     */
    private void showInCar(String id,boolean show){chatSettings.setHiddenFromCar(id,!show);
        toast(show?"This chat shows in Android Auto again.":"This chat won't show in Android Auto. Its messages still notify on your phone.");refreshAfterSetting();}
    /** The first message on screen in the chat and how far down it sits, or null when you're at (or near) the newest message. */
    private Spot currentSpot(){if(scroll==null||items==null)return null;View content=scroll.getChildAt(0);int y=scroll.getScrollY();
        if(content==null||content.getHeight()-scroll.getHeight()-y<dp(80))return null;return spotAt(y);}
    /** Where the chat is right now, counting a redraw that hasn't been laid out yet. */
    private Spot chatSpotNow(){return placing!=null&&placingIn==scroll?(placeBottom?null:placeSpot):currentSpot();}
    private Spot spotAt(int y){String id=null;int top=0,offset=0;
        for(java.util.Map.Entry<String,View> e:messageViews.entrySet()){View v=e.getValue();if(v.getParent()!=items)continue;
            if(v.getBottom()>y&&(id==null||v.getTop()<top)){id=e.getKey();top=v.getTop();offset=v.getTop()-y;}}
        return id==null?null:new Spot(id,offset);}
    /**
     * Redraws the chat. It stays where you are unless {@code bottom} asks for the newest
     * message (opening a chat, sending) or you were already at the bottom; nothing else moves it.
     */
    // ---- Motion: new messages slide in, your sent message lifts into place, new reactions pop ----
    private static final int SLIDE=0,LIFT=1,POP=2,SLAM=3,LOUD=4,GENTLE=5;
    private String motionChat="";private final java.util.Set<String> motionSeen=new java.util.HashSet<>(),motionOutbox=new java.util.HashSet<>();
    private final Map<String,Integer> motionReactions=new HashMap<>();private final Map<String,long[]> motionRunning=new HashMap<>();
    private int motionOutboxBefore;private boolean motionReady;
    /**
     * Starts (start=true) or continues an entrance animation for the view drawn for key. Chats
     * redraw often (a read receipt right after a message arrives, say), so a redraw mid-animation
     * picks up where the last view left off instead of jumping to the end.
     */
    private void motion(View v,String key,int kind,boolean start){long now=android.os.SystemClock.uptimeMillis();long[] run=motionRunning.get(key);
        if(start&&run==null){run=new long[]{now,kind};motionRunning.put(key,run);}
        if(run==null)return;kind=(int)run[1];long duration=kind==LIFT?320:kind==POP?300:kind==SLAM?720:kind==LOUD?1400:kind==GENTLE?1900:240;float p=Math.min(1f,(now-run[0])/(float)duration);
        if(p>=1f){motionRunning.remove(key);return;}long left=Math.max(16,Math.round((1f-p)*duration));
        if(kind>=SLAM){int k=kind;ValueAnimator a=ValueAnimator.ofFloat(p,1f);a.setDuration(left);a.setInterpolator(new android.view.animation.LinearInterpolator());
            a.addUpdateListener(x->bubbleFrame(v,k,(float)x.getAnimatedValue()));bubbleFrame(v,k,p);a.start();
            if(k==SLAM&&p<0.3f)ui.postDelayed(()->slamShake(v),Math.round((0.3f-p)*duration));return;}
        android.view.animation.Interpolator ease=kind==SLIDE?new android.view.animation.DecelerateInterpolator(1.6f):new android.view.animation.OvershootInterpolator(kind==POP?2.2f:1.1f);
        v.setAlpha(p);
        if(kind==POP){float sc=0.3f+0.7f*p;v.setScaleX(sc);v.setScaleY(sc);v.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(left).setInterpolator(ease).start();}
        else{v.setTranslationY((1f-p)*dp(kind==LIFT?40:14));v.animate().alpha(1f).translationY(0f).setDuration(left).setInterpolator(ease).start();}}
    /**
     * One frame of an iPhone bubble effect, f from 0 to 1. Slam drops the message in hard, Loud
     * swells and shakes it, Gentle lets it grow in slowly. It scales from the bubble's side.
     */
    private void bubbleFrame(View v,int kind,float f){v.setPivotX(dp(60));v.setPivotY(v.getHeight()/2f);float sx=1,sy=1,rot=0,alpha=1;
        if(f>=1f){v.setScaleX(1);v.setScaleY(1);v.setRotation(0);v.setAlpha(1);return;}
        if(kind==SLAM){if(f<0.3f){float q=f/0.3f;sx=sy=2.4f-1.4f*q*q;alpha=Math.min(1f,q*2.5f);}
            else if(f<0.55f){float q=(f-0.3f)/0.25f,bump=(float)Math.sin(Math.PI*q);sx=1+0.07f*bump;sy=1-0.09f*bump;}}
        else if(kind==LOUD){if(f<0.2f){float q=f/0.2f;sx=sy=1+0.45f*(1-(1-q)*(1-q));alpha=Math.min(1f,q*4);}
            else if(f<0.75f){sx=sy=1.45f;rot=4.5f*(float)Math.sin((f-0.2f)*2*Math.PI*7);}
            else{float q=(f-0.75f)/0.25f;sx=sy=1.45f-0.45f*q*q*(3-2*q);}}
        else{float q=1-(1-f)*(1-f)*(1-f);sx=sy=0.5f+0.5f*q;alpha=0.35f+0.65f*Math.min(1f,f*1.6f);}
        v.setScaleX(sx);v.setScaleY(sy);v.setRotation(rot);v.setAlpha(alpha);}
    /** Slam lands with a jolt: the chat shakes for a moment. */
    private void slamShake(View bubble){if(scroll==null||!bubble.isAttachedToWindow())return;View list=scroll;bubble.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM);
        ValueAnimator a=ValueAnimator.ofFloat(0f,1f);a.setDuration(360);a.addUpdateListener(x->{float q=(float)x.getAnimatedValue();list.setTranslationY((float)(Math.sin(q*Math.PI*6)*(1-q)*dp(5)));});
        a.addListener(new android.animation.AnimatorListenerAdapter(){@Override public void onAnimationEnd(android.animation.Animator an){list.setTranslationY(0);}});a.start();}
    // ---- Message effects ----
    boolean effectsOn(){return getSharedPreferences("paired",MODE_PRIVATE).getBoolean("message_effects",true);}
    /** The effect a message plays: the one an iPhone sent it with, or one its words set off ("Happy birthday"). */
    private static String effectOf(JSONObject m){String e=PairedProtocol.effect(m);return e.isEmpty()?Effects.phrase(PairedProtocol.text(m)):e;}
    private EffectView playing;
    /** Plays a full-screen effect over the chat; mid is the message it's for (null for one you just sent). */
    private void playEffect(String effect,String mid,String text){
        if(chatFrame==null||!screen.equals("chat")||!Effects.fullScreen(effect)||!ValueAnimator.areAnimatorsEnabled())return;
        if(playing!=null)playing.stop();FrameLayout frame=chatFrame;
        playing=new EffectView(this,effect,()->{View v=mid==null?null:bubbleViews.get(mid);if(v==null||!v.isAttachedToWindow())return null;
            int[] a=new int[2],f=new int[2];v.getLocationInWindow(a);frame.getLocationInWindow(f);
            return new android.graphics.RectF(a[0]-f[0],a[1]-f[1],a[0]-f[0]+v.getWidth(),a[1]-f[1]+v.getHeight());},text,surface,ink);
        frame.addView(playing,new FrameLayout.LayoutParams(-1,-1));}
    /** Plays a message's effect again (long-press menu, or the "Sent with" line under it). */
    private void replayEffect(JSONObject m,String effect){String mid=m.optString("messageID");
        if(Effects.fullScreen(effect)){playEffect(effect,mid,PairedProtocol.text(m));return;}
        int kind=Effects.SLAM.equals(effect)?SLAM:Effects.LOUD.equals(effect)?LOUD:Effects.GENTLE.equals(effect)?GENTLE:-1;
        View row=messageViews.get(mid);if(kind<0||row==null||!row.isAttachedToWindow())return;motionRunning.remove("m:"+mid);motion(row,"m:"+mid,kind,true);}
    /** Under a message an iPhone sent with an effect: which one, and a tap plays it again. */
    private View effectLine(JSONObject m,String effect,boolean outgoing){TextView t=text("✨ Sent with "+Effects.label(effect)+" · Replay",11,muted,false);
        t.setGravity(outgoing?Gravity.END:Gravity.START);t.setPadding(dp(16),dp(3),dp(16),dp(1));t.setContentDescription("Sent with "+Effects.label(effect)+". Tap to replay it.");
        t.setOnClickListener(v->replayEffect(m,effect));return t;}
    private static final long INK_SHOWN_MS=9000;
    /** Invisible ink messages you've uncovered, and until when they stay uncovered. */
    private final Map<String,Long> inkShownUntil=new HashMap<>();
    /** Invisible ink: the message stays blurred until you tap it, and covers itself again after a few seconds. */
    private View invisibleInk(View content,JSONObject m){String mid=m.optString("messageID");FrameLayout box=new FrameLayout(this);box.addView(content,new FrameLayout.LayoutParams(-1,-2));
        View cover=new View(this);cover.setContentDescription("Invisible ink message. Double-tap to show it.");box.addView(cover,new FrameLayout.LayoutParams(-1,-1));
        float blur=dp(10);Runnable hide=()->{cover.setVisibility(View.VISIBLE);content.setRenderEffect(android.graphics.RenderEffect.createBlurEffect(blur,blur,android.graphics.Shader.TileMode.DECAL));};
        Runnable later=()->{Long until=inkShownUntil.get(mid);if(until!=null&&until>System.currentTimeMillis()+50)return;inkShownUntil.remove(mid);if(box.isAttachedToWindow())hide.run();};
        long left=inkShownUntil.getOrDefault(mid,0L)-System.currentTimeMillis();
        if(left>0){cover.setVisibility(View.GONE);box.postDelayed(later,left);}else hide.run();
        cover.setOnClickListener(v->{inkShownUntil.put(mid,System.currentTimeMillis()+INK_SHOWN_MS);cover.setVisibility(View.GONE);
            ValueAnimator a=ValueAnimator.ofFloat(blur,0f);a.setDuration(420);a.addUpdateListener(x->{float r=(float)x.getAnimatedValue();content.setRenderEffect(r<0.5f?null:android.graphics.RenderEffect.createBlurEffect(r,r,android.graphics.Shader.TileMode.DECAL));});
            a.addListener(new android.animation.AnimatorListenerAdapter(){@Override public void onAnimationEnd(android.animation.Animator an){content.setRenderEffect(null);}});a.start();box.postDelayed(later,INK_SHOWN_MS);});
        cover.setOnLongClickListener(v->{messageSheet(m);return true;});return box;}
    private void renderMessages(boolean bottom){if(items==null||!screen.equals("chat"))return;refreshReadingLanguage();loadSavedTranslations(chatId);queueAutoTranslation();ui.post(this::updateQuickRow);long perfAll=Perf.start(),perf=perfAll;refreshSavedAttachments();voiceCards.clear();voiceOrder.clear();
        ScrollView sv=scroll;View content=sv.getChildAt(0);int y,before;boolean atBottom;Spot spot;
        // If the last redraw hasn't been laid out yet, its new views have no positions; keep aiming where it was aiming.
        if(placing!=null&&placingIn==sv){sv.getViewTreeObserver().removeOnPreDrawListener(placing);placing=null;y=placeY;before=placeBefore;atBottom=bottom||placeBottom;spot=atBottom?null:placeSpot;}
        else{y=sv.getScrollY();before=content.getHeight();atBottom=bottom||before-sv.getHeight()-y<dp(80);spot=atBottom?null:spotAt(y);}
        boolean restoring=restoreSpot!=null&&!bottom;if(restoreSpot!=null){if(!bottom){spot=restoreSpot;atBottom=false;}restoreSpot=null;}
        // Drawn up to an older message: never "at the bottom" (newer ones aren't drawn), unless asked to go there.
        if(bottom&&drawnUntil>0){drawnUntil=0;limit=WINDOW;}if(drawnUntil>0){atBottom=false;if(spot==null)spot=spotAt(y);}
        placeY=y;placeBefore=before;placeBottom=atBottom;placeSpot=spot;
        boolean toBottom=atBottom;String keepId=spot==null?null:spot.id;int keepOffset=spot==null?0:spot.offset;
        items.removeAllViews();unreadDivider=null;inlineSeen=false;Perf.end("messages: clear",perf);perf=Perf.start();
        // Queued texts are read before the chat's messages: the service saves Google's copy of a sent text
        // before it drops the queued one, so reading in this order can show both (one is then left out) but never neither.
        List<JSONObject> queued=outbox.forChat(chatId);
        JSONObject c=store.chat(chatId);ChatTheme theme=chatSettings.theme(chatId);boolean group=c!=null&&PairedProtocol.other(c)==null;
        // Scrolled up reading: new messages don't push the oldest ones drawn out of the window (only at the bottom does it slide).
        if(!atBottom&&chatId.equals(oldestChat)&&oldestTime>0){int keep=drawnUntil>0?store.countBetween(chatId,oldestTime,drawnUntil):store.countSince(chatId,oldestTime);if(keep>limit)limit=keep;}
        List<JSONObject> saved=drawnUntil>0?store.messagesUpTo(chatId,limit,drawnUntil):store.messages(chatId,limit);if(!saved.isEmpty()){oldestChat=chatId;oldestTime=PairedProtocol.time(saved.get(0));}
        // Google's notices show as a centered line, or not at all; never as a message bubble.
        List<JSONObject> messages=new ArrayList<>();for(JSONObject m:saved)if(PairedProtocol.notice(m)?!PairedProtocol.event(m,c).isEmpty():!PairedProtocol.body(m).isEmpty()||!PairedProtocol.effect(m).isEmpty())messages.add(m);
        moreSaved=messages.size()>=limit-5;if(moreSaved)items.addView(button("Show more saved messages",false,()->{limit+=WINDOW;renderMessages(false);}));
        // iPhone reactions sent as text ("Laughed at an image") go on the message they're about, like any other reaction.
        tapbacks=new HashMap<>();messages=placeTapbacks(messages,tapbacks);
        // Calls with this person (from the phone's call log, shown only here) go among the messages by time.
        if(!group&&callsChat.equals(chatId)&&!chatCalls.isEmpty()&&callsOn())messages=withCalls(messages,chatCalls,moreSaved&&!messages.isEmpty()?PairedProtocol.time(messages.get(0)):0);
        // Photos sent together (one message each) are one album, as on an iPhone. One that's reacted to, or failed to send, ends its album.
        List<JSONObject> unjoined=messages;messages=PhotoAlbums.join(messages,c,x->!reactorsOf(x).isEmpty()||PairedProtocol.failed(x));
        if(messages.isEmpty()){TextView empty=text(PairedService.ready()?"No messages have synced for this conversation yet.":"Messages will appear once the connection is ready.",14,muted,false);empty.setGravity(Gravity.CENTER);empty.setPadding(dp(24),dp(48),dp(24),dp(24));items.addView(empty);}
        else if(store.page("messages:"+chatId,false).isEmpty()&&!store.page("messages:"+chatId,true).isEmpty()){TextView end=text(store.page("messages:"+chatId,true),12,muted,false);end.setGravity(Gravity.CENTER);end.setPadding(dp(16),dp(8),dp(16),dp(8));items.addView(end);}
        Perf.end("messages: read",perf);perf=Perf.start();
        int n=messages.size();boolean[] out=new boolean[n],replyTo=new boolean[n],reacted=new boolean[n];String[] who=new String[n],line=new String[n],ev=new String[n];long[] at=new long[n];
        for(int i=0;i<n;i++){JSONObject m=messages.get(i);if(CallLines.isCall(m)){who[i]="";at[i]=PairedProtocol.time(m);ev[i]=CallLines.label(m);line[i]=ev[i];continue;}
            out[i]=PairedProtocol.outgoing(m,c);who[i]=out[i]?"":m.optString("participantID");at[i]=PairedProtocol.time(m);
            line[i]=ChatText.reactionLine(out[i]?"You":senderFirst(m,c),PairedProtocol.body(m));
            ev[i]=PairedProtocol.event(m,c);if(!ev[i].isEmpty())line[i]=ev[i];
            // An effect sent on its own (an iPhone's "(sent with Confetti)" with no text) is a quiet line you can tap to replay.
            if(line[i]==null&&PairedProtocol.body(m).isEmpty())line[i]="✨ "+(out[i]?"You":senderFirst(m,c))+" sent "+Effects.label(PairedProtocol.effect(m));
            replyTo[i]=ReplyReferences.isReply(m);
            reacted[i]=!reactorsOf(m).isEmpty();}
        int lastOut=-1;for(int i=n-1;i>=0;i--)if(out[i]&&line[i]==null){lastOut=i;break;}
        // Read stays with each run of messages you sent (its last one), not just the latest, so scrolling back shows what was read.
        boolean[] keepsRead=new boolean[n];
        for(int i=0;i<n;i++)if(out[i]&&line[i]==null&&i!=lastOut&&(i==n-1||!(out[i+1]&&line[i+1]==null)))
            keepsRead[i]="OUTGOING_DISPLAYED".equals(PairedProtocol.status(messages.get(i)));
        // Opening a chat or loading older messages draws without motion; so does a catch-up that brings many at once.
        boolean fresh=!chatId.equals(motionChat)||anchorOlder;if(!chatId.equals(motionChat)){motionChat=chatId;motionSeen.clear();motionOutbox.clear();motionReactions.clear();motionRunning.clear();motionOutboxBefore=0;}
        int arriving=0;for(JSONObject m:messages)if(!motionSeen.contains(m.optString(PhotoAlbums.FIRST,m.optString("messageID"))))arriving++;
        motionReady=!fresh&&android.animation.ValueAnimator.areAnimatorsEnabled();boolean animate=motionReady&&arriving<=4;
        Map<String,JSONObject> remindersById=new HashMap<>();for(JSONObject r:Reminders.all(this))remindersById.put(r.optString("message"),r);
        // Read receipts on: when (or whether) the receipt went out, under the message it's for.
        JSONObject receipt=chatSettings.receipts(chatId)?new ReadReceiptQueue(this).get(chatId):null;
        // Link previews open the page, which tells its owner you looked; only do that for people you know or have written to.
        boolean wrote=false;for(boolean o:out)wrote|=o;chatTrusted=c!=null&&(PairedProtocol.allKnown(c)||wrote);
        TimeZone zone=TimeZone.getDefault();String[] screenEffect=null;Perf.end("messages: prepare",perf);perf=Perf.start();
        for(int i=0;i<n;i++){JSONObject m=messages.get(i);String mid=m.optString("messageID"),motionKey=m.optString(PhotoAlbums.FIRST,mid);boolean isNew=motionSeen.add(motionKey);
            boolean sep=InboxOrder.separator(i==0?0:at[i-1],at[i],zone);
            if(sep){TextView s=text(separatorStamp(at[i]),13,muted,false);s.setGravity(Gravity.CENTER);s.setPadding(0,dp(i==0?8:20),0,dp(10));items.addView(s,new LinearLayout.LayoutParams(-1,-2));}
            if(CallLines.isCall(m)){if(!sep&&i>0)gap(items,8);items.addView(callLine(m),new LinearLayout.LayoutParams(-1,-2));continue;}
            // Group and chat events ("Sam left", "Now end-to-end encrypted") are centered notes.
            if(!ev[i].isEmpty()){if(!sep&&i>0)gap(items,8);TextView t=text(ev[i],12,muted,false);t.setGravity(Gravity.CENTER);t.setPadding(dp(24),dp(4),dp(24),dp(4));items.addView(t,new LinearLayout.LayoutParams(-1,-2));continue;}
            // iPhone reactions sent as text ("Loved an image") become one quiet line instead of a bubble.
            if(line[i]!=null){if(!sep&&i>0)gap(items,8);TextView t=text(line[i],13,muted,false);t.setGravity(out[i]?Gravity.END:Gravity.START);t.setPadding(dp(14),dp(2),dp(14),dp(2));items.addView(t,new LinearLayout.LayoutParams(-1,-2));
                String alone=PairedProtocol.body(m).isEmpty()?PairedProtocol.effect(m):"";
                if(!alone.isEmpty()){t.setOnClickListener(v->replayEffect(m,alone));if(animate&&isNew&&!out[i]&&effectsOn()&&Effects.fullScreen(alone))screenEffect=new String[]{alone,null,""};}
                continue;}
            boolean joinPrev=!sep&&i>0&&line[i-1]==null&&!replyTo[i]&&!reacted[i-1]&&InboxOrder.grouped(out[i-1],who[i-1],at[i-1],out[i],who[i],at[i]);
            boolean joinNext=i+1<n&&line[i+1]==null&&!replyTo[i+1]&&!reacted[i]&&!InboxOrder.separator(at[i],at[i+1],zone)&&InboxOrder.grouped(out[i],who[i],at[i],out[i+1],who[i+1],at[i+1]);
            if(!sep&&i>0)gap(items,joinPrev?3:12);
            if(unreadSince>0&&unreadDivider==null&&i>0&&!out[i]&&at[i]>unreadSince){int count=0;for(int k=i;k<n;k++)if(!out[k]&&at[k]>unreadSince&&ev[k].isEmpty()&&line[k]==null)count++;
                unreadCount=count;unreadDivider=newMessagesLine(count);items.addView(unreadDivider);}
            if(group&&!out[i]&&!joinPrev&&!replyTo[i]){TextView sender=text(senderName(m,c),12,muted,false);sender.setPadding(dp(14),0,0,dp(4));items.addView(sender);}
            long perfB=Perf.start();View bub=bubble(m,c,theme,out[i],joinPrev,joinNext);Perf.end("bubble: build",perfB);perfB=Perf.start();
            View b=timed(swipeToReply(bub,m),at[i],out[i]);if(selecting)b=selectable(b,m);items.addView(b);messageViews.put(m.optString("messageID"),b);for(JSONObject member:PhotoAlbums.members(m))messageViews.put(member.optString("messageID"),b);Perf.end("bubble: wrap",perfB);perfB=Perf.start();
            // A new message's effect (an iPhone's Slam or Balloons, or "Happy birthday"): bubble effects replace the usual slide in.
            String fx=animate&&isNew&&!out[i]&&effectsOn()?effectOf(m):"";
            if(Effects.fullScreen(fx))screenEffect=new String[]{fx,mid,PairedProtocol.text(m)};
            int kind=Effects.SLAM.equals(fx)?SLAM:Effects.LOUD.equals(fx)?LOUD:Effects.GENTLE.equals(fx)?GENTLE:SLIDE;
            // A sent message already lifted in as its "Sending…" row, so it doesn't animate again when Google confirms it.
            motion(b,"m:"+motionKey,kind,animate&&isNew&&(!out[i]||motionOutboxBefore==0));
            List<String[]> reactors=reactorsOf(m);
            if(!reactors.isEmpty()){LinearLayout.LayoutParams rl=new LinearLayout.LayoutParams(-1,-2);rl.topMargin=-dp(7);View pill=reactionPill(m,c,reactors,out[i]);items.addView(pill,rl);
                Integer had=motionReactions.put(mid,reactors.size());motion(((ViewGroup)pill).getChildAt(0),"r:"+mid,POP,motionReady&&!isNew&&(had==null||reactors.size()>had));}
            else motionReactions.remove(mid);
            String noted=PairedProtocol.effect(m);if(!noted.isEmpty()&&!Effects.INK.equals(noted))items.addView(effectLine(m,noted,out[i]),new LinearLayout.LayoutParams(-1,-2));
            if(!out[i]){String code=TextScan.code(PairedProtocol.text(m));if(!code.isEmpty())items.addView(codeChip(code,false,theme));}
            JSONObject rem=remindersById.get(mid);
            if(rem!=null){TextView rt=text("⏰ Reminder "+separatorStamp(rem.optLong("at")),11,muted,false);rt.setGravity(out[i]?Gravity.END:Gravity.START);rt.setPadding(dp(16),dp(2),dp(16),0);rt.setOnClickListener(v->remindMenu(m));items.addView(rt,new LinearLayout.LayoutParams(-1,-2));}
            if(starred.has(m.optString("messageID"))){TextView st=text("★ Starred",11,muted,false);st.setGravity(out[i]?Gravity.END:Gravity.START);st.setPadding(dp(16),dp(2),dp(16),0);items.addView(st,new LinearLayout.LayoutParams(-1,-2));}
            if(!out[i]&&receipt!=null&&receipt.optString("messageID").equals(m.optString("messageID"))){View read=readLine(receipt);if(read!=null)items.addView(read,new LinearLayout.LayoutParams(-1,-2));}
            if(i==lastOut||keepsRead[i]||(out[i]&&PairedProtocol.failed(m)))items.addView(statusRow(m,theme));Perf.end("bubble: extras",perfB);
        }
        Perf.end("messages: bubbles",perf);perf=Perf.start();
        // Texts on their way, scheduled ones and the like go after the newest message, so not under an older window.
        if(drawnUntil>0){gap(items,8);items.addView(button("Show newer messages",false,this::showNewerSaved));}
        else{renderOutbox(theme,OutboxEcho.toDraw(queued,messages,System.currentTimeMillis()));renderPendingMedia(theme);renderScheduled(theme);renderArrivals(theme);}if(inline!=null&&!inlineSeen)stopInline();
        int pendingHere=0;for(PendingMedia p:pendingMedia)if(p.chat.equals(chatId))pendingHere++;motionOutboxBefore=outbox.forChat(chatId).size()+pendingHere;
        watchSending(unjoined,c);
        // Played once the chat is laid out, so it can find the message on screen.
        if(screenEffect!=null){String[] fx=screenEffect;ui.post(()->{if(screen.equals("chat"))playEffect(fx[0],fx[1],fx[2]);});}
        // Count messages that arrived while scrolled up, for the ↓ button.
        long newest=0;int arrived=0;for(int i=0;i<n;i++){newest=Math.max(newest,at[i]);if(newestSeenTime>0&&at[i]>newestSeenTime&&!out[i]&&ev[i].isEmpty())arrived++;}
        if(atBottom)newWhileAway=0;else newWhileAway+=arrived;newestSeenTime=Math.max(newestSeenTime,newest);if(atBottom)pinnedBottom=true;updateJumpButton();
        // Position before the next frame is drawn, so the chat appears already at the right place instead of sliding there.
        android.view.ViewTreeObserver.OnPreDrawListener[] once=new android.view.ViewTreeObserver.OnPreDrawListener[1];
        once[0]=()->{sv.getViewTreeObserver().removeOnPreDrawListener(once[0]);if(placing!=once[0])return true;placing=null;placingIn=null;if(scroll!=sv||sv.getChildAt(0)==null)return true;
            if(anchorOlder){anchorOlder=false;moveTo(sv,y+Math.max(0,sv.getChildAt(0).getHeight()-before));}
            else if(toBottom&&unreadJump&&unreadDivider!=null&&sv.getChildAt(0).getHeight()-unreadDivider.getTop()>sv.getHeight()){
                // More unread than fits on screen: start at the first one, with ↓ to jump to the newest.
                unreadJump=false;sv.scrollTo(0,Math.max(0,unreadDivider.getTop()-dp(12)));pinnedBottom=false;newWhileAway=unreadCount;updateJumpButton();}
            else if(toBottom){sv.scrollTo(0,sv.getChildAt(0).getHeight());pinnedBottom=true;if(n>0)unreadJump=false;}
            else{View again=keepId==null?null:messageViews.get(keepId);boolean found=again!=null&&again.getParent()==items;
                // Going back to a message that isn't loaded any more: the newest is a better guess than the top.
                if(!found&&restoring){sv.scrollTo(0,sv.getChildAt(0).getHeight());pinnedBottom=true;}else{moveTo(sv,found?Math.max(0,again.getTop()-keepOffset):y);pinnedBottom=drawnUntil==0&&sv.getChildAt(0).getHeight()-sv.getHeight()-sv.getScrollY()<dp(80);updateJumpButton();}}
            keepSpot=pinnedBottom?null:spotAt(sv.getScrollY());return true;};
        placing=once[0];placingIn=sv;sv.getViewTreeObserver().addOnPreDrawListener(once[0]);Perf.end("messages: rest",perf);Perf.end("messages: total",perfAll);
    }
    /** A message's reactions, including iPhone reactions that came as text and were placed on it. */
    private List<String[]> reactorsOf(JSONObject m){List<String[]> all=PairedProtocol.reactors(m),more=tapbacks.get(m.optString("messageID"));
        if(more==null||more.isEmpty())return all;all=new ArrayList<>(all);all.addAll(more);return all;}
    /**
     * Puts iPhone reaction texts on the messages they're about (see ChatText.tapbackTarget) and
     * returns the messages left to show. A reaction it can't place stays as its own quiet line.
     */
    private List<JSONObject> placeTapbacks(List<JSONObject> messages,Map<String,List<String[]>> into){
        int n=messages.size();List<ChatText.Said> said=new ArrayList<>(n);ChatText.Tapback[] tb=new ChatText.Tapback[n];boolean[] skip=new boolean[n];boolean any=false;
        for(int i=0;i<n;i++){JSONObject m=messages.get(i);String text=PairedProtocol.text(m),reply=ChatText.replyFallbackBody(text);List<JSONObject> media=PairedProtocol.media(m);
            boolean image=false,video=false,audio=false,file=false;
            for(JSONObject a:media){String k=PairedProtocol.mediaKind(a);image|=k.equals("image");video|=k.equals("video");audio|=k.equals("audio");file|=k.equals("file");}
            said.add(new ChatText.Said(m.optString("participantID"),reply!=null?reply:text,image,video,audio,file));
            if(media.isEmpty()&&PairedProtocol.location(m)==null){tb[i]=ChatText.tapback(text);skip[i]=tb[i]!=null;any|=skip[i];}}
        if(!any)return messages;
        List<JSONObject> shown=new ArrayList<>(n);
        for(int i=0;i<n;i++){ChatText.Tapback t=tb[i];if(t==null){shown.add(messages.get(i));continue;}
            int j=ChatText.tapbackTarget(t,i,said,skip);if(j<0){shown.add(messages.get(i));continue;}
            String who=said.get(i).sender;List<String[]> on=into.computeIfAbsent(messages.get(j).optString("messageID"),k->new ArrayList<>());
            // One reaction each, as on an iPhone: a new one replaces theirs, and a removal takes it off.
            on.removeIf(r->r[1].equals(who)&&(!t.removed||ReactionParser.sameEmoji(r[0],t.emoji)));
            if(!t.removed)on.add(new String[]{t.emoji,who});}
        return shown;}
    /** Puts a text's links (worked out once, see TextScan) on a bubble; false when it has none. */
    private static boolean applyLinks(TextView t,TextScan scan){if(scan.linkUrls.length==0)return false;SpannableString sp=new SpannableString(t.getText());boolean any=false;
        for(int k=0;k<scan.linkUrls.length;k++){int[] r=scan.linkRanges[k];if(r[0]<0||r[1]>sp.length()||r[0]>=r[1])continue;sp.setSpan(new URLSpan(scan.linkUrls[k]),r[0],r[1],Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);any=true;}
        if(any)t.setText(sp);return any;}
    /**
     * Holding a link in a message offers that link (open, copy, share) instead of the whole
     * message; holding anywhere else in the text offers the message. Lifting your finger after a
     * hold never opens the link.
     */
    private void holdLinks(TextView text,JSONObject m){float[] at={-1,-1};boolean[] held={false};
        text.setOnTouchListener((v,e)->{int action=e.getActionMasked();
            if(action==MotionEvent.ACTION_DOWN){at[0]=e.getX();at[1]=e.getY();held[0]=false;}
            else if(action==MotionEvent.ACTION_UP&&held[0]){held[0]=false;MotionEvent cancel=MotionEvent.obtain(e);cancel.setAction(MotionEvent.ACTION_CANCEL);v.onTouchEvent(cancel);cancel.recycle();return true;}
            return false;});
        text.setOnLongClickListener(v->{held[0]=true;URLSpan link=linkAt(text,at[0],at[1]);if(link!=null)linkSheet(link.getURL(),m);else messageSheet(m);return true;});}
    /** The link under a point in a text (view coordinates), or null. Only a touch on the link's own words counts, not the space past the end of its line. */
    static URLSpan linkAt(TextView t,float x,float y){android.text.Layout layout=t.getLayout();if(x<0||layout==null||!(t.getText() instanceof Spanned))return null;
        int line=layout.getLineForVertical((int)(y-t.getTotalPaddingTop()+t.getScrollY()));float lx=x-t.getTotalPaddingLeft()+t.getScrollX();
        if(lx<layout.getLineLeft(line)||lx>layout.getLineRight(line))return null;
        int offset=layout.getOffsetForHorizontal(line,lx);URLSpan[] spans=((Spanned)t.getText()).getSpans(offset,offset,URLSpan.class);
        for(URLSpan span:spans){int start=((Spanned)t.getText()).getSpanStart(span),end=((Spanned)t.getText()).getSpanEnd(span);if(offset>=start&&offset<=end)return span;}return null;}
    /**
     * A link held in a message (or its preview): the message's own sheet, reactions on top as always,
     * with the link's actions first in it (open, copy or share it; call, text or copy a number; email
     * or copy an address).
     */
    private void linkSheet(String url,JSONObject m){messageSheet(m,url==null?"":url);}
    /** What can be done with a link, for the hold sheet: its labels, icons and actions; gives back how to name it. */
    private String linkActions(String u,List<String> labels,List<Integer> icons,List<Runnable> actions){String lower=u.toLowerCase(Locale.ROOT),title;
        ClipboardManager clip=getSystemService(ClipboardManager.class);
        if(lower.startsWith("mailto:")){String address=Uri.decode(u.substring(7));title=address;
            labels.add("Write an email");icons.add(R.drawable.ic_send);actions.add(()->openLink(u));
            labels.add("Copy email address");icons.add(R.drawable.ic_copy);actions.add(()->clip.setPrimaryClip(ClipData.newPlainText("Email address",address)));}
        else if(lower.startsWith("tel:")){String number=Uri.decode(u.substring(4));title=readableNumber(number);
            labels.add("Call");icons.add(R.drawable.ic_call);actions.add(()->callNumber(number));
            labels.add("Text "+title);icons.add(R.drawable.ic_chat);actions.add(()->startChat(number));
            labels.add("Copy number");icons.add(R.drawable.ic_copy);actions.add(()->clip.setPrimaryClip(ClipData.newPlainText("Phone number",number)));}
        else{title=ChatText.shortLink(u);
            labels.add("Open link");icons.add(R.drawable.ic_open);actions.add(()->openLink(u));
            labels.add("Copy link");icons.add(R.drawable.ic_link);actions.add(()->clip.setPrimaryClip(ClipData.newPlainText("Link",u)));
            labels.add("Share link");icons.add(R.drawable.ic_send);actions.add(()->startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,u),"Share link")));
            MusicLinks.Link music=MusicApps.link(u);if(music!=null){boolean podcast=MusicApps.podcast(music);MusicLinks.App mine=MusicApps.chosen(this,podcast);
                JSONObject known=mine==null?null:MusicApps.peek(this,u,mine);String page=known==null?"":known.optString("universal");
                if(!page.isEmpty()){labels.add("Open on song.link (every app)");icons.add(R.drawable.ic_open);actions.add(()->openLink(page));}
                labels.add(podcast?"Choose podcast app\u2026":"Choose music app\u2026");icons.add(R.drawable.ic_link);actions.add(()->chooseMusicApp(podcast,chosen->renderMessages(false)));}}
        return title;}
    private View bubble(JSONObject m,JSONObject c,ChatTheme theme,boolean outgoing,boolean joinPrev,boolean joinNext){
        View v=bubbleBody(m,c,theme,outgoing,joinPrev,joinNext);return Effects.INK.equals(PairedProtocol.effect(m))&&effectsOn()?invisibleInk(v,m):v;}
    private View bubbleBody(JSONObject m,JSONObject c,ChatTheme theme,boolean outgoing,boolean joinPrev,boolean joinNext){
        LinearLayout wrap=vertical();bubbleViews.put(m.optString("messageID"),wrap);String body=PairedProtocol.text(m),fallback=ChatText.replyFallbackBody(body);List<JSONObject> media=PairedProtocol.media(m);
        // Google's copy has only the caption so far: the photo you sent is shown here until your phone adds it.
        PendingMedia waiting=media.isEmpty()?echoFor(m.optString("messageID")):null;if(waiting!=null)wrap.addView(pendingThumb(waiting,theme),new LinearLayout.LayoutParams(-1,-2));
        String target=store.replyTarget(m);
        if(ReplyReferences.isReply(m))addReplyContext(wrap,m,c,theme,outgoing,target);
        // Photos sent one message each, together: one album grid of them all (each photo's long-press is for its own message).
        if(m.has(PhotoAlbums.MEMBERS)){List<JSONObject> parts=new ArrayList<>(),owners=new ArrayList<>();
            for(JSONObject member:PhotoAlbums.members(m))for(JSONObject a:PairedProtocol.media(member)){parts.add(a);owners.add(member);}
            wrap.addView(albumView(m,parts,outgoing,owners),new LinearLayout.LayoutParams(-1,-2));wrap.setTag("photo-album");return wrap;}
        // Several photos or videos sent together become one album grid; anything else is shown on its own.
        List<JSONObject> visual=new ArrayList<>(),rest=new ArrayList<>();for(JSONObject a:media){String k=PairedProtocol.mediaKind(a);if((k.equals("image")||k.equals("video"))&&!PairedProtocol.contactCard(a))visual.add(a);else rest.add(a);}
        if(visual.size()>=2){wrap.addView(albumView(m,visual,outgoing,null),new LinearLayout.LayoutParams(-1,-2));if(!rest.isEmpty())gap(wrap,4);}else rest=media;
        for(int k=0;k<rest.size();k++){if(k>0)gap(wrap,4);wrap.addView(mediaView(m,rest.get(k),outgoing,theme),new LinearLayout.LayoutParams(-1,-2));}
        JSONObject place=PairedProtocol.location(m);if(place!=null){if(!media.isEmpty())gap(wrap,4);wrap.addView(locationCard(m,place,outgoing,theme),new LinearLayout.LayoutParams(-1,-2));}
        if((!media.isEmpty()||place!=null)&&(fallback!=null?fallback:body).isEmpty())return wrap;
        if(!media.isEmpty()||place!=null)gap(wrap,4);
        LinearLayout line=row();line.setGravity(outgoing?Gravity.END:Gravity.START);
        LinearLayout b=vertical();b.setPadding(dp(16),dp(11),dp(16),dp(11));
        float big=dp(22),small=dp(5);float top=joinPrev?small:big,bottomR=joinNext?small:big;
        GradientDrawable shape=new GradientDrawable();shape.setColor(outgoing?theme.bubble(dark):surface);
        shape.setCornerRadii(outgoing?new float[]{big,big,top,top,bottomR,bottomR,big,big}:new float[]{top,top,big,big,big,big,bottomR,bottomR});b.setBackground(shape);
        String mid=m.optString("messageID");String[] tr=translations.get(mid);if(tr!=null&&!tr[3].equals(translationWords(m))){translations.remove(mid);tr=null;}
        boolean translatedShown=tr!=null&&!showingOriginal.contains(mid);
        // Sent after translating: shown as sent, with what you wrote a tap away.
        SentOriginals.Original wrote=outgoing&&tr==null?SentOriginals.find(this,chatId,fallback!=null?fallback:body):null;boolean wroteShown=wrote!=null&&showingWritten.contains(mid);
        String displayed=translatedShown?tr[0]:wroteShown?wrote.text:(fallback!=null?fallback:body);
        TextView text=text(displayed,17,outgoing?theme.onBubble(dark):ink,false);text.setTextSize(17*textScale*chatZoom);text.setLineSpacing(0,1.1f);text.setMaxWidth(Math.round(getResources().getDisplayMetrics().widthPixels*0.72f));b.addView(text);zoomTexts.add(text);
        // One to three emoji alone are shown large, without a bubble.
        if(media.isEmpty()&&target.isEmpty()&&fallback==null){int jumbo=ChatText.emojiOnly(body);if(jumbo>0){zoomTexts.remove(text);text.setTextSize(jumbo==1?48:jumbo==2?40:34);b.setBackground(null);b.setPadding(dp(4),0,dp(4),0);}}
        TextScan scan=TextScan.of(text.getText().toString(),PairedProtocol.time(m)>0?PairedProtocol.time(m):System.currentTimeMillis());
        if(applyLinks(text,scan)){text.setLinkTextColor(outgoing?theme.onBubble(dark):ink);text.setHighlightColor(Color.TRANSPARENT);text.setMovementMethod(LinkMovementMethod.getInstance());text.setOnLongClickListener(v->{messageSheet(m);return true;});}
        // Street addresses open in your maps app.
        List<int[]> places=scan.places;
        if(!places.isEmpty()){Spannable sp=text.getText() instanceof Spannable?(Spannable)text.getText():new SpannableString(text.getText());int linkColor=outgoing?theme.onBubble(dark):ink;
            for(int[] r:places){if(sp.getSpans(r[0],r[1],URLSpan.class).length>0)continue;String where=sp.subSequence(r[0],r[1]).toString();
                sp.setSpan(new ClickableSpan(){@Override public void onClick(View w){openPlace(where);}@Override public void updateDrawState(TextPaint ds){ds.setColor(linkColor);ds.setUnderlineText(true);}},r[0],r[1],Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);}
            text.setText(sp);text.setHighlightColor(Color.TRANSPARENT);text.setMovementMethod(LinkMovementMethod.getInstance());text.setOnLongClickListener(v->{messageSheet(m);return true;});}
        // Tracking numbers, flights, "Friday at 6" and "May 21-28" are tappable too.
        List<SmartText.Hit> smart=scan.smart;
        if(!smart.isEmpty()){Spannable sp=text.getText() instanceof Spannable?(Spannable)text.getText():new SpannableString(text.getText());int linkColor=outgoing?theme.onBubble(dark):ink;boolean added=false;
            for(SmartText.Hit h:smart){if(sp.getSpans(h.start,h.end,URLSpan.class).length>0||sp.getSpans(h.start,h.end,ClickableSpan.class).length>0)continue;added=true;
                sp.setSpan(new ClickableSpan(){@Override public void onClick(View w){smartTap(h,m,c);}@Override public void updateDrawState(TextPaint ds){ds.setColor(linkColor);ds.setUnderlineText(true);}},h.start,h.end,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);}
            if(added){text.setText(sp);text.setHighlightColor(Color.TRANSPARENT);text.setMovementMethod(LinkMovementMethod.getInstance());text.setOnLongClickListener(v->{messageSheet(m);return true;});}}
        if(text.getMovementMethod()!=null)holdLinks(text,m);
        b.setOnLongClickListener(v->{messageSheet(m);return true;});b.setOnClickListener(v->tapped(m,b));if(text.getMovementMethod()!=null)text.setOnClickListener(v->tapped(m,b));
        View translated=null;
        if(tr!=null){TextView toggle=text(translatedShown?"Translated · Show original":"Original · Show "+Translation.label(tr[2])+" translation",12,theme.accent(dark),false);toggle.setPadding(dp(14),dp(6),dp(14),dp(6));toggle.setMinHeight(dp(36));toggle.setGravity(outgoing?Gravity.END:Gravity.START);pressable(toggle);
            toggle.setContentDescription(translatedShown?"Translated from "+tr[1]+" to "+Translation.label(tr[2])+". Show original":"Show translation");toggle.setOnClickListener(v->toggleOriginal(mid));translated=toggle;}
        else if(wrote!=null){String in=Translation.label(wrote.to);TextView toggle=text(wroteShown?"What you wrote · Show what was sent":"Sent in "+in+" · Show what you wrote",12,theme.accent(dark),false);
            toggle.setPadding(dp(14),dp(6),dp(14),dp(6));toggle.setMinHeight(dp(36));toggle.setGravity(Gravity.END);pressable(toggle);
            toggle.setContentDescription(wroteShown?"Showing what you wrote. Show what was sent in "+in:"Sent in "+in+". Show what you wrote");
            toggle.setOnClickListener(v->{if(!showingWritten.remove(mid))showingWritten.add(mid);renderMessages(false);});translated=toggle;}
        if(m.optBoolean("_edited")){TextView ed=text("Edited",11,muted,false);ed.setPadding(dp(14),0,dp(14),dp(2));ed.setGravity(outgoing?Gravity.END:Gravity.START);wrap.addView(ed,new LinearLayout.LayoutParams(-1,-2));}
        line.addView(b,new LinearLayout.LayoutParams(-2,-2));wrap.addView(line,new LinearLayout.LayoutParams(-1,-2));bubbleViews.put(m.optString("messageID"),b);
        if(translated!=null)wrap.addView(translated,new LinearLayout.LayoutParams(-1,-2));
        String url=linkPreviewsOn()&&(outgoing||chatTrusted)?ChatText.firstUrl(fallback!=null?fallback:body):"";
        if(!url.isEmpty()){gap(wrap,4);
            // A message that's only the link: once its preview is there, the card stands in for the bubble (like Google Messages).
            boolean linkOnly=tr==null&&wrote==null&&media.isEmpty()&&place==null&&ChatText.justUrl(displayed,url);View[] card=new View[1];
            Runnable cardShown=linkOnly?()->{line.setVisibility(View.GONE);if(card[0]!=null)bubbleViews.put(mid,card[0]);}:null;
            card[0]=linkCard(url,outgoing,m,cardShown);wrap.addView(card[0],new LinearLayout.LayoutParams(-1,-2));if(line.getVisibility()==View.GONE)bubbleViews.put(mid,card[0]);}
        else{List<SmartText.Hit> parcels=SmartText.tracking(fallback!=null?fallback:body);if(!parcels.isEmpty()){gap(wrap,4);wrap.addView(trackCard(parcels.get(0),outgoing,m),new LinearLayout.LayoutParams(-1,-2));}}
        return wrap;
    }
    /**
     * Like iPhone: who replied to whom, the original as a faded bubble above, and a thread
     * line down to the reply. Tapping the original scrolls to it.
     */
    private void addReplyContext(LinearLayout wrap,JSONObject m,JSONObject c,ChatTheme theme,boolean outgoing,String target){
        JSONObject original=target.isEmpty()?null:store.messageByReference(chatId,target);boolean originalOut=original!=null&&PairedProtocol.outgoing(original,c);
        String from=outgoing?"You":senderFirst(m,c);
        String to=original==null?"":" to "+(originalOut?(outgoing?"yourself":"you"):senderFirst(original,c));
        TextView label=text("↩ "+from+" replied"+to,12,muted,false);label.setGravity(outgoing?Gravity.END:Gravity.START);label.setPadding(dp(14),0,dp(14),dp(4));
        wrap.addView(label,new LinearLayout.LayoutParams(-1,-2));
        String quote=original!=null?displayBody(original):(target.isEmpty()?"Find original message":"Original message not loaded yet");
        LinearLayout quoteLine=row();quoteLine.setGravity(outgoing?Gravity.END:Gravity.START);
        TextView q=text(quote,14,originalOut?theme.onBubble(dark):ink,false);q.setMaxLines(2);q.setEllipsize(TextUtils.TruncateAt.END);q.setPadding(dp(14),dp(8),dp(14),dp(8));
        q.setBackground(shape(originalOut?theme.bubble(dark):surface,18));q.setAlpha(original==null?0.45f:0.6f);q.setMaxWidth(Math.round(getResources().getDisplayMetrics().widthPixels*0.62f));
        if(original!=null){q.setContentDescription("Original message: "+quote+". Tap to show it.");q.setOnClickListener(v->{if(messageViews.containsKey(target))jumpTo(target);else showMessage(original);});}
        else if(!target.isEmpty()){q.setContentDescription("Original message not loaded. Tap to find it.");q.setOnClickListener(v->findOriginal(target,6));}
        else {q.setContentDescription("Find the original message for this reply");q.setOnClickListener(v->refreshReply(m));}
        if(!store.page("reply-link:"+m.optString("messageID"),false).isEmpty())q.setOnLongClickListener(v->{
            menuSheet("Original linked on this phone",java.util.Arrays.asList("Choose a different original","Remove this local link"),java.util.Arrays.<Runnable>asList(()->chooseReplyOriginal(m),()->{store.page("reply-link:"+m.optString("messageID"),"","");renderMessages(false);}));return true;});
        LinearLayout.LayoutParams ql=new LinearLayout.LayoutParams(-2,-2);if(outgoing)ql.setMarginEnd(dp(22));else ql.setMarginStart(dp(22));quoteLine.addView(q,ql);
        wrap.addView(quoteLine,new LinearLayout.LayoutParams(-1,-2));
        View thread=new View(this){final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);{paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(2));paint.setStrokeCap(Paint.Cap.ROUND);paint.setColor(muted);paint.setAlpha(120);}
            @Override protected void onDraw(Canvas canvas){float x=outgoing?getWidth()-dp(36):dp(36);canvas.drawLine(x,dp(1),x,getHeight()-dp(1),paint);}};
        wrap.addView(thread,new LinearLayout.LayoutParams(-1,dp(10)));
    }
    /** Loads older history page by page (up to a limit) until a replied-to message is found, then shows it. */
    private void findOriginal(String target,int pagesLeft){if(!screen.equals("chat"))return;JSONObject o=store.messageByReference(chatId,target);if(o!=null){showMessage(o);return;}
        String id=chatId,cursor=store.page("messages:"+id,false);
        if(pagesLeft<=0||cursor.isEmpty()||!PairedService.ready()){toast("The original message isn't in the synced history.");return;}
        if(isBusy()){toast("Still loading. Try again in a moment.");return;}if(pagesLeft==6)toast("Finding the original message…");
        busy=true;busySince=System.currentTimeMillis();PairedService.loadMessages(id,cursor,(v,e)->{busy=false;if(!e.isEmpty()){toast(e);return;}if(screen.equals("chat")&&chatId.equals(id))findOriginal(target,pagesLeft-1);});}
    private void refreshReply(JSONObject message){
        if(isBusy()){toast("Still loading. Try again in a moment.");return;}String id=chatId,mid=message.optString("messageID");
        if(!PairedService.ready()){unlinkedReply(message);return;}
        busy=true;busySince=System.currentTimeMillis();toast("Refreshing this reply from Google Messages…");
        PairedService.refreshReply(id,mid,(v,e)->{busy=false;if(!screen.equals("chat")||!chatId.equals(id))return;
            JSONObject current=store.message(mid);if(current==null)current=message;
            String target=store.replyTarget(current);renderMessages(false);
            if(!target.isEmpty()){findOriginal(target,12);return;}
            if(!e.isEmpty())toast(e);unlinkedReply(current);});
    }
    private void unlinkedReply(JSONObject message){
        new AlertDialog.Builder(this).setTitle("Reply reference unavailable")
            .setMessage("Google Messages may show the original on your phone, but this paired copy does not currently contain a usable link. You can select the original from this conversation and keep that link on this phone.")
            .setPositiveButton("Choose original",(d,w)->chooseReplyOriginal(message))
            .setNeutralButton("Connection details",(d,w)->replyDiagnostics(message)).setNegativeButton("Close",null).show();
    }
    private void replyDiagnostics(JSONObject message){String report=ReplyReferences.diagnostics(message);
        new AlertDialog.Builder(this).setTitle("Reply connection details").setMessage(report+"\n\nThis report contains no message text, names, phone numbers, account details, or message IDs.")
            .setPositiveButton("Copy",(d,w)->{getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Reply connection details",report));toast("Connection details copied");})
            .setNegativeButton("Close",null).show();
    }
    private void chooseReplyOriginal(JSONObject reply){
        LinearLayout content=vertical();TextView heading=text("Choose the original message",18,ink,true);content.addView(heading);gap(content,8);
        TextView info=text("This selection links the reply only in Message Center on this phone.",13,muted,false);content.addView(info);gap(content,8);
        EditText search=input("Search earlier synced messages");search.setSingleLine(true);content.addView(clearable(search));gap(content,8);
        ScrollView sc=new ScrollView(this);LinearLayout choices=vertical();sc.addView(choices);content.addView(sc,new LinearLayout.LayoutParams(-1,dp(320)));
        Dialog[] dialog=new Dialog[1];Runnable show=()->{choices.removeAllViews();List<JSONObject> candidates=store.replyCandidates(reply,search.getText().toString(),100);
            for(JSONObject original:candidates){String label=(PairedProtocol.outgoing(original,store.chat(chatId))?"You":senderName(original,store.chat(chatId)))+" · "+displayBody(original);
                TextView option=text(label,15,ink,false);option.setMaxLines(3);option.setEllipsize(TextUtils.TruncateAt.END);option.setPadding(dp(12),dp(12),dp(12),dp(12));pressable(option);
                option.setOnClickListener(v->{store.linkReply(reply,original.optString("messageID"));dialog[0].dismiss();renderMessages(false);showMessage(original);});choices.addView(option);}
            if(candidates.isEmpty())choices.addView(text("No earlier synced messages match. Load more history in the chat, then try again.",14,muted,false));};
        search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int c,int n){}public void onTextChanged(CharSequence s,int a,int b,int c){show.run();}public void afterTextChanged(Editable e){}});
        show.run();dialog[0]=sheet(content);
    }
    /** A shared location: the map preview (when sent), the place, and a tap to open it in a maps app. */
    private View locationCard(JSONObject m,JSONObject place,boolean outgoing,ChatTheme theme){
        LinearLayout line=row();line.setGravity(outgoing?Gravity.END:Gravity.START);int w=Math.round(getResources().getDisplayMetrics().widthPixels*0.72f);
        LinearLayout card=vertical();card.setBackground(shape(outgoing?theme.bubble(dark):surface,22));
        card.setOutlineProvider(new ViewOutlineProvider(){@Override public void getOutline(View v,Outline o){o.setRoundRect(0,0,v.getWidth(),v.getHeight(),dp(22));}});card.setClipToOutline(true);
        JSONObject media=place.optJSONObject("media");int fg=outgoing?theme.onBubble(dark):ink;
        if(media!=null){ImageView img=new ImageView(this);img.setScaleType(ImageView.ScaleType.CENTER_CROP);int h=Math.round(w*0.55f);card.addView(img,new LinearLayout.LayoutParams(w,h));loadPreview(media,img,false,w,h);}
        String text=place.optString("text"),label=PairedProtocol.placeLabel(text);
        TextView title=text("\uD83D\uDCCD "+(label.isEmpty()?"Shared location":label),16,fg,true);title.setPadding(dp(16),dp(12),dp(16),dp(2));title.setMaxWidth(w);card.addView(title);
        TextView open=text("Open in Maps",14,fg,false);open.setAlpha(0.75f);open.setPadding(dp(16),0,dp(16),dp(12));card.addView(open);
        card.setContentDescription("Shared location: "+(label.isEmpty()?"map":label)+". Tap to open in Maps.");
        card.setOnClickListener(v->openMap(text));card.setOnLongClickListener(v->{messageSheet(m);return true;});
        line.addView(card,new LinearLayout.LayoutParams(-2,-2));return line;}
    private void openMap(String text){String url=ChatText.firstUrl(text);String label=PairedProtocol.placeLabel(text);
        // A shared pin: open its exact spot in your maps app (any app understands geo: coordinates).
        java.util.regex.Matcher at=java.util.regex.Pattern.compile("(-?\\d{1,2}\\.\\d+),\\s*(-?\\d{1,3}\\.\\d+)").matcher(url.isEmpty()?text:Uri.decode(url));
        if(at.find()){String ll=at.group(1)+","+at.group(2);openMaps(Uri.parse("geo:"+ll+"?q="+Uri.encode(ll+(label.isEmpty()?"":" ("+label+")"))),url);return;}
        if(!label.isEmpty()){openPlace(label);return;}
        if(!url.isEmpty())openMaps(null,url);}
    private void openPlace(String query){openMaps(Uri.parse("geo:0,0?q="+Uri.encode(query.replaceAll("\\s+"," ").trim())),"");}
    /** Opens in the maps app chosen in Settings; the first time, asks which one (when there's more than one). */
    private void openMaps(Uri geo,String fallbackUrl){
        if(geo==null){try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(fallbackUrl)));}catch(Exception e){toast("No app can open this map link.");}return;}
        Intent view=new Intent(Intent.ACTION_VIEW,geo);String pkg=getSharedPreferences("paired",MODE_PRIVATE).getString("maps_app","");
        if(!pkg.isEmpty()&&!pkg.equals("ask")){Intent pinned=new Intent(view).setPackage(pkg);if(pinned.resolveActivity(getPackageManager())!=null){startActivity(pinned);return;}}
        List<android.content.pm.ResolveInfo> apps=mapsApps();
        if(apps.isEmpty()){if(!fallbackUrl.isEmpty())openMaps(null,fallbackUrl);else toast("No maps app is installed.");return;}
        if(apps.size()==1||pkg.equals("ask")){startActivity(apps.size()==1?new Intent(view).setPackage(apps.get(0).activityInfo.packageName):Intent.createChooser(view,"Open with"));return;}
        chooseMapsApp(chosen->{Intent pinned=new Intent(view).setPackage(chosen);try{startActivity(pinned);}catch(Exception e){toast("That maps app couldn't open this place.");}});}
    private List<android.content.pm.ResolveInfo> mapsApps(){return getPackageManager().queryIntentActivities(new Intent(Intent.ACTION_VIEW,Uri.parse("geo:0,0?q=coffee")),0);}
    void chooseMapsApp(java.util.function.Consumer<String> then){List<android.content.pm.ResolveInfo> apps=mapsApps();if(apps.isEmpty()){toast("No maps app is installed.");return;}
        List<String> labels=new ArrayList<>();List<Runnable> actions=new ArrayList<>();
        for(android.content.pm.ResolveInfo r:apps){String pkg=r.activityInfo.packageName;labels.add(String.valueOf(r.loadLabel(getPackageManager())));
            actions.add(()->{getSharedPreferences("paired",MODE_PRIVATE).edit().putString("maps_app",pkg).apply();if(then!=null)then.accept(pkg);else if(screen.equals("settings"))settings();});}
        labels.add("Ask every time");actions.add(()->{getSharedPreferences("paired",MODE_PRIVATE).edit().putString("maps_app","ask").apply();if(screen.equals("settings"))settings();});
        menuSheet("Open places in",labels,actions);}
    String mapsAppLabel(){String pkg=getSharedPreferences("paired",MODE_PRIVATE).getString("maps_app","");if(pkg.isEmpty())return "Ask the first time";if(pkg.equals("ask"))return "Ask every time";
        try{return String.valueOf(getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(pkg,0)));}catch(Exception e){return "Ask the first time";}}
    /** Calendar apps that can add an event (Settings → Calendar app). */
    private List<android.content.pm.ResolveInfo> calendarApps(){return getPackageManager().queryIntentActivities(new Intent(Intent.ACTION_INSERT).setData(android.provider.CalendarContract.Events.CONTENT_URI),0);}
    /** Adds an event in your chosen calendar app: the one you picked, a choice every time, or ask once and remember. */
    private void openCalendar(Intent add){List<android.content.pm.ResolveInfo> apps=calendarApps();if(apps.isEmpty()){toast("No calendar app is installed.");return;}
        String pkg=getSharedPreferences("paired",MODE_PRIVATE).getString("calendar_app","");
        boolean installed=false;for(android.content.pm.ResolveInfo r:apps)if(r.activityInfo.packageName.equals(pkg))installed=true;
        if(installed){try{startActivity(new Intent(add).setPackage(pkg));return;}catch(Exception ignored){}}
        if(apps.size()==1){try{startActivity(new Intent(add).setPackage(apps.get(0).activityInfo.packageName));}catch(Exception e){toast("No calendar app is installed.");}return;}
        if(pkg.equals("ask")){try{startActivity(Intent.createChooser(add,"Add to calendar"));}catch(Exception e){toast("No calendar app is installed.");}return;}
        chooseCalendarApp(chosen->{try{startActivity(new Intent(add).setPackage(chosen));}catch(Exception e){toast("That calendar app couldn't add the event.");}});}
    void chooseCalendarApp(java.util.function.Consumer<String> then){List<android.content.pm.ResolveInfo> apps=calendarApps();if(apps.isEmpty()){toast("No calendar app is installed.");return;}
        List<String> labels=new ArrayList<>();List<Runnable> actions=new ArrayList<>();java.util.Set<String> seen=new java.util.HashSet<>();
        for(android.content.pm.ResolveInfo r:apps){String pkg=r.activityInfo.packageName;if(!seen.add(pkg))continue;labels.add(String.valueOf(r.loadLabel(getPackageManager())));
            actions.add(()->{getSharedPreferences("paired",MODE_PRIVATE).edit().putString("calendar_app",pkg).apply();if(then!=null)then.accept(pkg);else if(screen.equals("settings"))settings();});}
        labels.add("Ask every time");actions.add(()->{getSharedPreferences("paired",MODE_PRIVATE).edit().putString("calendar_app","ask").apply();if(screen.equals("settings"))settings();});
        menuSheet("Add dates to",labels,actions);}
    String calendarAppLabel(){String pkg=getSharedPreferences("paired",MODE_PRIVATE).getString("calendar_app","");if(pkg.isEmpty())return "Ask the first time";if(pkg.equals("ask"))return "Ask every time";
        try{return String.valueOf(getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(pkg,0)));}catch(Exception e){return "Ask the first time";}}
    private void jumpTo(String id){View v=messageViews.get(id);
        // Saved but older than what's drawn: draw back to it, then jump.
        if(v==null&&scroll!=null){JSONObject saved=store.message(id);if(saved!=null&&chatId.equals(saved.optString("conversationID"))&&(drawnUntil>0||store.countSince(chatId,PairedProtocol.time(saved))>limit)){showMessage(saved);return;}}
        if(v==null||scroll==null){toast("That message isn't loaded here. Scroll up to load older messages.");return;}
        scroll.smoothScrollTo(0,Math.max(0,v.getTop()-dp(96)));
        v.animate().alpha(0.35f).setDuration(180).withEndAction(()->v.animate().alpha(1f).setDuration(420).start()).start();}
    /** One pill per message: up to three emoji and how many people reacted. Tap to see who. */
    private View reactionPill(JSONObject m,JSONObject c,List<String[]> reactors,boolean outgoing){
        LinearLayout r=row();r.setGravity(outgoing?Gravity.END:Gravity.START);r.setPadding(dp(14),0,dp(14),0);
        TextView chip=text(ChatText.reactionSummary(reactors),14,ink,false);chip.setPadding(dp(9),dp(3),dp(9),dp(4));
        GradientDrawable d=shape(surface,14);d.setStroke(dp(2),bg);chip.setBackground(d);chip.setContentDescription(reactors.size()+(reactors.size()==1?" reaction":" reactions")+". Tap to see who reacted.");
        chip.setOnClickListener(v->reactionSheet(m,c));r.addView(chip);return r;
    }
    /** A sheet that slides up from the bottom of the screen. */
    Dialog sheet(View content){return sheet(content,-1);}
    /** A sheet whose window handles the keyboard as softInput says (a WindowManager.LayoutParams SOFT_INPUT_ mode), set before it shows. */
    Dialog sheet(View content,int softInput){
        Dialog d=new Dialog(this);d.requestWindowFeature(Window.FEATURE_NO_TITLE);if(softInput>=0&&d.getWindow()!=null)d.getWindow().setSoftInputMode(softInput);
        LinearLayout box=vertical();box.setPadding(dp(20),dp(10),dp(20),dp(28));GradientDrawable panel=new GradientDrawable();panel.setColor(card);float r=dp(28);panel.setCornerRadii(new float[]{r,r,r,r,0,0,0,0});box.setBackground(panel);
        View handle=new View(this);handle.setBackground(shape(muted,2));handle.setAlpha(0.45f);LinearLayout.LayoutParams hl=new LinearLayout.LayoutParams(dp(32),dp(4));hl.gravity=Gravity.CENTER_HORIZONTAL;hl.bottomMargin=dp(14);box.addView(handle,hl);
        box.addView(content,new LinearLayout.LayoutParams(-1,-2));d.setContentView(box);Fonts.follow(this,box,"menus");d.show();
        Window w=d.getWindow();if(w!=null){w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));w.setLayout(-1,-2);w.setGravity(Gravity.BOTTOM);}
        return d;
    }
    /** Shows a message's text so part of it can be selected with the usual handles and copied or shared. */
    private void selectText(String body){LinearLayout content=vertical();
        TextView hint=text("Press and hold a word and drag the handles. Copy or translate the selected words.",13,muted,false);content.addView(hint);gap(content,10);
        TextView t=text(body,17,ink,false);t.setTextIsSelectable(true);t.setLineSpacing(0,1.15f);t.setPadding(dp(14),dp(12),dp(14),dp(12));t.setBackground(shape(surface,16));
        ScrollView scroll=new ScrollView(this);scroll.addView(t);int max=Math.round(getResources().getDisplayMetrics().heightPixels*0.55f);
        content.addView(scroll,new LinearLayout.LayoutParams(-1,-2));scroll.post(()->{if(scroll.getHeight()>max){ViewGroup.LayoutParams lp=scroll.getLayoutParams();lp.height=max;scroll.setLayoutParams(lp);}});
        gap(content,12);Dialog[] d=new Dialog[1];
        sheetAction(content,"Copy all",()->{d[0].dismiss();getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Message",body));});
        sheetAction(content,"Translate selected text…",()->{int a=Math.min(t.getSelectionStart(),t.getSelectionEnd()),b=Math.max(t.getSelectionStart(),t.getSelectionEnd());String selected=a>=0&&b>a?body.substring(a,b):body;d[0].dismiss();translationChoices(new JSONObject(),selected,"",translationTarget());});
        d[0]=sheet(content);}
    /** Everyone who reacted, with photo or initial, filterable by emoji. */
    private void reactionSheet(JSONObject m,JSONObject c){
        List<String[]> all=reactorsOf(m);if(all.isEmpty())return;
        LinearLayout content=vertical();content.addView(text("Reactions",20,ink,true));gap(content,12);
        Map<String,Integer> counts=new LinkedHashMap<>();for(String[] r:all)counts.merge(r[0],1,Integer::sum);
        LinearLayout chips=row();HorizontalScrollView hs=new HorizontalScrollView(this);hs.setHorizontalScrollBarEnabled(false);hs.addView(chips);
        if(counts.size()>1){content.addView(hs);gap(content,8);}
        LinearLayout list=vertical();ScrollView ls=new ScrollView(this);ls.addView(list);content.addView(ls,new LinearLayout.LayoutParams(-1,-2));
        String[] filter={""};List<TextView> chipViews=new ArrayList<>();Runnable[] fill=new Runnable[1];Dialog[] d=new Dialog[1];
        fill[0]=()->{for(TextView t:chipViews){boolean on=filter[0].equals(t.getTag());t.setBackground(shape(on?fab:surface,16));t.setTextColor(on?onFab:ink);}
            list.removeAllViews();
            for(String[] r:all){if(!filter[0].isEmpty()&&!filter[0].equals(r[0]))continue;JSONObject p=PairedProtocol.participant(c,r[1]);String name=PairedProtocol.person(c,r[1],null);
                boolean yours=PairedProtocol.isMe(c,r[1]);
                LinearLayout row=row();row.setPadding(0,dp(10),0,dp(10));row.setGravity(Gravity.CENTER_VERTICAL);row.addView(personAvatar(p,name,40));
                LinearLayout who=vertical();who.setPadding(dp(16),0,dp(8),0);
                TextView n=text(yours?"You":name,16,ink,false);n.setSingleLine(true);n.setEllipsize(TextUtils.TruncateAt.END);who.addView(n);
                // Yours: tap it to take it off (as in WhatsApp).
                if(yours){who.addView(text("Tap to remove",13,muted,false));pressable(row);row.setContentDescription("Your reaction "+r[0]+", tap to remove");
                    String emoji=r[0];row.setOnClickListener(v->{if(d[0]!=null)d[0].dismiss();react(m,emoji,"remove");});}
                row.addView(who,new LinearLayout.LayoutParams(0,-2,1));
                row.addView(text(r[0],24,ink,false));list.addView(row);}};
        List<String> keys=new ArrayList<>();keys.add("");keys.addAll(counts.keySet());
        for(String key:keys){TextView chip=text(key.isEmpty()?"All  "+all.size():key+"  "+counts.get(key),15,ink,true);chip.setTag(key);chip.setPadding(dp(14),dp(8),dp(14),dp(8));
            chip.setOnClickListener(v->{filter[0]=key;fill[0].run();});LinearLayout.LayoutParams cl=new LinearLayout.LayoutParams(-2,-2);cl.setMarginEnd(dp(8));chips.addView(chip,cl);chipViews.add(chip);}
        fill[0].run();d[0]=sheet(content);
        requestMemberPhotos(c,()->{});
    }
    private static boolean sending(String status){return switch(status){case "OUTGOING_SENDING","OUTGOING_YET_TO_SEND","OUTGOING_RESENDING","OUTGOING_VALIDATING","OUTGOING_AWAITING_RETRY"->true;default->false;};}
    /** While a message you sent shows "Sending…", check with Google every 20 seconds (for up to 10 minutes), in case an update was missed. */
    private final Runnable recheckSending=()->{if(screen.equals("chat")&&PairedService.ready()&&!isBusy())loadMessages(false);};
    private void watchSending(List<JSONObject> messages,JSONObject c){ui.removeCallbacks(recheckSending);long now=System.currentTimeMillis();
        // A photo sent to your phone but not shown back by Google yet: keep checking too.
        for(PendingMedia p:pendingMedia)if(p.chat.equals(chatId)&&p.sent>0&&now-p.sent<10*60_000){ui.postDelayed(recheckSending,20_000);return;}
        for(int i=messages.size()-1;i>=0&&i>=messages.size()-30;i--){JSONObject m=messages.get(i);
            if(PairedProtocol.outgoing(m,c)&&sending(PairedProtocol.status(m))&&now-PairedProtocol.time(m)<10*60_000){ui.postDelayed(recheckSending,20_000);return;}}}
    private void stuckSendingHelp(){new AlertDialog.Builder(this).setTitle("Still sending")
        .setMessage("Google Messages on your phone hasn't finished sending this yet. Photos and videos go out from your phone, so check Google Messages there: it may be waiting for a connection, or need you to retry or send it as MMS.")
        .setPositiveButton("Open Google Messages",(d,w)->{Intent open=getPackageManager().getLaunchIntentForPackage("com.google.android.apps.messaging");if(open!=null)startActivity(open);else toast("Google Messages isn't on this phone.");})
        .setNegativeButton("OK",null).show();}
    private View statusRow(JSONObject m,ChatTheme theme){
        LinearLayout r=row();r.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);r.setPadding(0,dp(4),dp(6),0);String s=PairedProtocol.status(m);
        if(PairedProtocol.failed(m)){boolean again=new AutoResend(this).pending(m.optString("messageID"));
            TextView t=text(s.equals("OUTGOING_FAILED_TOO_LARGE")?"Not sent: too large • Tap to send smaller":again?"Couldn't send • will retry when you have signal":"Not sent • Tap to retry",12,danger,!again);t.setOnClickListener(v->retryFailed(m));r.addView(t);return r;}
        switch(s){
            case "OUTGOING_DISPLAYED","OUTGOING_DELIVERED"->{ImageView ticks=new ImageView(this);ticks.setImageResource(R.drawable.ic_ticks);
                boolean read=s.equals("OUTGOING_DISPLAYED");ticks.setImageTintList(ColorStateList.valueOf(read?theme.onAccent(dark):muted));if(read)ticks.setBackground(oval(theme.accent(dark)));
                ticks.setPadding(dp(3),dp(3),dp(3),dp(3));ticks.setContentDescription(read?"Read":"Delivered");r.addView(ticks,new LinearLayout.LayoutParams(dp(22),dp(22)));
                if(!PairedProtocol.media(m).isEmpty())r.addView(text(read?"Read":"Delivered",12,muted,false));}
            case "OUTGOING_COMPLETE"->r.addView(text("Sent",12,muted,false));
            case "OUTGOING_SENDING","OUTGOING_YET_TO_SEND","OUTGOING_RESENDING","OUTGOING_VALIDATING","OUTGOING_AWAITING_RETRY"->{
                // Two minutes on, it's most likely waiting on your phone, not this app.
                boolean slow=System.currentTimeMillis()-PairedProtocol.time(m)>120_000;TextView t=text(slow?"Still sending on your phone • Tap for help":!PairedProtocol.media(m).isEmpty()?"Waiting for your phone to send…":"Sending…",12,muted,false);
                if(slow)t.setOnClickListener(v->stuckSendingHelp());r.addView(t);}
            default->{}
        }
        return r;
    }
    private void loadOlderMessages(){if(isBusy()||!screen.equals("chat"))return;
        // Older saved messages first (no network), keeping your place; then older pages from Google.
        if(moreSaved){limit+=WINDOW;renderMessages(false);return;}String cursor=store.page("messages:"+chatId,false);if(cursor.isEmpty())return;anchorOlder=true;loadMessages(true);}
    /** more: the next older page (you scrolled up for it, so a failure is said); else the newest page, refreshed quietly. */
    private void loadMessages(boolean more){loadMessages(more,more);}
    /**
     * asked: you asked for this (an older page, or Refresh from Google), so a failure is shown. A refresh
     * in the background (opening the chat, checking a text you just sent) fails silently and tries again
     * a little later instead, since the phone is often only briefly out of reach.
     */
    private void loadMessages(boolean more,boolean asked){if(isBusy())return;String id=chatId,cursor=more?store.page("messages:"+id,false):"";
        if(more&&cursor.isEmpty()){anchorOlder=false;String note=store.page("messages:"+id,true);toast(note.isEmpty()?"Refresh this conversation first.":note);return;}
        busy=true;busySince=System.currentTimeMillis();PairedService.loadMessages(id,cursor,(v,e)->{busy=false;
            if(!e.isEmpty()){anchorOlder=false;
                if(asked)toast(more?"Couldn't load older messages. Try again in a moment.":e);
                else{Diagnostics.note("A chat refresh didn't reach the phone; trying again");refreshRetryMs=Math.min(refreshRetryMs==0?15_000L:refreshRetryMs*2,120_000L);ui.removeCallbacks(retryRefresh);ui.postDelayed(retryRefresh,refreshRetryMs);}}
            else if(!more)refreshRetryMs=0;
            if(screen.equals("chat")&&chatId.equals(id))messagesLoaded(more);});}
    private long refreshRetryMs;
    private final Runnable retryRefresh=()->{if(screen.equals("chat")&&PairedService.ready()&&!isBusy())loadMessages(false);};
    private boolean composerMinimized;private FrameLayout composerBox;private ImageView expandComposer;
    /**
     * The box's height limit: 5 lines while minimized, else all the room the chat screen has above the
     * keyboard once everything but the conversation is laid out. Set only when it changes.
     */
    private void fitComposer(){if(composer==null||composeRow==null||root==null||composeRow.getParent()!=root)return;
        int five=composer.getLineHeight()*5+composer.getPaddingTop()+composer.getPaddingBottom();
        int room=root.getHeight()-root.getPaddingTop()-root.getPaddingBottom()-composeRow.getPaddingTop()-composeRow.getPaddingBottom()-dp(8);
        for(int i=0;i<root.getChildCount();i++){View v=root.getChildAt(i);if(v!=chatFrame&&v!=composeRow&&v.getVisibility()!=View.GONE)room-=v.getHeight();}
        int most=composerMinimized?five:Math.max(five,room);
        if(composer.getMaxHeight()!=most)composer.setMaxHeight(most);
        updateExpandButton();}
    /** The chevron shows once a message runs past 5 lines: down to minimize, up to bring it back. */
    private void updateExpandButton(){if(composer==null||expandComposer==null)return;boolean show=composer.getLineCount()>5;
        if((expandComposer.getVisibility()==View.VISIBLE)!=show){expandComposer.setVisibility(show?View.VISIBLE:View.GONE);composer.setPaddingRelative(dp(22),dp(14),dp(show?40:22),dp(14));}
        expandComposer.setImageResource(composerMinimized?R.drawable.ic_chevron_up:R.drawable.ic_chevron_down);
        expandComposer.setContentDescription(composerMinimized?"Expand the message box":"Minimize the message box");}
    void toggleComposer(){if(composer==null)return;composerMinimized=!composerMinimized;fitComposer();
        composer.post(()->composer.bringPointIntoView(Math.max(0,composer.getSelectionEnd())));
        if(composerMinimized&&pinnedBottom)scroll.post(()->scroll.fullScroll(View.FOCUS_DOWN));}
    /** Google sent this chat's messages: show them without moving you (renderMessages keeps your place unless you were at the bottom). */
    private void messagesLoaded(boolean more){if(more)limit+=100;renderMessages(false);markReadIfAllowed();}
    /**
     * Opening a chat draws just its newest messages (and all unread ones), so it shows at once and
     * every redraw while you're in it (Google's reply, read receipts, new messages) stays quick.
     * Older saved messages are added as you scroll up toward them (see showOlderSaved).
     */
    private static final int FIRST_WINDOW=30;
    /** The oldest message drawn, and its chat. */
    private String oldestChat="";private long oldestTime;
    private int firstWindow(String id){if(unreadSince<=0)return FIRST_WINDOW;return Math.min(WINDOW,Math.max(FIRST_WINDOW,store.countSince(id,unreadSince)+12));}
    /** Scrolling up within a screen of the oldest message drawn: adds the next older saved ones, keeping your place. */
    private void showOlderSaved(){if(!moreSaved||!screen.equals("chat")||placing!=null)return;limit+=WINDOW;renderMessages(false);}
    /** Scrolling down in a chat opened at an older message: the next newer ones, until it reaches the newest. */
    private void showNewerSaved(){if(drawnUntil==0||!screen.equals("chat")||placing!=null)return;long next=store.timeAfter(chatId,drawnUntil,WINDOW);
        limit+=next==0?store.countSince(chatId,drawnUntil+1):WINDOW;drawnUntil=next;renderMessages(false);}
    /**
     * Viewing a chat here records it as seen. If read receipts are on for this
     * chat, it is also marked read on the phone, and Google Messages sends RCS
     * read receipts if its own setting allows them.
     */
    private void markReadIfAllowed(){if(!resumed||!screen.equals("chat")||chatId.isEmpty())return;String id=chatId;
        if(!hasWindowFocus())return;
        JSONObject c=store.chat(id),latest=store.latestIncoming(id);
        long seenAt=Math.max(c==null?0:PairedProtocol.time(c),latest==null?0:PairedProtocol.time(latest));if(seenAt>0)chatSettings.markSeen(id,seenAt);
        if(latest==null||!chatSettings.receipts(id))return;
        PairedService.viewedForReceipts(this,c,latest,false);}
    private void updateReceiptStatus(){if(receiptStatusView==null||chatId.isEmpty()||chatSettings==null)return;
        JSONObject entry=new ReadReceiptQueue(this).get(chatId);int google=chatSettings.receiptAvailability();
        String state=ReadReceiptQueue.state(entry,chatSettings.receipts(chatId),PairedService.ready(),google);
        String value=switch(state){
            case "off" -> "No read requests are sent for this chat.";
            case "no_message" -> "Enable this chat, then view an incoming message. Its read request status will appear here.";
            case "sms" -> "The last viewed incoming message is SMS/MMS. Sender read receipts require RCS.";
            case "google_off" -> chatSettings.phoneRcs()==0?"Blocked: Google Messages reports RCS is off. Enable RCS and Send read receipts there.":"Blocked: Google's Send read receipts setting is off. Enable it in Google Messages → Messages settings → RCS chats.";
            case "withheld" -> "unknown".equals(entry.optString("withheldWhy"))
                ?"Skipped: Message Center couldn't confirm you were away from your saved places (location off, not allowed all the time, or too vague). Turn on location, or change Settings › Pause read receipts here."
                :"Skipped: you read it at or near one of your saved places (Settings › Pause read receipts here).";
            case "waiting" -> "Viewed message saved. Its read request will retry when the connection returns.";
            case "retrying" -> "Read request failed and is queued for retry. "+entry.optString("error");
            case "accepted" -> "Read request accepted by Google Messages at "+DateFormat.getTimeFormat(this).format(new Date(entry.optLong("requestedAt")))+". This is not confirmation that the other phone displayed it."+(google<0?" Google's master setting has not been reported; check Send read receipts in Google Messages.":"");
            default -> "Read request queued for Google Messages.";};
        receiptStatusView.setText(value);
    }
    private boolean sendingText;
    private void send(){if(composer==null||translatingOutgoing||sendingText)return;
        if(!musicPending.isEmpty()){if(!sendAfterMusic){sendAfterMusic=true;showMusicNote("Finding it on "+musicPendingApp+"\u2026 sends in a moment",false);
            ui.postDelayed(()->{if(sendAfterMusic){sendAfterMusic=false;musicPending="";send();}},8000);}return;}
        translateOutgoing(false);}
    private void sendBody(String body){if(composer==null)return;
        repliedSinceInbox=true;unreadSince=-1;String id=chatId,reply=replyId;JSONObject c=store.chat(id);
        boolean files=false;for(Outgoing o:outgoing)if(!o.sending)files=true;
        if(body.trim().isEmpty()&&!files)return;if(c==null){error("Refresh this conversation before sending.");return;}
        if(sendButton!=null)sendButton.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM);
        // "Happy birthday" sets off balloons here too, as it does on iPhones.
        String fx=effectsOn()?Effects.phrase(body):"";if(Effects.fullScreen(fx))ui.postDelayed(()->{if(screen.equals("chat")&&chatId.equals(id))playEffect(fx,null,body.trim());},280);
        if(files){sendAttachments(c,body.trim(),reply);return;}
        if(undoSendOn()){long hold=undoSendMs();JSONObject held=outbox.add(id,body,reply,hold);drafts.remove(id);composer.setText("");cancelReply();renderMessages(true);
            String hid=held.optString("id");ui.postDelayed(()->releaseHeld(hid),hold);PairedService.outboxChanged();return;}
        // Its own guard (not the one for loading): a slow or stuck load never stops you sending.
        if(sendingText)return;sendingText=true;ui.postDelayed(()->sendingText=false,30_000);
        PairedService.sendOrQueue(this,id,body,reply,(value,e)->{sendingText=false;
            if(!e.isEmpty()){error(e);return;}if("queued".equals(value))toast("Saved. It will send when Message Center reconnects.");drafts.remove(id);if(screen.equals("chat")&&chatId.equals(id)){composer.setText("");cancelReply();}
            if(screen.equals("chat")&&chatId.equals(id))loadMessages(false);});}
    /**
     * A texting link from another app (Contacts' Message button, an sms: link on a web page): that person's
     * chat (started if it's new; a group for several numbers), with any words the link carried waiting in the
     * message box. With no number: a new message.
     */
    boolean receiveTextLink(Intent intent){if(intent==null||intent.getData()==null)return false;String action=intent.getAction();
        if(!(Intent.ACTION_SENDTO.equals(action)||Intent.ACTION_VIEW.equals(action))||!SmsLink.texting(intent.getData().getScheme()))return false;
        SmsLink link=SmsLink.parse(intent.getData().toString(),intent.getStringExtra("sms_body"));intent.setData(null);intent.setAction(null);
        if(link.numbers.isEmpty()){newMessage();return true;}
        List<String> numbers=new ArrayList<>();for(String n:link.numbers){String norm=ChatText.normalizeNumber(n);numbers.add(norm.isEmpty()?n:norm);}
        String known=numbers.size()==1?chatWith(numbers.get(0)):"";
        if(!known.isEmpty()){openWithWords(known,link.body);return true;}
        startChatFromLink(numbers,link.body,0);
        return true;}
    /**
     * A new chat for a texting link. Just woken up (from another app, say), the connection may not be up yet:
     * wait for it (up to half a minute) rather than drop the link and its words.
     */
    private void startChatFromLink(List<String> numbers,String body,int tries){
        if(isFinishing()||isDestroyed())return;
        if(!PairedService.ready()){
            if(tries==0)toast("Connecting, then opening the chat\u2026");
            if(tries<30){ui.postDelayed(()->startChatFromLink(numbers,body,tries+1),1000);return;}
            if(body!=null&&!body.trim().isEmpty())getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Message",body));
            error(body!=null&&!body.trim().isEmpty()?"Couldn't connect to open the chat. Your message is copied, so you can paste it once you're connected.":"Couldn't connect to open the chat. Try again once you're connected.");return;}
        String known=numbers.size()==1?chatWith(numbers.get(0)):"";
        if(!known.isEmpty()){openWithWords(known,body);return;}
        toast(numbers.size()==1?"Opening the chat\u2026":"Starting the group\u2026");String csv=String.join(",",numbers);
        PairedService.execute(c->numbers.size()==1?c.createChat(numbers.get(0)):c.createGroup(csv,""),(raw,e)->{if(!e.isEmpty()){error(e);return;}
            try{JSONObject chat=new JSONObject(raw);store.chat(chat);openWithWords(chat.getString("conversationID"),body);}catch(Exception ex){error("The conversation could not be opened.");}});}
    /**
     * Opens a chat with a link's words waiting in its message box (not over something you'd already started).
     * Set after the chat opens: opening it first saves what's in the box, which used to wipe the link's words
     * when that chat was the last one you had open.
     */
    private void openWithWords(String id,String body){thread(id);
        if(body==null||body.trim().isEmpty()||composer==null||!id.equals(chatId))return;
        if(!composer.getText().toString().trim().isEmpty())return;
        composer.setText(body);composer.setSelection(composer.getText().length());drafts.put(id,body);}
    /** The one-to-one chat with this number, if there is one here ("" if not). */
    private String chatWith(String number){String want=ChatText.normalizeNumber(number);if(want.isEmpty())want=number;
        for(JSONObject c:store.chats("",1)){JSONObject other=PairedProtocol.other(c);if(other==null)continue;String n=ChatText.normalizeNumber(PairedProtocol.number(other));
            if(!n.isEmpty()&&n.equals(want))return c.optString("conversationID");}
        return "";}
    /**
     * Picking someone for a new conversation. A chat you already have with them opens at once, connected or
     * not. Otherwise Google is asked for one, which can take a while (Google Messages on the phone answers,
     * and the app may be just waking up, from a share): it says so, waits for the connection, and a second
     * tap doesn't ask twice. It used to look like nothing happened.
     */
    private void startChat(String typed){String n=ChatText.normalizeNumber(typed),value=n.isEmpty()?typed:n;
        String known=chatWith(value);
        if(!known.isEmpty()){openStartedChat(known);return;}
        if(startingChat)return;startingChat=true;
        toast(PairedService.ready()?"Opening the chat\u2026":"Connecting, then opening the chat\u2026");
        askForChat(value,0);}
    private boolean startingChat;
    private void askForChat(String value,int tries){if(isFinishing()||isDestroyed()){startingChat=false;return;}
        if(!PairedService.ready()){if(tries<30){ui.postDelayed(()->askForChat(value,tries+1),1000);return;}
            startingChat=false;error("Couldn't connect to Google Messages to start the chat. Try again in a moment.");return;}
        String known=chatWith(value);if(!known.isEmpty()){startingChat=false;openStartedChat(known);return;}
        Runnable slow=()->{if(startingChat)toast("Still waiting on Google Messages\u2026");};ui.postDelayed(slow,10_000);
        PairedService.execute(c->c.createChat(value),(raw,e)->{startingChat=false;ui.removeCallbacks(slow);if(!e.isEmpty()){error(e);return;}
            try{JSONObject chat=new JSONObject(raw);store.chat(chat);openStartedChat(chat.getString("conversationID"));}catch(Exception ex){error("The new conversation could not be opened.");}});}
    private void openStartedChat(String id){if(isFinishing()||isDestroyed())return;
        if(bubble()&&!opensChatsHere()){startActivity(new Intent(this,PairedActivity.class).setAction(OPEN_CHAT).putExtra("chat",id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_CLEAR_TOP));return;}
        // The floating window: the chat opens right in it, and counts as the chat on screen.
        if(bubble()){getIntent().putExtra("chat",id);ChatHeads.floating(this,id);hideKeyboard(getWindow().getDecorView());}
        thread(id);}
    /** Long-press a message: react (tap your current reaction to remove it), reply, copy, or see reactions. */
    /**
     * Holding a message: reactions (the usual ones, then under them the ones you use most), then
     * what you can do with it, each with an icon: the everyday ones first (Reply, Copy, Forward,
     * Star), then translating, its photos, links and transcript, keeping it (notes, a reminder),
     * and Delete on its own, in red, at the bottom.
     */
    private void messageSheet(JSONObject m){messageSheet(m,null);}
    /** held: the link that was held, whose actions come first (after the reactions); null for the message itself. */
    private void messageSheet(JSONObject m,String held){JSONObject c=store.chat(chatId);LinearLayout content=vertical();Dialog[] d=new Dialog[1];String mid=m.optString("messageID");
        List<String[]> reactors=reactorsOf(m);String mine=myReaction(m,c);
        List<String> choices=new ArrayList<>(java.util.Arrays.asList(REACTIONS));if(!mine.isEmpty()&&!choices.contains(mine)){choices.add(0,mine);choices.remove(choices.size()-1);}
        String current=mine;LinearLayout emojis=row();
        for(String e:choices)emojis.addView(reactionChoice(m,e,current,d),new LinearLayout.LayoutParams(0,dp(50),1));
        // Any other emoji: Google's connection takes any emoji as a reaction.
        if(emojiIndex==null)new Thread(this::emojiIndex,"emoji-index").start();
        TextView more=text("+",26,muted,false);more.setGravity(Gravity.CENTER);more.setBackground(oval(surface));more.setContentDescription("React with another emoji");
        more.setOnClickListener(v->{d[0].dismiss();emojiPicker(e->{if(!ReactionParser.sameEmoji(e,current))react(m,e,current.isEmpty()?"add":"switch");});});
        emojis.addView(more,new LinearLayout.LayoutParams(0,dp(50),1));content.addView(emojis);
        // Under them, the ones you react with most (once you've used some), lined up with the row above.
        List<String> notThese=new ArrayList<>(choices);if(!mine.isEmpty())notThese.add(mine);
        List<String> yours=ReactionUsage.row(this,notThese,choices.size());
        if(!yours.isEmpty()){LinearLayout second=row();second.setContentDescription("Your most-used reactions");
            for(String e:yours)second.addView(reactionChoice(m,e,current,d),new LinearLayout.LayoutParams(0,dp(48),1));
            for(int i=yours.size();i<choices.size()+1;i++)second.addView(new View(this),new LinearLayout.LayoutParams(0,dp(48),1));
            content.addView(second);}
        gap(content,8);
        if(!mine.isEmpty())sheetItem(content,R.drawable.ic_close,"Remove your "+mine+" reaction",()->{d[0].dismiss();react(m,current,"remove");});
        // The held link's own actions, under its name.
        if(held!=null&&!held.isEmpty()){List<String> ll=new ArrayList<>();List<Integer> li=new ArrayList<>();List<Runnable> la=new ArrayList<>();String name=linkActions(held,ll,li,la);
            TextView heading=text(name,13,muted,true);heading.setSingleLine(true);heading.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);heading.setPadding(dp(8),dp(4),dp(8),dp(2));content.addView(heading);
            for(int i=0;i<ll.size();i++){Runnable act=la.get(i);sheetItem(content,li.get(i),ll.get(i),()->{d[0].dismiss();act.run();});}
            gap(content,8);}
        String typed=PairedProtocol.text(m),plain=ChatText.replyFallbackBody(typed)!=null?ChatText.replyFallbackBody(typed):typed;boolean translated=translations.containsKey(mid);
        // The everyday ones as buttons: answering and passing it on, then keeping it for later. Lit when it's already
        // starred, has a reminder, or mentions dates.
        int lit=chatSettings.theme(chatId).accent(dark);
        LinearLayout everyday=tileRow(content);
        tile(everyday,R.drawable.ic_undo,"Reply","Reply",0,()->{d[0].dismiss();startReply(m);});
        if(!plain.isEmpty())tile(everyday,R.drawable.ic_copy,"Copy",translated?"Copy original":"Copy text",0,()->{d[0].dismiss();getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Message",plain));});
        tile(everyday,R.drawable.ic_send,"Forward","Forward",0,()->{d[0].dismiss();forward(java.util.Collections.singletonList(m));});
        boolean isStarred=starred.has(mid);
        tile(everyday,R.drawable.ic_star,isStarred?"Unstar":"Star",isStarred?"Unstar":"Star",isStarred?lit:0,()->{d[0].dismiss();starred.toggle(m);renderMessages(false);});
        LinearLayout later=tileRow(content);
        JSONObject reminder=Reminders.forMessage(this,mid);
        tile(later,R.drawable.ic_bell,reminder==null?"Remind":"Reminder",reminder==null?"Remind me":"Reminder "+separatorStamp(reminder.optLong("at"))+" \u00b7 change",reminder==null?0:lit,()->{d[0].dismiss();remindMenu(m);});
        List<CalendarDraft> dates=calendarDrafts(m,c);
        tile(later,R.drawable.ic_event,dates.size()>1?dates.size()+" dates":"Calendar",dates.isEmpty()?"Add to calendar":dates.size()==1?"Add to calendar \u00b7 "+dates.get(0).when:"Add "+dates.size()+" dates to calendar",
            dates.isEmpty()?0:lit,()->{d[0].dismiss();messageToCalendar(m,c);});
        TaskApps.App taskApp=TaskApps.chosen(this);
        tile(later,R.drawable.ic_task,"Task",taskApp==null?"Create task":"Create task in "+taskApp.app,0,()->{d[0].dismiss();createTask(m,c);});
        String[] noteTo=c==null?null:noteTarget(m,c);boolean notable=noteTo!=null&&!noteTo[0].isEmpty()&&(!plain.isEmpty()||!PairedProtocol.media(m).isEmpty());
        if(notable){String what=noteWhat(m),these=what.endsWith("s")?"these ":"this ";
            tile(later,R.drawable.ic_notes,"Note","New note about "+noteTo[1]+" with "+these+what,0,()->{d[0].dismiss();messageToNote(m,c,false);});}
        fillTiles(everyday);fillTiles(later);gap(content,4);
        String code=PairedProtocol.outgoing(m,c)?"":ChatText.oneTimeCode(typed);if(!code.isEmpty())sheetItem(content,R.drawable.ic_key,"Copy code "+code,()->{d[0].dismiss();copyCode(code);});
        // The recipe box: offered on anything that could be one (some words or a link), and on what's in it.
        boolean inRecipes=recipeBox.has(mid);
        if(inRecipes||RecipePlan.recipe(plain)||plain.trim().length()>=40||!ChatText.firstUrl(plain).isEmpty())
            sheetItem(content,R.drawable.ic_recipe,inRecipes?"Remove from recipe box":"Save to recipe box",()->{d[0].dismiss();
                if(inRecipes){recipeBox.remove(mid);toast("Removed from your recipe box");}else{recipeBox.save(m,true);toast("Saved to your recipe box");}});
        boolean pinnedHere=pins.has(chatId,mid);
        sheetItem(content,R.drawable.ic_pin,pinnedHere?"Unpin":"Pin to top",()->{d[0].dismiss();
            if(pinnedHere)pins.unpin(chatId,mid);else if(pins.pin(chatId,mid,pinText(m),PairedProtocol.time(m)))toast("Up to "+ChatPins.MAX+" pins per chat: the oldest was unpinned.");
            pinShown=0;renderPinBar();});
        // Its words: translating, selecting, links, editing.
        if(!plain.isEmpty())sheetItem(content,R.drawable.ic_translate,!translated?"Translate":showingOriginal.contains(mid)?"Show translation":"Show original",()->{d[0].dismiss();translate(m,plain);});
        if(!plain.isEmpty()&&translated)sheetItem(content,R.drawable.ic_translate,"Translate to another language",()->{d[0].dismiss();translationChoices(m,plain,"",translationTarget());});
        String[] translatedCopy=translations.get(mid);if(translatedCopy!=null){String copy=translatedCopy[0];
            sheetItem(content,R.drawable.ic_copy,"Copy translation",()->{d[0].dismiss();getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Translation",copy));});
            sheetItem(content,R.drawable.ic_text_size,"Select translated text",()->{d[0].dismiss();selectText(copy);});}
        if(!plain.isEmpty())sheetItem(content,R.drawable.ic_text_size,translated?"Select original text":"Select text",()->{d[0].dismiss();selectText(plain);});
        // Links in the message can be copied on their own (one, or each of the first three).
        List<String> links=new ArrayList<>(new java.util.LinkedHashSet<>(ChatText.urls(plain)));
        if(held!=null)links.remove(held); // already offered above
        for(String link:links.subList(0,Math.min(3,links.size())))sheetItem(content,R.drawable.ic_link,links.size()==1?"Copy link":"Copy link: "+ChatText.shortLink(link),()->{d[0].dismiss();getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Link",link));});
        // Google lets RCS messages be edited for 15 minutes, but only in its own app (not linked devices like this one).
        if(!plain.isEmpty()&&c!=null&&PairedProtocol.outgoing(m,c)&&PairedProtocol.rcs(c)&&System.currentTimeMillis()-PairedProtocol.time(m)<15*60_000L
            &&getPackageManager().getLaunchIntentForPackage(MessageListener.GOOGLE_MESSAGES)!=null)
            sheetItem(content,R.drawable.ic_edit,"Edit in Google Messages",()->{d[0].dismiss();editInGoogleMessages(c,plain);});
        String fx=effectOf(m);if(!fx.isEmpty()&&!Effects.INK.equals(fx)&&ValueAnimator.areAnimatorsEnabled())sheetItem(content,R.drawable.ic_sparkle,"Replay "+Effects.label(fx),()->{d[0].dismiss();replayEffect(m,fx);});
        // Its photos, videos, files and voice messages.
        int photos=0;for(JSONObject media:PairedProtocol.media(m))if(MediaCache.mime(media).startsWith("image/"))photos++;int photoNumber=0;
        for(JSONObject media:PairedProtocol.media(m)){String mediaId=PairedProtocol.string(media,"mediaID"),whole=Transcriber.saved(this,mediaId);Transcriber.Partial part=whole==null?Transcriber.partial(this,mediaId):null;
            String transcript=whole!=null?whole:part!=null&&!part.text.isEmpty()?part.text:null;
            String kind=PairedProtocol.mediaKind(media),what=kind.equals("image")?"photo":kind.equals("video")?"video":kind.equals("audio")?"audio":"file";
            String number=photos>1&&MediaCache.mime(media).startsWith("image/")?" "+(++photoNumber):"";
            if(transcript!=null){sheetItem(content,R.drawable.ic_copy,"Copy transcript",()->{d[0].dismiss();getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Transcript",transcript));});
                sheetItem(content,R.drawable.ic_refresh,"Transcribe again",()->{d[0].dismiss();Transcriber.forget(this,mediaId);transcribe(media);});}
            if(MediaCache.mime(media).startsWith("image/"))sheetItem(content,R.drawable.ic_search,"Read text in photo"+number,()->{d[0].dismiss();readPhotoText(media);});
            if(kind.equals("image")||kind.equals("video"))sheetItem(content,R.drawable.ic_copy,"Copy "+what+number,()->{d[0].dismiss();copyToClipboard("",java.util.Collections.singletonList(media));});
            sheetItem(content,R.drawable.ic_download,"Save "+what+number,()->{d[0].dismiss();withFile(media,"Downloading…",file->saveToPhone(file,media));});
            sheetItem(content,R.drawable.ic_open,"Share "+what+number,()->{d[0].dismiss();withFile(media,"Downloading…",file->share(file,media));});}
        // A note you already have about them can take it too.
        if(notable&&new Notes(this).has(noteTo[0]))sheetItem(content,R.drawable.ic_notes,"Add to an existing note",()->{d[0].dismiss();messageToNote(m,c,true);});
        // The rest.
        if(!reactors.isEmpty())sheetItem(content,R.drawable.ic_people,"See who reacted",()->{d[0].dismiss();reactionSheet(m,c);});
        sheetItem(content,R.drawable.ic_check,"Select messages",()->{d[0].dismiss();startSelecting(m);});
        sheetItem(content,R.drawable.ic_info,"Details",()->{d[0].dismiss();messageDetails(m);}).setContentDescription("Message details");
        View rule=new View(this);rule.setBackgroundColor(surface);LinearLayout.LayoutParams rl=new LinearLayout.LayoutParams(-1,dp(1));rl.setMargins(dp(8),dp(6),dp(8),dp(6));content.addView(rule,rl);
        sheetItem(content,R.drawable.ic_delete,"Delete",true,()->{d[0].dismiss();deleteMessage(m);}).setContentDescription("Delete message");
        d[0]=sheet(content);}
    /** A message as a new task in your task app (the one you picked, or pick one now). */
    private void createTask(JSONObject m,JSONObject c){TaskApps.App app=TaskApps.chosen(this);
        if(app==null){chooseTaskApp(()->createTask(m,c));return;}
        String what=PairedProtocol.media(m).isEmpty()?"Message":noteWhat(m);what=what.isEmpty()?"Message":Character.toUpperCase(what.charAt(0))+what.substring(1);
        String sender=PairedProtocol.outgoing(m)?"You":c==null?"":senderName(m,c);long at=m.optLong("timestamp")/1000;
        String when=at<=0?"":new SimpleDateFormat("MMM d",Locale.getDefault()).format(new Date(at))+" at "+timeOnly(at);
        String[] task=TaskApps.task(PairedProtocol.text(m),what,sender,when);
        try{startActivity(TaskApps.intent(app,task));}catch(Exception e){TaskApps.choose(this,null);toast(app.label+" couldn't take the task. Pick the app again.");}}
    /**
     * Which task app "Create task" uses: the task apps on this phone (Google Tasks, Todoist, TickTick,
     * Microsoft To Do…), or any other app that takes text. Remembered; then runs after a pick.
     */
    void chooseTaskApp(Runnable then){chooseTaskApp(TaskApps.installed(this),true,then);}
    void chooseTaskApp(List<TaskApps.App> apps,boolean tasksOnly,Runnable then){List<String> labels=new ArrayList<>();List<Runnable> actions=new ArrayList<>();
        for(TaskApps.App a:apps){labels.add(a.label);actions.add(()->{TaskApps.choose(this,a);toast("Tasks go to "+a.app+". Change it in Settings › Messages › Tasks.");if(then!=null)then.run();else refreshAfterSetting();});}
        if(tasksOnly){labels.add(apps.isEmpty()?"No task app found · choose any app…":"Another app…");actions.add(()->chooseTaskApp(TaskApps.anyApp(this),false,then));}
        else if(apps.isEmpty()){toast("No app on this phone takes text. Install a task app (like Google Tasks, Todoist or TickTick).");return;}
        menuSheet(tasksOnly?"Create tasks in":"Create tasks in another app",labels,actions);}
    /** One reaction in the menu's rows: ringed if it's yours; picking yours again changes nothing (nothing is sent). */
    /** One reaction to pick; yours is circled, and tapping it again takes it off (as everywhere else). */
    private TextView reactionChoice(JSONObject m,String e,String current,Dialog[] d){TextView t=text(e,24,ink,false);t.setGravity(Gravity.CENTER);boolean selected=e.equals(current);if(selected)t.setBackground(oval(fab));
        t.setContentDescription(selected?"Your reaction "+e+", tap to remove":"React with "+e);
        t.setOnClickListener(v->{d[0].dismiss();react(m,e,selected?"remove":current.isEmpty()?"add":"switch");});return t;}
    /** A menu line: an icon, then the words (red for Delete). */
    private LinearLayout sheetItem(LinearLayout parent,int icon,String label,Runnable action){return sheetItem(parent,icon,label,false,action);}
    private LinearLayout sheetItem(LinearLayout parent,int icon,String label,boolean red,Runnable action){LinearLayout r=row();r.setPadding(dp(8),dp(12),dp(8),dp(12));r.setGravity(Gravity.CENTER_VERTICAL);
        ImageView i=new ImageView(this);i.setImageResource(icon);i.setImageTintList(ColorStateList.valueOf(red?danger:muted));r.addView(i,new LinearLayout.LayoutParams(dp(22),dp(22)));
        TextView t=text(label,17,red?danger:ink,false);t.setPadding(dp(18),0,dp(4),0);r.addView(t,new LinearLayout.LayoutParams(0,-2,1));
        pressable(r);r.setContentDescription(label);r.setOnClickListener(v->action.run());parent.addView(r,new LinearLayout.LayoutParams(-1,-2));return r;}
    /** A row of up to four buttons for a sheet: an icon in a circle over a short name. */
    private LinearLayout tileRow(LinearLayout parent){LinearLayout r=row();r.setPadding(0,dp(4),0,dp(4));parent.addView(r,new LinearLayout.LayoutParams(-1,-2));return r;}
    /** One button: the short name shows, the full one ("Copy text") is what's read out. Lit (a color, else 0) for a state it's in. */
    private LinearLayout tile(LinearLayout row,int icon,String name,String description,int lit,Runnable action){
        LinearLayout t=vertical();t.setGravity(Gravity.CENTER_HORIZONTAL);t.setPadding(0,dp(6),0,dp(6));
        ImageView i=new ImageView(this);i.setImageResource(icon);i.setImageTintList(ColorStateList.valueOf(lit!=0?lit:ink));i.setPadding(dp(13),dp(13),dp(13),dp(13));i.setBackground(oval(surface));
        t.addView(i,new LinearLayout.LayoutParams(dp(50),dp(50)));
        TextView n=text(name,13,lit!=0?lit:muted,false);n.setGravity(Gravity.CENTER);n.setSingleLine(true);n.setEllipsize(TextUtils.TruncateAt.END);n.setPadding(dp(2),dp(6),dp(2),0);
        t.addView(n,new LinearLayout.LayoutParams(-1,-2));
        pressable(t);t.setContentDescription(description);t.setOnClickListener(v->action.run());row.addView(t,new LinearLayout.LayoutParams(0,-2,1));return t;}
    /** Rows with fewer than four buttons keep them in the same columns as a full row. */
    private void fillTiles(LinearLayout row){while(row.getChildCount()<4)row.addView(new View(this),new LinearLayout.LayoutParams(0,1,1));}
    private TextView sheetAction(LinearLayout parent,String label,Runnable action){TextView t=text(label,17,ink,false);t.setPadding(dp(8),dp(14),dp(8),dp(14));
        pressable(t);t.setOnClickListener(v->action.run());parent.addView(t,new LinearLayout.LayoutParams(-1,-2));return t;}
    /** Choices in a panel from the bottom of the screen, in place of Android's plain list dialog. Delete and block are shown in red. */
    void menuSheet(String title,List<String> labels,List<Runnable> actions){menuSheet(title,labels,null,actions);}
    /**
     * The same, with a colored icon chip on each row ({drawable, color}, or null for none), like the chat
     * menu. Either way the choices sit in one rounded card, the way the app's other menus do.
     */
    void menuSheet(String title,List<String> labels,List<int[]> icons,List<Runnable> actions){LinearLayout content=vertical();Dialog[] d=new Dialog[1];
        if(title!=null&&!title.isEmpty()){TextView t=text(title,18,ink,true);t.setPadding(dp(8),0,dp(8),dp(10));t.setSingleLine(true);t.setEllipsize(TextUtils.TruncateAt.END);content.addView(t);}
        LinearLayout list=vertical();list.setPadding(dp(2),0,dp(2),dp(6));ScrollView sc=new ScrollView(this);sc.setVerticalScrollBarEnabled(false);sc.addView(list);content.addView(sc,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout group=menuGroup(list);
        for(int i=0;i<labels.size();i++){Runnable a=actions.get(i);String label=labels.get(i);boolean red=label.startsWith("Delete")||label.startsWith("Block");
            int[] icon=icons==null||i>=icons.size()?null:icons.get(i);LinearLayout r;
            if(icon!=null)r=menuLine(icon[0],icon[1],label,red);
            else{r=row();r.setPadding(dp(18),dp(10),dp(14),dp(10));r.setMinimumHeight(dp(54));TextView name=text(label,16,red?danger:ink,false);r.addView(name,new LinearLayout.LayoutParams(0,-2,1));r.setContentDescription(label);}
            r.setGravity(Gravity.CENTER_VERTICAL);pressable(r);r.setOnClickListener(v->{d[0].dismiss();a.run();});addSettingRow(group,r);}
        d[0]=sheet(content);}
    /** A menu row with a line under its name ("Add a song" / "Without texting anyone"), in a menu card. */
    private LinearLayout menuDetailRow(LinearLayout group,int icon,int color,String label,String sub,boolean red,Runnable action){LinearLayout r=row();r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(dp(14),dp(10),dp(14),dp(10));r.setMinimumHeight(dp(58));
        r.addView(menuChip(icon,color),new LinearLayout.LayoutParams(dp(32),dp(32)));LinearLayout texts=vertical();texts.setPadding(dp(14),0,dp(8),0);
        texts.addView(text(label,16,red?danger:ink,false));if(sub!=null&&!sub.isEmpty())texts.addView(text(sub,13,muted,false));r.addView(texts,new LinearLayout.LayoutParams(0,-2,1));
        r.setContentDescription(label+(sub==null||sub.isEmpty()?"":". "+sub));pressable(r);r.setOnClickListener(v->action.run());addSettingRow(group,r);return r;}
    private static int[] ic(int drawable,int color){return new int[]{drawable,color};}
    static final String LIKE_JOINED_SUB="So friends know it's in. RCS chats only, and not when it plays right away";
    /** A row with a name, a line under it, and a switch at the end (tapping anywhere on it flips the switch). */
    private void menuDetailSwitch(LinearLayout group,int icon,int color,String label,String sub,boolean on,java.util.function.Consumer<Boolean> change){
        android.widget.Switch sw=new android.widget.Switch(this);sw.setChecked(on);sw.setContentDescription(label);int[][] states={{android.R.attr.state_checked},{}};
        sw.setThumbTintList(new ColorStateList(states,new int[]{BLUE,dark?0xffb8bcc6:0xfff4f5f8}));sw.setTrackTintList(new ColorStateList(states,new int[]{(BLUE&0x00ffffff)|0x80000000,(muted&0x00ffffff)|0x60000000}));
        sw.setOnCheckedChangeListener((b,checked)->change.accept(checked));LinearLayout r=menuDetailRow(group,icon,color,label,sub,false,sw::toggle);r.addView(sw);}
    /** Your own reaction on a message, or "" — including one just sent that Google hasn't echoed back yet. */
    private String myReaction(JSONObject m,JSONObject c){String id=m.optString("messageID");Long at=sentReactionAt.get(id);
        if(at!=null&&android.os.SystemClock.uptimeMillis()-at<20_000)return sentReactions.get(id);
        String mine="";for(String[] r:PairedProtocol.reactors(m))if(PairedProtocol.isMe(c,r[1]))mine=r[0];return mine;}
    private static boolean sameEmoji(String a,String b){return a.replace("\uFE0F","").equals(b.replace("\uFE0F",""));}
    private static volatile EmojiIndex emojiIndex;
    /** Every emoji with its name and keywords (assets/emoji.tsv), read once; the message sheet starts reading it early. */
    private EmojiIndex emojiIndex(){EmojiIndex i=emojiIndex;if(i!=null)return i;
        synchronized(PairedActivity.class){if(emojiIndex==null){try(java.io.Reader r=new java.io.InputStreamReader(getAssets().open("emoji.tsv"),java.nio.charset.StandardCharsets.UTF_8)){emojiIndex=EmojiIndex.read(r);}
            catch(java.io.IOException e){android.util.Log.w("MessageCenter","emoji index",e);emojiIndex=EmojiIndex.empty();}}return emojiIndex;}}
    private static final Map<String,Boolean> emojiFont=new java.util.concurrent.ConcurrentHashMap<>();
    /** Whether this phone can draw the emoji: everything up to Emoji 14 comes with Android 13; newer ones are checked against its emoji font. */
    private static boolean canDraw(String emoji,double version){if(version<=14)return true;Boolean b=emojiFont.get(emoji);if(b==null){b=new Paint().hasGlyph(emoji);emojiFont.put(emoji,b);}return b;}
    private static final String EMOJI_PREFS="emoji",SEPARATOR="\u001f";
    /** Emoji you picked, newest first, exactly as picked (skin tone and all). */
    private List<String> recentEmoji(){List<String> out=new ArrayList<>();for(String e:getSharedPreferences(EMOJI_PREFS,MODE_PRIVATE).getString("recent","").split(SEPARATOR))if(!e.isEmpty())out.add(e);return out;}
    private void usedEmoji(String emoji){List<String> recent=recentEmoji();recent.remove(emoji);recent.add(0,emoji);while(recent.size()>40)recent.remove(recent.size()-1);
        getSharedPreferences(EMOJI_PREFS,MODE_PRIVATE).edit().putString("recent",String.join(SEPARATOR,recent)).apply();}
    /** The skin tone you last chose for this emoji, or the emoji itself. */
    private String skinOf(EmojiIndex.Emoji e){return e.hasSkins()?getSharedPreferences(EMOJI_PREFS,MODE_PRIVATE).getString("skin:"+e.emoji,e.emoji):e.emoji;}
    /** One emoji in the picker; a small corner mark when it has skin tones (press and hold for them). */
    private TextView emojiCell(){TextView t=new TextView(this){final Paint mark=new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(Canvas c){super.onDraw(c);if(!Boolean.TRUE.equals(getTag()))return;float w=getWidth(),h=getHeight(),m=dp(6),z=dp(5);
                android.graphics.Path p=new android.graphics.Path();p.moveTo(w-m,h-m-z);p.lineTo(w-m,h-m);p.lineTo(w-m-z,h-m);p.close();mark.setColor(muted);c.drawPath(p,mark);}};
        t.setTextSize(26);t.setTextColor(ink);t.setGravity(Gravity.CENTER);t.setIncludeFontPadding(false);return t;}
    /**
     * The emoji picker: your recent emoji and each category in tabs, a search box that looks through
     * every emoji's name and keywords (or takes an emoji typed on the keyboard; Enter picks the first
     * match), and press-and-hold for skin tones. picked gets the emoji chosen.
     */
    private Dialog emojiPicker(java.util.function.Consumer<String> picked){EmojiIndex index=emojiIndex();
        LinearLayout content=vertical();Dialog[] d=new Dialog[1];boolean[] done={false};
        java.util.function.Consumer<String> choose=e->{if(done[0])return;done[0]=true;usedEmoji(e);if(d[0]!=null)d[0].dismiss();picked.accept(e);};
        EditText search=input("Search emoji");search.setSingleLine(true);search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);search.setContentDescription("Search emoji");
        content.addView(clearable(search),new LinearLayout.LayoutParams(-1,-2));gap(content,8);
        TextView[] tabs=new TextView[EmojiIndex.CATEGORIES.length+1];LinearLayout tabRow=row();
        for(int i=0;i<tabs.length;i++){TextView t=text(i==0?"🕘":EmojiIndex.CATEGORY_ICONS[i-1],19,ink,false);t.setGravity(Gravity.CENTER);t.setContentDescription(i==0?"Recent":EmojiIndex.CATEGORY_NAMES[i-1]);
            tabs[i]=t;tabRow.addView(t,new LinearLayout.LayoutParams(0,dp(40),1));}
        content.addView(tabRow,new LinearLayout.LayoutParams(-1,-2));gap(content,6);
        List<String> faces=new ArrayList<>();List<EmojiIndex.Emoji> entries=new ArrayList<>();
        android.widget.GridView grid=new android.widget.GridView(this);grid.setNumColumns(android.widget.GridView.AUTO_FIT);grid.setColumnWidth(dp(44));
        grid.setStretchMode(android.widget.GridView.STRETCH_COLUMN_WIDTH);grid.setSelector(new ColorDrawable(Color.TRANSPARENT));grid.setContentDescription("Emoji");
        android.widget.BaseAdapter adapter=new android.widget.BaseAdapter(){
            public int getCount(){return faces.size();}public Object getItem(int i){return faces.get(i);}public long getItemId(int i){return i;}
            public View getView(int i,View old,ViewGroup parent){TextView cell=old instanceof TextView?(TextView)old:emojiCell();EmojiIndex.Emoji e=entries.get(i);
                cell.setLayoutParams(new android.widget.AbsListView.LayoutParams(-1,dp(48)));cell.setText(faces.get(i));cell.setTag(e!=null&&e.hasSkins());
                cell.setContentDescription(e!=null?e.name:faces.get(i));return cell;}};
        grid.setAdapter(adapter);
        TextView empty=text("",14,muted,false);empty.setGravity(Gravity.CENTER);empty.setPadding(dp(24),0,dp(24),0);
        FrameLayout area=new FrameLayout(this);area.addView(grid,new FrameLayout.LayoutParams(-1,-1));area.addView(empty,new FrameLayout.LayoutParams(-1,-1));
        content.addView(area,new LinearLayout.LayoutParams(-1,dp(300)));
        int[] tab={-1};
        Runnable shown=()->{adapter.notifyDataSetChanged();grid.setSelection(0);
            for(int i=0;i<tabs.length;i++){tabs[i].setAlpha(i==tab[0]?1f:0.45f);tabs[i].setBackground(i==tab[0]?shape(surface,14):null);}};
        java.util.function.IntConsumer showTab=t->{tab[0]=t;faces.clear();entries.clear();
            if(t==0)for(String r:recentEmoji()){faces.add(r);entries.add(index.find(r));}
            else for(EmojiIndex.Emoji e:index.category(EmojiIndex.CATEGORIES[t-1]))if(canDraw(e.emoji,e.version)){faces.add(skinOf(e));entries.add(e);}
            empty.setText(!faces.isEmpty()?"":t==0?"Emoji you pick show up here.":"No emoji here.");shown.run();};
        for(int i=0;i<tabs.length;i++){int t=i;tabs[i].setOnClickListener(v->{hideKeyboard(search);search.clearFocus();tab[0]=t;if(search.length()>0)search.setText("");else showTab.accept(t);});}
        search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int b,int c){}public void onTextChanged(CharSequence s,int a,int b,int c){}
            public void afterTextChanged(Editable s){String q=s.toString().trim();if(q.isEmpty()){showTab.accept(Math.max(tab[0],0));return;}
                faces.clear();entries.clear();String typed=ChatText.firstEmoji(q);
                if(!typed.isEmpty()){faces.add(typed);entries.add(index.find(typed));}
                else for(EmojiIndex.Emoji e:index.search(q,240))if(canDraw(e.emoji,e.version)){faces.add(skinOf(e));entries.add(e);}
                // While searching no tab is chosen; the one you were on comes back when the box is cleared.
                int was=tab[0];tab[0]=-1;empty.setText(faces.isEmpty()?"No emoji match \u201c"+q+"\u201d":"");shown.run();tab[0]=was;}});
        search.setOnEditorActionListener((v,action,event)->{if(search.getText().toString().trim().isEmpty()||faces.isEmpty()){hideKeyboard(search);return true;}choose.accept(faces.get(0));return true;});
        grid.setOnItemClickListener((parent,v,i,id)->choose.accept(faces.get(i)));
        grid.setOnItemLongClickListener((parent,v,i,id)->{EmojiIndex.Emoji e=entries.get(i);
            if(e!=null&&e.hasSkins())skinTones(v,e,face->{getSharedPreferences(EMOJI_PREFS,MODE_PRIVATE).edit().putString("skin:"+e.emoji,face).apply();choose.accept(face);});
            else toast(e!=null?e.name:faces.get(i));return true;});
        showTab.accept(recentEmoji().isEmpty()?1:0);
        d[0]=sheet(content);Window w=d[0].getWindow();if(w!=null)w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);
        return d[0];}
    /** Press and hold an emoji that has skin tones: the tones this phone can draw, in a small pop-up above it. */
    private android.widget.PopupWindow skinTones(View anchor,EmojiIndex.Emoji e,java.util.function.Consumer<String> picked){List<String> tones=new ArrayList<>();tones.add(e.emoji);
        for(int i=0;i<e.skins.length;i++)if(canDraw(e.skins[i],e.skinVersions[i]))tones.add(e.skins[i]);
        LinearLayout box=vertical();box.setPadding(dp(6),dp(6),dp(6),dp(6));box.setBackground(shape(card,16));box.setElevation(dp(8));
        android.widget.PopupWindow pop=new android.widget.PopupWindow(box,-2,-2,true);LinearLayout line=null;
        for(int i=0;i<tones.size();i++){if(i%6==0){line=row();box.addView(line);}String face=tones.get(i);TextView t=emojiCell();t.setText(face);t.setContentDescription(face);
            t.setOnClickListener(v->{pop.dismiss();picked.accept(face);});line.addView(t,new LinearLayout.LayoutParams(dp(44),dp(48)));}
        box.measure(View.MeasureSpec.UNSPECIFIED,View.MeasureSpec.UNSPECIFIED);pop.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));pop.setOutsideTouchable(true);pop.setElevation(dp(8));
        pop.showAsDropDown(anchor,(anchor.getWidth()-box.getMeasuredWidth())/2,-(anchor.getHeight()+box.getMeasuredHeight()));return pop;}
    /** Sends a reaction, unless it is the one you already gave (so the other person isn't sent a repeat). */
    private void react(JSONObject m,String emoji,String action){JSONObject chat=store.chat(chatId);if(chat==null){error("Refresh this conversation first.");return;}
        String id=m.optString("messageID"),mine=myReaction(m,chat);
        if(action.equals("remove")?mine.isEmpty():sameEmoji(emoji,mine))return;
        if(!action.equals("remove"))ReactionUsage.used(this,emoji);
        getWindow().getDecorView().performHapticFeedback(action.equals("remove")?android.view.HapticFeedbackConstants.CONTEXT_CLICK:android.view.HapticFeedbackConstants.CONFIRM);
        String sent=action.equals("remove")?"":emoji;sentReactions.put(id,sent);sentReactionAt.put(id,android.os.SystemClock.uptimeMillis());
        PairedService.execute(cl->{cl.react(chat.toString(),id,emoji,mine.isEmpty()||action.equals("remove")?action:"switch");return "";},(v,e)->{
            if(!e.isEmpty()){if(sent.equals(sentReactions.get(id))){sentReactions.remove(id);sentReactionAt.remove(id);}error(e);}else loadMessages(false);});}
    private final Map<String,String> sentReactions=new HashMap<>();private final Map<String,Long> sentReactionAt=new HashMap<>();
    /** Double-tap a message to like it with 👍. Already liked: nothing is sent. */
    private long lastTapAt;private String lastTapId="";
    private void tapped(JSONObject m,View v){String id=m.optString("messageID");long now=android.os.SystemClock.uptimeMillis();
        if(id.equals(lastTapId)&&now-lastTapAt<=android.view.ViewConfiguration.getDoubleTapTimeout()+100){lastTapId="";quickLike(m,v);return;}
        lastTapId=id;lastTapAt=now;}
    private void quickLike(JSONObject m,View v){
        v.animate().scaleX(0.92f).scaleY(0.92f).setDuration(90).withEndAction(()->v.animate().scaleX(1f).scaleY(1f).setDuration(160).start()).start();
        JSONObject c=store.chat(chatId);if(c==null)return;String mine=myReaction(m,c);if(sameEmoji(mine,"👍"))return;
        react(m,"👍",mine.isEmpty()?"add":"switch");}
    private void startReply(JSONObject m){if(replyPanel==null||composer==null)return;cancelOutgoingTranslation();JSONObject c=store.chat(chatId);replyId=m.optString("messageID");
        replyLabel.setText(PairedProtocol.outgoing(m,c)?"Replying to yourself":"Replying to "+senderFirst(m,c));replyQuote.setText(displayBody(m));
        replyPanel.setVisibility(View.VISIBLE);composer.requestFocus();getSystemService(InputMethodManager.class).showSoftInput(composer,0);}
    private void cancelReply(){cancelOutgoingTranslation();replyId="";if(replyPanel!=null)replyPanel.setVisibility(View.GONE);}
    /** Shows who is typing, and hides the row again once Google stops reporting it. */
    private void updateTyping(){ui.removeCallbacks(typingTick);if(typingRow==null||!screen.equals("chat"))return;
        List<String> names=PairedProtocol.typingNames(store.chat(chatId),PairedService.typing(chatId));
        if(names.isEmpty()){typingRow.setVisibility(View.GONE);if(typingPulse!=null)typingPulse.cancel();return;}
        typingLabel.setText(ChatText.typingLabel(names));typingRow.setVisibility(View.VISIBLE);if(typingPulse!=null&&!typingPulse.isRunning())typingPulse.start();
        ui.postDelayed(typingTick,1000);}
    /** Lets the other side see you typing (RCS chats only), at most every 8 seconds; can be turned off in Settings. */
    private void maybeSendTyping(CharSequence s){if(s.length()==0||!getSharedPreferences("paired",MODE_PRIVATE).getBoolean("send_typing",true))return;
        long now=System.currentTimeMillis();if(now-lastTypingSent<8000)return;JSONObject c=store.chat(chatId);if(c==null||!PairedProtocol.rcs(c))return;
        lastTypingSent=now;PairedService.sendTyping(c.toString());}
    /** A group in a list: its picture, its name on one line, and how many are in it. Tapping opens it. */
    private View groupRow(JSONObject g,Dialog[] closing){LinearLayout r=row();r.setPadding(dp(4),dp(7),dp(4),dp(7));pressable(r);r.addView(avatar(g,36));
        LinearLayout texts=vertical();texts.setPadding(dp(14),0,dp(8),0);TextView name=text(PairedProtocol.title(g),16,ink,false);name.setSingleLine(true);name.setEllipsize(TextUtils.TruncateAt.END);texts.addView(name);
        texts.addView(text((PairedProtocol.members(g).size()+1)+" people",13,muted,false));r.addView(texts,new LinearLayout.LayoutParams(0,-2,1));
        r.setOnClickListener(v->{if(closing!=null&&closing[0]!=null)closing[0].dismiss();thread(g.optString("conversationID"));});return r;}
    /** Every group you share with someone, newest first, with a search box when there are many. */
    private void groupsSheet(List<JSONObject> groups,String name){LinearLayout content=vertical();Dialog[] d=new Dialog[1];
        TextView title=text("Groups with "+name,18,ink,true);title.setPadding(dp(8),0,dp(8),dp(2));title.setSingleLine(true);title.setEllipsize(TextUtils.TruncateAt.END);content.addView(title);
        TextView count=text(groups.size()+" groups",13,muted,false);count.setPadding(dp(8),0,dp(8),dp(8));content.addView(count);
        LinearLayout list=vertical();ScrollView sc=new ScrollView(this);sc.setVerticalScrollBarEnabled(false);sc.addView(list);
        java.util.function.Consumer<String> fill=q->{list.removeAllViews();String want=q.trim().toLowerCase(Locale.ROOT);
            for(JSONObject g:groups){StringBuilder words=new StringBuilder(PairedProtocol.title(g));for(JSONObject p:PairedProtocol.members(g))words.append(' ').append(PairedProtocol.name(p));
                if(want.isEmpty()||words.toString().toLowerCase(Locale.ROOT).contains(want))list.addView(groupRow(g,d));}
            if(list.getChildCount()==0){TextView none=text("No group matches",15,muted,false);none.setPadding(dp(8),dp(16),dp(8),dp(16));list.addView(none);}};
        if(groups.size()>8){EditText search=input("Search these groups");search.setBackground(shape(surface,18));search.setSingleLine(true);search.setContentDescription("Search these groups");
            search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int b,int c){}public void onTextChanged(CharSequence s,int a,int b,int c){fill.accept(s.toString());}public void afterTextChanged(Editable e){}});
            LinearLayout.LayoutParams sl=new LinearLayout.LayoutParams(-1,-2);sl.bottomMargin=dp(8);content.addView(clearable(search),sl);}
        fill.accept("");int tall=Math.round(getResources().getDisplayMetrics().heightPixels*0.6f);content.addView(sc,new LinearLayout.LayoutParams(-1,Math.min(tall,groups.size()*dp(52)+dp(8))));
        d[0]=sheet(content,WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);}
    /** Everyone in the conversation, plus this chat's settings. */
    /**
     * A chat's Details: a header (photo, name, number) with quick buttons, the people (groups), groups in
     * common (one-to-one), notes, what's been shared, then cards: the chat's settings, more things to do,
     * and archive/block/delete on their own. Each thing appears once.
     */
    private void details(){JSONObject c=store.chat(chatId);if(c==null)return;remember();String id=chatId;boolean group=PairedProtocol.other(c)==null;
        base("details");header(group?"Group details":"Details",()->thread(id));
        ScrollView sc=new ScrollView(this);sc.setVerticalScrollBarEnabled(false);LinearLayout content=vertical();content.setPadding(dp(8),0,dp(8),dp(24));sc.addView(content);root.addView(sc,new LinearLayout.LayoutParams(-1,0,1));
        List<JSONObject> people=PairedProtocol.members(c);boolean single=!group&&people.size()==1;JSONObject person=single?people.get(0):null;
        String number=person==null?"":person.optString("formattedNumber",PairedProtocol.number(person));
        // Header: photo, name (tap to rename a group, or give a person a nickname), the number or who's in it.
        LinearLayout top=vertical();top.setGravity(Gravity.CENTER_HORIZONTAL);top.addView(avatar(c,88));gap(top,12);
        TextView t=text(PairedProtocol.title(c),22,ink,false);t.setGravity(Gravity.CENTER);
        boolean renamable=group?PairedProtocol.rcs(c):person!=null&&!PairedProtocol.number(person).isEmpty();
        if(renamable){LinearLayout named=row();named.setGravity(Gravity.CENTER);named.setPadding(dp(8),dp(4),dp(8),dp(4));pressable(named);named.addView(t);
            ImageView pen=new ImageView(this);pen.setImageResource(R.drawable.ic_edit);pen.setImageTintList(ColorStateList.valueOf(muted));LinearLayout.LayoutParams pl=new LinearLayout.LayoutParams(dp(18),dp(18));pl.leftMargin=dp(8);named.addView(pen,pl);
            if(group){named.setContentDescription("Group name: "+PairedProtocol.title(c)+". Tap to rename it.");named.setOnClickListener(v->renameGroup(id));}
            else{String nick=Nicknames.get(PairedProtocol.number(person));named.setContentDescription("Name: "+PairedProtocol.title(c)+". Tap to "+(nick.isEmpty()?"set a nickname.":"change the nickname."));named.setOnClickListener(v->setNickname(person));}
            top.addView(named);}
        else top.addView(t);
        if(group){gap(top,2);TextView count=text((people.size()+1)+" people, including you",14,muted,false);count.setGravity(Gravity.CENTER);top.addView(count);}
        else if(!number.isEmpty()&&!number.equals(PairedProtocol.title(c))){TextView num=text(number,15,muted,false);num.setGravity(Gravity.CENTER);num.setPadding(dp(12),dp(2),dp(12),dp(4));pressDim(num);
            num.setContentDescription(number+". Tap to copy.");String raw=PairedProtocol.number(person);
            num.setOnClickListener(v->{getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Number",raw));toast("Number copied");});top.addView(num);}
        gap(top,16);
        LinearLayout quick=row();quick.setGravity(Gravity.CENTER);boolean isMuted=chatSettings.muted(id),pinned=chatSettings.pinned(c);
        if(person!=null&&!PairedProtocol.number(person).isEmpty()){String raw=PairedProtocol.number(person);quick.addView(quickButton(R.drawable.ic_call,"Call",false,()->callNumber(raw)),new LinearLayout.LayoutParams(0,-2,1));}
        quick.addView(quickButton(R.drawable.ic_search,"Search",false,()->{thread(id);searchChat();}),new LinearLayout.LayoutParams(0,-2,1));
        quick.addView(quickButton(isMuted?R.drawable.ic_volume_off:R.drawable.ic_bell,isMuted?"Unmute":"Mute",isMuted,()->{toggleMute(id);details();}),new LinearLayout.LayoutParams(0,-2,1));
        quick.addView(quickButton(R.drawable.ic_pin,pinned?"Unpin":"Pin",pinned,()->{togglePin(c);details();}),new LinearLayout.LayoutParams(0,-2,1));
        top.addView(quick,new LinearLayout.LayoutParams(-1,-2));
        content.addView(top,new LinearLayout.LayoutParams(-1,-2));gap(content,18);
        // Groups: who's in it (an X takes someone out of an RCS group; so does their tap menu), you, and adding people.
        if(group){content.addView(text("Members",14,muted,true));gap(content,4);boolean editable=PairedProtocol.rcs(c);
            for(JSONObject p:people){String name=PairedProtocol.name(p),num=p.optString("formattedNumber",PairedProtocol.number(p));
                LinearLayout r=row();r.setPadding(dp(4),dp(10),dp(4),dp(10));pressable(r);r.addView(personAvatar(p,name,44));
                LinearLayout texts=vertical();texts.setPadding(dp(16),0,dp(8),0);texts.addView(text(name,17,ink,false));if(!num.isEmpty()&&!num.equals(name))texts.addView(text(num,14,muted,false));
                r.addView(texts,new LinearLayout.LayoutParams(0,-2,1));
                if(editable){ImageView remove=new ImageView(this);remove.setImageResource(R.drawable.ic_close);remove.setImageTintList(ColorStateList.valueOf(muted));remove.setPadding(dp(12),dp(12),dp(12),dp(12));
                    pressDim(remove);remove.setContentDescription("Remove "+name+" from the group");remove.setOnClickListener(v->confirmRemoveMember(id,p));
                    r.addView(remove,new LinearLayout.LayoutParams(dp(44),dp(44)));}
                r.setOnClickListener(v->memberActions(p));content.addView(r);}
            LinearLayout me=row();me.setPadding(dp(4),dp(10),dp(4),dp(10));me.addView(personAvatar(null,"You",44));TextView you=text("You",17,ink,false);you.setPadding(dp(16),0,0,0);me.addView(you);content.addView(me);
            if(editable){LinearLayout more=row();more.setPadding(dp(4),dp(10),dp(4),dp(10));pressable(more);FrameLayout plus=new FrameLayout(this);plus.setBackground(oval(surface));
                ImageView add=new ImageView(this);add.setImageResource(R.drawable.ic_add);add.setImageTintList(ColorStateList.valueOf(ink));add.setPadding(dp(11),dp(11),dp(11),dp(11));plus.addView(add,new FrameLayout.LayoutParams(-1,-1));
                more.addView(plus,new LinearLayout.LayoutParams(dp(44),dp(44)));TextView addText=text("Add people",17,ink,false);addText.setPadding(dp(16),0,0,0);more.addView(addText);
                more.setContentDescription("Add people to the group");more.setOnClickListener(v->addPeopleTo(id));content.addView(more);}
            else{TextView fixed=text("Picture-message (MMS) groups can't change who's in them. Start a new group instead.",13,muted,false);fixed.setPadding(dp(8),dp(8),dp(8),dp(4));content.addView(fixed);}
            gap(content,12);}
        // One-to-one: the groups you're both in, as one row (the list opens from it).
        if(!group){JSONObject other=PairedProtocol.other(c);List<JSONObject> common=WhoIsThis.find(PairedProtocol.number(other),id,allChats(),null).groups;
            if(!common.isEmpty()){String first=PairedProtocol.firstName(other);LinearLayout gr=row();gr.setGravity(Gravity.CENTER_VERTICAL);gr.setPadding(dp(4),dp(8),dp(4),dp(8));pressable(gr);
                int shown=Math.min(3,common.size()),size=32,step=20;FrameLayout faces=new FrameLayout(this);
                for(int i=shown-1;i>=0;i--){FrameLayout ring=new FrameLayout(this);ring.setBackground(oval(bg));ring.setPadding(dp(2),dp(2),dp(2),dp(2));ring.addView(avatar(common.get(i),size-4),new FrameLayout.LayoutParams(-1,-1));
                    FrameLayout.LayoutParams fl=new FrameLayout.LayoutParams(dp(size),dp(size));fl.leftMargin=dp(i*step);faces.addView(ring,fl);}
                gr.addView(faces,new LinearLayout.LayoutParams(dp(size+step*(shown-1)),dp(size)));
                TextView label=text(common.size()+(common.size()==1?" group":" groups")+" in common",16,ink,false);label.setPadding(dp(14),0,dp(8),0);gr.addView(label,new LinearLayout.LayoutParams(0,-2,1));
                gr.addView(text("\u203a",20,muted,false));gr.setContentDescription(label.getText()+" with "+first);gr.setOnClickListener(v->groupsSheet(common,first));content.addView(gr);gap(content,8);}}
        notesCard(content,notesKeyFor(c),PairedProtocol.title(c),this::details);
        // What's been shared here; filled in once it's been looked up.
        LinearLayout shared=vertical();content.addView(shared,new LinearLayout.LayoutParams(-1,-2));
        loadShared(id,sh->{if(screen.equals("details")&&chatId.equals(id))fillSharedSummary(shared,sh);});
        // Chat settings.
        gap(content,20);content.addView(text("Chat settings",14,muted,true));gap(content,8);LinearLayout preferences=menuGroup(content);
        preferenceRow(preferences,R.drawable.ic_palette,0xffec4899,"Theme & background",chatSettings.theme(id).label+(chatSettings.background(id).isEmpty()?"":" \u00b7 custom background"),()->chooseTheme(id));
        if(!group){String name=PairedProtocol.firstName(PairedProtocol.other(c)),app=theirMusicLabel(id);String summary=app.equals("off")?"Send links unchanged":app.equals("not known yet")?"Choose their preferred music app":app;
            preferenceRow(preferences,R.drawable.ic_play,0xff10b981,"Music links",summary,()->chooseTheirMusic(id,name));}
        detailTranslationSummary=preferenceRow(preferences,R.drawable.ic_translate,0xff3b82f6,"Sending language",translationSummary(id),()->translationSettings(id));
        menuSwitch(preferences,R.drawable.ic_eye,0xff3b82f6,"Send read receipts",chatSettings.receipts(id),on->toggleReceipts(id));
        if(chatSettings.receipts(id)){receiptStatusView=text("",13,muted,false);receiptStatusView.setPadding(dp(60),0,dp(16),dp(10));preferences.addView(receiptStatusView);updateReceiptStatus();}
        preferenceRow(preferences,R.drawable.ic_bell,0xff8b5cf6,"Notifications",isMuted?"Muted":chatSettings.snoozed(id)?"Paused until "+snoozeLabel(id):"On",()->notificationChoices(id));
        if(group)preferenceRow(preferences,R.drawable.ic_gallery,0xff14b8a6,"Group photo",Avatars.ownGroupPhoto(this,id).isFile()?"Yours, on this phone":"Set one on this phone",()->groupPhotoMenu(id));
        // More things to do with this chat.
        gap(content,16);content.addView(text("More",14,muted,true));gap(content,8);LinearLayout more=menuGroup(content);
        menuRow(more,R.drawable.ic_task,0xfff97316,"Needs a reply",null,false,()->replyFollowUp(c));
        if(chatSettings.receipts(id))menuRow(more,R.drawable.ic_eye,0xff3b82f6,"Read receipt status",null,false,()->{JSONObject latest=store.latestIncoming(id);if(latest!=null&&chatSettings.seen(id)>=PairedProtocol.time(latest))PairedService.viewedForReceipts(this,store.chat(id),latest,true);PairedService.refreshReceiptSettings();updateReceiptStatus();toast("Checked again");});
        menuRow(more,R.drawable.ic_file,0xff8b5cf6,"Export chat to a file",null,false,()->exportChat(id));
        menuRow(more,R.drawable.ic_history,0xff10b981,"Load older messages",null,false,()->{thread(id);loadOlderMessages();});
        menuRow(more,R.drawable.ic_refresh,0xff14b8a6,"Refresh from Google",null,false,()->{thread(id);loadMessages(false,true);});
        if(!bubble())menuRow(more,R.drawable.ic_chat,0xff3b82f6,"Open as bubble",null,false,()->openBubble(id));
        // Archive, block and delete, apart from the rest.
        if(!bubble()){boolean archived=c.optString("status").contains("ARCHIVED"),blocked=c.optString("status").equals("BLOCKED_FOLDER")||c.optString("status").equals("SPAM_FOLDER");
            gap(content,16);LinearLayout away=menuGroup(content);
            menuRow(away,R.drawable.ic_archive,0xff64748b,archived?"Unarchive":"Archive",null,false,()->archive(c,!archived));
            menuRow(away,R.drawable.ic_block,0xffef4444,blocked?"Unblock":"Block\u2026",null,!blocked,()->block(c));
            menuRow(away,R.drawable.ic_delete,0xffef4444,"Delete conversation\u2026",null,true,()->deleteChat(c));}
        requestMemberPhotos(c,()->{if(screen.equals("details")&&chatId.equals(id))details();});}
    /** A round button with a word under it, for the quick actions under a chat's name. {@code on}: lit (muted, pinned). */
    private View quickButton(int icon,String label,boolean on,Runnable action){LinearLayout b=vertical();b.setGravity(Gravity.CENTER_HORIZONTAL);b.setPadding(0,dp(2),0,dp(2));
        FrameLayout face=new FrameLayout(this);face.setBackground(oval(on?fab:surface));ImageView i=new ImageView(this);i.setImageResource(icon);i.setImageTintList(ColorStateList.valueOf(on?onFab:ink));i.setPadding(dp(14),dp(14),dp(14),dp(14));
        face.addView(i,new FrameLayout.LayoutParams(-1,-1));b.addView(face,new LinearLayout.LayoutParams(dp(52),dp(52)));
        TextView t=text(label,12,muted,false);t.setPadding(0,dp(6),0,0);t.setGravity(Gravity.CENTER_HORIZONTAL);b.addView(t);b.setContentDescription(label);pressDim(b);b.setOnClickListener(v->action.run());return b;}
    // ---- Pinned messages and "Who's this?" (both under a chat's header) ----
    private ChatPins pins;private LinearLayout pinBar;private int pinShown;
    private LinearLayout birthdayBar;
    // Shared queue (SharedQueue): the bar above the chat while it's on here, its sheet, and turning it on and off.
    private LinearLayout queueBar;
    private void renderQueueBar(){if(queueBar==null||!screen.equals("chat"))return;queueBar.removeAllViews();queueBar.setVisibility(View.GONE);String id=chatId;if(!SharedQueue.on(this,id))return;
        JSONObject now=SharedQueue.playing(this);int next=SharedQueue.waiting(this);boolean paused=SharedQueue.paused(this);int accent=chatSettings.theme(id).accent(dark);
        LinearLayout r=row();r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(dp(12),dp(6),dp(4),dp(6));r.setBackground(shape(surface,16));pressDim(r);
        ImageView note=new ImageView(this);note.setImageResource(R.drawable.ic_music_note);note.setImageTintList(ColorStateList.valueOf(accent));r.addView(note,new LinearLayout.LayoutParams(dp(22),dp(22)));
        LinearLayout texts=vertical();texts.setPadding(dp(10),0,dp(6),0);TextView top=text(now!=null?SharedQueue.label(now):"Shared queue",15,ink,true);top.setSingleLine(true);top.setEllipsize(android.text.TextUtils.TruncateAt.END);texts.addView(top);
        String sub=paused?"Paused \u00b7 "+(next==1?"1 song waiting":next+" songs waiting"):next>0?next+" up next":now!=null?"Playing \u00b7 nothing up next":SharedQueue.lastWord(this);
        boolean setUp=queueReady();if(!setUp)sub="Tap to finish setting up \u00b7 "+sub;
        texts.addView(text(sub,13,muted,false));r.addView(texts,new LinearLayout.LayoutParams(0,-2,1));
        if(paused||(now==null&&next>0)){TextView play=text(paused?"Resume":"Play",14,accent,true);play.setPadding(dp(10),dp(10),dp(10),dp(10));pressable(play);
            play.setOnClickListener(v->{boolean was=SharedQueue.paused(this);SharedQueue.setPaused(this,false);if((!was||SharedQueue.playing(this)==null)&&SharedQueue.next(this)!=null&&!PairedService.queuePlay(""))toast("Connecting… try again in a moment.");});r.addView(play);}
        r.setContentDescription("Shared queue: "+(now!=null?SharedQueue.label(now)+", ":"")+sub);r.setOnClickListener(v->queueSheet());
        LinearLayout.LayoutParams rl=new LinearLayout.LayoutParams(-1,-2);rl.setMargins(dp(10),dp(4),dp(10),dp(4));queueBar.addView(r,rl);queueBar.setVisibility(View.VISIBLE);}
    /** The queue: what's playing, what's next, what's played; tap a song to play it now or take it out. */
    private void queueSheet(){String id=chatId;LinearLayout list=vertical();Dialog[] dialog=new Dialog[1];
        TextView heading=text("Shared queue",18,ink,true);heading.setPadding(dp(8),0,dp(8),dp(4));list.addView(heading);
        String player=SharedQueue.playerName(this);
        // One line here; the rules and commands are a tap away rather than a wall of text over the queue.
        TextView how=text("Song links sent in this chat play next on your phone, in "+player+".",13,muted,false);how.setPadding(dp(8),0,dp(8),dp(2));list.addView(how);
        TextView more=text("How it works \u203a",13,chatSettings.theme(id).accent(dark),true);more.setPadding(dp(8),dp(6),dp(8),dp(10));pressable(more);list.addView(more,new LinearLayout.LayoutParams(-2,-2));
        more.setOnClickListener(v->new AlertDialog.Builder(this).setTitle("How the shared queue works")
            .setMessage("People take turns, so one person's songs don't hold up everyone else's"+(SharedQueue.limit(this)>0?", and each can have "+SharedQueue.limit(this)+" waiting":"")+". It closes itself after 2 hours with nothing playing.\n\n"
                +"Anyone can text \"/help\" for the commands: /queue (what's next), /now, /mine (where their songs are), /skip (a vote) and /remove (take back their last song, or the one they reply to). You can also send /pause and /play.\n\n"
                +"A \uD83D\uDC4E from half the chat skips a song, and two songs skipped that way snooze that person for 30 minutes.\n\n"
                +"Friends with Message Center can turn it on here too (quietly) to play the same songs on their phone.")
            .setPositiveButton("OK",null).show());
        if(!queueReady()){LinearLayout setup=menuGroup(list);menuDetailRow(setup,R.drawable.ic_settings,0xfff97316,"Finish setting up","Needed to play songs by itself",false,()->{dialog[0].dismiss();askQueueAccess();});gap(list,6);}
        List<JSONObject> items=SharedQueue.items(this);
        if(items.isEmpty()){TextView none=text("Nothing yet. Send a song link, or wait for someone to.",15,muted,false);none.setPadding(dp(8),dp(10),dp(8),dp(10));list.addView(none);}
        // Playing, then up next in order, then the ones done (newest first).
        List<JSONObject> shown=new ArrayList<>();for(JSONObject o:items)if(SharedQueue.PLAYING.equals(o.optString("state")))shown.add(o);
        shown.addAll(SharedQueue.upNext(items,true));
        for(int i=items.size()-1;i>=0;i--){JSONObject o=items.get(i);if(!shown.contains(o))shown.add(o);}
        int backTo=SharedQueue.homeWaiting(items);
        if(backTo>0){TextView home=text("When nothing's waiting, it goes back to your playlist ("+backTo+(backTo==1?" song":" songs")+" kept).",13,muted,false);home.setPadding(dp(8),dp(4),dp(8),dp(6));list.addView(home);}
        for(JSONObject o:shown){if(SharedQueue.home(o)&&!SharedQueue.PLAYING.equals(o.optString("state")))continue; // your playlist's songs: only the one playing shows
            String st=o.optString("state"),key=o.optString("key"),label=SharedQueue.label(o),by=SharedQueue.home(o)?"your playlist":o.optString("by");
            String why=o.optString("why");
            String state=SharedQueue.PLAYING.equals(st)?"Playing":SharedQueue.WAITING.equals(st)?"Up next":SharedQueue.FINDING.equals(st)?"Finding it":SharedQueue.PLAYED.equals(st)?"Played"
                :SharedQueue.SKIPPED.equals(st)?("vote".equals(why)?"Voted off":SharedQueue.JUST.equals(why)?"Just played, so it didn't go in again":SharedQueue.QUEUED.equals(why)||SharedQueue.PLAYING.equals(why)?"Already in the queue":"Skipped"):"start".equals(why)?"Couldn't start it in "+player+" (free plans may not let it pick songs)":"Couldn't find it in "+player;
            LinearLayout r=vertical();r.setPadding(dp(8),dp(10),dp(8),dp(10));pressable(r);TextView t=text(label,16,SharedQueue.PLAYED.equals(st)||SharedQueue.SKIPPED.equals(st)||SharedQueue.MISSING.equals(st)?muted:ink,SharedQueue.PLAYING.equals(st));r.addView(t);
            r.addView(text(state+(by.isEmpty()?"":" \u00b7 from "+by),13,SharedQueue.PLAYING.equals(st)?chatSettings.theme(id).accent(dark):muted,false));r.setContentDescription(label+", "+state+(by.isEmpty()?"":", from "+by));
            boolean playable=!o.optString("video").isEmpty()||!o.optString("title").isEmpty();
            r.setOnClickListener(v->{dialog[0].dismiss();List<String> labels=new ArrayList<>();List<Runnable> actions=new ArrayList<>();List<int[]> icons=new ArrayList<>();
                if(playable&&!SharedQueue.PLAYING.equals(st)){labels.add("Play now");actions.add(()->{SharedQueue.setPaused(this,false);if(!PairedService.queuePlay(key))toast("Connecting… try again in a moment.");});icons.add(ic(R.drawable.ic_play,0xff3b82f6));}
                labels.add("Remove from the queue");actions.add(()->SharedQueue.remove(this,key));icons.add(ic(R.drawable.ic_delete,0xffef4444));
                String pid=o.optString("pid");
                if(!pid.isEmpty()&&!by.isEmpty()){boolean snoozed=SharedQueue.snoozedUntil(this,pid)>System.currentTimeMillis();
                    labels.add(snoozed?"Let "+by+" add songs again":"Snooze "+by+" for 30 minutes");actions.add(()->SharedQueue.snooze(this,pid,snoozed?0:System.currentTimeMillis()+SharedQueue.SNOOZE_MS));icons.add(ic(snoozed?R.drawable.ic_volume_on:R.drawable.ic_volume_off,0xff8b5cf6));}
                menuSheet(label,labels,icons,actions);});
            list.addView(r);}
        gap(list,8);
        // The queue's own options: a name, and a line under it for what it means or how it's set now.
        boolean paused=SharedQueue.paused(this);LinearLayout options=menuGroup(list);
        menuDetailRow(options,paused?R.drawable.ic_play:R.drawable.ic_pause,0xff3b82f6,paused?"Resume the queue":"Pause the queue",null,false,()->{dialog[0].dismiss();SharedQueue.setPaused(this,!paused);});
        if(SharedQueue.players(this).size()>1)menuDetailRow(options,R.drawable.ic_apps,0xff14b8a6,"Play in another app",player+" now",false,()->{dialog[0].dismiss();choosePlayer(this::queueSheet);});
        menuDetailRow(options,R.drawable.ic_add,0xff10b981,"Add a song","Without texting anyone",false,()->{dialog[0].dismiss();addToQueue();});
        menuDetailRow(options,R.drawable.ic_people,0xff8b5cf6,"Songs waiting per person",SharedQueue.limit(this)==0?"No limit":SharedQueue.limitName(SharedQueue.limit(this))+" each",false,()->{dialog[0].dismiss();chooseLimit(this::queueSheet);});
        menuDetailSwitch(options,R.drawable.ic_thumb_up,0xff0ea5e9,"\uD83D\uDC4D songs that join",LIKE_JOINED_SUB,SharedQueue.likeOn(this),v->SharedQueue.setLike(this,v));
        gap(list,8);LinearLayout off=menuGroup(list);
        menuDetailRow(off,R.drawable.ic_stop,0xffef4444,"Turn off the shared queue",null,true,()->{dialog[0].dismiss();stopQueue(id);});
        dialog[0]=sheet(list);}
    /**
     * Turning the queue on (here, or moving it here): a sheet like the chat menu, with the text it can
     * send the chat (yours to edit, and kept for next time) under a switch, and one Start button.
     */
    private void startQueue(String id){JSONObject c=store.chat(id);if(c==null)return;String other=SharedQueue.chat(this);JSONObject was=other.isEmpty()||other.equals(id)?null:store.chat(other);
        MusicLinks.App app=SharedQueue.player(this);
        String explain=app==null?"Song links sent here join a queue. To play it, install a music app like YouTube Music or Spotify.":"Song links sent here play next on your phone, in "+app.label+".";
        queueChoice(id,true,"Shared queue",explain+(was!=null?" It moves here from "+PairedProtocol.title(was)+".":""),true,"Start",
            (tell,words)->{SharedQueue.start(this,id,tell);if(tell)PairedService.sendOrQueue(this,id,words,"",(v,e)->{if(!e.isEmpty())toast("The queue's on, but the text didn't send: "+e);});
                renderQueueBar();if(!queueReady())askQueueAccess();});}
    private void stopQueue(String id){
        queueChoice(id,false,"Turn off the shared queue?","Song links sent here stop joining. What's playing keeps playing.",SharedQueue.told(this),"Turn off",
            (tell,words)->{boolean recap=SharedQueue.recapOn(this)&&!SharedQueue.recapText(this).isEmpty();
                SharedQueue.close(this,tell,words,recap,(v,e)->{if(!e.isEmpty())toast("The queue's off, but a text didn't send: "+e);});renderQueueBar();});}
    /** The sheet for turning the queue on or off: what happens, the text to the chat (editable, with a switch), and one button. */
    private void queueChoice(String id,boolean on,String heading,String explain,boolean tellFirst,String go,java.util.function.BiConsumer<Boolean,String> done){
        JSONObject c=store.chat(id);if(c==null)return;View focused=getCurrentFocus();if(focused!=null)hideKeyboard(focused);
        LinearLayout content=vertical();Dialog[] d=new Dialog[1];boolean[] tell={tellFirst};ChatTheme theme=chatSettings.theme(id);
        LinearLayout head=row();head.setGravity(Gravity.CENTER_VERTICAL);head.setPadding(dp(4),0,dp(4),dp(4));head.addView(menuChip(R.drawable.ic_music_note,0xffec4899),new LinearLayout.LayoutParams(dp(40),dp(40)));
        TextView title=text(heading,20,ink,true);title.setPadding(dp(14),0,0,0);head.addView(title,new LinearLayout.LayoutParams(0,-2,1));content.addView(head);
        TextView line=text(explain,15,muted,false);line.setPadding(dp(4),dp(8),dp(4),dp(16));content.addView(line);
        // Which music app plays it (changing it opens this sheet again, with the new app).
        if(on){List<MusicLinks.App> apps=SharedQueue.players(this);MusicLinks.App app=SharedQueue.player(this);
            LinearLayout where=menuGroup(content);
            if(apps.size()>1)menuRow(where,R.drawable.ic_music_note,0xff22c55e,"Plays in",app==null?"":app.label,false,()->choosePlayer(()->{d[0].dismiss();startQueue(id);}));
            menuRow(where,R.drawable.ic_people,0xfff59e0b,"Songs waiting per person",SharedQueue.limitName(SharedQueue.limit(this)),false,()->chooseLimit(()->{d[0].dismiss();startQueue(id);}));
            menuDetailSwitch(where,R.drawable.ic_thumb_up,0xff0ea5e9,"\uD83D\uDC4D songs that join",LIKE_JOINED_SUB,SharedQueue.likeOn(this),v->SharedQueue.setLike(this,v));
            gap(content,12);}
        // The text it would send, as it'll look in the chat: yours to rewrite, under the switch that decides.
        JSONObject person=PairedProtocol.other(c);boolean group=person==null;String who=group?"the group":PairedProtocol.firstName(person);
        LinearLayout box=menuGroup(content);
        EditText words=new EditText(this);words.setText(SharedQueue.message(this,on,group));words.setTextSize(15);words.setTextColor(theme.onBubble(dark));words.setPadding(dp(14),dp(10),dp(14),dp(10));
        words.setBackground(shape(theme.bubble(dark),18));words.setMaxWidth(Math.round(getResources().getDisplayMetrics().widthPixels*0.72f));words.setMaxLines(6);
        words.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        words.setContentDescription("The text to send");words.setEnabled(tellFirst);words.setAlpha(tellFirst?1f:0.4f);
        TextView hint=text(on?"Tap it to change the words. With this on, it also lets people know when their song's on and answers their commands. Off, you play along quietly.":"Tap it to change the words.",12,muted,false);hint.setGravity(Gravity.END);
        menuSwitch(box,R.drawable.ic_chat,0xff3b82f6,"Text "+who+" that it's "+(on?"on":"off"),tellFirst,v->{tell[0]=v;words.setEnabled(v);words.animate().alpha(v?1f:0.4f).setDuration(150).start();});
        LinearLayout bubbleRow=vertical();bubbleRow.setGravity(Gravity.END);bubbleRow.setPadding(dp(14),0,dp(14),dp(12));bubbleRow.addView(words,new LinearLayout.LayoutParams(-2,-2));
        LinearLayout.LayoutParams hl=new LinearLayout.LayoutParams(-1,-2);hl.topMargin=dp(6);bubbleRow.addView(hint,hl);box.addView(bubbleRow,new LinearLayout.LayoutParams(-1,-2));
        // Less noise: no buzz for every link and reply while it's on.
        if(on&&group){gap(content,12);LinearLayout calm=menuGroup(content);
            menuSwitch(calm,R.drawable.ic_volume_off,0xff64748b,"Quiet this chat while it's on",SharedQueue.quietOn(this),v->SharedQueue.setQuiet(this,v));
            TextView ch=text("No buzz for the chat's links and replies while the queue's on (mentions still come through). Anyone in it can also text you songs directly.",12,muted,false);
            ch.setPadding(dp(14),0,dp(14),dp(12));calm.addView(ch);}
        // Closing: the recap of what played (one message after the closing text), when anything did.
        if(!on&&!SharedQueue.recapText(this).isEmpty()){gap(content,12);LinearLayout rb=menuGroup(content);
            menuSwitch(rb,R.drawable.ic_music_note,0xffa855f7,"Send a recap of the songs",SharedQueue.recapOn(this),v->SharedQueue.setRecap(this,v));
            TextView rh=text("Every song that played, in order, with who sent it.",12,muted,false);rh.setPadding(dp(14),0,dp(14),dp(12));rb.addView(rh);}
        gap(content,18);
        TextView button=button(go,true,()->{String text=words.getText().toString().trim();boolean send=tell[0]&&!text.isEmpty();if(send)SharedQueue.keepMessage(this,on,group,text);
            d[0].dismiss();done.accept(send,text);});
        if(!on)button.setBackground(shape(danger,16));
        content.addView(button,new LinearLayout.LayoutParams(-1,-2));
        d[0]=sheet(content,WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN);queueChoiceShown=d[0];}
    private Dialog queueChoiceShown;
    /** Picks the music app the queue plays in, from the ones on this phone; then runs after. */
    private void chooseLimit(Runnable after){int now=SharedQueue.limit(this);List<String> labels=new ArrayList<>();List<Runnable> actions=new ArrayList<>();
        for(int n:SharedQueue.LIMITS){labels.add(SharedQueue.limitName(n)+(n==now?"  \u2713":""));actions.add(()->{SharedQueue.setLimit(this,n);after.run();});}
        menuSheet("Songs each person can have waiting",labels,actions);}
    private void choosePlayer(Runnable after){List<MusicLinks.App> apps=SharedQueue.players(this);MusicLinks.App now=SharedQueue.player(this);
        List<String> labels=new ArrayList<>();List<Runnable> actions=new ArrayList<>();
        for(MusicLinks.App a:apps){labels.add(a.label+(a==now?"  \u2713":""));actions.add(()->{SharedQueue.setPlayer(this,a);after.run();});}
        menuSheet("Play the queue in",labels,actions);}
    /** The queue needs to see what YouTube Music is playing: the same notification access as Song playing. */
    private Dialog queueAccessShown;
    /** What the queue still needs to play songs by itself: seeing what's playing, then switching songs. */
    private boolean queueReady(){return NowPlaying.allowed(this)&&Settings.canDrawOverlays(this);}
    private void askQueueAccess(){if(NowPlaying.allowed(this)){if(!Settings.canDrawOverlays(this))askQueueSwitch();return;}queueAccessShown=new AlertDialog.Builder(this).setTitle("Let the queue see what's playing")
        .setMessage("To start each song when the one before it ends, Message Center needs to see what "+SharedQueue.playerName(this)+" is playing. Android only allows that with notification access: turn it on for \"Message Center: song playing\". It's only used to see what's playing.")
        .setPositiveButton("Turn on",(x,y)->{Intent open=new Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,NowPlaying.access(this).flattenToString());
            try{startActivity(open);}catch(Exception e){try{startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));}catch(Exception ignored){toast("Open Android's settings → Notifications → Device & app notifications.");}}})
        .setNegativeButton("Not now",null).show();}
    /** Android only lets an app open another app from the background with "Display over other apps". */
    private void askQueueSwitch(){queueAccessShown=new AlertDialog.Builder(this).setTitle("Let the queue switch songs")
        .setMessage("When a song ends, Message Center opens the next one in "+SharedQueue.playerName(this)+". Android only lets it do that while you're in another app (or the screen's off) with \"Display over other apps\": turn it on for Message Center. Nothing is drawn over your screen for this.")
        .setPositiveButton("Turn on",(x,y)->{try{startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+getPackageName())));}catch(Exception e){toast("Open Android's settings → Apps → Message Center → Display over other apps.");}})
        .setNegativeButton("Not now",null).show();}
    /**
     * Google only lets messages be edited in its own Messages app, so: the words are copied, and
     * Google Messages opens on the chat (a group, in the app), to hold the message there and tap Edit.
     */
    private void editInGoogleMessages(JSONObject c,String words){getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Message",words));
        JSONObject other=PairedProtocol.other(c);Intent open=other!=null?new Intent(Intent.ACTION_SENDTO,Uri.parse("smsto:"+PairedProtocol.number(other))).setPackage(MessageListener.GOOGLE_MESSAGES)
            :getPackageManager().getLaunchIntentForPackage(MessageListener.GOOGLE_MESSAGES);
        try{startActivity(open);toast("Copied. In Google Messages, hold your message and tap Edit (the pencil). The change shows here too.");}
        catch(Exception e){toast("Google Messages couldn't be opened.");}}
    // Translations made on this phone, saved (SavedTranslations) and loaded a chat at a time: [text, from label, target, words].
    private final Map<String,String[]> translations=new java.util.LinkedHashMap<String,String[]>(256,.75f,true){protected boolean removeEldestEntry(Map.Entry<String,String[]> e){return size()>2000;}};
    /** Which chat's saved translations are loaded (with the reading language and translator they were loaded for). */
    private String savedTranslationsFor="";
    private void loadSavedTranslations(String id){String key=id+"|"+chatSettings.readLanguage()+"|"+Translation.engineKey(this);if(key.equals(savedTranslationsFor))return;savedTranslationsFor=key;
        String read=chatSettings.readLanguage(),engine=Translation.engineKey(this);
        // (Whether a message has been edited since is checked as it's drawn: its words must match.)
        for(Map.Entry<String,SavedTranslations.Saved> e:SavedTranslations.forChat(this,id).entrySet()){String mid=e.getKey();if(translations.containsKey(mid))continue;SavedTranslations.Saved s=e.getValue();
            if(!SavedTranslations.applies(s,s.words,read,engine))continue;
            translations.put(mid,new String[]{s.text,s.fromLabel,s.target,s.words});if(s.original)showingOriginal.add(mid);else showingOriginal.remove(mid);}}
    /** A translation is ready: shown now, and saved for next time (off the main thread). */
    private void keepTranslation(String chat,String mid,String target,boolean automatic,String words,String text,String fromLabel){
        translations.put(mid,new String[]{text,fromLabel,target,words});showingOriginal.remove(mid);String engine=Translation.engineKey(this);Context app=getApplicationContext();
        decoder.execute(()->SavedTranslations.save(app,chat,mid,target,engine,automatic,words,text,fromLabel));}
    /** Translation or original: switched now, and remembered for that message. */
    private void toggleOriginal(String mid){boolean original=!showingOriginal.remove(mid);if(original)showingOriginal.add(mid);Context app=getApplicationContext();
        decoder.execute(()->SavedTranslations.showingOriginal(app,mid,original));renderMessages(false);}
    private final java.util.Set<String> showingOriginal=new java.util.HashSet<>();
    /** Sent messages showing what you wrote rather than the translation that went. */
    private final java.util.Set<String> showingWritten=new java.util.HashSet<>();
    /** A language pack that's waiting for Wi-Fi, for the status line's "tap to download now". */
    private Translation.NeedsData waitingForData;
    private final java.util.Set<String> autoTranslationAttempts=new java.util.LinkedHashSet<>();
    /** Automatic translations that failed once and were tried again (so a second failure waits for a tap). */
    private final java.util.Set<String> autoTranslationRetried=new java.util.LinkedHashSet<>();
    private final java.util.concurrent.atomic.AtomicInteger translationEpoch=new java.util.concurrent.atomic.AtomicInteger();
    private TextView translationStatus,outgoingTranslateStatus;
    private final java.util.concurrent.atomic.AtomicInteger outgoingTranslationRequest=new java.util.concurrent.atomic.AtomicInteger();
    private boolean translatingOutgoing;
    private long translationScrollAt;
    private final Runnable translationRedraw=new Runnable(){public void run(){
        if(!screen.equals("chat")||isDestroyed())return;
        if(android.os.SystemClock.uptimeMillis()-translationScrollAt<400){ui.postDelayed(this,400);return;}
        renderMessages(false);}};
    private final Runnable autoVisibleTranslations=this::translateVisibleMessages;
    private void queueAutoTranslation(){ui.removeCallbacks(autoVisibleTranslations);if(screen.equals("chat"))ui.postDelayed(autoVisibleTranslations,450);}
    private String translationWords(JSONObject m){String words=PairedProtocol.text(m),fallback=ChatText.replyFallbackBody(words);return fallback==null?words:fallback;}
    private String translationTarget(){String read=chatSettings.readLanguage();return read.isEmpty()?Translation.defaultLanguage(this):read;}
    void languagePicker(String title,String selected,boolean off,boolean auto,java.util.function.Consumer<String> chosen){
        List<String> labels=new ArrayList<>();List<Runnable> actions=new ArrayList<>();
        if(off){labels.add((selected.isEmpty()?"✓ ":"")+"Off");actions.add(()->chosen.accept(""));}
        if(auto){labels.add((selected.isEmpty()?"✓ ":"")+"Detect automatically");actions.add(()->chosen.accept(""));}
        for(String code:Translation.languages(this)){labels.add((code.equals(selected)?"✓ ":"")+Translation.label(code));actions.add(()->chosen.accept(code));}
        menuSheet(title,labels,actions);}
    private TextView detailTranslationSummary;
    private String translationSummary(String id){String send=chatSettings.sendLanguage(id);return send.isEmpty()?"As written":"Send in "+Translation.label(send);}
    /** A title and short description instead of a long settings sentence with values mixed in. */
    private TextView preferenceRow(LinearLayout group,int icon,int color,String title,String summary,Runnable action){
        LinearLayout r=row();r.setPadding(dp(14),dp(12),dp(14),dp(12));r.setMinimumHeight(dp(64));r.addView(menuChip(icon,color),new LinearLayout.LayoutParams(dp(32),dp(32)));
        LinearLayout labels=vertical();labels.setPadding(dp(14),0,dp(10),0);labels.addView(text(title,16,ink,false));TextView value=text(summary,13,muted,false);value.setMaxLines(2);value.setEllipsize(TextUtils.TruncateAt.END);labels.addView(value);
        r.addView(labels,new LinearLayout.LayoutParams(0,-2,1));r.addView(text("›",22,muted,false));pressable(r);r.setContentDescription(title+": "+summary);r.setOnClickListener(v->action.run());addSettingRow(group,r);return value;}
    private void refreshTranslationSummary(String id){if(detailTranslationSummary!=null&&chatId.equals(id)){String summary=translationSummary(id);detailTranslationSummary.setText(summary);((View)((View)detailTranslationSummary.getParent()).getParent()).setContentDescription("Sending language: "+summary);}}
    private String activeReadLanguage;
    /** Clear translations from every chat when the app-wide reading preference changes. */
    private void refreshReadingLanguage(){String read=chatSettings.readLanguage()+"|"+Translation.engineKey(this);if(read.equals(activeReadLanguage))return;activeReadLanguage=read;
        translationEpoch.incrementAndGet();autoTranslationAttempts.clear();translations.clear();showingOriginal.clear();savedTranslationsFor="";
        if(translationStatus!=null)translationStatus.setVisibility(View.GONE);}
    void setReadingLanguage(String code){chatSettings.setReadLanguage(code);refreshReadingLanguage();
        if(screen.equals("chat"))renderMessages(false);queueAutoTranslation();}
    private void setWritingLanguage(String id,String code){if(chatId.equals(id))cancelOutgoingTranslation();chatSettings.setWriteLanguage(id,code);}
    private void setSendingLanguage(String id,String code){if(chatId.equals(id))cancelOutgoingTranslation();chatSettings.setSendLanguage(id,code);refreshTranslationSummary(id);}
    private Dialog translationSheet(View content){int available=Math.min(getWindowManager().getCurrentWindowMetrics().getBounds().height(),root.getHeight()>0?root.getHeight():Integer.MAX_VALUE);final int maxHeight=Math.max(dp(180),Math.round(available*.72f));
        ScrollView review=new ScrollView(this){@Override protected void onMeasure(int w,int h){super.onMeasure(w,View.MeasureSpec.makeMeasureSpec(Math.min(View.MeasureSpec.getSize(h),maxHeight),View.MeasureSpec.AT_MOST));}};
        review.addView(content);return sheet(review,WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);}
    private Dialog translationSettings(String id){LinearLayout box=vertical();Dialog[] d={null};String send=chatSettings.sendLanguage(id),writing=chatSettings.writeLanguage(id),phone=Translation.defaultLanguage(this);
        box.addView(text("Sending language",20,ink,true));gap(box,6);box.addView(text("For messages I send in this chat",13,muted,false));gap(box,18);
        LinearLayout outgoing=menuGroup(box);
        preferenceRow(outgoing,R.drawable.ic_keyboard,0xff3b82f6,"I write in",writing.equals("auto")?"Detect automatically":Translation.label(writing.isEmpty()?phone:writing),()->{List<String> labels=new ArrayList<>();List<Runnable> actions=new ArrayList<>();
            labels.add((writing.isEmpty()?"✓ ":"")+"Phone language ("+Translation.label(phone)+")");actions.add(()->{setWritingLanguage(id,"");d[0].dismiss();translationSettings(id);});
            labels.add((writing.equals("auto")?"✓ ":"")+"Detect automatically");actions.add(()->{setWritingLanguage(id,"auto");d[0].dismiss();translationSettings(id);});
            for(String code:Translation.languages(this)){labels.add((writing.equals(code)?"✓ ":"")+Translation.label(code));actions.add(()->{setWritingLanguage(id,code);d[0].dismiss();translationSettings(id);});}menuSheet("Language I write in",labels,actions);});
        preferenceRow(outgoing,R.drawable.ic_send,0xff8b5cf6,"Send in",send.isEmpty()?"As written":Translation.label(send),()->sendingLanguagePicker("Default sending language",send,code->{setSendingLanguage(id,code);d[0].dismiss();translationSettings(id);}));
        if(!send.isEmpty())menuSwitch(outgoing,R.drawable.ic_eye,0xff10b981,"Check before sending",chatSettings.checkTranslation(id),on->{chatSettings.setCheckTranslation(id,on);d[0].dismiss();translationSettings(id);});
        TextView outgoingHelp=text(send.isEmpty()?"Send exactly what I type. Choose a language above to translate my messages.":(writing.equals("auto")?"Detect the language I type": "Write in "+Translation.label(writing.isEmpty()?phone:writing))+"; Send "+(chatSettings.checkTranslation(id)?"shows you the "+Translation.label(send)+" translation first, to send, edit, or send what you wrote instead.":"translates to "+Translation.label(send)+" and sends it straight away. (Turn on Check before sending to see the translation first.)")+" Anything you type in "+Translation.label(send)+" already goes as written. Sent messages keep what you wrote: tap Show what you wrote under one.",13,muted,false);outgoingHelp.setPadding(dp(8),dp(7),dp(8),0);box.addView(outgoingHelp);gap(box,18);
        box.addView(text("Tap Send as usual. To change the sending language, return to this chat’s Details. Incoming translation is in app Settings → Translation.",12,muted,false));d[0]=translationSheet(box);return d[0];}
    TextView qualityStatusView;
    final Runnable qualitySettingsTick=new Runnable(){public void run(){if(!resumed||!screen.equals("settings")||qualityStatusView==null)return;qualityStatusView.setText(QualityTranslation.status(PairedActivity.this));if(QualityTranslation.pending(PairedActivity.this))ui.postDelayed(this,1500);}};
    void qualitySettings(){LinearLayout box=vertical();Dialog[] d={null};box.addView(text("Translation quality",20,ink,true));gap(box,10);
        box.addView(text("The stronger translator handles conversational wording and idioms with a larger, higher-precision model. It runs on this phone and takes a few seconds per message. Translation can still make mistakes.",14,muted,false));gap(box,12);
        box.addView(text(QualityTranslation.status(this),14,ink,true));gap(box,12);
        if(QualityTranslation.ready(this))sheetAction(box,"Use stronger translation",()->{QualityTranslation.use(this,true);d[0].dismiss();if(screen.equals("settings"))settings();});
        else if(QualityTranslation.pending(this))sheetAction(box,"Cancel model download",()->{QualityTranslation.remove(this);d[0].dismiss();if(screen.equals("settings"))settings();});
        else sheetAction(box,"Download stronger translator · 4.1 GB",()->{d[0].dismiss();new AlertDialog.Builder(this).setTitle("Download stronger translation?")
            .setMessage("This downloads a 4.1 GB model over Wi-Fi. Keep at least 4.7 GB of free storage. It uses more memory while translating and unloads when idle. The compact translator stays available.\n\nThe model is provided under Google's Gemma terms, available from Model terms on the previous screen.")
            .setPositiveButton("Download on Wi-Fi",(v,w)->{try{QualityTranslation.start(this);toast("Download started. Android shows its progress; stronger translation turns on after verification.");}catch(Exception e){error(e.getMessage()==null?"The model download could not start.":e.getMessage());}if(screen.equals("settings"))settings();}).setNegativeButton("Cancel",null).show();});
        sheetAction(box,"Use compact translation",()->{QualityTranslation.use(this,false);d[0].dismiss();if(screen.equals("settings"))settings();});
        sheetAction(box,"Model terms",()->{try{String terms;try(java.io.InputStream in=getAssets().open("translategemma-terms.txt")){terms=new String(in.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);}try(java.io.InputStream in=getAssets().open("translategemma-notice.txt")){terms=new String(in.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8)+"\n\n"+terms;}try(java.io.InputStream in=getAssets().open("quality-runtime-license.txt")){terms+="\n\nInference runtime license\n\n"+new String(in.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);}TextView body=text(terms,13,ink,false);body.setTextIsSelectable(true);ScrollView sc=new ScrollView(this);sc.addView(body);sheet(sc);}catch(Exception e){error("Model terms could not be opened.");}});
        if(!QualityTranslation.pending(this)&&QualityTranslation.stored(this))sheetAction(box,"Remove downloaded model",()->{QualityTranslation.remove(this);d[0].dismiss();if(screen.equals("settings"))settings();});
        d[0]=translationSheet(box);}
    private void sendingLanguagePicker(String title,String selected,java.util.function.Consumer<String> chosen){List<String> labels=new ArrayList<>();List<Runnable> actions=new ArrayList<>();
        labels.add((selected.isEmpty()?"✓ ":"")+"Send as written");actions.add(()->chosen.accept(""));
        for(String code:Translation.languages(this)){labels.add((code.equals(selected)?"✓ ":"")+Translation.label(code));actions.add(()->chosen.accept(code));}
        menuSheet(title,labels,actions);}
    private String translationFiles(){StringBuilder key=new StringBuilder();for(Outgoing o:outgoing)if(!o.sending)key.append(o.file.getPath()).append(':').append(System.identityHashCode(o)).append(';');return key.toString();}
    // ---- Translating ahead: with the stronger translator, a draft is translated in the background once you pause typing, so Send goes at once ----
    private final java.util.concurrent.atomic.AtomicInteger aheadRequest=new java.util.concurrent.atomic.AtomicInteger();
    /** The draft as typed (for the background translation to check it's still current), and what Send is translating right now. */
    private volatile String draftNow="",sendingNow="",chatNow="";
    private final Runnable translateAhead=this::translateAhead;
    private static final long AHEAD_MS=900;
    private void draftChanged(CharSequence s){draftNow=s.toString();aheadRequest.incrementAndGet();ui.removeCallbacks(translateAhead);
        if(!chatId.isEmpty()&&!chatSettings.sendLanguage(chatId).isEmpty()&&TranslationPlan.outgoingText(draftNow)&&QualityTranslation.enabled(this))ui.postDelayed(translateAhead,AHEAD_MS);}
    private void translateAhead(){if(composer==null||!screen.equals("chat")||translatingOutgoing||sendingText)return;
        String original=composer.getText().toString(),id=chatId,target=chatSettings.sendLanguage(id),writing=chatSettings.writeLanguage(id),phone=Translation.defaultLanguage(this);
        if(target.isEmpty()||!TranslationPlan.outgoingText(original))return;int ahead=aheadRequest.get();Context app=getApplicationContext();
        Translation.worker.execute(()->{
            // Stops when the draft changes or something you're waiting on comes, unless that's Send for this same draft: then it carries on, and Send uses it.
            java.util.function.BooleanSupplier stale=()->!original.equals(sendingNow)&&!OutgoingTranslation.sending(original)&&(aheadRequest.get()!=ahead||!original.equals(draftNow)||!id.equals(chatNow)||Translation.worker.urgentWaiting());
            try{if(stale.getAsBoolean())return;String detected=Translation.writtenIn(app,original);if(TranslationPlan.alreadyIn(detected,target))return;
                Translation.translate(app,original,TranslationPlan.outgoingSource(original,"auto".equals(writing)?detected:"",phone,writing),target,true,step->{},stale);}
            catch(Exception ignored){}});}
    /** Opening a chat that translates what you send, with the stronger translator: the model loads and reads its instruction while you read and type. */
    private void warmTranslation(String id){chatNow=id;if(composer!=null)draftChanged(composer.getText());String target=chatSettings.sendLanguage(id);if(target.isEmpty()||!QualityTranslation.enabled(this))return;
        String writing=chatSettings.writeLanguage(id),from=TranslationPlan.language(writing.isEmpty()||"auto".equals(writing)?Translation.defaultLanguage(this):writing),to=TranslationPlan.language(target);
        if(from.isEmpty()||from.equals(to))return;Context app=getApplicationContext();
        Translation.worker.execute(()->QualityTranslation.prime(app,from,to,true,()->!id.equals(chatNow)||Translation.worker.urgentWaiting()));}
    private void cancelOutgoingTranslation(){sendingNow="";if(!translatingOutgoing)return;outgoingTranslationRequest.incrementAndGet();translatingOutgoing=false;
        if(outgoingTranslateStatus!=null)outgoingTranslateStatus.setVisibility(View.GONE);updateComposeButton();}
    private void finishOutgoingTranslation(int request){if(outgoingTranslationRequest.get()!=request)return;translatingOutgoing=false;sendingNow="";
        if(outgoingTranslateStatus!=null)outgoingTranslateStatus.setVisibility(View.GONE);updateComposeButton();}
    /** Send uses this chat's saved language without changing the typed draft or asking for a second tap. */
    private void translateOutgoing(boolean scheduling){if(composer==null||translatingOutgoing||sendingText)return;
        String original=composer.getText().toString(),id=chatId,reply=replyId,files=translationFiles(),target=chatSettings.sendLanguage(id),writing=chatSettings.writeLanguage(id),phone=Translation.defaultLanguage(this);
        if(target.isEmpty()||!TranslationPlan.outgoingText(original)){if(scheduling)scheduleBody(original.trim());else sendBody(original);return;}
        // The stronger translator takes a moment: the message goes up at once and is sent when it's translated (unless it's to be checked, scheduled, or has attachments).
        if(!scheduling&&!chatSettings.checkTranslation(id)&&files.isEmpty()&&QualityTranslation.enabled(this)){sendTranslating(original);return;}
        int request=outgoingTranslationRequest.incrementAndGet();translatingOutgoing=true;sendingNow=original;updateComposeButton();
        if(outgoingTranslateStatus!=null){outgoingTranslateStatus.setText("Translating to "+Translation.label(target)+"…");outgoingTranslateStatus.setVisibility(View.VISIBLE);}
        Translation.worker.urgent(()->{try{
            // Typed in the language it would be sent in: nothing to translate, so it goes as written.
            String detected=Translation.writtenIn(getApplicationContext(),original);
            if(TranslationPlan.alreadyIn(detected,target)){ui.post(()->{if(outgoingTranslationRequest.get()!=request||isDestroyed())return;finishOutgoingTranslation(request);
                if(!screen.equals("chat")||composer==null||!TranslationPlan.current(chatId,composer.getText().toString(),replyId,translationFiles(),id,original,reply,files)||!target.equals(chatSettings.sendLanguage(id))){
                    toast("Your message changed. Tap Send again when ready.");return;}
                sendWritten(original,scheduling);});return;}
            String source=TranslationPlan.outgoingSource(original,"auto".equals(writing)?detected:"",phone,writing);
            Translation.Result answer=Translation.translate(getApplicationContext(),original,source,target,true,
                step->ui.post(()->{if(outgoingTranslationRequest.get()==request&&translatingOutgoing&&outgoingTranslateStatus!=null)outgoingTranslateStatus.setText(step);}),
                ()->outgoingTranslationRequest.get()!=request);
            ui.post(()->{if(outgoingTranslationRequest.get()!=request||isDestroyed())return;finishOutgoingTranslation(request);
                if(!screen.equals("chat")||composer==null||!TranslationPlan.current(chatId,composer.getText().toString(),replyId,translationFiles(),id,original,reply,files)||!target.equals(chatSettings.sendLanguage(id))||!writing.equals(chatSettings.writeLanguage(id))){
                    toast("Your message changed. Tap Send again when ready.");return;}
                if(chatSettings.checkTranslation(id)&&!answer.same&&!TranslationPlan.unchanged(original,answer.text)){reviewTranslation(id,original,reply,files,answer,scheduling);return;}
                sendTranslated(id,original,answer,scheduling);
            });
        }catch(java.util.concurrent.CancellationException ignored){ui.post(()->finishOutgoingTranslation(request));}
        catch(Translation.NeedsData e){ui.post(()->{if(outgoingTranslationRequest.get()!=request||isDestroyed())return;finishOutgoingTranslation(request);
            askMobileData(e,"Your message hasn't been sent; your draft is still here.",()->translateOutgoing(scheduling));});}
        catch(Exception e){ui.post(()->{if(outgoingTranslationRequest.get()!=request||isDestroyed())return;finishOutgoingTranslation(request);
            error("Your message wasn't sent. "+(e.getMessage()==null?"Translation couldn't finish.":e.getMessage())+"\n\nYour draft is still here. Tap Send to try again, or choose As written in this chat's Details.");});}});
    }
    /**
     * Send in a chat that translates (stronger translator): the bubble goes up at once with what you
     * wrote ("Translating to Spanish… • Tap to undo"), and it's sent when its translation is ready,
     * even if you leave the chat (OutgoingTranslation).
     */
    private void sendTranslating(String original){String id=chatId,reply=replyId,target=chatSettings.sendLanguage(id);JSONObject c=store.chat(id);
        if(c==null){error("Refresh this conversation before sending.");return;}
        repliedSinceInbox=true;unreadSince=-1;if(sendButton!=null)sendButton.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM);
        String fx=effectsOn()?Effects.phrase(original):"";if(Effects.fullScreen(fx))ui.postDelayed(()->{if(screen.equals("chat")&&chatId.equals(id))playEffect(fx,null,original.trim());},280);
        JSONObject o=outbox.addTranslating(id,original,reply,target,Translation.label(target),chatSettings.writeLanguage(id),Translation.defaultLanguage(this),undoSendOn()?undoSendMs():0);
        drafts.remove(id);composer.setText("");cancelReply();renderMessages(true);
        String oid=o.optString("id");OutgoingTranslation.start(this,oid,()->afterTranslating(oid));}
    /** A translation finished: what's left of its undo window, then it goes; the chat redraws with the translation. */
    private void afterTranslating(String oid){if(isDestroyed())return;JSONObject o=outbox.get(oid);
        if(o!=null&&Outbox.HOLD.equals(o.optString("state")))ui.postDelayed(()->releaseHeld(oid),Math.max(0,o.optLong("due")-System.currentTimeMillis()));
        if(screen.equals("chat"))renderMessages(false);}
    /** Takes back a message that's still translating: it isn't sent, and what you wrote goes back in the message box. */
    private void undoTranslating(JSONObject o){String id=o.optString("id");JSONObject now=outbox.get(id);
        if(now==null||!(Outbox.TRANSLATING.equals(now.optString("state"))||Outbox.NOT_TRANSLATED.equals(now.optString("state")))){toast("Already sent");return;}
        outbox.remove(id);String wrote=now.optString("wrote",now.optString("text"));
        if(screen.equals("chat")&&chatId.equals(now.optString("chat"))&&composer!=null){String typed=composer.getText().toString();composer.setText(typed.isEmpty()?wrote:wrote+" "+typed);composer.setSelection(composer.getText().length());
            JSONObject target=now.optString("reply").isEmpty()?null:store.message(now.optString("reply"));if(target!=null)startReply(target);}
        renderMessages(false);}
    /** It couldn't be translated: translate again, send what you wrote, edit it, or delete it. */
    private void notTranslatedOptions(JSONObject o){String id=o.optString("id"),wrote=o.optString("wrote",o.optString("text"));List<String> labels=new ArrayList<>();List<Runnable> actions=new ArrayList<>();
        labels.add("Translate again");actions.add(()->{outbox.translating(id,Outbox.TRANSLATING,"");renderMessages(false);OutgoingTranslation.start(this,id,()->afterTranslating(id));});
        labels.add("Send as written");actions.add(()->{outbox.translating(id,Outbox.TRANSLATING,"");if(outbox.translated(id,wrote))PairedService.outboxChanged();afterTranslating(id);});
        labels.add("Edit");actions.add(()->undoTranslating(o));
        labels.add("Delete");actions.add(()->{outbox.remove(id);renderMessages(false);});
        String why=o.optString("error");menuSheet(why.isEmpty()?"Not translated":why,labels,actions);}
    /** Sends the translation, keeping what you wrote (on this phone) so the chat can show it. */
    private void sendTranslated(String id,String original,Translation.Result answer,boolean scheduling){
        if(answer.same||TranslationPlan.unchanged(original,answer.text)){sendWritten(original,scheduling);return;}
        SentOriginals.remember(this,id,answer.text,original,answer.from,answer.to);
        if(scheduling)scheduleBody(answer.text.trim());else sendBody(answer.text);}
    private void sendWritten(String original,boolean scheduling){if(scheduling)scheduleBody(original.trim());else sendBody(original);}
    /**
     * "Check before sending": the translation, with what you wrote under it. Send sends it; Edit keeps
     * your draft to change; Send as written sends what you typed, untranslated.
     */
    private void reviewTranslation(String id,String original,String reply,String files,Translation.Result answer,boolean scheduling){
        LinearLayout box=vertical();Dialog[] d={null};box.addView(text("Check the translation",20,ink,true));gap(box,4);
        box.addView(text("Sending in "+Translation.label(answer.to),13,muted,false));gap(box,12);
        TextView said=text(answer.text,17,ink,false);said.setTextIsSelectable(true);said.setPadding(dp(14),dp(10),dp(14),dp(10));said.setBackground(shape(surface,16));box.addView(said,new LinearLayout.LayoutParams(-1,-2));gap(box,12);
        box.addView(text("What you wrote",12,muted,true));gap(box,2);TextView wrote=text(original,14,muted,false);wrote.setTextIsSelectable(true);box.addView(wrote);gap(box,16);
        java.util.function.BooleanSupplier current=()->screen.equals("chat")&&composer!=null&&TranslationPlan.current(chatId,composer.getText().toString(),replyId,translationFiles(),id,original,reply,files);
        LinearLayout buttons=row();buttons.setGravity(Gravity.END);
        TextView edit=button("Edit",false,()->d[0].dismiss());
        TextView send=button("Send",true,()->{d[0].dismiss();if(!current.getAsBoolean()){toast("Your message changed. Tap Send again when ready.");return;}sendTranslated(id,original,answer,scheduling);});
        LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(-2,-2);bp.leftMargin=dp(10);buttons.addView(edit);buttons.addView(send,bp);box.addView(buttons,new LinearLayout.LayoutParams(-1,-2));
        sheetAction(box,"Send as written, without translating",()->{d[0].dismiss();if(!current.getAsBoolean()){toast("Your message changed. Tap Send again when ready.");return;}sendWritten(original,scheduling);});
        d[0]=translationSheet(box);}
    /** A language pack would use mobile data: download it now (or always), or wait for Wi-Fi. */
    private void askMobileData(Translation.NeedsData e,String meanwhile,Runnable retry){
        new AlertDialog.Builder(this).setTitle("Use mobile data?").setMessage(e.getMessage()+" Download it now, or wait until you're on Wi-Fi.\n\n"+meanwhile)
            .setPositiveButton("Download now",(v,w)->{Translation.allowOnce(e.pairs);retry.run();})
            .setNeutralButton("Always",(v,w)->{Translation.setMobileData(this,true);retry.run();})
            .setNegativeButton("Wait for Wi-Fi",null).show();}
    /** Any message, including one you sent: choose the target and optionally override detection. */
    private void translate(JSONObject m,String words){String mid=m.optString("messageID");
        if(translations.containsKey(mid)){toggleOriginal(mid);return;}
        translationChoices(m,words,"",translationTarget());}
    private void translationChoices(JSONObject message,String words,String source,String target){LinearLayout content=vertical();Dialog[] d={null};
        content.addView(text("Translate message",20,ink,true));gap(content,8);
        sheetAction(content,"Original language: "+(source.isEmpty()?"Automatic":Translation.label(source)),()->{d[0].dismiss();languagePicker("Message language",source,false,true,code->translationChoices(message,words,code,target));});
        sheetAction(content,"Translate into: "+Translation.label(target),()->{d[0].dismiss();languagePicker("Translate to",target,false,false,code->translationChoices(message,words,source,code));});
        TextView why=text("Shown here in the chat. Language packs download once; translation then works offline.",13,muted,false);content.addView(why);
        sheetAction(content,"Translate to "+Translation.label(target),()->{d[0].dismiss();translateMessage(message,words,source,target);});d[0]=translationSheet(content);}
    private void translateMessage(JSONObject message,String words,String source,String target){String id=chatId,mid=message.optString("messageID");int epoch=translationEpoch.get();
        java.util.concurrent.atomic.AtomicBoolean cancelled=new java.util.concurrent.atomic.AtomicBoolean();LinearLayout content=vertical();content.addView(text("Translating to "+Translation.label(target),20,ink,true));
        TextView status=text("Detecting language on your phone…",14,muted,false);content.addView(status);Dialog progress=sheet(content);progress.setOnDismissListener(d->cancelled.set(true));
        Translation.worker.urgent(()->{try{Translation.Result answer=Translation.translate(getApplicationContext(),words,source,target,
            step->ui.post(()->{if(!cancelled.get())status.setText(step);}),()->cancelled.get()||translationEpoch.get()!=epoch);
            ui.post(()->{if(cancelled.get()||translationEpoch.get()!=epoch||isDestroyed())return;
                progress.dismiss();if(mid.isEmpty()){selectText(answer.text);return;}
                if(!answer.same)keepTranslation(id,mid,target,false,words,answer.text,Translation.label(answer.from));renderMessages(false);
                if(answer.same)toast("Already in "+Translation.label(target));});
        }catch(java.util.concurrent.CancellationException ignored){}
        catch(Translation.NeedsData e){ui.post(()->{if(cancelled.get())return;progress.dismiss();askMobileData(e,"The message stays as it is meanwhile.",()->translateMessage(message,words,source,target));});}
        catch(Exception e){ui.post(()->{if(cancelled.get())return;progress.dismiss();error(e.getMessage()==null?"Couldn't translate. Your original is unchanged.":e.getMessage());});}});}
    /** Scan only bubbles actually on screen, after scrolling settles. Never sweep/download the archive. */
    private void translateVisibleMessages(){if(!resumed||!screen.equals("chat")||scroll==null||isDestroyed())return;String target=chatSettings.readLanguage();if(target.isEmpty())return;
        String id=chatId;JSONObject chat=store.chat(id);int epoch=translationEpoch.get();int[] viewport=new int[2];scroll.getLocationOnScreen(viewport);
        int submitted=0;for(Map.Entry<String,View> entry:new ArrayList<>(messageViews.entrySet())){
            View view=entry.getValue();int[] pos=new int[2];view.getLocationOnScreen(pos);if(pos[1]+view.getHeight()<viewport[1]||pos[1]>viewport[1]+scroll.getHeight())continue;
            JSONObject message=store.message(entry.getKey());if(message==null)continue;String words=translationWords(message),mid=entry.getKey();
            if(!TranslationPlan.automatic(words,PairedProtocol.outgoing(message,chat),PairedProtocol.notice(message)))continue;
            String[] existing=translations.get(mid);if(existing!=null&&existing[2].equals(target)&&existing[3].equals(words))continue;
            // Translated in the background when it arrived (or by the car): shown, not translated again.
            SavedTranslations.Saved ahead=SavedTranslations.one(this,mid);
            if(ahead!=null&&!ahead.original&&SavedTranslations.applies(ahead,words,target,Translation.engineKey(this))){translations.put(mid,new String[]{ahead.text,ahead.fromLabel,ahead.target,ahead.words});ui.removeCallbacks(translationRedraw);ui.postDelayed(translationRedraw,400);continue;}
            String key=id+":"+mid+":"+target+":"+words;if(autoTranslationAttempts.contains(key))continue;
            if(submitted++>=(QualityTranslation.enabled(this)?1:12))break;autoTranslationAttempts.add(key);if(autoTranslationAttempts.size()>256)autoTranslationAttempts.remove(autoTranslationAttempts.iterator().next());
            // With the stronger translator one message goes at a time, so one that turns out not to need it hands its turn on.
            Runnable next=()->{if(resumed&&translationEpoch.get()==epoch&&screen.equals("chat"))queueAutoTranslation();};
            Translation.worker.execute(()->{try{
                String from=Translation.readFrom(getApplicationContext(),words,chatSettings.sendLanguage(id),target);if(from.isEmpty()||from.equals(target)){ui.post(next);return;}
                Translation.Result answer=Translation.translate(getApplicationContext(),words,from,target,step->ui.post(()->{if(resumed&&translationEpoch.get()==epoch&&chatSettings.readLanguage().equals(target)&&translationStatus!=null){translationStatus.setText(step);translationStatus.setVisibility(View.VISIBLE);}}),
                    ()->!resumed||translationEpoch.get()!=epoch||!chatSettings.readLanguage().equals(target)||Translation.worker.urgentWaiting());
                ui.post(()->{if(translationEpoch.get()!=epoch||!chatId.equals(id)||!chatSettings.readLanguage().equals(target)||isDestroyed())return;
                    if(translationStatus!=null)translationStatus.setVisibility(View.GONE);if(TranslationPlan.unchanged(words,answer.text)){next.run();return;} // nothing new to show
                    keepTranslation(id,mid,target,true,words,answer.text,Translation.label(answer.from));waitingForData=null;if(translationStatus!=null)translationStatus.setVisibility(View.GONE);
                    ui.removeCallbacks(translationRedraw);ui.postDelayed(translationRedraw,400);});
            }catch(java.util.concurrent.CancellationException ignored){
                // Stepped aside for something you're waiting on: tried again once that's done.
                ui.post(()->{autoTranslationAttempts.remove(key);if(resumed&&translationEpoch.get()==epoch)ui.postDelayed(autoVisibleTranslations,1500);});}
            catch(Translation.NeedsData e){ui.post(()->{autoTranslationAttempts.remove(key);waitingForData=e;
                if(resumed&&translationEpoch.get()==epoch&&chatSettings.readLanguage().equals(target)&&translationStatus!=null){translationStatus.setText("Waiting for Wi-Fi to download the "+Translation.label(e.pairs.split("-")[0])+" language pack · tap to download now");translationStatus.setVisibility(View.VISIBLE);}});}
            catch(Exception e){ui.post(()->{
                // A failure is often passing (the translator still loading, the phone short of memory): tried once more by itself first.
                if(autoTranslationRetried.add(key)){if(autoTranslationRetried.size()>256)autoTranslationRetried.remove(autoTranslationRetried.iterator().next());autoTranslationAttempts.remove(key);if(resumed&&translationEpoch.get()==epoch)ui.postDelayed(autoVisibleTranslations,3000);return;}
                if(resumed&&translationEpoch.get()==epoch&&chatSettings.readLanguage().equals(target)&&translationStatus!=null){translationStatus.setText(QualityTranslation.enabled(this)?"Translation paused · tap to retry. "+(e.getMessage()==null?"":e.getMessage()):"Translation paused · tap to retry language pack download");translationStatus.setVisibility(View.VISIBLE);}});}});
        }}
    /** "Hannah turns 30 today · Say happy birthday": from their contact, in a one-to-one chat; ✕ hides it until next year. */
    private void renderBirthday(){if(birthdayBar==null)return;birthdayBar.removeAllViews();birthdayBar.setVisibility(View.GONE);
        JSONObject c=store.chat(chatId);Birthdays.Birthday b=Birthdays.forChat(this,c);if(b==null)return;
        java.time.LocalDate today=java.time.LocalDate.now();int days=Birthdays.daysUntil(b,today);String id=chatId,hidden="bday_hidden:"+id+":"+today.plusDays(days).getYear();
        android.content.SharedPreferences prefs=getSharedPreferences("paired",MODE_PRIVATE);if(prefs.getBoolean(hidden,false))return;
        String label=Birthdays.label(PairedProtocol.firstName(PairedProtocol.other(c)),b,today);if(label==null)return;
        LinearLayout r=row();r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(dp(12),dp(6),0,dp(6));r.setBackground(shape(surface,16));
        TextView cake=text("\uD83C\uDF82",18,ink,false);r.addView(cake);TextView t=text(label,15,ink,days==0);t.setPadding(dp(10),0,dp(4),0);r.addView(t,new LinearLayout.LayoutParams(0,-2,1));
        if(days==0){TextView say=text("Say happy birthday",14,chatSettings.theme(id).accent(dark),true);say.setPadding(dp(8),dp(8),dp(8),dp(8));pressable(say);
            say.setOnClickListener(v->{if(composer==null)return;composer.setText("Happy birthday! \uD83C\uDF89");composer.setSelection(composer.length());composer.requestFocus();});r.addView(say);}
        r.addView(icon(R.drawable.ic_close,muted,"Hide birthday note",()->{prefs.edit().putBoolean(hidden,true).apply();renderBirthday();}));
        r.setContentDescription(label);LinearLayout.LayoutParams rl=new LinearLayout.LayoutParams(-1,-2);rl.setMargins(dp(10),dp(4),dp(10),dp(4));birthdayBar.addView(r,rl);birthdayBar.setVisibility(View.VISIBLE);}
    /** A pinned message in a line: its words, or what it is when it's only a photo or file. */
    private String pinText(JSONObject m){String body=displayBody(m).trim();if(!body.isEmpty())return body;
        for(JSONObject media:PairedProtocol.media(m)){String kind=PairedProtocol.mediaKind(media);return kind.equals("image")?"Photo":kind.equals("video")?"Video":kind.equals("audio")?"Voice message":"File";}
        return "Message";}
    /**
     * The pinned message under the header: tap to go to it (with several, each tap moves on to the
     * next), copy it with the button, long-press to unpin. Only on this phone.
     */
    private void renderPinBar(){if(pinBar==null)return;pinBar.removeAllViews();List<JSONObject> list=pins.list(chatId);
        if(list.isEmpty()){pinBar.setVisibility(View.GONE);return;}pinBar.setVisibility(View.VISIBLE);if(pinShown>=list.size())pinShown=0;
        JSONObject p=list.get(pinShown);String mid=p.optString("id"),words=p.optString("text");
        LinearLayout r=row();r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(dp(12),dp(6),0,dp(6));r.setBackground(shape(surface,16));pressDim(r);
        ImageView mark=new ImageView(this);mark.setImageResource(R.drawable.ic_pin);mark.setImageTintList(ColorStateList.valueOf(muted));r.addView(mark,new LinearLayout.LayoutParams(dp(18),dp(18)));
        LinearLayout texts=vertical();texts.setPadding(dp(10),0,dp(4),0);
        if(list.size()>1)texts.addView(text("Pinned "+(pinShown+1)+" of "+list.size(),12,muted,false));
        TextView t=text(words,15,ink,false);t.setMaxLines(2);t.setEllipsize(TextUtils.TruncateAt.END);texts.addView(t);r.addView(texts,new LinearLayout.LayoutParams(0,-2,1));
        ImageView copy=icon(R.drawable.ic_copy,muted,"Copy pinned message",()->{getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Pinned message",words));toast("Copied");});r.addView(copy);
        r.setContentDescription("Pinned message: "+words+". Tap to go to it, long-press to unpin.");
        r.setOnClickListener(v->{if(store.message(mid)==null)toast("That message isn't on this phone anymore. Long-press to unpin it.");else jumpTo(mid);
            if(list.size()>1){pinShown=(pinShown+1)%list.size();renderPinBar();}});
        r.setOnLongClickListener(v->{List<String> labels=new ArrayList<>();List<Runnable> actions=new ArrayList<>();
            for(JSONObject q:list){String qid=q.optString("id"),qt=q.optString("text");labels.add("Unpin “"+(qt.length()>40?qt.substring(0,39)+"…":qt)+"”");actions.add(()->{pins.unpin(chatId,qid);pinShown=0;renderPinBar();});}
            if(list.size()>1){labels.add("Unpin all");actions.add(()->{pins.clear(chatId);renderPinBar();});}
            menuSheet("Pinned messages",labels,actions);return true;});
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(dp(8),dp(2),dp(8),dp(4));pinBar.addView(r,lp);}
    /** Saved anywhere on this phone: Google's contact link first, then the phone's own contacts (when allowed). */
    private boolean savedContact(JSONObject other,String number){if(PairedProtocol.known(other))return true;if(!PhoneContacts.allowed(this))return false;
        try(android.database.Cursor c=getContentResolver().query(Uri.withAppendedPath(android.provider.ContactsContract.PhoneLookup.CONTENT_FILTER_URI,Uri.encode(number)),new String[]{android.provider.ContactsContract.PhoneLookup._ID},null,null,null)){return c!=null&&c.moveToFirst();}
        catch(Exception e){return false;}}
    private List<JSONObject> allChats(){List<JSONObject> all=new ArrayList<>();for(int folder:new int[]{1,2})all.addAll(store.chats("",folder));return all;}
    /**
     * "Who's this?" for a number you haven't saved: the name Google has for them, the group chats
     * you're both in, and Save contact. Dismissed per chat; gone once they're saved.
     */
    private View whoIsThisCard(JSONObject c){JSONObject other=PairedProtocol.other(c);String id=chatId;if(other==null)return null;String number=PairedProtocol.number(other);
        android.content.SharedPreferences seen=getSharedPreferences("whois",MODE_PRIVATE);
        if(number.isEmpty()||SmartText.shortCodeSender(number)||seen.getBoolean(id,false)||savedContact(other,number))return null;
        WhoIsThis.Found f=WhoIsThis.find(number,id,allChats(),contacts==null?null:contacts.optJSONArray("all"));
        List<String> titles=new ArrayList<>();for(JSONObject g:f.groups)titles.add(PairedProtocol.title(g));
        LinearLayout card=vertical();card.setPadding(dp(14),dp(10),dp(4),dp(10));card.setBackground(shape(surface,16));
        LinearLayout top=row();top.setGravity(Gravity.CENTER_VERTICAL);TextView head=text("Not in your contacts",15,ink,true);top.addView(head,new LinearLayout.LayoutParams(0,-2,1));
        View[] holder=new View[1];
        top.addView(icon(R.drawable.ic_close,muted,"Dismiss",()->{seen.edit().putBoolean(id,true).apply();if(holder[0]!=null)holder[0].setVisibility(View.GONE);}));card.addView(top);
        if(!f.name.isEmpty())card.addView(text("Google lists them as "+f.name,14,muted,false));
        TextView groups=text(WhoIsThis.alsoIn(titles),14,f.groups.isEmpty()?muted:ink,false);card.addView(groups);
        if(!f.groups.isEmpty()){pressable(groups);groups.setOnClickListener(v->{if(f.groups.size()==1){thread(f.groups.get(0).optString("conversationID"));return;}
            List<Runnable> open=new ArrayList<>();for(JSONObject g:f.groups)open.add(()->thread(g.optString("conversationID")));menuSheet("Groups you're both in",titles,open);});}
        TextView save=text("Save contact",15,chatSettings.theme(id).accent(dark),true);save.setPadding(0,dp(8),dp(12),0);pressable(save);
        save.setOnClickListener(v->{Intent i=new Intent(android.provider.ContactsContract.Intents.Insert.ACTION).setType(android.provider.ContactsContract.RawContacts.CONTENT_TYPE)
            .putExtra(android.provider.ContactsContract.Intents.Insert.PHONE,number);if(!f.name.isEmpty())i.putExtra(android.provider.ContactsContract.Intents.Insert.NAME,f.name);
            try{startActivity(i);}catch(Exception e){toast("No contacts app is available.");}});
        card.addView(save,new LinearLayout.LayoutParams(-2,-2));
        FrameLayout wrap=new FrameLayout(this);FrameLayout.LayoutParams cl=new FrameLayout.LayoutParams(-1,-2);cl.setMargins(dp(8),dp(2),dp(8),dp(4));wrap.addView(card,cl);holder[0]=wrap;return wrap;}
    // ---- Notes: private notes about a person or group, kept on this phone ----
    private String notesKey="",notesWho="",notesQuery="";private Runnable notesBack;
    private Notes.Note editing;private String editingKey="",editingWho="",editingSnapshot="";private Runnable noteBack;
    private EditText noteField;private LinearLayout noteTags,noteFiles;private ImageView notePin;
    private final Runnable noteSaver=()->saveNote();
    private static final int PICK_NOTE_FILES=91,PICK_NOTE_PHOTOS=92;
    private final android.util.LruCache<String,Bitmap> noteThumbs=new android.util.LruCache<String,Bitmap>(8*1024*1024){@Override protected int sizeOf(String k,Bitmap v){return v.getByteCount();}};
    /** Whose notes a chat opens: the person's in a one-to-one chat, the group's in a group. */
    private String notesKeyFor(JSONObject chat){if(chat==null)return "";JSONObject other=PairedProtocol.other(chat);
        return other!=null?Notes.personKey(PairedProtocol.number(other)):Notes.groupKey(chat.optString("conversationID"));}
    private void openNotes(JSONObject chat,Runnable back){if(chat!=null)notesList(notesKeyFor(chat),PairedProtocol.title(chat),back);}
    /** "Nov 12" this year, "Nov 12, 2025" before. */
    private String noteDate(long when){return android.text.format.DateUtils.formatDateTime(this,when,android.text.format.DateUtils.FORMAT_SHOW_DATE|android.text.format.DateUtils.FORMAT_ABBREV_MONTH);}
    private TextView tagChip(String label,boolean on){TextView t=text(label,13,on?onFab:ink,false);t.setPadding(dp(12),dp(6),dp(12),dp(6));t.setBackground(shape(on?fab:surface,14));return t;}
    /**
     * Your notes about someone (or a group): pinned first, then newest. Search by words or #tag
     * (tap a tag to filter by it), tap a note to read or edit it, hold one to pin or delete it.
     */
    private void notesList(String key,String who,Runnable back){if(key==null||key.isEmpty()){toast("Notes need a phone number to go with.");return;}
        if(!key.equals(notesKey))notesQuery="";base("notes");notesKey=key;notesWho=who;notesBack=back;
        header("Notes",this::leaveNotes);
        TextView about=text(who+" · only on this phone, never sent",13,muted,false);about.setPadding(dp(16),0,dp(16),dp(10));root.addView(about);
        List<Notes.Note> all=new Notes(this).list(key);LinearLayout list=vertical();list.setPadding(0,dp(4),0,dp(96));
        LinearLayout chips=row();
        if(!all.isEmpty()){EditText search=input("Search notes or #tags");search.setSingleLine(true);search.setText(notesQuery);search.setContentDescription("Search notes");
            LinearLayout.LayoutParams sl=new LinearLayout.LayoutParams(-1,-2);sl.setMargins(dp(4),0,dp(4),dp(8));root.addView(clearable(search),sl);
            List<String> tags=Notes.tagsOf(all);
            if(!tags.isEmpty()){HorizontalScrollView hs=new HorizontalScrollView(this);hs.setHorizontalScrollBarEnabled(false);hs.addView(chips);hs.setPadding(dp(4),0,dp(4),dp(8));root.addView(hs);}
            Runnable[] draw=new Runnable[1];
            draw[0]=()->{chips.removeAllViews();for(String t:tags){boolean on=hasTagWord(notesQuery,t);TextView chip=tagChip("#"+t,on);chip.setContentDescription((on?"Stop filtering by ":"Filter by ")+t);
                    chip.setOnClickListener(v->{String next=on?withoutTagWord(notesQuery,t):(notesQuery.trim()+" #"+t.replace(' ','_')).trim();search.setText(next);search.setSelection(next.length());});
                    LinearLayout.LayoutParams cl=new LinearLayout.LayoutParams(-2,-2);cl.setMarginEnd(dp(8));chips.addView(chip,cl);}
                renderNoteCards(list,all,key,who);};
            search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int b,int c){}public void onTextChanged(CharSequence s,int a,int b,int c){}
                public void afterTextChanged(Editable e){notesQuery=e.toString();draw[0].run();}});
            draw[0].run();}
        else renderNoteCards(list,all,key,who);
        ScrollView sc=new ScrollView(this);sc.setVerticalScrollBarEnabled(false);sc.addView(list);root.addView(sc,new LinearLayout.LayoutParams(-1,0,1));
        TextView add=new TextView(this);add.setText("New note");add.setTextSize(16);add.setTextColor(onFab);add.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        add.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_add,0,0,0);add.setCompoundDrawableTintList(ColorStateList.valueOf(onFab));add.setCompoundDrawablePadding(dp(10));
        add.setGravity(Gravity.CENTER_VERTICAL);add.setPadding(dp(18),0,dp(22),0);add.setBackground(shape(fab,18));add.setElevation(dp(3));add.setContentDescription("New note");
        add.setOnClickListener(v->noteEditor(key,who,null,()->notesList(key,who,back)));
        FrameLayout.LayoutParams fl=new FrameLayout.LayoutParams(-2,dp(56),Gravity.BOTTOM|Gravity.END);fl.setMargins(0,0,dp(16),dp(16));frame.addView(add,fl);
        keyboardDown();}
    /** A screen whose first box is for searching opens with the keyboard down, not focused on the box (even coming back from typing a note). */
    void keyboardDown(){root.setFocusableInTouchMode(true);root.requestFocus();View r=root;r.post(()->hideKeyboard(r));}
    /** "#gift" typed in the search (tags with spaces are typed with _ for them). */
    private static boolean hasTagWord(String query,String tag){for(String w:query.trim().split("\\s+"))if(w.startsWith("#")&&Notes.tag(w).replace('_',' ').equalsIgnoreCase(tag))return true;return false;}
    private static String withoutTagWord(String query,String tag){StringBuilder b=new StringBuilder();for(String w:query.trim().split("\\s+")){if(w.isEmpty()||(w.startsWith("#")&&Notes.tag(w).replace('_',' ').equalsIgnoreCase(tag)))continue;b.append(w).append(' ');}return b.toString().trim();}
    private void renderNoteCards(LinearLayout list,List<Notes.Note> all,String key,String who){list.removeAllViews();
        String q=notesQuery.trim().replace('_',' ');List<Notes.Note> shown=new ArrayList<>();for(Notes.Note n:all)if(Notes.matches(n,q))shown.add(n);
        if(shown.isEmpty()){TextView empty=text(all.isEmpty()?"No notes yet. Tap New note for gift ideas, birthdays, things to follow up on.\n\nYou can also long-press a message or photo in the chat and save it as a note.":"No notes match.",15,muted,false);
            empty.setGravity(Gravity.CENTER);empty.setPadding(dp(24),dp(40),dp(24),dp(24));list.addView(empty);return;}
        for(Notes.Note n:shown){View card=noteCard(n,key,who,()->notesList(key,who,notesBack));LinearLayout.LayoutParams cl=new LinearLayout.LayoutParams(-1,-2);cl.setMargins(dp(4),0,dp(4),dp(10));list.addView(card,cl);}}
    /** A note in the list: pin, date, the start of its words, its tags, and a picture or file count. */
    private View noteCard(Notes.Note n,String key,String who,Runnable reopen){LinearLayout view=row();view.setGravity(Gravity.TOP);view.setPadding(dp(16),dp(12),dp(12),dp(12));view.setBackground(shape(pageCard(),18));pressDim(view);view.setTag("note:"+n.id);
        LinearLayout texts=vertical();LinearLayout top=row();
        if(n.pinned){ImageView pin=new ImageView(this);pin.setImageResource(R.drawable.ic_pin);pin.setImageTintList(ColorStateList.valueOf(muted));LinearLayout.LayoutParams pl=new LinearLayout.LayoutParams(dp(14),dp(14));pl.setMarginEnd(dp(6));top.addView(pin,pl);}
        top.addView(text(noteDate(n.created)+(n.attachments.isEmpty()?"":"  ·  "+n.attachments.size()+(n.attachments.size()==1?" attachment":" attachments")),12,muted,false));texts.addView(top);
        String words=n.text.trim();if(!words.isEmpty()){TextView body=text(words,16,ink,false);body.setMaxLines(4);body.setEllipsize(TextUtils.TruncateAt.END);body.setPadding(0,dp(4),0,0);texts.addView(body);}
        if(!n.tags.isEmpty()){TextView tags=text("#"+String.join("  #",n.tags),13,BLUE,false);tags.setPadding(0,dp(6),0,0);texts.addView(tags);}
        view.addView(texts,new LinearLayout.LayoutParams(0,-2,1));
        Notes.Attachment first=null;for(Notes.Attachment a:n.attachments)if(a.image()||a.video()){first=a;break;}
        if(first!=null){File f=new Notes(this).file(n,first);if(f!=null&&f.isFile()){ImageView thumb=new ImageView(this);thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);thumb.setClipToOutline(true);thumb.setBackground(shape(card,12));
            LinearLayout.LayoutParams tl=new LinearLayout.LayoutParams(dp(56),dp(56));tl.setMarginStart(dp(10));view.addView(thumb,tl);noteThumb(thumb,f,first.video(),dp(56));}}
        view.setContentDescription((n.pinned?"Pinned note, ":"Note, ")+noteDate(n.created)+": "+words+(n.tags.isEmpty()?"":", tagged "+String.join(", ",n.tags)));
        view.setOnClickListener(v->noteEditor(key,who,n,reopen));
        view.setOnLongClickListener(v->{menuSheet(words.isEmpty()?"Note":words,java.util.Arrays.asList(n.pinned?"Unpin":"Pin to top","Delete note…"),java.util.Arrays.<Runnable>asList(
            ()->{Notes.Note p=n.copy();p.pinned=!p.pinned;new Notes(this).save(key,who,p);reopen.run();},()->deleteNote(key,n.id,reopen)));return true;});
        return view;}
    private void deleteNote(String key,String id,Runnable after){new AlertDialog.Builder(this).setMessage("Delete this note? Its photos and files go with it.").setNegativeButton("Cancel",null)
        .setPositiveButton("Delete",(d,w)->{new Notes(this).delete(key,id);after.run();}).show();}
    /** A small square picture of a note's photo or video, made off the main thread. */
    private void noteThumb(ImageView view,File file,boolean video,int px){String k=file.getPath()+"|"+file.lastModified()+"|"+px;Bitmap hit=noteThumbs.get(k);view.setTag(k);if(hit!=null){view.setImageBitmap(hit);return;}
        decoder.execute(()->{Bitmap b=null;try{if(video)b=android.media.ThumbnailUtils.createVideoThumbnail(file,new android.util.Size(px,px),null);
                else b=android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(file),(dec,info,src)->{int w=info.getSize().getWidth(),h=info.getSize().getHeight(),s=1;
                    while(w/(s*2)>=px&&h/(s*2)>=px)s*=2;dec.setTargetSampleSize(s);dec.setAllocator(android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE);});}catch(Exception ignored){}
            if(b==null)return;Bitmap square=Avatars.scaleSquare(b,px);noteThumbs.put(k,square);ui.post(()->{if(k.equals(view.getTag()))view.setImageBitmap(square);});});}
    private void leaveNotes(){Runnable back=notesBack;notesBack=null;notesKey="";notesQuery="";if(back!=null)back.run();else inbox();}
    private TextView noteStatus;
    /**
     * One note, laid out like a page: who it's about and when at the top, its tags, the words,
     * where it came from and its photos or files on a raised card, and a toolbar along the bottom
     * (above the keyboard) to tag it or attach a photo or file. Saved as you go. n is null for a
     * new note, which is only kept once it has something in it. back is where the back arrow goes.
     */
    private void noteEditor(String key,String who,Notes.Note n,Runnable back){long now=System.currentTimeMillis();Notes.Note note=n==null?new Notes.Note(Notes.newId(now),"",now):n.copy();
        base("note");editing=note;editingKey=key;editingWho=who;noteBack=back;editingSnapshot=n==null?noteState(new Notes.Note(note.id,"",now)):noteState(note);
        // Who it's about, and when it was written.
        LinearLayout bar=row();bar.addView(icon(R.drawable.ic_back,ink,"Back",this::leaveNote));
        LinearLayout titles=vertical();titles.setPadding(dp(8),0,dp(8),0);TextView title=text(who,20,ink,true);title.setSingleLine(true);title.setEllipsize(TextUtils.TruncateAt.END);titles.addView(title);
        String written=android.text.format.DateUtils.formatDateTime(this,note.created,android.text.format.DateUtils.FORMAT_SHOW_DATE|android.text.format.DateUtils.FORMAT_SHOW_TIME|android.text.format.DateUtils.FORMAT_ABBREV_MONTH);
        TextView when=text(n==null?"New note":"Note · "+written,12,muted,false);when.setPadding(0,dp(1),0,0);titles.addView(when);bar.addView(titles,new LinearLayout.LayoutParams(0,-2,1));
        notePin=icon(R.drawable.ic_pin,note.pinned?BLUE:muted,note.pinned?"Unpin note":"Pin note",this::toggleNotePin);bar.addView(notePin);
        ImageView more=icon(R.drawable.ic_more,ink,"More options",null);pressable(more);more.setOnClickListener(v->menuSheet("Note",java.util.Arrays.asList("Delete note…"),java.util.Arrays.<Runnable>asList(()->{saveNote();Notes.Note e=editing;
            if(e!=null)deleteNote(key,e.id,()->{editing=null;Runnable b=noteBack;if(b!=null)b.run();else inbox();});})));bar.addView(more);
        root.addView(bar,new LinearLayout.LayoutParams(-1,dp(60)));
        // The page: tags, words, where it came from, photos and files.
        LinearLayout page=vertical();page.setPadding(dp(18),dp(14),dp(18),dp(16));page.setBackground(shape(pageCard(),24));page.setElevation(dp(2));
        noteTags=row();HorizontalScrollView ts=new HorizontalScrollView(this);ts.setHorizontalScrollBarEnabled(false);ts.addView(noteTags);ts.setPadding(0,0,0,dp(6));page.addView(ts);
        EditText field=new EditText(this);field.setBackground(null);field.setPadding(0,dp(4),0,dp(4));field.setHint("Start writing…");field.setHintTextColor(muted);field.setTextColor(ink);
        field.setTextSize(18);field.setLineSpacing(0,1.2f);field.setGravity(Gravity.TOP|Gravity.START);field.setMinHeight(dp(220));field.setContentDescription("Note");
        field.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES|InputType.TYPE_TEXT_FLAG_AUTO_CORRECT);
        field.setText(note.text);field.setSelection(field.length());page.addView(field,new LinearLayout.LayoutParams(-1,-2));
        if(!note.source.isEmpty()){LinearLayout quote=row();quote.setPadding(0,dp(10),0,dp(2));View rule=new View(this);rule.setBackground(shape(BLUE,2));quote.addView(rule,new LinearLayout.LayoutParams(dp(3),dp(18)));
            TextView from=text("From "+note.source,13,muted,false);from.setPadding(dp(10),0,0,0);quote.addView(from,new LinearLayout.LayoutParams(0,-2,1));page.addView(quote);}
        noteFiles=row();HorizontalScrollView fs=new HorizontalScrollView(this);fs.setHorizontalScrollBarEnabled(false);fs.addView(noteFiles);fs.setPadding(0,dp(12),0,0);page.addView(fs);
        // Tapping the empty part of the page puts the cursor at the end of the words.
        page.setOnClickListener(v->{field.requestFocus();field.setSelection(field.length());getSystemService(InputMethodManager.class).showSoftInput(field,0);});
        LinearLayout holder=vertical();holder.setPadding(dp(12),dp(4),dp(12),dp(8));holder.addView(page,new LinearLayout.LayoutParams(-1,-2));
        TextView privacy=text("Only on this phone, never sent.",12,muted,false);privacy.setGravity(Gravity.CENTER);privacy.setPadding(0,dp(12),0,dp(4));holder.addView(privacy);
        ScrollView sc=new ScrollView(this);sc.setVerticalScrollBarEnabled(false);sc.addView(holder);root.addView(sc,new LinearLayout.LayoutParams(-1,0,1));
        // The toolbar: tag, photo, file, and whether it's saved.
        LinearLayout tools=row();tools.setGravity(Gravity.CENTER_VERTICAL);tools.setPadding(dp(6),0,dp(16),0);tools.setBackground(shape(pageCard(),28));tools.setElevation(dp(3));
        tools.addView(noteTool(R.drawable.ic_tag,"Tag",this::askNoteTags));tools.addView(noteTool(R.drawable.ic_gallery,"Photo",this::pickNotePhotos));tools.addView(noteTool(R.drawable.ic_file,"File",this::pickNoteFiles));
        noteStatus=text(n==null?"New":note.updated-note.created>60_000?"Edited "+android.text.format.DateUtils.getRelativeTimeSpanString(note.updated,now,android.text.format.DateUtils.MINUTE_IN_MILLIS):"Saved",12,muted,false);
        noteStatus.setGravity(Gravity.END);noteStatus.setSingleLine(true);tools.addView(noteStatus,new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout.LayoutParams tl=new LinearLayout.LayoutParams(-1,dp(56));tl.setMargins(dp(12),dp(2),dp(12),dp(10));root.addView(tools,tl);
        field.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int b,int c){}public void onTextChanged(CharSequence s,int a,int b,int c){}
            public void afterTextChanged(Editable e){ui.removeCallbacks(noteSaver);ui.postDelayed(noteSaver,600);}});
        noteField=field;renderNoteTags();renderNoteFiles();
        if(note.text.trim().isEmpty()&&note.attachments.isEmpty()){field.requestFocus();field.post(()->getSystemService(InputMethodManager.class).showSoftInput(field,0));}}
    /** A toolbar button in a note: an icon and its name. */
    private View noteTool(int icon,String label,Runnable action){LinearLayout b=row();b.setGravity(Gravity.CENTER_VERTICAL);b.setPadding(dp(10),dp(8),dp(12),dp(8));pressDim(b);b.setContentDescription(label);
        ImageView ic=new ImageView(this);ic.setImageResource(icon);ic.setImageTintList(ColorStateList.valueOf(ink));b.addView(ic,new LinearLayout.LayoutParams(dp(20),dp(20)));
        TextView name=text(label,14,ink,true);name.setPadding(dp(6),0,0,0);b.addView(name);b.setOnClickListener(v->action.run());return b;}
    private void pickNotePhotos(){Intent pick=new Intent(MediaStore.ACTION_PICK_IMAGES).putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX,Math.min(10,MediaStore.getPickImagesMaxLimit()));
        try{startActivityForResult(pick,PICK_NOTE_PHOTOS);}catch(Exception e){toast("No photo picker on this phone.");}}
    private void pickNoteFiles(){try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true),PICK_NOTE_FILES);}catch(Exception e){toast("No file picker is available.");}}
    /** What a note holds, to tell whether it changed (and only then call it edited). */
    private static String noteState(Notes.Note n){StringBuilder b=new StringBuilder(n.text).append('\u0000').append(n.pinned).append('\u0000').append(String.join("\u0001",n.tags)).append('\u0000');
        for(Notes.Attachment a:n.attachments)b.append(a.file).append('\u0001');return b.toString();}
    private void saveNote(){ui.removeCallbacks(noteSaver);if(editing==null||editingKey.isEmpty())return;if(noteField!=null)editing.text=noteField.getText().toString();
        String state=noteState(editing);if(state.equals(editingSnapshot))return;editing.updated=System.currentTimeMillis();new Notes(this).save(editingKey,editingWho,editing.copy());editingSnapshot=state;
        if(noteStatus!=null)noteStatus.setText("Saved");}
    private void leaveNote(){saveNote();if(noteField!=null)hideKeyboard(noteField);editing=null;Runnable back=noteBack;noteBack=null;if(back!=null)back.run();else inbox();}
    private void toggleNotePin(){if(editing==null)return;editing.pinned=!editing.pinned;saveNote();if(notePin!=null){notePin.setImageTintList(ColorStateList.valueOf(editing.pinned?BLUE:muted));notePin.setContentDescription(editing.pinned?"Unpin note":"Pin note");}
        toast(editing.pinned?"Pinned to the top of the notes.":"Unpinned.");}
    /** The note's tags at the top of its page (tap one to take it off); hidden while it has none. */
    private void renderNoteTags(){if(noteTags==null||editing==null)return;noteTags.removeAllViews();((View)noteTags.getParent()).setVisibility(editing.tags.isEmpty()?View.GONE:View.VISIBLE);
        for(String t:editing.tags){TextView chip=tagChip("#"+t+"  ✕",true);chip.setContentDescription("Remove tag "+t);chip.setOnClickListener(v->{editing.tags.removeIf(x->x.equals(t));saveNote();renderNoteTags();});
            LinearLayout.LayoutParams cl=new LinearLayout.LayoutParams(-2,-2);cl.setMarginEnd(dp(8));noteTags.addView(chip,cl);}}
    /** Adds tags: type them (commas between several), or tap ones you've used before. */
    private void askNoteTags(){if(editing==null)return;LinearLayout box=vertical();box.setPadding(dp(20),dp(8),dp(20),0);
        EditText in=input("gift ideas, birthday");in.setSingleLine(true);in.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);box.addView(in,new LinearLayout.LayoutParams(-1,-2));
        List<String> used=new ArrayList<>();for(String t:new Notes(this).allTags())if(!Notes.hasTag(editing,t))used.add(t);
        AlertDialog[] d=new AlertDialog[1];
        if(!used.isEmpty()){gap(box,10);box.addView(text("Tags you've used",13,muted,false));gap(box,6);LinearLayout wrap=vertical();LinearLayout line=null;int across=0;
            for(String t:used.subList(0,Math.min(24,used.size()))){if(line==null||across>=3){line=row();wrap.addView(line);gap(wrap,6);across=0;}
                TextView chip=tagChip("#"+t,false);chip.setOnClickListener(v->{addNoteTags(t);if(d[0]!=null)d[0].dismiss();});LinearLayout.LayoutParams cl=new LinearLayout.LayoutParams(-2,-2);cl.setMarginEnd(dp(8));line.addView(chip,cl);across++;}
            ScrollView sc=new ScrollView(this);sc.addView(wrap);box.addView(sc,new LinearLayout.LayoutParams(-1,-2));}
        d[0]=new AlertDialog.Builder(this).setTitle("Add tags").setView(box).setNegativeButton("Cancel",null).setPositiveButton("Add",(x,w)->addNoteTags(in.getText().toString())).create();
        in.setOnEditorActionListener((v,a,e)->{addNoteTags(in.getText().toString());d[0].dismiss();return true;});
        d[0].setOnShowListener(x->{in.requestFocus();Window w=d[0].getWindow();if(w!=null)w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);});d[0].show();}
    private void addNoteTags(String typed){if(editing==null)return;List<String> tags=editing.tags;for(String t:Notes.splitTags(typed))tags=Notes.withTag(tags,t);editing.tags=tags;saveNote();renderNoteTags();}
    /** The note's photos and files at the bottom of its page (tap to open, hold to share or remove); hidden while it has none. */
    private void renderNoteFiles(){if(noteFiles==null||editing==null)return;noteFiles.removeAllViews();Notes kept=new Notes(this);Notes.Note note=editing;
        ((View)noteFiles.getParent()).setVisibility(note.attachments.isEmpty()?View.GONE:View.VISIBLE);
        for(Notes.Attachment a:note.attachments){File f=kept.file(note,a);FrameLayout tile=new FrameLayout(this);tile.setBackground(shape(surface,16));tile.setClipToOutline(true);pressDim(tile);
            if((a.image()||a.video())&&f!=null&&f.isFile()){ImageView img=new ImageView(this);img.setScaleType(ImageView.ScaleType.CENTER_CROP);tile.addView(img,new FrameLayout.LayoutParams(-1,-1));noteThumb(img,f,a.video(),dp(96));
                if(a.video()){ImageView play=new ImageView(this);play.setImageResource(R.drawable.ic_play);play.setPadding(dp(8),dp(8),dp(7),dp(8));play.setBackground(oval(0x8C000000));tile.addView(play,new FrameLayout.LayoutParams(dp(32),dp(32),Gravity.CENTER));}}
            else{LinearLayout inner=vertical();inner.setGravity(Gravity.CENTER);inner.setPadding(dp(8),dp(8),dp(8),dp(8));ImageView ic=new ImageView(this);ic.setImageResource(R.drawable.ic_file);ic.setImageTintList(ColorStateList.valueOf(muted));
                LinearLayout.LayoutParams il=new LinearLayout.LayoutParams(dp(26),dp(26));il.gravity=Gravity.CENTER_HORIZONTAL;inner.addView(ic,il);
                TextView name=text(a.name,11,ink,false);name.setMaxLines(2);name.setEllipsize(TextUtils.TruncateAt.MIDDLE);name.setGravity(Gravity.CENTER);name.setPadding(0,dp(6),0,0);inner.addView(name,new LinearLayout.LayoutParams(-1,-2));
                tile.addView(inner,new FrameLayout.LayoutParams(-1,-1));}
            tile.setContentDescription(a.name);tile.setOnClickListener(v->openNoteFile(f,a));
            tile.setOnLongClickListener(v->{menuSheet(a.name,java.util.Arrays.asList("Share","Remove from note"),java.util.Arrays.<Runnable>asList(()->shareNoteFile(f,a),()->{note.attachments.remove(a);saveNote();if(f!=null)f.delete();renderNoteFiles();}));return true;});
            LinearLayout.LayoutParams tl=new LinearLayout.LayoutParams(dp(96),dp(96));tl.setMarginEnd(dp(8));noteFiles.addView(tile,tl);}}
    private void openNoteFile(File f,Notes.Attachment a){if(f==null||!f.isFile()){toast("This file is missing from the note.");return;}
        Intent view=new Intent(Intent.ACTION_VIEW).setDataAndType(MediaProvider.noteUri(f,a.name),a.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        if(bubble())view.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);try{startActivity(view);}catch(Exception e){toast("No app on this phone can open this kind of file. Long-press it to share it instead.");}}
    private void shareNoteFile(File f,Notes.Attachment a){if(f==null||!f.isFile()){toast("This file is missing from the note.");return;}Uri uri=MediaProvider.noteUri(f,a.name);
        Intent send=new Intent(Intent.ACTION_SEND).setType(a.mime).putExtra(Intent.EXTRA_STREAM,uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);send.setClipData(ClipData.newRawUri(a.name,uri));startActivity(Intent.createChooser(send,"Share"));}
    /** Keeps picked photos or files with the note being edited (copied into the note's own folder). */
    private void addNoteFiles(List<Uri> uris){Notes.Note note=editing;String key=editingKey;if(note==null)return;File dir=Notes.dir(getFilesDir(),note.id);if(dir==null)return;
        decoder.execute(()->{List<Notes.Attachment> added=new ArrayList<>();int failed=0;dir.mkdirs();
            for(Uri uri:uris){String name="file";try(android.database.Cursor q=getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){if(q!=null&&q.moveToFirst()&&!q.isNull(0))name=q.getString(0);}catch(Exception ignored){}
                if("file".equals(name)&&uri.getLastPathSegment()!=null)name=uri.getLastPathSegment();
                String mime=getContentResolver().getType(uri);if(mime==null){int dot=name.lastIndexOf('.');mime=dot<0?null:android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substring(dot+1).toLowerCase(Locale.ROOT));}
                File to=noteFileFor(dir,name,note.attachments.size()+added.size()+1);
                try(java.io.InputStream in=getContentResolver().openInputStream(uri)){if(in==null)throw new java.io.IOException("unreadable");java.nio.file.Files.copy(in,to.toPath());added.add(new Notes.Attachment(to.getName(),name,mime));}
                catch(Exception e){to.delete();failed++;}}
            int lost=failed;ui.post(()->{if(editing==note&&key.equals(editingKey)){note.attachments.addAll(added);saveNote();renderNoteFiles();}
                else{Notes.Note saved=null;for(Notes.Note x:new Notes(this).list(key))if(x.id.equals(note.id))saved=x;if(saved!=null){saved.attachments.addAll(added);new Notes(this).save(key,editingWho,saved);}}
                if(lost>0)toast(lost==1?"One file couldn't be added.":lost+" files couldn't be added.");});});}
    private static File noteFileFor(File dir,String name,int number){File f;int n=number;do{f=new File(dir,Notes.fileName(name,n++));}while(f.exists());return f;}
    /**
     * Who a message goes to in notes: {key, whose notes, how a note says where it came from}. The
     * person's in a one-to-one chat; in a group, the sender's (or the group's, for your own).
     */
    private String[] noteTarget(JSONObject m,JSONObject c){boolean mine=PairedProtocol.outgoing(m,c);JSONObject other=PairedProtocol.other(c);String date=noteDate(PairedProtocol.time(m));
        if(other!=null){String who=PairedProtocol.title(c);return new String[]{Notes.personKey(PairedProtocol.number(other)),who,Notes.source(mine?"Your message":who+"'s message",date)};}
        String group=PairedProtocol.title(c);
        if(mine)return new String[]{Notes.groupKey(c.optString("conversationID")),group,Notes.source("Your message",date)};
        JSONObject sender=PairedProtocol.participant(c,m.optString("participantID"));String who=senderName(m,c);
        return new String[]{Notes.personKey(sender==null?"":PairedProtocol.number(sender)),who,Notes.source(who+"'s message in "+group,date)};}
    /** "photo", "photos", "video", "file" or "message": what holding a message offers to save. */
    private static String noteWhat(JSONObject m){List<JSONObject> media=PairedProtocol.media(m);if(media.isEmpty())return "message";String k=PairedProtocol.mediaKind(media.get(0));
        String one=k.equals("image")?"photo":k.equals("video")?"video":"file";return media.size()>1?one+"s":one;}
    /** Saves a message (its words and any photos or files) as a new note, or into one you pick, then opens that note. */
    private void messageToNote(JSONObject m,JSONObject c,boolean pick){String[] to=noteTarget(m,c);if(to[0].isEmpty())return;
        if(!pick){saveMessageInto(m,c,to,null);return;}
        List<Notes.Note> notes=new Notes(this).list(to[0]);if(notes.isEmpty()){saveMessageInto(m,c,to,null);return;}
        List<String> labels=new ArrayList<>();List<Runnable> actions=new ArrayList<>();
        for(Notes.Note n:notes.subList(0,Math.min(15,notes.size()))){String first=n.text.trim().split("\n")[0];if(first.length()>40)first=first.substring(0,40).trim()+"…";
            if(first.isEmpty())first=n.tags.isEmpty()?n.attachments.size()+" attachments":"#"+String.join(" #",n.tags);
            labels.add((n.pinned?"📌 ":"")+noteDate(n.created)+" · "+first);actions.add(()->saveMessageInto(m,c,to,n));}
        menuSheet("Add to which note about "+to[1]+"?",labels,actions);}
    private void saveMessageInto(JSONObject m,JSONObject c,String[] to,Notes.Note into){String typed=PairedProtocol.text(m),words=ChatText.replyFallbackBody(typed)!=null?ChatText.replyFallbackBody(typed):typed;
        List<JSONObject> media=PairedProtocol.media(m);String chat=chatId;
        noteDownloads(media,0,new ArrayList<>(),files->{long now=System.currentTimeMillis();Notes.Note n=into==null?new Notes.Note(Notes.newId(now),words.trim(),now):into.copy();
            if(into==null)n.source=to[2];else if(!words.trim().isEmpty())n.text=Notes.appended(n.text,words);
            File dir=Notes.dir(getFilesDir(),n.id);
            decoder.execute(()->{List<Notes.Attachment> added=new ArrayList<>();if(dir!=null){dir.mkdirs();
                    for(int i=0;i<files.size();i++){JSONObject media0=media.get(i);File from=files.get(i);String name=displayName(media0);File copy=noteFileFor(dir,name,n.attachments.size()+added.size()+1);
                        try{try{android.system.Os.link(from.getPath(),copy.getPath());}catch(Exception linkFailed){java.nio.file.Files.copy(from.toPath(),copy.toPath());}added.add(new Notes.Attachment(copy.getName(),name,MediaCache.mime(media0)));}catch(Exception e){copy.delete();}}}
                ui.post(()->{n.attachments.addAll(added);n.updated=now;new Notes(this).save(to[0],to[1],n);
                    toast(into==null?"Saved as a note about "+to[1]+".":"Added to the note.");noteEditor(to[0],to[1],n,()->thread(chat));});});});}
    /** Downloads (or reuses) each of a message's attachments in turn, then hands over the files. */
    private void noteDownloads(List<JSONObject> media,int i,List<File> got,java.util.function.Consumer<List<File>> done){if(i>=media.size()){done.accept(got);return;}
        withFile(media.get(i),"Downloading…",file->{got.add(file);noteDownloads(media,i+1,got,done);});}
    /** Details' notes card: how many, and the top note (pinned, or newest). Tap to see them all. */
    private void notesCard(LinearLayout content,String key,String who,Runnable back){if(key.isEmpty())return;List<Notes.Note> all=new Notes(this).list(key);
        content.addView(text("Notes",14,muted,true));gap(content,6);
        LinearLayout box=vertical();box.setPadding(dp(16),dp(12),dp(16),dp(12));box.setBackground(shape(pageCard(),18));pressDim(box);
        if(all.isEmpty()){box.addView(text("Add gift ideas, birthdays, things to follow up on. Only on this phone, never sent.",15,muted,false));box.setContentDescription("Notes about "+who);}
        else{Notes.Note top=all.get(0);box.addView(text(all.size()+(all.size()==1?" note":" notes")+"  ·  "+(top.pinned?"pinned":"newest")+" from "+noteDate(top.created),12,muted,false));
            String words=top.text.trim();if(!words.isEmpty()){TextView body=text(words,15,ink,false);body.setMaxLines(4);body.setEllipsize(TextUtils.TruncateAt.END);body.setPadding(0,dp(4),0,0);box.addView(body);}
            if(!top.tags.isEmpty()){TextView tags=text("#"+String.join("  #",top.tags),13,BLUE,false);tags.setPadding(0,dp(4),0,0);box.addView(tags);}
            box.setContentDescription(all.size()+" notes about "+who);}
        box.setOnClickListener(v->notesList(key,who,back));LinearLayout.LayoutParams bl=new LinearLayout.LayoutParams(-1,-2);bl.setMargins(dp(4),0,dp(4),0);content.addView(box,bl);}
    /** Inbox search looks through your notes too (words and #tags): each matching note, newest first, with whose it is. */
    private void renderNoteHits(){if(items==null)return;SmartText.Search f=SmartText.parseSearch(query);String q=query.trim();
        if(q.length()<2||(SmartText.hasFilters(f)&&!q.startsWith("#")))return;
        List<Object[]> hits=new ArrayList<>();for(Map.Entry<String,List<Notes.Note>> e:new Notes(this).all().entrySet())for(Notes.Note n:e.getValue())if(Notes.matches(n,q.replace('_',' ')))hits.add(new Object[]{e.getKey(),n});
        if(hits.isEmpty())return;hits.sort((a,b)->Long.compare(((Notes.Note)b[1]).created,((Notes.Note)a[1]).created));
        List<JSONObject> chats=null;Map<String,JSONObject> chatFor=new HashMap<>();items.addView(sectionLabel("Notes"));
        for(Object[] h:hits.subList(0,Math.min(20,hits.size()))){String key=(String)h[0];Notes.Note n=(Notes.Note)h[1];
            if(!chatFor.containsKey(key)){JSONObject chat=null;if(key.startsWith("g:"))chat=store.chat(key.substring(2));
                else{if(chats==null)chats=allChats();for(JSONObject c:chats){JSONObject o=PairedProtocol.other(c);if(o!=null&&key.equals(Notes.personKey(PairedProtocol.number(o)))){chat=c;break;}}}
                chatFor.put(key,chat);}
            items.addView(noteResult(chatFor.get(key),key,n,q));}}
    private View noteResult(JSONObject chat,String key,Notes.Note n,String q){String saved=new Notes(this).name(key),title=chat!=null?PairedProtocol.title(chat):saved.isEmpty()?"Notes":saved;
        LinearLayout r=row();r.setPadding(dp(8),dp(10),dp(8),dp(10));pressable(r);r.addView(chat!=null?avatar(chat,44):personAvatar(null,title,44));
        LinearLayout texts=vertical();texts.setPadding(dp(14),0,dp(8),0);texts.addView(text(title+"  ·  "+noteDate(n.created),15,ink,false));
        String line=Notes.snippet(n.text,q);if(line.isEmpty())line=n.attachments.isEmpty()?"":n.attachments.size()+(n.attachments.size()==1?" attachment":" attachments");
        if(!line.isEmpty()){TextView l=text(line,14,muted,false);l.setMaxLines(2);l.setEllipsize(TextUtils.TruncateAt.END);texts.addView(l);}
        if(!n.tags.isEmpty()){TextView tags=text("#"+String.join("  #",n.tags),13,BLUE,false);texts.addView(tags);}
        r.addView(texts,new LinearLayout.LayoutParams(0,-2,1));r.setContentDescription("Note about "+title+": "+line);
        r.setOnClickListener(v->noteEditor(key,title,n,this::inbox));return r;}
    private void memberActions(JSONObject p){String number=PairedProtocol.number(p);if(number.isEmpty())return;String name=PairedProtocol.name(p);
        Runnable back=screen.equals("details")?this::details:(Runnable)()->thread(chatId);
        List<String> labels=new ArrayList<>(java.util.Arrays.asList("Message","Call","Copy number","Set a nickname…","Notes about "+name));
        List<Runnable> actions=new ArrayList<>(java.util.Arrays.<Runnable>asList(()->startChat(number),
            ()->callNumber(number),
            ()->getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Number",number)),()->setNickname(p),()->notesList(Notes.personKey(number),name,back)));
        JSONObject chat=store.chat(chatId);
        if(screen.equals("details")&&chat!=null&&PairedProtocol.rcs(chat)&&PairedProtocol.other(chat)==null&&!p.optBoolean("isMe")){String id=chatId;labels.add("Remove from group");actions.add(()->confirmRemoveMember(id,p));}
        menuSheet(name,labels,actions);}
    /** Adding to an RCS group: the new-conversation list, where tapping someone asks to add them. */
    private void addPeopleTo(String id){addingTo=id;groupMode=false;picked.clear();contactQuery="";newChat();}
    private void confirmAddMember(String number,String name){String id=addingTo;JSONObject c=store.chat(id);if(c==null){addingTo="";inbox();return;}String group=PairedProtocol.title(c);
        new AlertDialog.Builder(this).setTitle("Add "+name+"?").setMessage("They'll join “"+group+"” and see its messages from now on. Everyone in the group sees that you added them.")
            .setPositiveButton("Add",(d,w)->{
                if(!PairedService.ready()){toast("Not connected to Google Messages. Connect, then try again.");return;}
                toast("Adding "+name+"…");
                PairedService.execute(cl->{cl.addGroupMember(c.toString(),number);return cl.chat(id);},(raw,e)->{
                    if(!e.isEmpty()){toast("Couldn't add "+name+": "+e);return;}
                    try{store.chat(new JSONObject(raw));}catch(Exception ignored){}Avatars.forgetGroup(id);toast("Added "+name+".");
                    if(screen.equals("newchat")&&addingTo.equals(id)){addingTo="";thread(id);details();}else if(screen.equals("details")&&chatId.equals(id))details();});})
            .setNegativeButton("Cancel",null).show();}
    private void confirmRemoveMember(String id,JSONObject p){JSONObject c=store.chat(id);if(c==null)return;String name=PairedProtocol.name(p),group=PairedProtocol.title(c);
        JSONObject pid=p.optJSONObject("ID");String participant=pid==null?"":pid.optString("participantID");if(participant.isEmpty())return;
        new AlertDialog.Builder(this).setTitle("Remove "+name+"?").setMessage("They'll leave “"+group+"” and stop getting its messages. Everyone in the group sees that you removed them.")
            .setPositiveButton("Remove",(d,w)->{
                if(!PairedService.ready()){toast("Not connected to Google Messages. Connect, then try again.");return;}
                toast("Removing "+name+"…");
                PairedService.execute(cl->{cl.removeGroupMember(id,participant);return cl.chat(id);},(raw,e)->{
                    if(!e.isEmpty()){toast("Couldn't remove "+name+": "+e);return;}
                    try{store.chat(new JSONObject(raw));}catch(Exception ignored){}Avatars.forgetGroup(id);toast("Removed "+name+".");
                    if(screen.equals("details")&&chatId.equals(id))details();});})
            .setNegativeButton("Cancel",null).show();}

    // ---- Attachments ----
    private static final int PICK_MEDIA=41,PICK_FILES=42;
    private static final long MAX_ATTACHMENT=100L<<20,MAX_VIDEO=4L<<30;
    final java.util.concurrent.ExecutorService decoder=CpuUse.pool("decode",2);
    private final List<Outgoing> outgoing=new ArrayList<>();private String outgoingChat="";
    private LinearLayout attachStrip;private HorizontalScrollView attachScroll;
    /** A file picked to send, copied into this app's cache first. */
    private static final class Outgoing{final File file;final String name,mime;boolean sending,small;volatile PhotoPrep.Ready prepared;volatile String variant="",preparationError="";volatile int preparationToken;volatile boolean preparing;
        Outgoing(File f,String n,String m){file=f;name=n;mime=m;}}
    private static final java.util.concurrent.ExecutorService photoPreparation=CpuUse.one("photo-prep");
    String photoQuality(){return PhotoQuality.normalize(getSharedPreferences("paired",MODE_PRIVATE).getString("photo_quality",PhotoQuality.STANDARD));}
    /** Videos have their own Fast / Standard / Full choice (see VideoPlan). */
    String videoQuality(){return PhotoQuality.normalize(getSharedPreferences("paired",MODE_PRIVATE).getString("video_quality",PhotoQuality.STANDARD));}
    void chooseVideoQuality(){String[] values={PhotoQuality.FAST,PhotoQuality.STANDARD,PhotoQuality.FULL};String selected=videoQuality();int current=selected.equals(PhotoQuality.FAST)?0:selected.equals(PhotoQuality.FULL)?2:1;
        String[] labels=new String[3];for(int i=0;i<3;i++)labels[i]=PhotoQuality.label(values[i])+" • "+VideoPlan.describe(values[i]);
        new AlertDialog.Builder(this).setTitle("Video quality")
            .setSingleChoiceItems(labels,current,(d,which)->{getSharedPreferences("paired",MODE_PRIVATE).edit().putString("video_quality",values[which]).apply();d.dismiss();if(screen.equals("settings"))settings();else renderAttachments();})
            .setNeutralButton("About quality",(d,w)->new AlertDialog.Builder(this).setMessage("Videos are made smaller on this phone before sending, so they go faster. Fast keeps them small, Standard is sharp at a practical size, and Full sends your original whenever it's under 100 MB, the most RCS carries. Picture messages (MMS) always squeeze videos under 1 MB, whatever you choose.").setPositiveButton("OK",null).show())
            .setNegativeButton("Close",null).show();}
    private void prepareWhileTyping(Outgoing o){if(o.sending||!o.mime.startsWith("image/"))return;JSONObject c=store.chat(chatId);boolean mms=c==null||!PairedProtocol.rcs(c);String quality=photoQuality(),variant=quality+"|"+mms;
        if(variant.equals(o.variant))return;o.variant=variant;int token=++o.preparationToken;o.preparing=true;o.preparationError="";
        photoPreparation.execute(()->{PhotoPrep.Ready ready=PhotoPrep.prepare(o.file,o.name,o.mime,mms,quality);
            if(token!=o.preparationToken){if(!ready.file.equals(o.file))ready.file.delete();return;}
            PhotoPrep.Ready old=o.prepared;o.prepared=ready;o.preparing=false;o.preparationError=ready.error;
            if(old!=null&&!old.file.equals(o.file)&&!old.file.equals(ready.file))old.file.delete();
            ui.post(()->{if(outgoing.contains(o)&&screen.equals("chat"))renderAttachments();});});}
    void choosePhotoQuality(){String[] values={PhotoQuality.FAST,PhotoQuality.STANDARD,PhotoQuality.FULL};String selected=photoQuality();int current=selected.equals(PhotoQuality.FAST)?0:selected.equals(PhotoQuality.FULL)?2:1;
        new AlertDialog.Builder(this).setTitle("Photo quality")
            .setSingleChoiceItems(new String[]{"Fast • smaller uploads","Standard • sharp, practical size","Full quality • larger files"},current,(d,which)->{getSharedPreferences("paired",MODE_PRIVATE).edit().putString("photo_quality",values[which]).apply();
                for(Outgoing o:outgoing)if(!o.sending){o.variant="";prepareWhileTyping(o);}d.dismiss();if(screen.equals("settings"))settings();else renderAttachments();}).setNeutralButton("About quality",(d,w)->new AlertDialog.Builder(this).setMessage("Fast uses smaller pictures. Standard keeps photos sharp at a practical size. Full quality keeps the original when supported; format conversion may still be needed. MMS always uses its smaller size limit.").setPositiveButton("OK",null).show()).setNegativeButton("Close",null).show();}
    private void discardPicked(Outgoing o){o.preparationToken++;o.file.delete();PhotoPrep.Ready ready=o.prepared;if(ready!=null&&!ready.file.equals(o.file))ready.file.delete();}
    /** A photo or video shown in the chat at its own shape, or a file/audio card. Tap to open, long-press for options. */
    private View mediaView(JSONObject m,JSONObject media,boolean outgoing,ChatTheme theme){
        String kind=PairedProtocol.mediaKind(media);LinearLayout line=row();line.setGravity(outgoing?Gravity.END:Gravity.START);
        if(kind.equals("image")||kind.equals("video")){
            int width=Math.round(getResources().getDisplayMetrics().widthPixels*0.66f);JSONObject dims=media.optJSONObject("dimensions");
            long w=dims==null?0:dims.optLong("width"),h=dims==null?0:dims.optLong("height");float ratio=w>0&&h>0?(float)h/w:0.75f;ratio=Math.max(0.45f,Math.min(1.5f,ratio));
            FrameLayout box=new FrameLayout(this);box.setBackground(shape(surface,20));
            box.setOutlineProvider(new ViewOutlineProvider(){@Override public void getOutline(View v,Outline o){o.setRoundRect(0,0,v.getWidth(),v.getHeight(),dp(20));}});box.setClipToOutline(true);
            ImageView img=new ImageView(this);img.setScaleType(ImageView.ScaleType.CENTER_CROP);box.addView(img,new FrameLayout.LayoutParams(-1,-1));
            View[] badge={null};
            if(kind.equals("video")){ImageView play=new ImageView(this);play.setImageResource(R.drawable.ic_play);play.setPadding(dp(15),dp(15),dp(13),dp(15));play.setBackground(oval(0x8C000000));play.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                box.addView(play,new FrameLayout.LayoutParams(dp(56),dp(56),Gravity.CENTER));badge[0]=play;}
            TextView state=text("",13,Color.WHITE,false);state.setPadding(dp(12),dp(6),dp(12),dp(6));state.setBackground(shape(0x99000000,14));state.setVisibility(View.GONE);
            FrameLayout.LayoutParams stl=new FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);stl.bottomMargin=dp(12);box.addView(state,stl);img.setTag(R.id.tile_state,state);
            box.setContentDescription(kind.equals("video")?"Video. Tap to play here; full screen button while playing.":"Photo. Tap to view.");
            box.setOnClickListener(v->{String problem=mediaErrors.get(mediaKey(media));if(problem!=null&&!MediaCache.file(this,media,false).isFile())mediaProblem(media,problem,img,kind.equals("video"),box);else if(kind.equals("video"))playInline(media,box,img,badge[0]);else openMedia(media);});box.setOnLongClickListener(v->{messageSheet(m);return true;});
            int height=Math.round(width*ratio);
            // Genmoji and stickers (see-through pictures) sit on the chat like a big emoji, not in a photo frame.
            if(kind.equals("image")&&MediaCache.isSticker(MediaCache.file(this,media,false))){int[] sz=stickerSize(w,h);width=sz[0];height=sz[1];stickerStyle(box,img);}
            line.addView(box,new LinearLayout.LayoutParams(width,height));loadPreview(media,img,kind.equals("video"),width,height);
            // A video playing here keeps playing when the chat redraws: it moves into the new tile.
            if(kind.equals("video")&&inline!=null&&screen.equals("chat")&&inline.key.equals(mediaKey(media))){inline.attach(box,badge[0]);inlineSeen=true;}
        } else if(PairedProtocol.contactCard(media)){line.addView(contactCardView(m,media,outgoing,theme));
        } else if(kind.equals("audio")){
            line.addView(voiceCard(m,media,outgoing,theme),new LinearLayout.LayoutParams(-2,-2));
            LinearLayout col=vertical();col.addView(line,new LinearLayout.LayoutParams(-1,-2));col.addView(transcriptView(m,media,outgoing,theme),new LinearLayout.LayoutParams(-1,-2));return col;
        } else {
            LinearLayout card=row();card.setGravity(Gravity.CENTER_VERTICAL);card.setPadding(dp(10),dp(10),dp(18),dp(10));card.setBackground(shape(outgoing?theme.bubble(dark):surface,22));int fg=outgoing?theme.onBubble(dark):ink;
            card.addView(roundIcon(R.drawable.ic_file,(fg&0x00ffffff)|0x22000000,fg,40));LinearLayout texts=vertical();texts.setPadding(dp(12),0,0,0);
            String name=PairedProtocol.string(media,"mediaName");TextView title=text(name.isEmpty()?"File":name,15,fg,true);title.setMaxLines(2);title.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            title.setMaxWidth(Math.round(getResources().getDisplayMetrics().widthPixels*0.55f));texts.addView(title);
            String size=PairedProtocol.size(media.optLong("size"));
            texts.addView(text((size.isEmpty()?"":size+" · ")+"Tap to open",13,outgoing?fg:muted,false));card.addView(texts);
            card.setContentDescription(title.getText()+". Tap to open.");card.setOnClickListener(v->openMedia(media));card.setOnLongClickListener(v->{messageSheet(m);return true;});
            line.addView(card,new LinearLayout.LayoutParams(-2,-2));
        }
        return line;
    }
    /** Small preview: Google's thumbnail when there is one, else the photo itself (videos over 15 MB keep the placeholder). */
    boolean fullPhotos(){return getSharedPreferences("paired",MODE_PRIVATE).getBoolean("full_photos",true);}
    /**
     * Google's small preview appears first, then the full photo replaces it so it's sharp at
     * chat size (unless "previews only" is chosen in Settings). Videos keep their preview frame.
     */
    /** A photo or video let go of after 30 days: the small preview kept in its place (or Google's), and a tap downloads it again. */
    private void showKept(JSONObject media,ImageView img,File full,boolean video,int width,int height){
        tileState(img,media,video?"Tap to download the video again":"Tap to download again",null);
        File small=MediaCache.preview(full),google=MediaCache.file(this,media,true);
        decoder.execute(()->{Bitmap kept=small.length()>0?MediaCache.decodeToCover(small,width,height,false):null;
            Bitmap shown=kept!=null?kept:google.isFile()?MediaCache.decodeToCover(google,width,height,false):null;
            if(shown!=null)img.post(()->{if(img.getTag()==null)img.setImageBitmap(shown);});});
        java.lang.ref.WeakReference<ImageView> tile=new java.lang.ref.WeakReference<>(img);
        MediaCache.whenBack(full,()->{ImageView v=tile.get();if(v!=null&&v.isAttachedToWindow())loadPreview(media,v,video,width,height);});
    }
    /** Automatic tries so far for photos that didn't load, by attachment (a redraw doesn't start the count over). */
    private final java.util.Map<String,Integer> tileTries=new java.util.HashMap<>();
    private void loadPreview(JSONObject media,ImageView img,boolean video,int width,int height){
        // A GIF already playing from before the chat redrew is put straight back: nothing else to load.
        if(!video&&MediaCache.maybeAnimated(media)&&playAnimated(media,img,width,height))return;
        boolean thumb=MediaCache.hasThumbnail(media);long size=media.optLong("size");File full=MediaCache.file(this,media,false);
        // Downloaded over 30 days ago and let go of: its preview, and a tap downloads it again (it doesn't download on its own).
        if(MediaCache.offloaded(full)){showKept(media,img,full,video,width,height);return;}
        boolean stickerFile=!video&&full.isFile()&&MediaCache.isSticker(full);
        // A full copy already on the phone (a photo you sent, or one opened before) is shown as it is: it costs no download.
        boolean wantFull=stickerFile||(video?full.isFile()||MediaCache.hasFull(media)&&(!thumb||fullPhotos()&&size>0&&size<=(20L<<20)):full.isFile()||MediaCache.hasFull(media)&&(!thumb||(fullPhotos()&&size<=(25L<<20))));
        // Google sometimes sends a photo with only a preview, or nothing at all, on linked devices (end-to-end
        // encrypted chats do this). The phone sends the full photo when asked, and the message updates by itself.
        boolean ask=!video&&MediaCache.needsPhone(media)&&(fullPhotos()||!thumb)&&!full.isFile();
        // Asked several times and never sent: say so, and stop asking on its own (Retry and the gallery still ask).
        boolean missing=ask&&PairedService.missingOnPhone(this,media);
        if(missing)tileState(img,media,"Not on your phone • Tap for details",NOT_ON_PHONE);
        else if(ask)tileState(img,media,!PairedService.ready()?"Waiting for the connection…":thumb?"Loading full photo…":"Getting photo from your phone…",null);
        if(ask&&!missing&&PairedService.ready())PairedService.requestFullMedia(media,false,(v,e)->{if(!e.isEmpty())tileState(img,media,thumb?"Only a preview • Tap for details":"Couldn't get this photo • Tap for details",e);else waitForPhone(img,media,thumb);});
        if(wantFull&&full.isFile()){Bitmap b=MediaCache.peekCover(full,width,height);if(b!=null){img.setTag("full");img.setImageBitmap(b);sharp(img);tileState(img,media,null,null);return;}}
        // No need to download Google's small preview when the full picture is already here.
        if(thumb&&!stickerFile&&!(full.isFile()&&!MediaCache.file(this,media,true).isFile())){File t=MediaCache.file(this,media,true);Bitmap b=t.isFile()?MediaCache.peekCover(t,width,height):null;
            if(b!=null){img.setImageBitmap(b);if(MediaCache.tiny(t))soft(img);}
            else if(t.isFile()||PairedService.ready()||MediaCache.hasInline(media))MediaCache.fetch(this,media,true,(file,err)->{if(file==null)return;
                decoder.execute(()->{Bitmap d=MediaCache.decodeToCover(file,width,height,false);boolean small=MediaCache.tiny(file);
                    if(d!=null)img.post(()->{if(img.getTag()==null){img.setImageBitmap(d);if(small)soft(img);}});});});}
        else if(video&&!wantFull&&size>(15L<<20))return;
        if(!wantFull&&thumb)return;
        if(!full.isFile()&&!PairedService.ready())return;
        if(!full.isFile()&&!MediaCache.hasFull(media))return; // waiting for the phone (above); nothing to download yet
        String tries=mediaKey(media);
        MediaCache.fetch(this,media,false,(file,err)->{if(file==null){
                // A dropped signal or a hiccup: it tries again by itself a few times before asking for a tap.
                int n=tileTries.getOrDefault(tries,0);long wait=PhotoPrefetch.retryable(err)?PhotoPrefetch.tileRetryAfter(n):-1;
                if(wait>=0&&img.isAttachedToWindow()){tileTries.put(tries,n+1);tileState(img,media,thumb?"Loading full photo…":"Couldn't load • Trying again…",null);
                    img.postDelayed(()->{if(img.isAttachedToWindow()&&!"full".equals(img.getTag()))loadPreview(media,img,video,width,height);},wait);return;}
                tileTries.remove(tries);tileState(img,media,thumb?"Only a preview • Tap for details":"Couldn't load • Tap for details",err);return;}
            tileTries.remove(tries);
            decoder.execute(()->{Bitmap d=MediaCache.decodeToCover(file,width,height,video);img.post(()->{if("animated".equals(img.getTag()))return;if(d!=null){img.setTag("full");img.setImageBitmap(d);sharp(img);tileState(img,media,null,null);if(!video&&MediaCache.sticker(d))becomeSticker(img,d);}
                else if(!thumb)tileState(img,media,"Can't show this photo here • Tap for details","The file downloaded but Android couldn't read it as a picture.");});});});
    }
    private static final String NOT_ON_PHONE="Your phone was asked for this photo "+PairedService.MISSING_AFTER+" times and never sent it, so it most likely doesn't have it any more. Older picture messages often don't come across to a new phone. If it doesn't open in Google Messages on your phone either, ask the sender to send it again.";
    /** How long a photo may take to arrive after the phone is asked, before the tile says it hasn't come. */
    private static final long PHONE_PATIENCE_MS=45_000;
    /**
     * After the phone is asked for a photo: if it hasn't arrived within PHONE_PATIENCE_MS, the tile
     * says so (instead of "Getting photo…" forever) and a tap asks again. A newly arrived photo
     * redraws the chat, which replaces this tile, so nothing here fires for it.
     */
    private void waitForPhone(ImageView img,JSONObject media,boolean thumb){long asked=PairedService.askedAt(media);if(asked==0)return;
        img.postDelayed(()->phoneCheck(img,media,thumb),Math.max(0,asked+PHONE_PATIENCE_MS-System.currentTimeMillis()));}
    private void phoneCheck(ImageView img,JSONObject media,boolean thumb){
        if(!img.isAttachedToWindow()||"full".equals(img.getTag()))return;
        JSONObject now=store.message(media.optString("_message"));if(now!=null)for(JSONObject a:PairedProtocol.media(now))if(a.optString("_part").equals(media.optString("_part"))&&MediaCache.hasFull(a))return;
        if(PairedService.missingOnPhone(this,media)){tileState(img,media,"Not on your phone • Tap for details",NOT_ON_PHONE);return;}
        // The phone is still being asked again by itself: say so, and look again shortly.
        if(PairedService.stillAsking(media)){tileState(img,media,"Still asking your phone…",null);img.postDelayed(()->phoneCheck(img,media,thumb),15_000);return;}
        tileState(img,media,thumb?"Only a preview • Tap to ask again":"Not sent yet • Tap to ask again",
            "Your phone was asked for this photo several times over about 13 minutes but hasn't sent it. It may be asleep or offline, or it may not have the photo any more. Check that it opens in Google Messages on your phone.");}
    /**
     * GIFs playing in chats, by file and size. The chat redraws often (new messages, read
     * receipts), and each redraw used to show the still preview, decode the GIF again and start it
     * over, which flashed. Now a redraw puts the same playing GIF straight back.
     */
    private final android.util.LruCache<String,android.graphics.drawable.Drawable> playingGifs=new android.util.LruCache<>(16);
    private static String playingKey(File f,int width,int height){return f.getPath()+"|"+f.length()+"|"+width+"x"+height;}
    /**
     * GIFs and animated stickers play right in the chat (once their file is here; small ones download
     * by themselves). True when one already playing was put back, so nothing else needs loading.
     */
    private boolean playAnimated(JSONObject media,ImageView img,int width,int height){File full=MediaCache.file(this,media,false);
        if(full.isFile()){android.graphics.drawable.Drawable hit=playingGifs.get(playingKey(full,width,height));if(hit!=null){showAnimated(img,media,hit);return true;}}
        Runnable go=()->decoder.execute(()->{android.graphics.drawable.Drawable d=MediaCache.animated(full,width,height);if(d==null)return;
            playingGifs.put(playingKey(full,width,height),d);img.post(()->{if(img.isAttachedToWindow())showAnimated(img,media,d);});});
        if(full.isFile())go.run();
        else if(MediaCache.hasFull(media)&&PairedService.ready()&&media.optLong("size")<=(15L<<20))MediaCache.fetch(this,media,false,(f,e)->{if(f!=null)go.run();});
        return false;}
    private void showAnimated(ImageView img,JSONObject media,android.graphics.drawable.Drawable d){img.setTag("animated");img.setImageDrawable(d);sharp(img);tileState(img,media,null,null);
        android.graphics.drawable.AnimatedImageDrawable a=(android.graphics.drawable.AnimatedImageDrawable)d;if(!a.isRunning())a.start();}
    /** A shared contact shown as a card (name, number) with Save, instead of a file. */
    private View contactCardView(JSONObject m,JSONObject media,boolean outgoing,ChatTheme theme){int fg=outgoing?theme.onBubble(dark):ink;
        LinearLayout card=vertical();card.setPadding(dp(14),dp(12),dp(14),dp(6));card.setBackground(shape(outgoing?theme.bubble(dark):surface,22));card.setMinimumWidth(dp(230));
        LinearLayout top=row();top.setGravity(Gravity.CENTER_VERTICAL);TextView face=text("?",18,fg,true);face.setGravity(Gravity.CENTER);face.setBackground(oval((fg&0x00ffffff)|0x26000000));
        top.addView(face,new LinearLayout.LayoutParams(dp(44),dp(44)));LinearLayout texts=vertical();texts.setPadding(dp(12),0,dp(4),0);
        TextView name=text("Contact",16,fg,true);name.setMaxWidth(Math.round(getResources().getDisplayMetrics().widthPixels*0.5f));TextView detail=text("Loading…",13,outgoing?fg:muted,false);
        texts.addView(name);texts.addView(detail);top.addView(texts,new LinearLayout.LayoutParams(-2,-2));card.addView(top);
        View rule=new View(this);rule.setBackgroundColor((fg&0x00ffffff)|0x22000000);LinearLayout.LayoutParams rl=new LinearLayout.LayoutParams(-1,Math.max(1,dp(1)/2));rl.topMargin=dp(10);card.addView(rule,rl);
        TextView save=text("Save contact",15,outgoing?fg:BLUE,true);save.setGravity(Gravity.CENTER);save.setPadding(0,dp(10),0,dp(6));card.addView(save,new LinearLayout.LayoutParams(-1,-2));
        VCard[] parsed={null};
        Runnable fill=()->{VCard v=parsed[0];if(v==null||v.empty()){String file=PairedProtocol.string(media,"mediaName");name.setText(file.isEmpty()?"Contact":file);detail.setText("Tap to open");return;}
            name.setText(v.name.isEmpty()?"Contact":v.name);face.setText(PairedProtocol.initial(v.name.isEmpty()?"?":v.name));
            detail.setText(!v.phones.isEmpty()?v.phones.get(0)+(v.phones.size()>1?"  +"+(v.phones.size()-1)+" more":""):!v.emails.isEmpty()?v.emails.get(0):v.org);
            card.setContentDescription("Contact card: "+name.getText()+", "+detail.getText()+". Tap for options.");};
        java.util.function.Consumer<File> read=file->decoder.execute(()->{VCard v=readCard(file);ui.post(()->{parsed[0]=v;fill.run();});});
        File have=MediaCache.file(this,media,false);
        if(have.isFile())read.accept(have);
        else if(PairedService.ready()&&MediaCache.hasFull(media))MediaCache.fetch(this,media,false,(file,err)->{if(file!=null)read.accept(file);else{detail.setText("Tap to load");}});
        else detail.setText("Tap to load");
        card.setOnClickListener(v->{if(parsed[0]!=null&&!parsed[0].empty())contactSheet(media,parsed[0]);else withFile(media,"Getting the contact…",file->{parsed[0]=readCard(file);fill.run();if(!parsed[0].empty())contactSheet(media,parsed[0]);else openExternally(file,media);});});
        save.setOnClickListener(v->{if(parsed[0]!=null&&!parsed[0].empty())saveContact(parsed[0]);else withFile(media,"Getting the contact…",file->{parsed[0]=readCard(file);fill.run();saveContact(parsed[0]);});});
        card.setOnLongClickListener(v->{messageSheet(m);return true;});save.setOnLongClickListener(v->{messageSheet(m);return true;});
        return card;}
    private static VCard readCard(File file){try{byte[] b=java.nio.file.Files.readAllBytes(file.toPath());if(b.length>(512<<10))b=java.util.Arrays.copyOf(b,512<<10);return VCard.parse(new String(b,java.nio.charset.StandardCharsets.UTF_8));}catch(Exception e){return VCard.parse("");}}
    /** Opens the phone's "new contact" screen filled in from the card. */
    private void saveContact(VCard v){if(v==null||v.empty()){toast("This contact card is empty.");return;}
        Intent i=new Intent(android.provider.ContactsContract.Intents.Insert.ACTION).setType(android.provider.ContactsContract.RawContacts.CONTENT_TYPE);
        if(!v.name.isEmpty())i.putExtra(android.provider.ContactsContract.Intents.Insert.NAME,v.name);if(!v.org.isEmpty())i.putExtra(android.provider.ContactsContract.Intents.Insert.COMPANY,v.org);
        String[] phoneKeys={android.provider.ContactsContract.Intents.Insert.PHONE,android.provider.ContactsContract.Intents.Insert.SECONDARY_PHONE,android.provider.ContactsContract.Intents.Insert.TERTIARY_PHONE};
        for(int k=0;k<Math.min(3,v.phones.size());k++)i.putExtra(phoneKeys[k],v.phones.get(k));
        String[] mailKeys={android.provider.ContactsContract.Intents.Insert.EMAIL,android.provider.ContactsContract.Intents.Insert.SECONDARY_EMAIL,android.provider.ContactsContract.Intents.Insert.TERTIARY_EMAIL};
        for(int k=0;k<Math.min(3,v.emails.size());k++)i.putExtra(mailKeys[k],v.emails.get(k));
        try{startActivity(i);}catch(Exception e){toast("No contacts app is available.");}}
    private void contactSheet(JSONObject media,VCard v){LinearLayout content=vertical();TextView title=text(v.name.isEmpty()?"Contact":v.name,20,ink,true);title.setPadding(dp(8),dp(4),dp(8),dp(10));content.addView(title);Dialog[] d=new Dialog[1];
        sheetAction(content,"Save contact",()->{d[0].dismiss();saveContact(v);});
        for(String phone:v.phones)sheetAction(content,"Call "+phone,()->{d[0].dismiss();callNumber(phone);});
        for(String mail:v.emails)sheetAction(content,"Email "+mail,()->{d[0].dismiss();try{startActivity(new Intent(Intent.ACTION_SENDTO,Uri.parse("mailto:"+mail)));}catch(Exception e){toast("No email app is available.");}});
        sheetAction(content,"Open in another app",()->{d[0].dismiss();withFile(media,"Getting the contact…",file->openExternally(file,media));});
        d[0]=sheet(content);}
    private long unreadSince=-1;private boolean unreadJump;private View unreadDivider;private int unreadCount;
    /** New messages from which the "new messages" line offers Catch me up. */
    static final int CATCH_UP_AT=10;
    /** The open Catch me up sheet, for the on-device test. */
    Dialog shownCatchUp;
    /**
     * Catch me up: a few bullet points on what was said in this chat, written on this phone by the summary
     * model (Gemma 3), so the messages never leave it. What's new since you opened the chat when there's
     * enough of it, otherwise the latest messages. First time: the one-time download, on Wi-Fi.
     */
    void catchUp(){String id=chatId;JSONObject c=store.chat(id);if(c==null||!screen.equals("chat"))return;
        LinearLayout content=vertical();Dialog[] d=new Dialog[1];boolean[] open={true};
        LinearLayout top=row();top.setGravity(Gravity.CENTER_VERTICAL);ImageView sp=new ImageView(this);sp.setImageResource(R.drawable.ic_sparkle);sp.setImageTintList(ColorStateList.valueOf(0xffa855f7));
        top.addView(sp,new LinearLayout.LayoutParams(dp(22),dp(22)));TextView title=text("Catch me up",19,ink,true);title.setPadding(dp(10),0,0,0);top.addView(title);content.addView(top);
        TextView body=text("",16,ink,false);body.setTag("catch-up-text");body.setLineSpacing(dp(5),1f);body.setPadding(dp(2),dp(14),dp(2),dp(8));body.setTextIsSelectable(true);content.addView(body);
        TextView note=text("",12,muted,false);note.setTag("catch-up-note");note.setPadding(dp(2),0,dp(2),dp(4));content.addView(note);
        TextView action=text("",15,BLUE,true);action.setTag("catch-up-action");action.setPadding(dp(2),dp(14),dp(2),dp(6));pressable(action);action.setVisibility(View.GONE);content.addView(action);
        // What to summarize: what came since you opened the chat, if there's a fair amount; otherwise the latest.
        List<JSONObject> all=store.messages(id,240);long since=unreadSince;List<JSONObject> fresh=new ArrayList<>();int freshIn=0;
        if(since>0)for(JSONObject m:all)if(PairedProtocol.time(m)>since){fresh.add(m);if(!PairedProtocol.outgoing(m,c))freshIn++;}
        boolean recent=freshIn<3;List<JSONObject> use=recent?all.subList(Math.max(0,all.size()-80),all.size()):fresh;
        Runnable[] run=new Runnable[1],waitForModel=new Runnable[1];
        run[0]=()->{action.setVisibility(View.GONE);int count=Summaries.transcript(use,c,Integer.MAX_VALUE).total;
            body.setText(count==0?"There's nothing here to summarize yet.":"Reading "+(count==1?"1 message":count+" messages")+" on this phone…");note.setText(count==0?"":"This takes a few seconds the first time.");
            if(count==0)return;long began=System.currentTimeMillis();
            Translation.worker.urgent(()->{String said=null,problem=null;
                try{said=Summaries.summarize(this,use,c,()->!open[0]);}
                catch(java.util.concurrent.CancellationException e){return;}
                catch(Summaries.Problem e){problem=e.getMessage();}catch(Exception e){problem="The summary couldn't be finished. Try again.";}
                String s=said,p=problem;int covered=Summaries.lastCovered,total=Summaries.lastTotal;long took=System.currentTimeMillis()-began;
                ui.post(()->{if(!open[0])return;
                    if(p!=null){body.setText(p);note.setText("");action.setText("Try again");action.setOnClickListener(v->run[0].run());action.setVisibility(View.VISIBLE);return;}
                    body.setText(s);
                    note.setText((recent?"The latest messages":"What's new since you opened the chat")+(covered<total?" · the newest "+covered+" of "+total:"")
                        +". Written on this phone by Gemma in "+Math.max(1,Math.round(took/1000f))+" s. It can get things wrong.");});});};
        waitForModel[0]=()->{if(!open[0])return;if(SummaryModel.ready(this)){run[0].run();return;}note.setText(SummaryModel.status(this));
            action.setVisibility(SummaryModel.pending(this)?View.GONE:View.VISIBLE);ui.postDelayed(waitForModel[0],2000);};
        if(SummaryModel.ready(this))run[0].run();
        else if(!SummaryModel.supported()){body.setText("This phone's processor can't run summaries.");}
        else{body.setText("Summaries are written on this phone, so your messages never leave it. That takes a one-time "+SummaryModel.SIZE_LABEL+" download of Gemma 3, a model from Google, on Wi-Fi.");
            action.setText("Download ("+SummaryModel.SIZE_LABEL+")");action.setVisibility(View.VISIBLE);
            action.setOnClickListener(v->{try{SummaryModel.start(this);toast("Downloading on Wi-Fi. You can close this; it'll be ready when you come back.");}catch(Exception e){toast(e.getMessage()==null?"Couldn't start the download.":e.getMessage());}waitForModel[0].run();});
            if(SummaryModel.pending(this))waitForModel[0].run();else note.setText(SummaryModel.status(this));}
        d[0]=sheet(content);shownCatchUp=d[0];
        d[0].setOnDismissListener(x->{open[0]=false;ui.removeCallbacks(waitForModel[0]);if(shownCatchUp==d[0])shownCatchUp=null;});}
    /** Settings → Messages → Catch-me-up summaries: the model, downloaded or not, and removing it. */
    void summarySettings(){LinearLayout box=vertical();box.setPadding(dp(20),dp(4),dp(20),0);
        box.addView(text("Catch me up writes a few lines on what was said in a chat. Find it in a chat's ⋮ menu, or on the \"new messages\" line when there are ten or more.\n\n"
            +"It runs on this phone with Gemma 3, a model from Google, so your messages never leave it. The model is a one-time "+SummaryModel.SIZE_LABEL+" download, on Wi-Fi.",14,ink,false));
        TextView st=text(SummaryModel.status(this),14,muted,false);st.setPadding(0,dp(12),0,0);box.addView(st);
        AlertDialog.Builder b=new AlertDialog.Builder(this).setTitle("Catch-me-up summaries").setView(box).setNegativeButton("Close",null);
        if(SummaryModel.ready(this)||SummaryModel.stored(this))b.setNeutralButton("Remove model",(x,w)->{SummaryModel.remove(this);toast("Summary model removed.");settings();});
        if(!SummaryModel.ready(this)&&!SummaryModel.pending(this)&&SummaryModel.supported())b.setPositiveButton("Download",(x,w)->{try{SummaryModel.start(this);toast("Downloading on Wi-Fi.");}catch(Exception e){toast(e.getMessage()==null?"Couldn't start the download.":e.getMessage());}settings();});
        b.show();}
    /** "3 new messages", across the chat where the unread ones start. */
    private View newMessagesLine(int count){LinearLayout r=row();r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(dp(8),dp(14),dp(8),dp(10));
        View left=new View(this);left.setBackgroundColor((BLUE&0x00ffffff)|0x66000000);r.addView(left,new LinearLayout.LayoutParams(0,Math.max(1,dp(1)),1));
        TextView t=text(count==1?"1 new message":count+" new messages",12,BLUE,true);t.setPadding(dp(10),0,dp(10),0);r.addView(t);
        // Lots to read: a summary of them, one tap away.
        if(count>=CATCH_UP_AT&&SummaryModel.supported()){TextView up=text("Catch me up",12,BLUE,true);up.setTag("catch-up-chip");up.setPadding(dp(10),dp(4),dp(10),dp(4));up.setBackground(shape((BLUE&0x00ffffff)|0x22000000,12));pressDim(up);
            up.setContentDescription("Catch me up on "+count+" new messages");up.setOnClickListener(v->catchUp());LinearLayout.LayoutParams ul=new LinearLayout.LayoutParams(-2,-2);ul.setMarginEnd(dp(10));r.addView(up,ul);}
        View right=new View(this);right.setBackgroundColor((BLUE&0x00ffffff)|0x66000000);r.addView(right,new LinearLayout.LayoutParams(0,Math.max(1,dp(1)),1));return r;}
    /** Photos and videos sent together: a grid of up to four in one rounded block, "+N" on the last when there are more. */
    /** A grid of photos: two side by side, three, or four with "+N" for the rest. owners, when not null, is each photo's own message. */
    private View albumView(JSONObject m,List<JSONObject> parts,boolean outgoing,List<JSONObject> owners){
        if(parts.size()>4&&PairedService.ready())for(JSONObject hidden:parts.subList(4,parts.size()))
            if(PairedProtocol.mediaKind(hidden).equals("image")&&MediaCache.needsPhone(hidden)&&!PairedService.missingOnPhone(this,hidden)&&(fullPhotos()||!MediaCache.hasThumbnail(hidden))&&!MediaCache.file(this,hidden,false).isFile())PairedService.requestFullMedia(hidden,false,(v,e)->{});
        int width=Math.round(getResources().getDisplayMetrics().widthPixels*0.66f),gap=dp(3),half=(width-gap)/2,n=parts.size();
        LinearLayout line=row();line.setGravity(outgoing?Gravity.END:Gravity.START);LinearLayout grid=vertical();
        grid.setOutlineProvider(new ViewOutlineProvider(){@Override public void getOutline(View v,Outline o){o.setRoundRect(0,0,v.getWidth(),v.getHeight(),dp(20));}});grid.setClipToOutline(true);
        if(n==2){int h=Math.round(width*0.62f);LinearLayout r=row();r.addView(albumCell(m,parts,owners,0,0),new LinearLayout.LayoutParams(half,h));
            LinearLayout.LayoutParams second=new LinearLayout.LayoutParams(half,h);second.setMarginStart(gap);r.addView(albumCell(m,parts,owners,1,0),second);grid.addView(r);}
        else if(n==3){grid.addView(albumCell(m,parts,owners,0,0),new LinearLayout.LayoutParams(width,Math.round(width*0.56f)));int h=Math.round(half*0.9f);
            LinearLayout r=row();LinearLayout.LayoutParams rl=new LinearLayout.LayoutParams(-1,-2);rl.topMargin=gap;r.addView(albumCell(m,parts,owners,1,0),new LinearLayout.LayoutParams(half,h));
            LinearLayout.LayoutParams third=new LinearLayout.LayoutParams(half,h);third.setMarginStart(gap);r.addView(albumCell(m,parts,owners,2,0),third);grid.addView(r,rl);}
        else for(int rr=0;rr<2;rr++){LinearLayout r=row();LinearLayout.LayoutParams rl=new LinearLayout.LayoutParams(-1,-2);if(rr>0)rl.topMargin=gap;
            for(int col=0;col<2;col++){int i=rr*2+col;LinearLayout.LayoutParams cl=new LinearLayout.LayoutParams(half,half);if(col>0)cl.setMarginStart(gap);r.addView(albumCell(m,parts,owners,i,i==3&&n>4?n-4:0),cl);}
            grid.addView(r,rl);}
        line.addView(grid,new LinearLayout.LayoutParams(width,-2));return line;}
    private View albumCell(JSONObject album,List<JSONObject> parts,List<JSONObject> owners,int i,int more){JSONObject media=parts.get(i),m=owners==null?album:owners.get(more>0&&parts.size()>4?3:i);boolean video=PairedProtocol.mediaKind(media).equals("video");
        FrameLayout cell=new FrameLayout(this);cell.setTag("album");cell.setBackgroundColor(surface);ImageView img=new ImageView(this);img.setScaleType(ImageView.ScaleType.CENTER_CROP);cell.addView(img,new FrameLayout.LayoutParams(-1,-1));
        if(video&&more==0){ImageView play=new ImageView(this);play.setImageResource(R.drawable.ic_play);play.setPadding(dp(10),dp(10),dp(9),dp(10));play.setBackground(oval(0x8C000000));cell.addView(play,new FrameLayout.LayoutParams(dp(40),dp(40),Gravity.CENTER));}
        TextView state=text("",11,Color.WHITE,false);state.setPadding(dp(8),dp(4),dp(8),dp(4));state.setBackground(shape(0x99000000,10));state.setVisibility(View.GONE);
        FrameLayout.LayoutParams sl=new FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);sl.bottomMargin=dp(8);cell.addView(state,sl);img.setTag(R.id.tile_state,state);
        if(more>0){TextView plus=text("+"+more,26,Color.WHITE,true);plus.setGravity(Gravity.CENTER);plus.setBackgroundColor(0x8C000000);cell.addView(plus,new FrameLayout.LayoutParams(-1,-1));}
        cell.setContentDescription((video?"Video ":"Photo ")+(i+1)+" of "+parts.size()+(more>0?", and "+more+" more":"")+". Tap to open.");
        cell.setOnClickListener(v->openMedia(more>0&&parts.size()>4?parts.get(3):media));cell.setOnLongClickListener(v->{messageSheet(m);return true;});
        cell.post(()->loadPreview(media,img,video,Math.max(1,cell.getWidth()),Math.max(1,cell.getHeight())));return cell;}
    private InlineVideo inline;private boolean inlineSeen;private String pendingInline="";
    /** Tap a video: it plays right in its tile (downloading first if needed). Tap again to pause. */
    private void playInline(JSONObject media,FrameLayout box,ImageView img,View badge){String key=mediaKey(media);
        if(inline!=null&&inline.key.equals(key)){inline.attach(box,badge);inline.toggle();return;}
        if(inline!=null){inline.release();inline=null;}
        File have=MediaCache.file(this,media,false);if(have.isFile()){startInline(media,box,badge,have);return;}
        if(!PairedService.ready()){toast("Connect to Google Messages to download the video.");return;}
        if(!MediaCache.hasFull(media)){openMedia(media);return;}
        tileState(img,media,"Loading video…",null);pendingInline=key;
        MediaCache.fetch(this,media,false,(file,err)->{if(file==null){tileState(img,media,"Couldn't load • Tap for details",err);return;}tileState(img,media,null,null);
            if(!key.equals(pendingInline)||!screen.equals("chat")||!box.isAttachedToWindow())return;pendingInline="";startInline(media,box,badge,file);});}
    private void startInline(JSONObject media,FrameLayout box,View badge,File file){
        inline=new InlineVideo(this,mediaKey(media),file,MediaCache.mime(media),false,new InlineVideo.Host(){
            @Override public void fullScreen(InlineVideo v){int at=v.position();boolean quiet=v.muted();v.pause();
                Intent play=VideoPlayerActivity.open(PairedActivity.this,v.file,v.mime,displayName(media)).putExtra(VideoPlayerActivity.AT,at).putExtra(VideoPlayerActivity.MUTED,quiet);
                if(bubble())play.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);startActivity(play);}
            @Override public void failed(InlineVideo v,String why){Diagnostics.badFile(v.file,why);v.release();if(inline==v)inline=null;openMedia(media);}});
        inline.attach(box,badge);}
    private void stopInline(){if(inline!=null){inline.release();inline=null;}pendingInline="";}
    private static final int STICKER_DP=150;
    /** A sticker's size on screen: STICKER_DP on its longest side, keeping its shape. */
    private int[] stickerSize(long w,long h){int side=dp(STICKER_DP);if(w<=0||h<=0)return new int[]{side,side};
        return w>=h?new int[]{side,Math.max(dp(40),Math.round(side*h/(float)w))}:new int[]{Math.max(dp(40),Math.round(side*w/(float)h)),side};}
    private void stickerStyle(FrameLayout box,ImageView img){box.setBackground(null);box.setClipToOutline(false);img.setScaleType(ImageView.ScaleType.FIT_CENTER);box.setContentDescription("Sticker. Tap to view.");}
    /** A picture that turned out to be see-through once decoded: drop the photo frame and shrink to sticker size. */
    private void becomeSticker(ImageView img,Bitmap b){if(!(img.getParent() instanceof FrameLayout))return;FrameLayout box=(FrameLayout)img.getParent();if("album".equals(box.getTag()))return;
        if(box.getBackground()==null)return;stickerStyle(box,img);ViewGroup.LayoutParams lp=box.getLayoutParams();if(lp==null)return;
        int[] sz=stickerSize(b.getWidth(),b.getHeight());lp.width=sz[0];lp.height=sz[1];box.setLayoutParams(lp);}
    /** A tiny preview is blurred while the full photo loads, instead of showing as big blocks. */
    private void soft(ImageView img){float r=dp(18);img.setRenderEffect(android.graphics.RenderEffect.createBlurEffect(r,r,android.graphics.Shader.TileMode.CLAMP));}
    private void sharp(ImageView img){img.setRenderEffect(null);}
    /** Why a photo couldn't load, by attachment, so tapping it can explain and retry. */
    private final Map<String,String> mediaErrors=new HashMap<>();
    private static String mediaKey(JSONObject media){return media.optString("_message")+":"+media.optInt("_index",-1);}
    private void tileState(ImageView img,JSONObject media,String label,String error){Object tag=img.getTag(R.id.tile_state);if(!(tag instanceof TextView))return;TextView state=(TextView)tag;
        if(error!=null)mediaErrors.put(mediaKey(media),error);else if(label==null)mediaErrors.remove(mediaKey(media));
        if(label==null){state.setVisibility(View.GONE);return;}state.setText(label);state.setVisibility(View.VISIBLE);}
    private void mediaProblem(JSONObject media,String problem,ImageView img,boolean video,FrameLayout box){
        new AlertDialog.Builder(this).setTitle("This photo didn't load").setMessage(problem+"\n\nRetry asks your phone to send it again.")
            .setPositiveButton("Retry",(d,w)->{mediaErrors.remove(mediaKey(media));tileState(img,media,"Getting photo from your phone…",null);
                if(MediaCache.needsPhone(media))PairedService.requestFullMedia(media,true,(v,e)->{if(!e.isEmpty())tileState(img,media,"Couldn't get this photo • Tap for details",e);else waitForPhone(img,media,MediaCache.hasThumbnail(media));});
                else loadPreview(media,img,video,box.getWidth(),box.getHeight());})
            .setNegativeButton("Close",null).show();}
    /** Photos open in the viewer; videos, audio and files open in another app. */
    private void openMedia(JSONObject media){
        if(PairedProtocol.mediaKind(media).equals("image")){viewer(media);return;}
        if(PairedProtocol.mediaKind(media).equals("video")){withFile(media,"Downloading the video…",file->{Intent play=VideoPlayerActivity.open(this,file,MediaCache.mime(media),displayName(media));
            // From a bubble, play full screen rather than inside the small bubble window.
            if(bubble())play.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);startActivity(play);});return;}
        withFile(media,"Downloading…",file->openExternally(file,media));
    }
    private interface FileAction{void run(File file);}
    /** Downloads (or reuses) the full attachment, showing a cancellable wait for anything not cached. */
    private void withFile(JSONObject media,String waiting,FileAction action){
        File cached=MediaCache.file(this,media,false);if(cached.isFile()){action.run(cached);return;}
        if(!PairedService.ready()){toast("Connect to Google Messages to download this attachment.");return;}
        boolean[] cancelled={false};ProgressBar spinner=new ProgressBar(this);spinner.setPadding(0,dp(16),0,dp(16));
        boolean ask=MediaCache.needsPhone(media);
        AlertDialog wait=new AlertDialog.Builder(this).setMessage(ask?"Getting it from your phone…":waiting).setView(spinner).setNegativeButton("Cancel",(d,w)->cancelled[0]=true).show();
        if(ask){PairedService.requestFullMedia(media,true,(v,e)->{if(!e.isEmpty()&&!cancelled[0]){cancelled[0]=true;wait.dismiss();error(e);}});
            awaitFull(media,60_000,updated->{if(cancelled[0])return;if(updated==null){wait.dismiss();toast("Your phone hasn't sent it yet. Try again in a moment.");return;}
                MediaCache.fetch(this,updated,false,(file,error)->{if(cancelled[0])return;wait.dismiss();if(file==null){error(error);return;}action.run(file);});});
            return;}
        if(!MediaCache.hasFull(media)){wait.dismiss();toast("This attachment wasn't sent with download details.");return;}
        MediaCache.fetch(this,media,false,(file,error)->{if(cancelled[0])return;wait.dismiss();if(file==null){error(error);return;}action.run(file);});
    }
    private Uri shareUri(File file,JSONObject media){return MediaProvider.uri(file,displayName(media));}
    private String displayName(JSONObject media){String name=PairedProtocol.string(media,"mediaName");
        return name.isEmpty()?"Message-"+new SimpleDateFormat("yyyyMMdd-HHmmss",Locale.US).format(new Date())+"."+MediaCache.extension(media):name;}
    private void openExternally(File file,JSONObject media){
        Intent view=new Intent(Intent.ACTION_VIEW).setDataAndType(shareUri(file,media),MediaCache.mime(media)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try{startActivity(view);}catch(Exception e){toast("No app on this phone can open this kind of file. Try Share instead.");}
    }
    private void share(File file,JSONObject media){Uri uri=shareUri(file,media);
        Intent send=new Intent(Intent.ACTION_SEND).setType(MediaCache.mime(media)).putExtra(Intent.EXTRA_STREAM,uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(ClipData.newRawUri(displayName(media),uri));startActivity(Intent.createChooser(send,"Share"));}
    /** Copies into Pictures, Movies or Downloads → "Message Center", where the gallery and Files apps can see it. */
    private void saveToPhone(File file,JSONObject media){String kind=PairedProtocol.mediaKind(media),mime=MediaCache.mime(media);
        decoder.execute(()->{String where;Uri collection;
            if(kind.equals("image")){collection=MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);where=Environment.DIRECTORY_PICTURES;}
            else if(kind.equals("video")){collection=MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);where=Environment.DIRECTORY_MOVIES;}
            else {collection=MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);where=Environment.DIRECTORY_DOWNLOADS;}
            ContentValues v=new ContentValues();v.put(MediaStore.MediaColumns.DISPLAY_NAME,displayName(media));v.put(MediaStore.MediaColumns.MIME_TYPE,mime);
            v.put(MediaStore.MediaColumns.RELATIVE_PATH,where+"/Message Center");v.put(MediaStore.MediaColumns.IS_PENDING,1);
            String result;Uri item=null;
            try{item=getContentResolver().insert(collection,v);if(item==null)throw new java.io.IOException("insert");
                try(java.io.InputStream in=new java.io.FileInputStream(file);java.io.OutputStream out=getContentResolver().openOutputStream(item)){if(out==null)throw new java.io.IOException("open");in.transferTo(out);}
                v.clear();v.put(MediaStore.MediaColumns.IS_PENDING,0);getContentResolver().update(item,v,null,null);result="Saved to "+where+"/Message Center";}
            catch(Exception e){if(item!=null)getContentResolver().delete(item,null,null);result="Could not save it to your phone.";}
            String r=result;ui.post(()->toast(r));});}
    /** Full screen, pinch or double-tap to zoom. Shows the preview at once and the full photo when it arrives. */
    /** The open full-screen viewer: its views, which picture of the chat it shows, and that picture's file. */
    /** The viewer on screen, for the on-device test. */
    private Viewer shownViewer;
    private static final class Viewer { Dialog d; FrameLayout box; ZoomImageView image; ProgressBar spinner; TextView note,counter; ImageView play; List<JSONObject> gallery; int index,gen; File full; }
    /** Full-screen photos (and video posters) for this chat: pinch to zoom, swipe sideways for the next or previous one. */
    private void viewer(JSONObject start){Viewer v=new Viewer();
        // Every photo and video in this chat, oldest first, so swiping goes the way the chat reads.
        v.gallery=new ArrayList<>();
        if(!chatId.isEmpty()){List<JSONObject> msgs=store.mediaMessages(chatId,500);java.util.Collections.reverse(msgs);
            for(JSONObject m:msgs)for(JSONObject a:PairedProtocol.media(m)){String k=PairedProtocol.mediaKind(a);if(k.equals("image")||k.equals("video"))v.gallery.add(a);}}
        String key=mediaKey(start);v.index=-1;for(int i=0;i<v.gallery.size();i++)if(mediaKey(v.gallery.get(i)).equals(key)){v.index=i;break;}
        if(v.index<0){v.gallery.clear();v.gallery.add(start);v.index=0;}
        v.d=new Dialog(this,android.R.style.Theme_Black_NoTitleBar_Fullscreen);v.box=new FrameLayout(this);v.box.setBackgroundColor(Color.BLACK);
        v.image=new ZoomImageView(this);v.box.addView(v.image,new FrameLayout.LayoutParams(-1,-1));
        v.spinner=new ProgressBar(this);v.box.addView(v.spinner,new FrameLayout.LayoutParams(dp(48),dp(48),Gravity.CENTER));
        v.play=new ImageView(this);v.play.setImageResource(R.drawable.ic_play);v.play.setPadding(dp(22),dp(22),dp(20),dp(22));v.play.setBackground(oval(0x8C000000));v.play.setContentDescription("Play video");
        v.play.setOnClickListener(x->{JSONObject media=v.gallery.get(v.index);withFile(media,"Downloading the video…",file->startActivity(VideoPlayerActivity.open(this,file,MediaCache.mime(media),displayName(media))));});
        v.box.addView(v.play,new FrameLayout.LayoutParams(dp(76),dp(76),Gravity.CENTER));
        v.note=text("",14,Color.WHITE,false);v.note.setPadding(dp(14),dp(8),dp(14),dp(8));v.note.setBackground(shape(0x99000000,16));v.note.setVisibility(View.GONE);
        FrameLayout.LayoutParams nl=new FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);nl.bottomMargin=dp(48);v.box.addView(v.note,nl);
        LinearLayout bar=row();bar.setPadding(dp(8),dp(36),dp(8),dp(20));
        bar.setBackground(new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0x99000000,0x00000000}));
        bar.addView(icon(R.drawable.ic_close,Color.WHITE,"Close",v.d::dismiss));
        v.counter=text("",14,0xCCFFFFFF,false);v.counter.setPadding(dp(8),0,0,0);bar.addView(v.counter,new LinearLayout.LayoutParams(0,-2,1));
        for(String a:new String[]{"Save","Share"}){TextView t=text(a,16,Color.WHITE,true);t.setPadding(dp(14),dp(10),dp(14),dp(10));
            t.setOnClickListener(x->{JSONObject media=v.gallery.get(v.index);File have=v.full!=null?v.full:MediaCache.file(this,media,false);
                if(!have.isFile()){if(PairedProtocol.mediaKind(media).equals("video"))withFile(media,"Downloading the video…",file->{if(a.equals("Save"))saveToPhone(file,media);else share(file,media);});else toast("Still downloading…");return;}
                if(a.equals("Save"))saveToPhone(have,media);else share(have,media);});bar.addView(t);}
        v.box.addView(bar,new FrameLayout.LayoutParams(-1,-2,Gravity.TOP));
        // The window reaches under the status bar, camera cutout and navigation bar: Close, Save and Share stay below them.
        v.box.setOnApplyWindowInsetsListener((x,insets)->{android.graphics.Insets b=android.graphics.Insets.max(insets.getInsetsIgnoringVisibility(WindowInsets.Type.systemBars()),insets.getInsets(WindowInsets.Type.displayCutout()));
            bar.setPadding(dp(8)+b.left,Math.max(dp(36),dp(12)+b.top),dp(8)+b.right,dp(20));nl.bottomMargin=dp(48)+b.bottom;v.note.setLayoutParams(nl);return insets;});
        v.image.setOnTap(()->bar.setVisibility(bar.getVisibility()==View.VISIBLE?View.GONE:View.VISIBLE));
        v.image.setSwipe(new ZoomImageView.Swipe(){
            @Override public boolean can(int dir){int next=v.index+dir;return next>=0&&next<v.gallery.size();}
            @Override public void go(int dir){v.index+=dir;viewerShow(v);}});
        v.d.setOnDismissListener(x->{v.gen++;if(shownViewer==v)shownViewer=null;});shownViewer=v;
        v.d.setContentView(v.box);v.d.show();v.box.requestApplyInsets();viewerShow(v);}
    /** Shows the gallery's current picture: its preview at once, then the full photo (or a play button for a video). */
    private void viewerShow(Viewer v){int g=++v.gen;JSONObject media=v.gallery.get(v.index);boolean video=PairedProtocol.mediaKind(media).equals("video");v.full=null;
        v.counter.setText(v.gallery.size()>1?(v.index+1)+" of "+v.gallery.size():"");v.note.setVisibility(View.GONE);
        v.play.setVisibility(video?View.VISIBLE:View.GONE);v.spinner.setVisibility(video?View.GONE:View.VISIBLE);v.image.setImageDrawable(null);sharp(v.image);
        File thumb=MediaCache.file(this,media,true),file=MediaCache.file(this,media,false);int side=Math.round(getResources().getDisplayMetrics().widthPixels*0.66f);
        decoder.execute(()->{Bitmap pre=video&&file.isFile()?MediaCache.decode(file,2560,true):null;boolean tiny=false;
            if(pre==null&&thumb.isFile()){pre=MediaCache.decode(thumb,side,false);tiny=pre!=null&&MediaCache.tiny(thumb);}
            Bitmap shown=pre;boolean soft=tiny;ui.post(()->{if(v.gen!=g||shown==null)return;if(video||v.image.getDrawable()==null){v.image.setImageBitmap(shown);if(soft)soft(v.image);}});});
        if(video){if(file.isFile())v.full=file;return;}
        if(!file.isFile()&&!PairedService.ready()){v.spinner.setVisibility(View.GONE);viewerNote(v,"Connect to Google Messages to download the full photo.");return;}
        if(!MediaCache.hasFull(media)&&!file.isFile()){viewerNote(v,"Getting the full photo from your phone…");
            PairedService.requestFullMedia(media,true,(x,e)->{if(!e.isEmpty()&&v.gen==g){viewerNote(v,e);v.spinner.setVisibility(View.GONE);}});
            awaitFull(media,45_000,updated->{if(v.gen!=g)return;
                if(updated==null){v.spinner.setVisibility(View.GONE);viewerNote(v,PairedService.missingOnPhone(this,media)?"Your phone doesn't seem to have this photo any more.":thumb.isFile()?"Your phone hasn't sent the full photo yet. Showing the preview.":"Your phone hasn't sent this photo yet.");if(thumb.isFile())v.full=thumb;return;}
                v.note.setVisibility(View.GONE);viewerFull(v,updated,g);});
            return;}
        viewerFull(v,media,g);}
    private void viewerNote(Viewer v,String text){v.note.setText(text);v.note.setVisibility(View.VISIBLE);}
    private void viewerFull(Viewer v,JSONObject media,int g){
        MediaCache.fetch(this,media,false,(file,error)->{if(v.gen!=g)return;if(file==null){v.spinner.setVisibility(View.GONE);viewerNote(v,error);return;}v.full=file;
            decoder.execute(()->{android.graphics.drawable.Drawable moving=MediaCache.animated(file,0,0);Bitmap b=moving!=null?null:MediaCache.decode(file,2560,false);String what=b==null&&moving==null?MediaCache.describe(file):"";
                ui.post(()->{if(v.gen!=g)return;v.spinner.setVisibility(View.GONE);
                    if(moving!=null){v.image.setImageDrawable(moving);sharp(v.image);((android.graphics.drawable.AnimatedImageDrawable)moving).start();}
                    else if(b!=null){v.image.setImageBitmap(b);sharp(v.image);}else if(v.d.isShowing())photoProblem(file,media,what);});});});}
    private void awaitFull(JSONObject media,long timeout,java.util.function.Consumer<JSONObject> done){long until=android.os.SystemClock.uptimeMillis()+timeout;String id=media.optString("_message");int index=media.optInt("_index",-1);
        Runnable[] check=new Runnable[1];check[0]=()->{JSONObject m=store.message(id);
            if(m!=null)for(JSONObject part:PairedProtocol.media(m))if(part.optInt("_index",-2)==index&&MediaCache.hasFull(part)){done.accept(part);return;}
            if(android.os.SystemClock.uptimeMillis()>until){done.accept(null);return;}ui.postDelayed(check[0],1500);};
        ui.postDelayed(check[0],1500);}
    /** The full photo arrived but won't display: keep the preview on screen and say what the file is. */
    private void photoProblem(File file,JSONObject media,String what){
        android.util.Log.w("MessageCenter","Full photo won't decode: "+what+", sent as "+MediaCache.mime(media));Diagnostics.badFile(file,what+", sent as "+MediaCache.mime(media)+(HeifDecoder.lastProblem.isEmpty()?"":", "+HeifDecoder.lastProblem));
        boolean broken=what.contains("empty")||what.contains("web page")||what.contains("unrecognized");
        // A broken download is thrown away so opening the photo again fetches it fresh.
        if(broken&&file.delete())MediaCache.forget(file);
        AlertDialog.Builder b=new AlertDialog.Builder(this).setTitle("Can't show this photo").setPositiveButton("OK",null)
            .setMessage(broken?"The download didn't contain a photo ("+what+"). Open it again to retry.":"It downloaded ("+what+"), but Android couldn't display it. Share opens it in another app, such as Photos.");
        if(!broken)b.setNeutralButton("Share",(x,y)->share(file,media));b.setNegativeButton("Report…",(x,y)->reportProblem("A picture wouldn't open"));
        b.show();
    }
    private static final int TAKE_PHOTO=43;private File pendingCapture;
    /**
     * ⊕ → Song playing: a link to the song playing on this phone (in Spotify, YouTube Music, or any
     * app) goes into the message box; sent to someone on another app, it then changes to theirs.
     * The first time, Android's notification access has to be turned on (only to see what's playing).
     */
    private void shareNowPlaying(){
        if(!NowPlaying.allowed(this)){new AlertDialog.Builder(this).setTitle("See what's playing")
            .setMessage("Android only tells an app which song is playing if it has notification access. Turn it on for \"Message Center: song playing\". Android will warn that it could read your notifications; Message Center only asks what's playing, when you tap Song playing.")
            .setPositiveButton("Turn on",(x,y)->{Intent open=new Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,NowPlaying.access(this).flattenToString());
                try{startActivity(open);}catch(Exception e){try{startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));}catch(Exception ignored){toast("Open Android's settings → Notifications → Device & app notifications.");}}})
            .setNegativeButton("Cancel",null).show();return;}
        NowPlaying.Song song=NowPlaying.current(this);if(song==null){toast("Nothing is playing right now.");return;}
        String id=chatId,label=song.title+(song.artist.isEmpty()?"":" by "+song.artist);MusicLinks.App mine=MusicApps.chosen(this,false);
        showMusicNote("Finding "+label+"\u2026",false);
        new Thread(()->{String link=NowPlaying.link(getApplicationContext(),song,mine);ui.post(()->{
            if(composer==null||!screen.equals("chat")||!chatId.equals(id))return;
            if(link==null){showMusicNote("Couldn't find a link for "+label,false);return;}
            Editable box=composer.getText();box.append((box.length()>0&&!Character.isWhitespace(box.charAt(box.length()-1))?" ":"")+link);composer.setSelection(composer.length());
            showMusicNote("Added "+label,false);});},"song-playing").start();}
    /** ⊕ button: a panel with Photos & videos (Android's photo picker, no storage permission), Camera, Files, Location, Contact, Text on arrival and Song playing. */
    private void attach(){LinearLayout content=vertical();Dialog[] d=new Dialog[1];LinearLayout tiles=row();tiles.setGravity(Gravity.CENTER);
        attachTile(tiles,R.drawable.ic_gallery,"Photos & videos",()->{d[0].dismiss();pickMedia();});
        attachTile(tiles,R.drawable.ic_camera,"Camera",()->{d[0].dismiss();takePhoto();});
        attachTile(tiles,R.drawable.ic_file,"Files",()->{d[0].dismiss();pickFiles();});
        attachTile(tiles,R.drawable.ic_place,"Location",()->{d[0].dismiss();shareLocation();});
        content.addView(tiles,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout more=row();more.setGravity(Gravity.CENTER);
        attachTile(more,R.drawable.ic_contact,"Contact",()->{d[0].dismiss();pickContact();});
        attachTile(more,R.drawable.ic_arrive,"Text on arrival",()->{d[0].dismiss();arrivalText(chatId);});
        attachTile(more,R.drawable.ic_play,"Song playing",()->{d[0].dismiss();shareNowPlaying();});
        attachTile(more,R.drawable.ic_gif,"GIF",()->{d[0].dismiss();gifSheet();});
        content.addView(more,new LinearLayout.LayoutParams(-1,-2));d[0]=sheet(content);}
    // ---- GIFs (GIPHY) ----
    private static final java.util.concurrent.ExecutorService gifLoads=CpuUse.pool("gif-load",4);
    /** The open GIF sheet, for the on-device test. */
    Dialog shownGifSheet;
    /**
     * The GIF button (or ⊕ → GIF): what's trending on GIPHY, a search box, and a grid of GIFs. Tapping one
     * adds it to the message like a photo, to send with or without words. A text (SMS/MMS) chat gets a
     * smaller GIF, since carriers take much less than RCS. First time: how to get the free GIPHY key.
     */
    void gifSheet(){if(composer==null||!screen.equals("chat"))return;
        if(GifSearch.key(this).isEmpty()){gifKey(true);return;}
        String forChat=chatId;JSONObject c=store.chat(forChat);boolean small=c!=null&&!PairedProtocol.rcs(c);
        LinearLayout content=vertical();Dialog[] d=new Dialog[1];boolean[] open={true};int[] gen={0},offset={0};String[] words={""};
        LinearLayout top=row();top.addView(text("GIFs",18,ink,true),new LinearLayout.LayoutParams(0,-2,1));
        // GIPHY asks that anything using its search say so where it's used.
        TextView powered=text("Powered by GIPHY",12,muted,true);powered.setTag("gif-attribution");top.addView(powered);content.addView(top);
        EditText search=input("Search GIPHY");search.setSingleLine(true);search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);search.setTag("gif-search");search.setBackground(shape(surface,22));
        LinearLayout.LayoutParams sl=new LinearLayout.LayoutParams(-1,-2);sl.topMargin=dp(10);content.addView(search,sl);
        TextView status=text("Loading…",13,muted,false);status.setPadding(dp(4),dp(10),dp(4),dp(6));status.setTag("gif-status");content.addView(status);
        ScrollView sc=new ScrollView(this);sc.setVerticalScrollBarEnabled(false);LinearLayout grid=vertical();grid.setTag("gif-grid");sc.addView(grid);
        content.addView(sc,new LinearLayout.LayoutParams(-1,Math.round(getResources().getDisplayMetrics().heightPixels*0.45f)));
        java.util.function.Consumer<GifSearch.Gif> pick=g->{d[0].dismiss();addGif(g,forChat);};
        Runnable[] load=new Runnable[1];
        load[0]=()->{int mine=++gen[0];int off=offset[0];String q=words[0];if(off==0)grid.removeAllViews();status.setText(off==0?"Loading…":"Loading more…");status.setVisibility(View.VISIBLE);
            gifLoads.execute(()->{List<GifSearch.Gif> found;String problem=null;
                try{found=GifSearch.find(this,q,off,small);}catch(Exception e){found=new ArrayList<>();problem=e instanceof GifSearch.Problem?e.getMessage():"Couldn't load GIFs.";}
                List<GifSearch.Gif> f=found;String p=problem;
                ui.post(()->{if(!open[0]||mine!=gen[0])return;
                    if(p!=null){status.setText(p);return;}
                    if(f.isEmpty()&&off==0){status.setText(q.isEmpty()?"Nothing's trending right now.":"No GIFs for “"+q+"”.");return;}
                    status.setVisibility(View.GONE);gifRows(grid,f,pick,open);
                    if(f.size()>=GifSearch.PAGE){TextView more=text("More GIFs",15,BLUE,true);more.setGravity(Gravity.CENTER);more.setPadding(0,dp(14),0,dp(14));pressable(more);
                        more.setOnClickListener(v->{grid.removeView(more);offset[0]+=GifSearch.PAGE;load[0].run();});grid.addView(more,new LinearLayout.LayoutParams(-1,-2));}});});};
        // Searches as you type (after a pause, as GIPHY's free key allows 100 searches an hour), or at once with the keyboard's search key.
        Runnable searchNow=()->{String q=search.getText().toString().trim();if(q.equals(words[0])&&gen[0]>0)return;words[0]=q;offset[0]=0;load[0].run();};
        search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int b,int c2){}public void onTextChanged(CharSequence s,int a,int b,int c2){ui.removeCallbacks(searchNow);ui.postDelayed(searchNow,900);}public void afterTextChanged(Editable e){}});
        search.setOnEditorActionListener((v,action,e)->{ui.removeCallbacks(searchNow);searchNow.run();InputMethodManager im=getSystemService(InputMethodManager.class);if(im!=null)im.hideSoftInputFromWindow(v.getWindowToken(),0);return true;});
        d[0]=sheet(content,WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);shownGifSheet=d[0];
        d[0].setOnDismissListener(x->{open[0]=false;ui.removeCallbacks(searchNow);if(shownGifSheet==d[0])shownGifSheet=null;
            for(View v:allViews(grid))if(v instanceof ImageView&&((ImageView)v).getDrawable() instanceof android.graphics.drawable.AnimatedImageDrawable)((android.graphics.drawable.AnimatedImageDrawable)((ImageView)v).getDrawable()).stop();});
        load[0].run();}
    /** Every view under root. */
    private static List<View> allViews(View root){List<View> out=new ArrayList<>();java.util.ArrayDeque<View> q=new java.util.ArrayDeque<>();q.add(root);
        while(!q.isEmpty()){View v=q.poll();out.add(v);if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++)q.add(((ViewGroup)v).getChildAt(i));}return out;}
    /** GIFs three to a row, each loading (and playing) on its own. */
    private void gifRows(LinearLayout grid,List<GifSearch.Gif> gifs,java.util.function.Consumer<GifSearch.Gif> pick,boolean[] open){int gap=dp(4),h=dp(104);
        for(int i=0;i<gifs.size();i+=3){LinearLayout r=row();LinearLayout.LayoutParams rl=new LinearLayout.LayoutParams(-1,h);rl.bottomMargin=gap;
            for(int k=i;k<i+3;k++){if(k>=gifs.size()){r.addView(new View(this),new LinearLayout.LayoutParams(0,h,1));continue;}GifSearch.Gif g=gifs.get(k);
                FrameLayout cell=new FrameLayout(this);cell.setBackground(shape(surface,12));cell.setClipToOutline(true);cell.setTag("gif");cell.setContentDescription(g.title.isEmpty()?"GIF":g.title);
                ImageView img=new ImageView(this);img.setScaleType(ImageView.ScaleType.CENTER_CROP);cell.addView(img,new FrameLayout.LayoutParams(-1,-1));pressDim(cell);cell.setOnClickListener(v->pick.accept(g));
                LinearLayout.LayoutParams cl=new LinearLayout.LayoutParams(0,h,1);if(k>i)cl.setMarginStart(gap);r.addView(cell,cl);
                gifLoads.execute(()->{try{byte[] bytes=GifSearch.preview(g);if(!open[0])return;
                    android.graphics.drawable.Drawable dr=android.graphics.ImageDecoder.decodeDrawable(android.graphics.ImageDecoder.createSource(java.nio.ByteBuffer.wrap(bytes)));
                    ui.post(()->{if(!open[0])return;img.setImageDrawable(dr);if(dr instanceof android.graphics.drawable.AnimatedImageDrawable)((android.graphics.drawable.AnimatedImageDrawable)dr).start();});}
                    catch(Exception ignored){/* that one stays blank */}});}
            grid.addView(r,rl);}}
    /** Downloads the chosen GIF and adds it to the message (for the chat it was picked in). */
    private void addGif(GifSearch.Gif g,String forChat){toast("Adding the GIF…");
        gifLoads.execute(()->{try{File f=GifSearch.download(g,new File(getCacheDir(),"outgoing"));
                ui.post(()->{if(composer==null||!screen.equals("chat")||!chatId.equals(forChat)){f.delete();return;}outgoingChat=chatId;outgoing.add(new Outgoing(f,"GIF-"+g.id+".gif","image/gif"));renderAttachments();});}
            catch(Exception e){String m=e instanceof GifSearch.Problem?e.getMessage():"Couldn't get that GIF.";ui.post(()->toast(m));}});}
    /**
     * Setting up GIF search: GIPHY needs a free key of your own. It's checked before it's saved, stays on this
     * phone (not in backups), and can be removed. thenOpen: go on to the GIFs once it works.
     */
    void gifKey(boolean thenOpen){String now=GifSearch.ownKey(this);LinearLayout box=vertical();box.setPadding(dp(20),dp(4),dp(20),0);
        String intro=GifSearch.builtIn()
            ?"GIF search works with this app's own GIPHY key, shared by everyone using the app (100 searches an hour between you). To have your own 100 an hour, add your own free key:\n\n"
            :"GIF search uses GIPHY. Google's Tenor, which apps used for GIFs, closed to apps in June 2026. GIPHY asks for a free key:\n\n";
        TextView how=text(intro
            +"1. Tap Get a free key, then sign in or make a GIPHY account.\n2. Tap Create an API Key, choose API (not SDK), and give it any name.\n3. Copy the key and paste it below.\n\n"
            +"Your key stays on this phone. What you search for goes to GIPHY.",14,ink,false);box.addView(how);
        TextView get=text("Get a free key",15,BLUE,true);get.setPadding(0,dp(12),0,dp(8));pressable(get);
        get.setOnClickListener(v->{try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(GifSearch.SIGN_UP)));}catch(Exception e){toast("Open developers.giphy.com in your browser.");}});box.addView(get);
        EditText key=input("Paste your GIPHY key");key.setSingleLine(true);key.setText(now);key.setTag("gif-key");key.setBackground(shape(surface,18));box.addView(key,new LinearLayout.LayoutParams(-1,-2));
        AlertDialog.Builder b=new AlertDialog.Builder(this).setTitle("GIF search").setView(box).setNegativeButton("Cancel",null).setPositiveButton("Save",null);
        if(!now.isEmpty())b.setNeutralButton("Remove key",(x,w)->{GifSearch.setKey(this,"");toast(GifSearch.builtIn()?"GIF search uses the app's key again.":"GIF search is off.");if(screen.equals("settings"))settings();});
        AlertDialog dialog=b.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{String k=key.getText().toString().trim();if(k.isEmpty()){toast("Paste the key from GIPHY first.");return;}
            v.setEnabled(false);toast("Checking the key…");
            gifLoads.execute(()->{String problem=null;try{GifSearch.check(k);}catch(Exception e){problem=e instanceof GifSearch.Problem?e.getMessage():"Couldn't check the key.";}
                String p=problem;ui.post(()->{v.setEnabled(true);if(p!=null){toast(p.startsWith("GIPHY didn't accept")?"GIPHY didn't accept that key. Check you copied all of it.":p);return;}
                    GifSearch.setKey(this,k);dialog.dismiss();toast("GIF search is ready.");if(screen.equals("settings"))settings();else if(thenOpen)gifSheet();});});});}
    private static final int PICK_CONTACT=87,SHARE_CONTACT_PERMISSION=88;
    /**
     * ⊕ → Contact: a searchable list of your contacts, each person once, then "Name: number" goes
     * into the message box to send or edit. Android's own picker listed every saved copy of a
     * number as its own row and blocks screenshots, so it's only used without contacts access.
     */
    private void pickContact(){if(PhoneContacts.allowed(this)){showContactPicker();return;}
        new AlertDialog.Builder(this).setTitle("Share a contact").setMessage("To list your contacts here, Message Center needs to read them. They stay on this phone.")
            .setPositiveButton("Allow",(d,w)->requestPermissions(new String[]{Manifest.permission.READ_CONTACTS},SHARE_CONTACT_PERMISSION))
            .setNeutralButton("Use Android's picker",(d,w)->systemContactPicker()).setNegativeButton("Cancel",null).show();}
    private void systemContactPicker(){try{startActivityForResult(new Intent(Intent.ACTION_PICK).setType(android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_TYPE),PICK_CONTACT);}
        catch(android.content.ActivityNotFoundException e){toast("There's no contacts app to pick from.");}}
    private void showContactPicker(){String chat=chatId;decoder.execute(()->{List<ContactPeople.Person> people=PhoneContacts.people(this);ui.post(()->{
        if(!screen.equals("chat")||!chatId.equals(chat)||isFinishing())return;
        if(people.isEmpty()){toast("No contacts with a phone number.");return;}
        LinearLayout box=vertical();box.setPadding(dp(16),dp(8),dp(16),0);EditText search=input("Search contacts");search.setSingleLine(true);box.addView(clearable(search),new LinearLayout.LayoutParams(-1,-2));
        List<ContactPeople.Person> shown=new ArrayList<>(people);android.widget.ListView list=new android.widget.ListView(this);list.setDivider(null);
        android.widget.BaseAdapter adapter=new android.widget.BaseAdapter(){public int getCount(){return shown.size();}public Object getItem(int i){return shown.get(i);}public long getItemId(int i){return i;}
            public View getView(int i,View reuse,android.view.ViewGroup parent){LinearLayout r=reuse instanceof LinearLayout?(LinearLayout)reuse:null;TextView name,detail;
                if(r==null){r=vertical();r.setPadding(dp(4),dp(10),dp(4),dp(10));name=text("",16,ink,false);detail=text("",13,muted,false);r.addView(name);r.addView(detail);}
                else{name=(TextView)r.getChildAt(0);detail=(TextView)r.getChildAt(1);}
                ContactPeople.Person p=shown.get(i);name.setText(p.name);ContactPeople.Number first=p.numbers.get(0);
                detail.setText(p.numbers.size()==1?(first.label.isEmpty()?first.shown:first.label+" · "+first.shown):p.numbers.size()+" numbers");return r;}};
        list.setAdapter(adapter);box.addView(list,new LinearLayout.LayoutParams(-1,dp(420)));
        AlertDialog d=new AlertDialog.Builder(this).setTitle("Share a contact").setView(box).setNegativeButton("Cancel",null).create();
        search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int st,int c,int a){}public void afterTextChanged(Editable e){}
            public void onTextChanged(CharSequence s,int st,int b,int c){String q=ContactSearch.fold(s.toString().trim()),qd=ChatText.digits(s.toString());shown.clear();
                for(ContactPeople.Person p:people){int best=-1;for(ContactPeople.Number n:p.numbers)best=Math.max(best,ContactSearch.score(p.folded,"",ChatText.digits(n.shown),q,qd));if(q.isEmpty()||best>=0)shown.add(p);}
                adapter.notifyDataSetChanged();}});
        list.setOnItemClickListener((parent,v,i,id)->{ContactPeople.Person p=shown.get(i);d.dismiss();chooseContactNumber(p);});
        d.show();});});}
    /** Which of their numbers, when there's more than one; then their email, if wanted. */
    private void chooseContactNumber(ContactPeople.Person p){if(p.numbers.size()==1){shareContact(p,p.numbers.get(0).shown);return;}
        String[] choices=new String[p.numbers.size()];for(int i=0;i<choices.length;i++){ContactPeople.Number n=p.numbers.get(i);choices[i]=n.label.isEmpty()?n.shown:n.label+" · "+n.shown;}
        List<Runnable> actions=new ArrayList<>();for(ContactPeople.Number n:p.numbers)actions.add(()->shareContact(p,n.shown));menuSheet(p.name,java.util.Arrays.asList(choices),actions);}
    private void shareContact(ContactPeople.Person p,String number){String chat=chatId,shown=readableNumber(number),who=p.name;decoder.execute(()->{List<String> emails=contactEmails(p.contact);ui.post(()->{
        if(!screen.equals("chat")||!chatId.equals(chat)||composer==null)return;
        if(emails.isEmpty()){insertContact(who,shown,"");return;}
        
        emailChoices(who,who,shown,emails);});});}
    /** Share just the number, or the number with one of the contact's email addresses. */
    private void emailChoices(String title,String who,String shown,List<String> emails){List<String> labels=new ArrayList<>();List<Runnable> actions=new ArrayList<>();
        labels.add("Just the number");actions.add(()->insertContact(who,shown,""));
        for(String e:emails){labels.add("Add "+e);actions.add(()->insertContact(who,shown,e));}menuSheet(title,labels,actions);}
    /** A contact's email addresses, each once (needs the contacts permission). Off the main thread. */
    private List<String> contactEmails(long contact){List<String> emails=new ArrayList<>();
        if(contact<0||checkSelfPermission(android.Manifest.permission.READ_CONTACTS)!=PackageManager.PERMISSION_GRANTED)return emails;
        try(android.database.Cursor c=getContentResolver().query(android.provider.ContactsContract.CommonDataKinds.Email.CONTENT_URI,new String[]{android.provider.ContactsContract.CommonDataKinds.Email.ADDRESS},
                android.provider.ContactsContract.CommonDataKinds.Email.CONTACT_ID+"=?",new String[]{String.valueOf(contact)},null)){
            while(c!=null&&c.moveToNext()){String a=c.isNull(0)?"":c.getString(0).trim();boolean dup=false;for(String e:emails)if(e.equalsIgnoreCase(a))dup=true;if(!a.isEmpty()&&!dup)emails.add(a);}}
        catch(Exception ignored){}
        return emails;}
    private void sharePickedContact(Uri picked){String chat=chatId;decoder.execute(()->{String name="",number="";long contact=-1;List<String> emails=new ArrayList<>();
        String[] columns={android.provider.ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER,android.provider.ContactsContract.CommonDataKinds.Phone.CONTACT_ID};
        try(android.database.Cursor c=getContentResolver().query(picked,columns,null,null,null)){if(c!=null&&c.moveToFirst()){name=c.isNull(0)?"":c.getString(0);number=c.isNull(1)?"":c.getString(1);contact=c.isNull(2)?-1:c.getLong(2);}}
        catch(Exception e){Diagnostics.note("Couldn't read the picked contact: "+e.getClass().getSimpleName());}
        // Their email too, offered only when the app may already read contacts (for names and photos).
        emails.addAll(contactEmails(contact));
        String shown=readableNumber(number),who=name;
        ui.post(()->{if(!screen.equals("chat")||!chatId.equals(chat)||composer==null)return;
            if(shown.isEmpty()){toast("That contact has no phone number.");return;}
            if(emails.isEmpty()){insertContact(who,shown,"");return;}
            
            emailChoices(who.isEmpty()?shown:who,who,shown,emails);});});}
    /** A number as people write it: "(479) 555-0134" for one saved as bare digits; anything already formatted stays as saved. */
    private String readableNumber(String number){number=number==null?"":number.trim();if(!number.matches("\\+?\\d{7,15}"))return number;
        String country="";try{country=getSystemService(android.telephony.TelephonyManager.class).getSimCountryIso();}catch(Exception ignored){}
        if(country==null||country.isEmpty())country=Locale.getDefault().getCountry();
        String formatted=android.telephony.PhoneNumberUtils.formatNumber(number,country.toUpperCase(Locale.ROOT));return formatted==null?number:formatted;}
    /** Puts "Name: number" where the cursor is (on its own line next to other words). */
    private void insertContact(String name,String number,String email){if(composer==null)return;String now=composer.getText().toString();
        ContactText.Inserted in=ContactText.insert(now,composer.getSelectionStart(),composer.getSelectionEnd(),ContactText.of(name,number,email));
        composer.setText(in.text);composer.setSelection(Math.min(in.cursor,composer.getText().length()));composer.requestFocus();}
    private void attachTile(LinearLayout parent,int icon,String label,Runnable action){ChatTheme theme=chatSettings.theme(chatId);
        LinearLayout tile=vertical();tile.setGravity(Gravity.CENTER_HORIZONTAL);tile.setPadding(dp(4),dp(10),dp(4),dp(10));pressable(tile);
        ImageView i=new ImageView(this);i.setImageResource(icon);i.setImageTintList(ColorStateList.valueOf(theme.onAccent(dark)));i.setBackground(oval(theme.accent(dark)));i.setPadding(dp(17),dp(17),dp(17),dp(17));
        tile.addView(i,new LinearLayout.LayoutParams(dp(62),dp(62)));gap(tile,10);TextView t=text(label,14,ink,false);t.setGravity(Gravity.CENTER);tile.addView(t);
        tile.setContentDescription(label);tile.setOnClickListener(v->action.run());parent.addView(tile,new LinearLayout.LayoutParams(0,-2,1));}
    private void pickMedia(){Intent pick=new Intent(MediaStore.ACTION_PICK_IMAGES).putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX,Math.min(10,MediaStore.getPickImagesMaxLimit()));
        try{startActivityForResult(pick,PICK_MEDIA);}catch(Exception e){startActivityForResult(new Intent(Intent.ACTION_GET_CONTENT).setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"image/*","video/*"}).putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true).addCategory(Intent.CATEGORY_OPENABLE),PICK_MEDIA);}}
    private void pickFiles(){startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true),PICK_FILES);}
    /** Opens the camera; the photo is saved straight into this app's outgoing folder, then added to the message. */
    private void takePhoto(){File dir=new File(getCacheDir(),"outgoing");if(!dir.isDirectory())dir.mkdirs();pendingCapture=new File(dir,java.util.UUID.randomUUID()+"-camera.jpg");
        Uri uri=MediaProvider.outgoingUri(pendingCapture);
        Intent shoot=new Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT,uri).addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION|Intent.FLAG_GRANT_READ_URI_PERMISSION);
        shoot.setClipData(ClipData.newRawUri("Photo",uri));
        try{startActivityForResult(shoot,TAKE_PHOTO);}catch(Exception e){pendingCapture=null;toast("No camera app is available.");}}
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);
        if(request==PICK_NOTE_FILES||request==PICK_NOTE_PHOTOS){if(result!=RESULT_OK||data==null)return;List<Uri> picked=new ArrayList<>();
            if(data.getClipData()!=null)for(int i=0;i<data.getClipData().getItemCount();i++)picked.add(data.getClipData().getItemAt(i).getUri());else if(data.getData()!=null)picked.add(data.getData());
            addNoteFiles(picked);return;}
        if(request==RESTORE_BACKUP){if(result==RESULT_OK&&data!=null&&data.getData()!=null)restoreBackup(data.getData());return;}
        if(request==SettingsScreen.PICK_FONT){if(result==RESULT_OK&&data!=null&&data.getData()!=null)useFont(data.getData());return;}
        if(request==PICK_BACKGROUND){if(result==RESULT_OK&&data!=null&&data.getData()!=null)saveBackgroundPhoto(data.getData());return;}
        if(request==PICK_GROUP_PHOTO){if(result==RESULT_OK&&data!=null&&data.getData()!=null)saveGroupPhoto(data.getData());return;}
        if(request==PICK_CONTACT){if(result==RESULT_OK&&data!=null&&data.getData()!=null)sharePickedContact(data.getData());return;}
        if(request==TAKE_PHOTO){File shot=pendingCapture;pendingCapture=null;if(shot==null)return;
            if(result==RESULT_OK&&shot.length()>0){outgoing.add(new Outgoing(shot,"Photo.jpg","image/jpeg"));outgoingChat=chatId;renderAttachments();}else shot.delete();return;}
        if((request!=PICK_MEDIA&&request!=PICK_FILES)||result!=RESULT_OK||data==null)return;List<Uri> uris=new ArrayList<>();
        if(data.getClipData()!=null)for(int i=0;i<data.getClipData().getItemCount();i++)uris.add(data.getClipData().getItemAt(i).getUri());else if(data.getData()!=null)uris.add(data.getData());
        decoder.execute(()->{List<String> problems=new ArrayList<>();List<Outgoing> added=new ArrayList<>();
            for(Uri uri:uris){try{added.add(copyIn(uri));}catch(Exception e){problems.add(e.getMessage()==null?"One attachment could not be added.":e.getMessage());}}
            ui.post(()->{outgoing.addAll(added);renderAttachments();if(!problems.isEmpty())toast(problems.get(0));});});}
    /** Copies a picked file into the cache, so it stays readable while it uploads. */
    private Outgoing copyIn(Uri uri) throws Exception{String name="attachment";long size=-1;
        try(android.database.Cursor q=getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE},null,null,null)){
            if(q!=null&&q.moveToFirst()){if(!q.isNull(0))name=q.getString(0);if(!q.isNull(1))size=q.getLong(1);}}
        String mime=getContentResolver().getType(uri);if(mime==null)mime="application/octet-stream";
        // Videos are compressed before sending (see VideoPrep), so a long 4K one is fine; other files go as they are.
        boolean video=mime.startsWith("video/");long most=video?MAX_VIDEO:MAX_ATTACHMENT;String tooBig=video?name+" is over 4 GB, too big to send.":name+" is over 100 MB, the most Google Messages sends.";
        if(size>most)throw new Exception(tooBig);
        File dir=new File(getCacheDir(),"outgoing");if(!dir.isDirectory())dir.mkdirs();File target=new File(dir,java.util.UUID.randomUUID()+"-"+name.replaceAll("[^A-Za-z0-9._-]","_"));
        long copied;try(java.io.InputStream in=getContentResolver().openInputStream(uri);java.io.OutputStream out=new java.io.FileOutputStream(target)){if(in==null)throw new Exception("That file can't be read.");copied=in.transferTo(out);}
        catch(java.io.IOException e){target.delete();throw new Exception(dir.getUsableSpace()<(64L<<20)?"There isn't room on this phone to add "+name+". Free up some space and try again.":name+" couldn't be added.");}
        if(copied>most){target.delete();throw new Exception(tooBig);}
        return new Outgoing(target,name,mime);}
    /** The row of picked attachments above the message box, each removable until sent. */
    private void renderAttachments(){if(attachStrip==null)return;attachStrip.removeAllViews();attachScroll.setVisibility(outgoing.isEmpty()?View.GONE:View.VISIBLE);
        for(Outgoing o:outgoing)prepareWhileTyping(o);
        for(Outgoing o:outgoing){FrameLayout tile=new FrameLayout(this);tile.setBackground(shape(surface,14));
            tile.setOutlineProvider(new ViewOutlineProvider(){@Override public void getOutline(View v,Outline ol){ol.setRoundRect(0,0,v.getWidth(),v.getHeight(),dp(14));}});tile.setClipToOutline(true);
            boolean visual=o.mime.startsWith("image/")||o.mime.startsWith("video/");
            if(visual){ImageView img=new ImageView(this);img.setScaleType(ImageView.ScaleType.CENTER_CROP);tile.addView(img,new FrameLayout.LayoutParams(-1,-1));
                decoder.execute(()->{Bitmap b=MediaCache.decodeToCover(o.file,dp(72),dp(72),o.mime.startsWith("video/"));if(b!=null)img.post(()->img.setImageBitmap(b));});}
            else {boolean voice=o.mime.startsWith("audio/");LinearLayout box=vertical();box.setGravity(Gravity.CENTER);ImageView ic=new ImageView(this);ic.setImageResource(voice?R.drawable.ic_mic:R.drawable.ic_file);
                ic.setImageTintList(ColorStateList.valueOf(ink));box.addView(ic,new LinearLayout.LayoutParams(dp(24),dp(24)));TextView t=text(voice?"Voice message":o.name,11,ink,false);t.setGravity(Gravity.CENTER);t.setMaxLines(2);
                t.setEllipsize(TextUtils.TruncateAt.END);t.setPadding(dp(4),dp(4),dp(4),0);box.addView(t);tile.addView(box,new FrameLayout.LayoutParams(-1,-1));}
            if(o.sending){TextView s=text("Sending…",11,Color.WHITE,true);s.setGravity(Gravity.CENTER);s.setBackgroundColor(0x99000000);tile.addView(s,new FrameLayout.LayoutParams(-1,-1));}
            else {ImageView x=new ImageView(this);x.setImageResource(R.drawable.ic_close);x.setImageTintList(ColorStateList.valueOf(Color.WHITE));x.setBackground(oval(0x99000000));x.setPadding(dp(3),dp(3),dp(3),dp(3));
                // A fingertip-sized target around the small ✕ (the ✕ alone was easy to miss).
                FrameLayout remove=new FrameLayout(this);remove.setContentDescription("Remove "+o.name);remove.setOnClickListener(v->{outgoing.remove(o);discardPicked(o);renderAttachments();});
                FrameLayout.LayoutParams xl=new FrameLayout.LayoutParams(dp(22),dp(22),Gravity.TOP|Gravity.END);xl.setMargins(0,dp(4),dp(4),0);remove.addView(x,xl);
                x.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);tile.addView(remove,new FrameLayout.LayoutParams(dp(32),dp(32),Gravity.TOP|Gravity.END));
                // Photos can be marked up before sending (not GIFs, which would stop moving).
                if(o.mime.startsWith("image/")&&!o.mime.equals("image/gif")){TextView pen=text("✎",12,Color.WHITE,true);pen.setGravity(Gravity.CENTER);pen.setBackground(oval(0x99000000));
                    tile.addView(pen,new FrameLayout.LayoutParams(dp(22),dp(22),Gravity.BOTTOM|Gravity.START));tile.setContentDescription("Mark up "+o.name);tile.setOnClickListener(v->markUp(o));}}
            LinearLayout.LayoutParams tl=new LinearLayout.LayoutParams(dp(72),dp(72));tl.setMarginEnd(dp(8));attachStrip.addView(tile,tl);}
        boolean photos=false,preparing=false;long bytes=0;for(Outgoing o:outgoing)if(o.mime.startsWith("image/")){photos=true;preparing|=o.preparing;bytes+=o.prepared!=null?o.prepared.file.length():Math.min(o.file.length(),PhotoQuality.bytes(photoQuality(),false));}
        if(photos){TextView quality=text("Photo quality: "+PhotoQuality.label(photoQuality())+"\n"+(preparing?"Preparing size…":PhotoQuality.size(bytes))+" • Tap to change",13,ink,false);quality.setPadding(dp(12),dp(10),dp(12),dp(10));quality.setBackground(shape(surface,14));
            quality.setContentDescription("Photo quality: "+PhotoQuality.label(photoQuality())+(preparing?", preparing":", "+PhotoQuality.size(bytes)));quality.setOnClickListener(v->{if(!isBusy())choosePhotoQuality();});attachStrip.addView(quality,new LinearLayout.LayoutParams(-2,dp(72)));}
        boolean videos=false;for(Outgoing o:outgoing)if(o.mime.startsWith("video/"))videos=true;
        if(videos){JSONObject c=store.chat(chatId);boolean mms=c==null||!PairedProtocol.rcs(c);
            TextView vq=text("Video quality: "+(mms?"picture message (under 1 MB)":PhotoQuality.label(videoQuality()))+"\n"+(mms?"Made to fit MMS":VideoPlan.describe(videoQuality()).replace(", otherwise sharp 1080p",""))+(mms?"":" • Tap to change"),13,ink,false);
            vq.setPadding(dp(12),dp(10),dp(12),dp(10));vq.setBackground(shape(surface,14));vq.setMaxWidth(dp(220));if(!mms)vq.setOnClickListener(v->{if(!isBusy())chooseVideoQuality();});
            LinearLayout.LayoutParams vl=new LinearLayout.LayoutParams(-2,dp(72));vl.setMarginStart(dp(8));attachStrip.addView(vq,vl);}
        updateComposeButton();}
    /** Opens an attached photo to draw on, add text to, or crop; the edited copy takes its place. */
    private void markUp(Outgoing o){if(o.sending)return;MarkupEditor.open(this,o.file,edited->{int i=outgoing.indexOf(o);if(i<0||o.sending){edited.delete();return;}
        String name=o.name.replaceAll("\\.[A-Za-z0-9]+$","")+".jpg";outgoing.set(i,new Outgoing(edited,name,"image/jpeg"));discardPicked(o);renderAttachments();});}
    /** Sends each attachment on its own, followed by the typed text after the first one. */
    /**
     * Sends what's in the attachment strip. Each one moves into the chat right away as a "Sending…"
     * bubble (so the strip doesn't hang around and then drop the chat down when it empties), and is
     * replaced by the real message when Google shows it.
     */
    /** Sends what's in the attachment strip, with the typed text and the reply you picked. */
    private void sendAttachments(JSONObject c,String caption,String reply){List<Outgoing> batch=new ArrayList<>();for(Outgoing o:outgoing)if(!o.sending)batch.add(o);
        queueAttachments(c,batch,caption,reply,"",true);}
    /**
     * Saves attachments to the durable queue (PairedService sends them). The reply link goes on the
     * first one only, so the original isn't quoted twice; the text goes on the last one and follows
     * once your phone has sent it. fromComposer: these came from the strip and the message box,
     * which are cleared once saved (a resend of a failed message leaves your draft alone).
     */
    private void queueAttachments(JSONObject c,List<Outgoing> batch,String caption,String reply,String replaces,boolean fromComposer){
        if(batch.isEmpty())return;String id=c.optString("conversationID"),quality=photoQuality(),videos=videoQuality();boolean mms=!PairedProtocol.rcs(c);
        for(Outgoing o:batch)o.sending=true;if(fromComposer){busy=true;busySince=System.currentTimeMillis();if(composer!=null)composer.setEnabled(false);renderAttachments();}
        android.content.Context app=getApplicationContext();
        photoPreparation.execute(()->{List<Outgoing> saved=new ArrayList<>();String problem="";MediaOutbox box=new MediaOutbox(app);
            for(int i=0;i<batch.size();i++){Outgoing o=batch.get(i);try{
                boolean fit=mms||o.small;String chosen=o.small?PhotoQuality.FAST:o.mime.startsWith("video/")?videos:quality;PhotoPrep.Ready ready=(chosen+"|"+fit).equals(o.variant)?o.prepared:null;
                if(ready!=null&&!ready.error.isEmpty())throw new java.io.IOException(ready.error);
                box.enqueue(id,o.file,o.name,o.mime,i==batch.size()-1?caption:"",i==0?reply:"",chosen,fit,o.small,ready,i==0?replaces:"");saved.add(o);
            }catch(Exception e){problem=e.getMessage()==null?"The attachment couldn't be saved. Check free space.":e.getMessage();break;}}
            String error=problem;ui.post(()->{for(Outgoing o:batch)o.sending=false;
                if(fromComposer){busy=false;outgoing.removeAll(saved);if(composer!=null)composer.setEnabled(true);
                    if(!saved.isEmpty()){drafts.remove(id);repliedSinceInbox=true;if(screen.equals("chat")&&chatId.equals(id)){if(composer!=null)composer.setText("");cancelReply();}}}
                else for(Outgoing o:batch)if(!saved.contains(o))discardPicked(o);
                if(screen.equals("chat")){if(fromComposer)renderAttachments();renderMessages(true);}if(!error.isEmpty())toast(error);
                if(!saved.isEmpty())PairedService.flushAttachments(app);
            });
        });
    }
    /** The queue as last read; it's read again only when something saved a change to it. */
    private long savedAttachmentsVersion=-1;
    private void refreshSavedAttachments(){long version=MediaOutbox.version();if(version==savedAttachmentsVersion&&savedAttachmentsVersion>=0)return;
        List<JSONObject> jobs=new MediaOutbox(this).all();savedAttachmentsVersion=version;Set<String> present=new HashSet<>();
        for(JSONObject j:jobs){String id=j.optString("id");present.add(id);PendingMedia p=null;for(PendingMedia old:pendingMedia)if(id.equals(old.queueId)){p=old;break;}
            if(p==null){p=new PendingMedia(j.optString("chat"),new Outgoing(new File(j.optString("file")),j.optString("name"),j.optString("mime")),j.optString("caption"),j.optString("reply"),j.optLong("created"));p.queueId=id;pendingMedia.add(p);thumbFor(p);}
            p.job=j;p.echo=j.optString("mediaEcho");p.sent=j.optString("mediaTmpID").isEmpty()?0:j.optLong("created");
            String state=j.optString("state");p.error=state.equals(MediaOutbox.FAILED)||state.equals(MediaOutbox.UNSURE)?j.optString("error"):"";
        }
        pendingMedia.removeIf(p->!present.contains(p.queueId));
    }
    private void renderSavedAttachment(PendingMedia p,ChatTheme theme){JSONObject j=p.job;if(j==null)return;JSONObject echo=p.echo.isEmpty()?null:store.message(p.echo);
        boolean actual=echo!=null&&!PairedProtocol.media(echo).isEmpty();
        if(!actual){gap(items,8);View thumb=pendingThumb(p,theme);items.addView(thumb,new LinearLayout.LayoutParams(-1,-2));motion(thumb,"pm:"+p.queueId,LIFT,motionPending.add(p.queueId)&&motionReady);TextView status=text(MediaOutbox.label(j,PairedService.ready()),12,p.error.isEmpty()?muted:danger,false);
            status.setGravity(Gravity.END);status.setPadding(dp(8),dp(3),dp(8),dp(6));status.setOnClickListener(v->savedAttachmentOptions(p,false));items.addView(status,new LinearLayout.LayoutParams(-1,-2));p.status=status;}
        JSONObject textEcho=store.message(j.optString("captionEcho"));
        if(!p.caption.isEmpty()&&(textEcho==null||PairedProtocol.text(textEcho).isEmpty())){
            LinearLayout line=row();line.setGravity(Gravity.END);TextView body=text(p.caption,17,theme.onBubble(dark),false);body.setMaxWidth(Math.round(getResources().getDisplayMetrics().widthPixels*0.72f));body.setPadding(dp(16),dp(11),dp(16),dp(11));body.setBackground(shape(theme.bubble(dark),22));body.setAlpha(0.75f);line.addView(body);items.addView(line);
            TextView state=text(MediaOutbox.captionLabel(j),12,muted,false);state.setGravity(Gravity.END);state.setPadding(dp(8),dp(3),dp(8),dp(6));items.addView(state,new LinearLayout.LayoutParams(-1,-2));
            body.setOnClickListener(v->savedAttachmentOptions(p,true));state.setOnClickListener(v->savedAttachmentOptions(p,true));}
    }
    private void savedAttachmentOptions(PendingMedia p,boolean text){MediaOutbox box=new MediaOutbox(this);JSONObject j=box.get(p.queueId);if(j==null)return;
        String state=j.optString(text?"captionState":"state"),problem=j.optString(text?"captionError":"error"),label=text?MediaOutbox.captionLabel(j):MediaOutbox.label(j,PairedService.ready(),PairedService.status(this));
        // Text waiting on its attachment can be sent right away instead.
        boolean waitingText=text&&MediaOutbox.captionWaiting(j);
        boolean canRetry=state.equals(MediaOutbox.FAILED)||state.equals(MediaOutbox.UNSURE)||waitingText,canRemove=state.equals(MediaOutbox.FAILED)||state.equals(MediaOutbox.UNSURE)||state.equals(MediaOutbox.WAITING)||state.equals(MediaOutbox.ACCEPTED)||state.equals(MediaOutbox.SENT)||state.equals(MediaOutbox.DELIVERED);
        String explanation=problem.isEmpty()?label:problem;if(state.equals(MediaOutbox.UNSURE))explanation="Google has this but hasn't confirmed it was delivered. That usually happens by itself once the signal's back. Send it again only if you're sure it didn't go, or they may get it twice.";
        else if(state.equals(MediaOutbox.WAITING)&&j.optInt("tries")>0)explanation="It couldn't reach Google (weak or no signal), so it hasn't gone anywhere. It sends by itself when the connection's back.";
        if(waitingText)explanation="This text goes once your phone has sent the attachment above it, so it arrives after it."+(j.optString("state").equals(MediaOutbox.FAILED)||j.optString("state").equals(MediaOutbox.UNSURE)?" The attachment hasn't gone, so the text is waiting for you.":"");
        AlertDialog.Builder dialog=new AlertDialog.Builder(this).setTitle(text?"Text with attachment":"Saved attachment").setMessage(explanation).setNegativeButton("Close",null);
        if(canRetry)dialog.setPositiveButton(waitingText?"Send text now":text?"Retry text only":"Retry attachment only",(d,w)->{JSONObject current=box.get(p.queueId);if(current==null)return;
            String now=current.optString(text?"captionState":"state");if(!now.equals(MediaOutbox.FAILED)&&!now.equals(MediaOutbox.UNSURE)&&!(text&&MediaOutbox.captionWaiting(current))){toast("This send is already running.");return;}
            box.retry(p.queueId,text);PairedService.flushAttachments(this);renderMessages(false);});
        if(canRemove)dialog.setNeutralButton("Remove saved copy",(d,w)->{JSONObject current=box.get(p.queueId);if(current==null)return;String now=current.optString("state");
            if(now.equals(MediaOutbox.PREPARING)||now.equals(MediaOutbox.UPLOADING)||now.equals(MediaOutbox.SUBMITTING)||current.optString("captionState").equals(MediaOutbox.SUBMITTING)){toast("This send is still running.");return;}
            new AlertDialog.Builder(this).setMessage("Remove this attachment and any text still waiting with it from the local queue? Anything already submitted to Google Messages stays there.").setNegativeButton("Keep",null).setPositiveButton("Remove",(a,b)->{box.remove(p.queueId);renderMessages(false);}).show();});
        else dialog.setNeutralButton("Google Messages",(d,w)->openGoogle());dialog.show();
    }
    // ---- Attachments on their way: shown at the bottom of the chat until Google shows the real message ----
    /**
     * An attachment in the durable queue (MediaOutbox), as shown in the chat until Google shows the real message.
     * echo: Google's copy of it; sent: when it was accepted (0 until then); status: its label while on screen.
     */
    private static final class PendingMedia{final String chat,caption,reply;final Outgoing item;final long started;long sent;String error="",echo="",queueId="";JSONObject job;Bitmap thumb;TextView status;
        PendingMedia(String chat,Outgoing item,String caption,String reply,long started){this.chat=chat;this.item=item;this.caption=caption;this.reply=reply;this.started=started;}}
    private final List<PendingMedia> pendingMedia=new ArrayList<>();
    private void thumbFor(PendingMedia p){Outgoing o=p.item;boolean visual=o.mime.startsWith("image/")||o.mime.startsWith("video/");if(!visual)return;
        decoder.execute(()->{Bitmap b=MediaCache.decodeToCover(o.file,dp(240),dp(240),o.mime.startsWith("video/"));if(b!=null)ui.post(()->{p.thumb=b;if(screen.equals("chat")&&chatId.equals(p.chat))renderMessages(false);});});}
    /** The attachment on its way shown inside Google's copy of it, if any. */
    private PendingMedia echoFor(String messageID){for(PendingMedia p:pendingMedia)if(!messageID.isEmpty()&&messageID.equals(p.echo))return p;return null;}
    /** The photo (or file card) of an attachment on its way, at the right like any message you send. */
    private View pendingThumb(PendingMedia p,ChatTheme theme){LinearLayout line=row();line.setGravity(Gravity.END);int fg=theme.onBubble(dark);
        FrameLayout box=new FrameLayout(this);box.setBackground(shape(theme.bubble(dark),22));
        box.setOutlineProvider(new ViewOutlineProvider(){@Override public void getOutline(View v,Outline ol){ol.setRoundRect(0,0,v.getWidth(),v.getHeight(),dp(22));}});box.setClipToOutline(true);
        int w,h;if(p.thumb!=null){ImageView img=new ImageView(this);img.setScaleType(ImageView.ScaleType.CENTER_CROP);img.setImageBitmap(p.thumb);
            w=dp(220);h=Math.max(dp(120),Math.min(dp(300),Math.round(w*p.thumb.getHeight()/(float)Math.max(1,p.thumb.getWidth()))));box.addView(img,new FrameLayout.LayoutParams(-1,-1));}
        else{boolean voice=p.item.mime.startsWith("audio/");LinearLayout card=row();card.setGravity(Gravity.CENTER_VERTICAL);card.setPadding(dp(12),dp(10),dp(16),dp(10));
            card.addView(roundIcon(voice?R.drawable.ic_mic:R.drawable.ic_file,(fg&0x00ffffff)|0x22000000,fg,36));TextView n=text(voice?"Voice message":p.item.name,15,fg,true);n.setPadding(dp(10),0,0,0);n.setSingleLine(true);
            n.setEllipsize(TextUtils.TruncateAt.MIDDLE);n.setMaxWidth(Math.round(getResources().getDisplayMetrics().widthPixels*0.5f));card.addView(n);box.addView(card);w=-2;h=-2;}
        if(p.error.isEmpty()&&p.sent==0){ProgressBar spin=new ProgressBar(this,null,android.R.attr.progressBarStyleSmall);spin.setIndeterminateTintList(ColorStateList.valueOf(Color.WHITE));
            FrameLayout ring=new FrameLayout(this);ring.setBackground(oval(0x88000000));ring.addView(spin,new FrameLayout.LayoutParams(dp(20),dp(20),Gravity.CENTER));
            FrameLayout.LayoutParams rl=new FrameLayout.LayoutParams(dp(30),dp(30),Gravity.TOP|Gravity.END);rl.setMargins(0,dp(8),dp(8),0);box.addView(ring,rl);}
        box.setAlpha(p.error.isEmpty()?0.85f:0.6f);LinearLayout.LayoutParams bl=new LinearLayout.LayoutParams(w,h);bl.bottomMargin=dp(4);line.addView(box,bl);
        box.setOnClickListener(v->pendingOptions(p));return line;}
    /** Tap an attachment on its way: what's happening, and send again or remove when that makes sense. */
    private void pendingOptions(PendingMedia p){savedAttachmentOptions(p,false);}
    private void renderPendingMedia(ChatTheme theme){for(PendingMedia p:pendingMedia)if(p.chat.equals(chatId))renderSavedAttachment(p,theme);}
    private final Set<String> motionPending=new HashSet<>();
    // ---- 0.7: swipes, jump to latest, codes, jumbo emoji, details, starred, media, search, scheduling ----
    private Starred starred;private RecipeBox recipeBox;private String recipeChat="";private TextView jumpButton;private int newWhileAway;private long newestSeenTime;
    String searchedFor="";private List<JSONObject> searchHits=new ArrayList<>();private volatile int searchGeneration;
    /** How many of the search hits have everything typed (the rest are the closest matches); whether no chat names matched either. */
    private int searchFull;private boolean noChatHits;

    /** How far the chat slides left to show the times: the time's own width plus the list's edge margin. */
    static final int TIME_REVEAL_DP=84,TIME_LABEL_DP=72,LIST_EDGE_DP=12;
    /**
     * A message row with its time waiting just past the right edge of the screen, out of sight until you
     * drag the chat left (the list's 12dp margin plus the label's own width puts all of it off the screen).
     */
    private View timed(View row,long at,boolean out){FrameLayout f=new FrameLayout(this);f.addView(row,new FrameLayout.LayoutParams(-1,-2));
        TextView t=text(timeOfDay(at),12,muted,false);t.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);t.setPadding(0,0,dp(2),0);t.setSingleLine(true);
        t.setTranslationX(dp(LIST_EDGE_DP+TIME_LABEL_DP));t.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        f.addView(t,new FrameLayout.LayoutParams(dp(TIME_LABEL_DP),-1,Gravity.END));f.setTag(R.id.time_label,t);return f;}
    /**
     * Dragging the chat left: the whole conversation slides over as one, carrying each message's time
     * in from past the right edge. One move for the list (not one per row), so it's smooth in a long chat,
     * and rows redrawn mid-drag (a new message, a receipt) are already in the slid-over list.
     */
    private void revealTimes(LinearLayout list,float amount){list.setTranslationX(selecting?0:-amount);}
    /** A hint shown behind a swiped row: colored strip with an icon or label, at the start or end. */
    private View swipeHint(String label,int color,boolean atStart){FrameLayout f=new FrameLayout(this);f.setBackground(shape(color,22));
        TextView t=text(label,14,Color.WHITE,true);t.setPadding(dp(22),0,dp(22),0);f.addView(t,new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER_VERTICAL|(atStart?Gravity.START:Gravity.END)));return f;}
    /** Messages: swipe right to reply. */
    private View swipeToReply(View message,JSONObject m){
        View hint=new FrameLayout(this);TextView arrow=text("↩",22,muted,true);arrow.setPadding(dp(22),0,0,0);((FrameLayout)hint).addView(arrow,new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER_VERTICAL|Gravity.START));
        return new SwipeRow(this,message,hint,null,dp(64),dp(96)).onSwipeRight(()->startReply(m));}
    /** An inbox row: the one already drawn for this chat when nothing it shows has changed, else a new one. */
    private View chatRow(JSONObject c){long perf=Perf.start();String id=c.optString("conversationID"),key=rowKey(c);Object[] hit=key==null?null:rowCache.get(id);Perf.end("row: key",perf);
        if(hit!=null&&key.equals(hit[0])){View v=(View)hit[1];if(v.getParent() instanceof ViewGroup)((ViewGroup)v.getParent()).removeView(v);
            if(v instanceof SwipeRow)((SwipeRow)v).settle();v.jumpDrawablesToCurrentState();return v;}
        View v=swipeableChat(c);if(key==null)rowCache.remove(id);else rowCache.put(id,new Object[]{key,v});return v;}
    /**
     * Everything an inbox row is drawn from; the same key means the row would come out the same.
     * Null for a row whose preview comes from saved messages instead (it's always drawn fresh).
     */
    private String rowKey(JSONObject c){if(PairedProtocol.string(c.optJSONObject("latestMessage"),"displayContent").isEmpty())return null;
        String id=c.optString("conversationID");long when=PairedProtocol.time(c);
        return store.savedText(c)+'\n'+folder+'|'+unreadOnly+'|'+chatSettings.unread(c)+'|'+chatSettings.pinned(c)+'|'+chatSettings.muted(id)+'|'+chatSettings.snoozed(id)+'|'+dark+'|'+textScale
            +'|'+(when>0?inboxStamp(when):"")+'|'+PairedProtocol.title(c)+'|'+Avatars.changes()+'|'+drafts.getOrDefault(id,"")+'|'+birthdayMark(c)
            +'|'+linkSnippet(PairedProtocol.string(c.optJSONObject("latestMessage"),"displayContent"))
            +'|'+pickingChats()+pickedChats.contains(id)+'|'+swipeAction(true)+'|'+swipeAction(false);}
    /**
     * A newest message that's only a link, as its song or page title when that's known on this phone
     * ("🎵 Blinding Lights · The Weeknd"), instead of the address. Anything else comes back as it was.
     */
    private final Set<String> linkLookups=new HashSet<>();
    private final Runnable linkNamesArrived=()->{if(screen.equals("inbox"))renderInbox();};
    /**
     * A song or link that's newest in a chat, not looked up yet: looked up now, so the list can show its
     * name without opening the chat first. Only where the chat would show its preview anyway (people you
     * know, or a link you sent), so a stranger's link isn't opened just by seeing the list.
     */
    private void lookUpLinkName(JSONObject c,String snippet){if(!linkPreviewsOn())return;String url=ChatText.firstUrl(snippet);if(url.isEmpty()||!ChatText.justUrl(snippet,url))return;
        if(!PairedProtocol.allKnown(c)&&!PairedProtocol.latestFromMe(c))return;if(!linkLookups.add(url))return;
        LinkPreviews.load(this,url,p->{ui.removeCallbacks(linkNamesArrived);ui.postDelayed(linkNamesArrived,400);});}
    private String linkSnippet(String snippet){String url=ChatText.firstUrl(snippet);if(url.isEmpty()||!ChatText.justUrl(snippet,url))return snippet;
        boolean music=MusicApps.link(url)!=null;JSONObject song=music?MusicApps.peekName(this,url):null;
        if(song!=null&&!song.optString("title").isEmpty()){String artist=song.optString("artist");return "\uD83C\uDFB5 "+song.optString("title")+(artist.isEmpty()?"":" \u00b7 "+artist);}
        JSONObject page=LinkPreviews.peekSaved(this,url);String title=page==null?"":page.optString("title").trim();
        return title.isEmpty()?snippet:(music?"\uD83C\uDFB5 ":"\uD83D\uDD17 ")+title;}
    /** The day's cake (or not) by a name in the list, for the row cache: a new day redraws a birthday row. */
    private String birthdayMark(JSONObject c){Birthdays.Birthday b=Birthdays.forChat(this,c);return b==null?(Birthdays.ready()?"":"?"):Birthdays.daysUntil(b,java.time.LocalDate.now())==0?"cake":"";}
    /** Inbox: swiping left and right does what you chose in Settings (at first: archive, and mark read or unread). None while picking chats. */
    private View swipeableChat(JSONObject c){View row=inboxRow(c);if(folder==3||pickingChats())return row;String left=swipeAction(true),right=swipeAction(false);
        View start=swipeHintFor(right,c,true),end=swipeHintFor(left,c,false);if(start==null&&end==null)return row;
        SwipeRow s=new SwipeRow(this,row,start,end,dp(96),dp(160));
        if(end!=null)s.onSwipeLeft(()->swipeDo(left,c));if(start!=null)s.onSwipeRight(()->swipeDo(right,c));
        return s;}
    // ---- Inbox: what swiping a chat does ----
    static final String[] SWIPE_KEYS={"archive","read","mute","pin","remind","delete","none"};
    static final String[] SWIPE_NAMES={"Archive","Mark read or unread","Mute or unmute","Pin or unpin","Remind me in 1 hour","Delete","Nothing"};
    static final String[] SWIPE_SHORT={"Archive","Read","Mute","Pin","Remind","Delete","Off"};
    /** What swiping a chat left (or right) does: one of SWIPE_KEYS. */
    String swipeAction(boolean left){String key=getSharedPreferences("paired",MODE_PRIVATE).getString(left?"swipe_left":"swipe_right",left?"archive":"read");
        for(String k:SWIPE_KEYS)if(k.equals(key))return key;return left?"archive":"read";}
    static String swipeName(String key,boolean shortName){for(int i=0;i<SWIPE_KEYS.length;i++)if(SWIPE_KEYS[i].equals(key))return (shortName?SWIPE_SHORT:SWIPE_NAMES)[i];return shortName?"Off":"Nothing";}
    /** Settings: a choice for swiping left and one for swiping right. */
    void chooseSwipes(Runnable after){List<String> labels=new ArrayList<>();List<Runnable> actions=new ArrayList<>();
        for(boolean left:new boolean[]{true,false}){labels.add((left?"Swipe left: ":"Swipe right: ")+swipeName(swipeAction(left),false));actions.add(()->chooseSwipe(left,after));}
        menuSheet("Swiping a chat in the list",labels,actions);}
    private void chooseSwipe(boolean left,Runnable after){List<String> labels=new ArrayList<>();List<Runnable> actions=new ArrayList<>();String now=swipeAction(left);
        for(int i=0;i<SWIPE_KEYS.length;i++){String key=SWIPE_KEYS[i];labels.add(SWIPE_NAMES[i]+(key.equals(now)?"  \u2713":""));
            actions.add(()->{getSharedPreferences("paired",MODE_PRIVATE).edit().putString(left?"swipe_left":"swipe_right",key).apply();rowCache.clear();if(after!=null)after.run();});}
        menuSheet(left?"Swipe left":"Swipe right",labels,actions);}
    /** The colored strip behind a swiped row, saying what letting go does; null for Nothing. */
    private View swipeHintFor(String action,JSONObject c,boolean atStart){String id=c.optString("conversationID");
        switch(action){
            case "archive":return swipeHint(folder==2?"Unarchive":"Archive",0xff2e7d5b,atStart);
            case "read":return swipeHint(chatSettings.unread(c)?"Mark read":"Mark unread",0xff3b6fd8,atStart);
            case "mute":return swipeHint(chatSettings.muted(id)?"Unmute":"Mute",0xff7c3aed,atStart);
            case "pin":return swipeHint(chatSettings.pinned(c)?"Unpin":"Pin",0xffd97706,atStart);
            case "remind":return swipeHint("Remind in 1 hour",0xffea580c,atStart);
            case "delete":return swipeHint("Delete",0xffdc2626,atStart);
            default:return null;}}
    private void swipeDo(String action,JSONObject c){String id=c.optString("conversationID");
        switch(action){
            case "archive":archive(c,folder!=2);break;
            case "read":if(chatSettings.unread(c))PairedService.markReadFromNotification(this,id,()->ui.post(this::renderInbox));else toggleUnread(id);break;
            case "mute":toggleMute(id);break;
            case "pin":togglePin(c);break;
            case "remind":remindChat(c,System.currentTimeMillis()+3_600_000L);renderInbox();break;
            case "delete":deleteChat(c);break;
            default:break;}}

    // ---- Inbox: picking several chats at once ----
    /** The chats picked in the list. While any are, tapping a chat picks it, and a bar of actions covers the title. */
    private final java.util.LinkedHashSet<String> pickedChats=new java.util.LinkedHashSet<>();private final List<String> listedChats=new ArrayList<>();private LinearLayout chatPickBar;
    private boolean pickingChats(){return !pickedChats.isEmpty();}
    private void pickChat(String id){if(!pickedChats.remove(id))pickedChats.add(id);if(pickedChats.isEmpty()){stopPickingChats();return;}renderInbox();showChatPickBar();}
    private void stopPickingChats(){pickedChats.clear();if(chatPickBar!=null&&chatPickBar.getParent() instanceof ViewGroup)((ViewGroup)chatPickBar.getParent()).removeView(chatPickBar);chatPickBar=null;if(screen.equals("inbox"))renderInbox();}
    /** A round check in place of a picked chat's photo. */
    private View pickedMark(int size){FrameLayout f=new FrameLayout(this);f.setBackground(oval(fab));ImageView i=new ImageView(this);i.setImageResource(R.drawable.ic_check);i.setImageTintList(ColorStateList.valueOf(onFab));
        f.addView(i,new FrameLayout.LayoutParams(dp(size*11/20),dp(size*11/20),Gravity.CENTER));f.setLayoutParams(new LinearLayout.LayoutParams(dp(size),dp(size)));return f;}
    /** " · 3 conversations", or nothing for one. */
    private static String conversations(int n){return n<=1?"":" \u00b7 "+n+" conversations";}
    /** The bar over the title while picking: how many, then read or unread, mute, archive, delete, and ⋮ for select all and pin. */
    private void showChatPickBar(){if(!screen.equals("inbox")||frame==null)return;if(chatPickBar!=null&&chatPickBar.getParent() instanceof ViewGroup)((ViewGroup)chatPickBar.getParent()).removeView(chatPickBar);
        List<JSONObject> list=new ArrayList<>();for(String id:pickedChats){JSONObject c=store.chat(id);if(c!=null)list.add(c);}
        boolean anyUnread=false,allMuted=!list.isEmpty(),allPinned=!list.isEmpty();
        for(JSONObject c:list){String id=c.optString("conversationID");if(chatSettings.unread(c))anyUnread=true;if(!chatSettings.muted(id))allMuted=false;if(!chatSettings.pinned(c))allPinned=false;}
        boolean read=anyUnread,unmute=allMuted,unpin=allPinned,unarchive=folder==2,blockedList=folder==3;
        LinearLayout bar=row();bar.setPadding(dp(4),dp(6),dp(4),dp(6));bar.setBackground(shape(card,18));bar.setElevation(dp(6));bar.setMinimumHeight(dp(60));
        bar.addView(icon(R.drawable.ic_back,ink,"Stop selecting",this::stopPickingChats));
        TextView count=text(pickedChats.size()+" selected",18,ink,true);count.setPadding(dp(6),0,dp(6),0);count.setSingleLine(true);bar.addView(count,new LinearLayout.LayoutParams(0,-2,1));
        if(!blockedList){
            bar.addView(icon(read?R.drawable.ic_done_all:R.drawable.ic_chat,ink,read?"Mark read":"Mark unread",()->pickedRead(list,read)));
            bar.addView(icon(unmute?R.drawable.ic_volume_on:R.drawable.ic_volume_off,ink,unmute?"Unmute":"Mute",()->pickedMute(list,!unmute)));
            bar.addView(icon(R.drawable.ic_archive,ink,unarchive?"Unarchive":"Archive",()->pickedArchive(list,!unarchive)));}
        bar.addView(icon(R.drawable.ic_delete,danger,"Delete",()->pickedDelete(list)));
        boolean all=!pickedChats.containsAll(listedChats);
        if(all||!blockedList)bar.addView(icon(R.drawable.ic_more,ink,"More options",()->{List<String> labels=new ArrayList<>();List<Runnable> actions=new ArrayList<>();
            if(all){labels.add("Select all");actions.add(()->{pickedChats.addAll(listedChats);renderInbox();showChatPickBar();});}
            if(!blockedList){labels.add(unpin?"Unpin":"Pin to top");actions.add(()->pickedPin(list,!unpin));}
            menuSheet(null,labels,actions);}));
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-1,-2,Gravity.TOP);lp.setMargins(dp(8),dp(4),dp(8),0);frame.addView(bar,lp);chatPickBar=bar;}
    private final Runnable inboxAgain=this::renderInbox;
    private void pickedRead(List<JSONObject> list,boolean read){int n=0;
        for(JSONObject c:list){String id=c.optString("conversationID");boolean unread=chatSettings.unread(c);if(unread!=read)continue;n++;
            if(read)PairedService.markReadFromNotification(this,id,()->ui.post(()->{ui.removeCallbacks(inboxAgain);ui.postDelayed(inboxAgain,150);}));else chatSettings.setMarkedUnread(id,true);}
        toast((read?"Marked read":"Marked unread")+conversations(n));stopPickingChats();}
    private void pickedMute(List<JSONObject> list,boolean on){int n=0;
        for(JSONObject c:list){String id=c.optString("conversationID");if(chatSettings.muted(id)==on)continue;n++;chatSettings.setMuted(id,on);if(on)PairedService.clearNotification(this,id);
            if(PairedService.ready())PairedService.execute(cl->{cl.muteChat(id,on);return "";},(v,e)->{});}
        toast((on?"Muted":"Unmuted")+conversations(n));stopPickingChats();}
    private void pickedPin(List<JSONObject> list,boolean on){for(JSONObject c:list)chatSettings.setPinned(c.optString("conversationID"),on);decoder.execute(()->Nudges.reschedule(this));
        toast((on?"Pinned":"Unpinned")+conversations(list.size()));stopPickingChats();}
    private void pickedArchive(List<JSONObject> list,boolean on){int[] left={list.size()},failed={0};stopPickingChats();
        for(JSONObject c:list){String id=c.optString("conversationID");
            PairedService.execute(cl->{cl.archiveChat(id,on);return "";},(v,e)->{if(!e.isEmpty())failed[0]++;else setStatus(c,on?"ARCHIVED":"ACTIVE");if(--left[0]>0)return;
                toast(failed[0]>0?failed[0]+(failed[0]==1?" conversation":" conversations")+" couldn't be "+(on?"archived":"moved")+". Check the connection.":(on?"Archived":"Moved to inbox")+conversations(list.size()));
                if(screen.equals("inbox"))renderInbox();});}}
    /** Hides them right away and deletes them a few seconds later unless Undo is tapped; more than one asks first. */
    private void pickedDelete(List<JSONObject> list){if(list.size()>1){new AlertDialog.Builder(this).setTitle("Delete "+list.size()+" conversations?").setMessage("They're deleted from your phone too.")
            .setNegativeButton("Cancel",null).setPositiveButton("Delete",(d,w)->deletePicked(list)).show();return;}deletePicked(list);}
    private void deletePicked(List<JSONObject> list){List<String> ids=new ArrayList<>();for(JSONObject c:list)ids.add(c.optString("conversationID"));pendingDeletes.addAll(ids);stopPickingChats();
        showUndo(list.size()==1?"Conversation deleted":list.size()+" conversations deleted",6000,()->{pendingDeletes.removeAll(ids);if(screen.equals("inbox"))renderInbox();},
            ()->{for(JSONObject c:list){String id=c.optString("conversationID");PairedService.execute(cl->{cl.deleteChat(c.toString());return "";},(v,e)->{pendingDeletes.remove(id);
                if(!e.isEmpty()){error(e);if(screen.equals("inbox"))renderInbox();return;}store.deleteChat(id);PairedService.chatGone(this,id);if(screen.equals("inbox"))renderInbox();});}});}

    /** The ↓ button over a chat: shown when scrolled up, with how many new messages arrived meanwhile. */
    private void updateJumpButton(){if(jumpButton==null)return;if(pinnedBottom){jumpButton.setVisibility(View.GONE);newWhileAway=0;return;}
        jumpButton.setText(newWhileAway>0?"↓  "+newWhileAway+" new":"↓");jumpButton.setContentDescription(newWhileAway>0?newWhileAway+" new messages. Jump to latest.":"Jump to latest");jumpButton.setVisibility(View.VISIBLE);}
    private void jumpToLatest(){if(scroll==null)return;if(drawnUntil>0){drawnUntil=0;limit=WINDOW;renderMessages(true);return;}View ch=scroll.getChildAt(0);if(ch!=null)scroll.smoothScrollTo(0,ch.getHeight());pinnedBottom=true;newWhileAway=0;updateJumpButton();}

    /** GIFs and stickers inserted from the keyboard become attachments. */
    private final android.view.OnReceiveContentListener keyboardContent=(view,payload)->{
        android.content.ClipData clip=payload.getClip();List<Uri> uris=new ArrayList<>();for(int i=0;i<clip.getItemCount();i++)if(clip.getItemAt(i).getUri()!=null)uris.add(clip.getItemAt(i).getUri());
        uris.removeIf(u->!safeIncoming(u));if(uris.isEmpty())return payload; // plain text: let the box handle it
        decoder.execute(()->{List<Outgoing> added=new ArrayList<>();String problem=null;for(Uri u:uris){try{added.add(copyIn(u));}catch(Exception e){problem=e.getMessage();}}
            String p=problem;ui.post(()->{outgoingChat=chatId;outgoing.addAll(added);renderAttachments();if(p!=null)toast(p);});});
        return null;};

    private void copyCode(String code){NotificationActions.copyCode(this,code);toast("Code copied");}
    /** Under a message with a login or verification code: one tap copies it. */
    private View codeChip(String code,boolean outgoing,ChatTheme theme){LinearLayout r=row();r.setGravity(outgoing?Gravity.END:Gravity.START);r.setPadding(dp(14),dp(4),dp(14),0);
        TextView t=text("Copy code  "+code,14,theme.accent(dark),true);t.setPadding(dp(14),dp(6),dp(14),dp(6));GradientDrawable g=shape(Color.TRANSPARENT,16);g.setStroke(dp(1),theme.accent(dark));t.setBackground(g);
        t.setContentDescription("Copy code "+code);t.setOnClickListener(v->copyCode(code));r.addView(t);return r;}

    /** What Google says about one message. It reports the current status only, not delivery or read times. */
    private void messageDetails(JSONObject m){JSONObject c=store.chat(chatId);if(c==null)return;boolean out=PairedProtocol.outgoing(m,c);LinearLayout content=vertical();
        content.addView(text("Message details",18,ink,true));gap(content,8);
        java.text.DateFormat full=java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.FULL,java.text.DateFormat.SHORT);
        detailRow(content,"Type",PairedProtocol.kind(m,c).equals("RCS")?"Chat message (RCS)":PairedProtocol.kind(m,c).equals("MMS")?"Picture message (MMS)":"Text message (SMS)");
        if(out){detailRow(content,"From","You");List<JSONObject> people=PairedProtocol.members(c);
            detailRow(content,"To",people.size()==1?PairedProtocol.name(people.get(0))+numberSuffix(people.get(0)):people.size()+" people in "+PairedProtocol.title(c));}
        else {JSONObject p=PairedProtocol.participant(c,m.optString("participantID"));detailRow(content,"From",senderName(m,c)+(p==null?"":numberSuffix(p)));}
        detailRow(content,out?"Sent":"Received",full.format(new Date(PairedProtocol.time(m))));
        if(out)detailRow(content,"Status",PairedProtocol.statusLabel(m));
        long size=0;for(JSONObject media:PairedProtocol.media(m))size+=media.optLong("size");if(size>0)detailRow(content,"Attachments",PairedProtocol.media(m).size()+" • "+PairedProtocol.size(size));
        gap(content,8);content.addView(text("Google shares each message's current status, not the exact time it was delivered or read.",13,muted,false));sheet(content);}
    private String numberSuffix(JSONObject p){String n=p.optString("formattedNumber",PairedProtocol.number(p));return n.isEmpty()||n.equals(PairedProtocol.name(p))?"":" ("+n+")";}
    private void detailRow(LinearLayout parent,String label,String value){LinearLayout r=vertical();r.setPadding(dp(8),dp(8),dp(8),dp(8));
        r.addView(text(label,13,muted,false));TextView v=text(value,16,ink,false);v.setTextIsSelectable(true);r.addView(v);parent.addView(r);}

    /** Starred messages from every chat; tap one to open it in its chat. */
    // ---- Recipe box ----
    /** Who a kept recipe is from: the person in a one-to-one chat, or who sent it in a group. */
    private String recipeFrom(JSONObject m){JSONObject c=store.chat(m.optString("conversationID"));if(c==null)return "Someone";
        if(PairedProtocol.outgoing(m,c))return "You";return PairedProtocol.other(c)==null?senderName(m,c):PairedProtocol.title(c);}
    /** Its name: from its first line ("Bloody Basil"), the recipe page's title, or its first words. */
    private String recipeTitle(JSONObject m){String text=PairedProtocol.text(m),url=ChatText.firstUrl(text);
        if(!RecipePlan.written(text)&&!url.isEmpty()){String named=RecipePlan.title(text);if(!named.isEmpty())return named;
            // A link: the dish's name its page gives (read once and kept), else the page's title, else its address.
            JSONObject e=recipeBox.entry(m.optString("messageID"));if(e!=null&&!e.optString("dish").isEmpty())return e.optString("dish");
            JSONObject p=LinkPreviews.peekSaved(this,url);if(p!=null&&!p.optString("dish").isEmpty())return p.optString("dish");
            String page=p==null?"":RecipePlan.dish(p.optString("title")),slug=RecipePlan.slugTitle(url);
            boolean cut=page.endsWith("...")||page.endsWith("\u2026");String whole=page.replaceAll("\\s*(\\.\\.\\.|\u2026)$","");
            if(!page.isEmpty()&&!(cut&&slug.length()>whole.length()))return page;if(!slug.isEmpty())return slug;return page.isEmpty()?ChatText.domain(url):page;}
        String t=RecipePlan.named(text)[0];return t.isEmpty()?"Recipe":t;}
    private final Set<String> dishAsked=new HashSet<>();
    private final Runnable recipesRedraw=()->{if(screen.equals("recipes")&&scroll!=null){int y=scroll.getScrollY();recipeBoxScreen(recipeChat);ScrollView sv=scroll;sv.post(()->sv.scrollTo(0,y));}};
    /**
     * Recipe links whose page hasn't been read yet: read now for the dish's name (once each, kept with the
     * recipe). Only for people you know, as with link previews in a chat.
     */
    private void readDishes(List<JSONObject> list){if(!linkPreviewsOn())return;
        for(JSONObject m:list){String id=m.optString("messageID"),text=PairedProtocol.text(m),url=ChatText.firstUrl(text);if(url.isEmpty()||RecipePlan.written(text))continue;
            JSONObject e=recipeBox.entry(id);if(e==null||e.optBoolean("dishRead")||!dishAsked.add(id))continue;
            JSONObject c=store.chat(m.optString("conversationID"));if(c==null||!PairedProtocol.allKnown(c))continue;
            LinkPreviews.loadRecipe(this,url,p->{if(p.optBoolean("dishChecked"))recipeBox.setDish(id,p.optString("dish"));ui.removeCallbacks(recipesRedraw);ui.postDelayed(recipesRedraw,600);});}}
    /** A line of what's in it, under its name (without repeating the name). */
    private String recipeGlance(JSONObject m){String text=PairedProtocol.text(m),url=ChatText.firstUrl(text);
        if(!RecipePlan.written(text)&&!url.isEmpty())return ChatText.domain(url);
        return RecipePlan.named(text)[1].replace("\n"," \u00b7 ");}
    /**
     * The recipe box: recipes people sent you, under who sent them, newest first. {@code onlyChat} narrows
     * it to one chat (from its Details). Tap one for the whole recipe.
     */
    private void recipeBoxScreen(String onlyChat){remember();recipeChat=onlyChat==null?"":onlyChat;base("recipes");
        JSONObject oc=recipeChat.isEmpty()?null:store.chat(recipeChat);
        header(oc==null?"Recipe box":"Recipes from "+PairedProtocol.title(oc),()->{if(recipeChat.isEmpty())inbox();else details();});
        scroll=new ScrollView(this);items=vertical();items.setPadding(dp(12),0,dp(12),dp(32));scroll.addView(items);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        List<JSONObject> list=recipeBox.all();if(!recipeChat.isEmpty())list.removeIf(m->!recipeChat.equals(m.optString("conversationID")));
        // Look again: everything on this phone, or (for one person) their whole conversation, loading what isn't here yet.
        String lookFor=recipeChat;LinearLayout look=menuGroup(items);
        View lookRow=menuDetailRow(look,R.drawable.ic_search,0xff3b82f6,lookFor.isEmpty()?"Look through all my messages":"Look through the whole conversation"," ",false,()->{if(lookFor.isEmpty())recipeRescan(null);else recipesWholeConversation(lookFor);});
        recipeLookLine=(TextView)((ViewGroup)((ViewGroup)lookRow).getChildAt(1)).getChildAt(1);watchRecipeLook();drawRecipeLook();gap(items,10);
        if(list.isEmpty()){TextView e=text(oc==null?"Recipes people send you land here, under who sent them.\n\nLong-press any message and tap Save to recipe box to add one yourself."
                :"No recipes from "+PairedProtocol.title(oc)+" yet.\n\nLong-press any message and tap Save to recipe box to add one yourself.",15,muted,false);
            e.setGravity(Gravity.CENTER);e.setPadding(dp(24),dp(32),dp(24),dp(24));items.addView(e);return;}
        Map<String,List<JSONObject>> byPerson=new LinkedHashMap<>();for(JSONObject m:list)byPerson.computeIfAbsent(recipeFrom(m),k->new ArrayList<>()).add(m);
        boolean one=byPerson.size()==1&&oc!=null&&PairedProtocol.other(oc)!=null;
        for(Map.Entry<String,List<JSONObject>> e:byPerson.entrySet()){if(!one)items.addView(sectionLabel(e.getKey()));LinearLayout card=menuGroup(items);
            for(JSONObject m:e.getValue()){LinearLayout r=row();r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(dp(14),dp(12),dp(14),dp(12));r.setMinimumHeight(dp(64));
                r.addView(menuChip(R.drawable.ic_recipe,0xfff97316),new LinearLayout.LayoutParams(dp(32),dp(32)));
                LinearLayout texts=vertical();texts.setPadding(dp(14),0,dp(4),0);String title=recipeTitle(m);texts.addView(text(title,16,ink,false));
                TextView glance=text(recipeGlance(m),13,muted,false);glance.setMaxLines(2);glance.setEllipsize(TextUtils.TruncateAt.END);if(glance.length()>0)texts.addView(glance);
                texts.addView(text(noteDate(PairedProtocol.time(m)),12,muted,false));r.addView(texts,new LinearLayout.LayoutParams(0,-2,1));
                r.setContentDescription(title+", from "+e.getKey());pressable(r);r.setOnClickListener(v->recipeCard(m));r.setOnLongClickListener(v->{recipeCard(m);return true;});addSettingRow(card,r);}
            gap(items,6);}
        readDishes(list);}
    private TextView recipeLookLine;
    /** The line under "Look through…": what it does, or how far it's got (it runs in the background: RecipeLook). */
    private void drawRecipeLook(){if(recipeLookLine==null||!screen.equals("recipes"))return;String id=recipeChat;String t;
        if(RecipeLook.busy(id)&&RecipeLook.loading)t="Loading it from your phone\u2026 "+(RecipeLook.pages==0?"":"about "+String.format(Locale.US,"%,d",RecipeLook.pages*100)+" older messages so far ")+"\u00b7 tap to stop";
        else if(RecipeLook.busy(id))t="Looking\u2026 you can leave this screen";
        else if(id.isEmpty())t="Everything on this phone";
        else t=store.page("messages:"+id,false).isEmpty()?"All of it is on this phone":"Loads the rest from your phone first";
        recipeLookLine.setText(t);recipeLookLine.setVisibility(View.VISIBLE);}
    /** Looks through what's on this phone (one chat, or all) for recipes, in the background. */
    private void recipeRescan(String onlyChat){if(!RecipeLook.start(this,onlyChat))toast("Already looking through your messages.");}
    /** One person: their whole conversation loaded from your phone first, then looked through; tap again to stop loading. */
    private void recipesWholeConversation(String id){
        if(RecipeLook.busy(id)){if(RecipeLook.loading){RecipeLook.stop();toast("Stopping\u2026 what's loaded is still looked through.");}return;}
        if(!store.page("messages:"+id,false).isEmpty()&&!PairedService.ready()){toast("Connect to Google Messages first.");return;}
        if(!RecipeLook.start(this,id))toast("Still looking through other messages.");}
    /** While the recipe box is on screen, it follows the look-through and shows what it found. */
    private RecipeLook.Watcher recipeWatcher;
    private void watchRecipeLook(){RecipeLook.watcher=recipeWatcher=new RecipeLook.Watcher(){
        public boolean showing(){return started&&screen.equals("recipes")&&!isFinishing();}
        public void changed(){drawRecipeLook();}
        public void done(int found){toast(RecipeLook.summary(found));if(screen.equals("recipes")){recipeBox=new RecipeBox(PairedActivity.this);recipeBoxScreen(recipeChat);}}};}
    /** One recipe, all of it: its name, who sent it and when, the recipe (or its page), and what to do with it. */
    private void recipeCard(JSONObject m){Dialog[] d=new Dialog[1];LinearLayout content=vertical();content.setPadding(dp(8),0,dp(8),dp(4));
        String text=PairedProtocol.text(m),title=recipeTitle(m),url=ChatText.firstUrl(text);
        TextView name=text(title,22,ink,true);content.addView(name);
        TextView from=text("From "+recipeFrom(m)+" \u00b7 "+noteDate(PairedProtocol.time(m)),13,muted,false);from.setPadding(0,dp(2),0,dp(12));content.addView(from);
        String body=text;if(!RecipePlan.title(text).isEmpty()){int nl=text.indexOf('\n');body=nl<0?"":text.substring(nl+1).trim();}
        if(!RecipePlan.written(text)&&!url.isEmpty()){
            // A link: the page's picture and what it says about the dish, and any words sent with it (not the address).
            body=text.replace(url,"").trim();JSONObject p=LinkPreviews.peekSaved(this,url);
            if(p!=null&&!p.optString("image").isEmpty()){int w=getResources().getDisplayMetrics().widthPixels-dp(40),h=dp(180);ImageView pic=new ImageView(this);pic.setScaleType(ImageView.ScaleType.CENTER_CROP);
                pic.setBackground(shape(surface,16));pic.setClipToOutline(true);content.addView(pic,new LinearLayout.LayoutParams(-1,h));gap(content,10);File f=new File(p.optString("image"));
                decoder.execute(()->{Bitmap bm=MediaCache.decodeToCover(f,w,h,false);pic.post(()->{if(bm!=null)pic.setImageBitmap(bm);else pic.setVisibility(View.GONE);});});}
            String about=p==null?"":p.optString("description").trim();if(!about.isEmpty()){TextView d2=text(about,15,muted,false);d2.setPadding(dp(2),0,dp(2),dp(10));content.addView(d2);}}
        if(!body.isEmpty()){TextView words=text(body,16,ink,false);words.setTextIsSelectable(true);words.setLineSpacing(dp(3),1f);words.setPadding(dp(14),dp(12),dp(14),dp(12));words.setBackground(shape(surface,16));content.addView(words,new LinearLayout.LayoutParams(-1,-2));gap(content,10);}
        LinearLayout actions=menuGroup(content);
        if(!url.isEmpty())menuRow(actions,R.drawable.ic_open,0xff3b82f6,"Open the recipe",ChatText.domain(url),false,()->{d[0].dismiss();openLink(url);});
        menuRow(actions,R.drawable.ic_chat,0xff14b8a6,"Show in chat",null,false,()->{d[0].dismiss();openMessage(m);});
        menuRow(actions,R.drawable.ic_copy,0xff8b5cf6,"Copy",null,false,()->{getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Recipe",text));toast("Copied");});
        menuRow(actions,R.drawable.ic_send,0xff3b82f6,"Share",null,false,()->{d[0].dismiss();startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,text),null));});
        menuRow(actions,R.drawable.ic_delete,0xffef4444,"Remove from recipe box",null,true,()->{d[0].dismiss();recipeBox.remove(m.optString("messageID"));toast("Removed from your recipe box");if(screen.equals("recipes"))recipeBoxScreen(recipeChat);});
        ScrollView sc=new ScrollView(this);sc.setVerticalScrollBarEnabled(false);sc.addView(content);d[0]=sheet(sc);}
    private void starredScreen(){remember();base("starred");header("Starred messages",this::inbox);
        scroll=new ScrollView(this);items=vertical();items.setPadding(dp(8),0,dp(8),dp(32));scroll.addView(items);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        List<JSONObject> list=starred.all();
        if(list.isEmpty()){TextView e=text("Long-press any message and tap Star to keep it here.",15,muted,false);e.setGravity(Gravity.CENTER);e.setPadding(dp(24),dp(48),dp(24),dp(24));items.addView(e);return;}
        for(JSONObject m:list)items.addView(messageResult(m,true));}
    /** A found or starred message: chat • sender • date, then its text. */
    private View messageResult(JSONObject m,boolean showChat){String chatID=m.optString("conversationID");JSONObject c=store.chat(chatID);
        LinearLayout r=vertical();r.setPadding(dp(12),dp(12),dp(12),dp(12));pressable(r);
        String who=PairedProtocol.outgoing(m,c)?"You":senderFirst(m,c);
        r.addView(text((showChat&&c!=null?PairedProtocol.title(c)+" • ":"")+who+" • "+separatorStamp(PairedProtocol.time(m)),12,muted,false));
        TextView t=text(m.has("_photoText")?"Text in picture: "+m.optString("_photoText"):m.has("_transcript")?"Voice message: "+m.optString("_transcript"):displayBody(m),15,ink,false);t.setMaxLines(3);t.setEllipsize(TextUtils.TruncateAt.END);r.addView(t);
        r.setOnClickListener(v->openMessage(m));return r;}
    private void openMessage(JSONObject m){String chatID=m.optString("conversationID");if(store.chat(chatID)==null){toast("That conversation isn't synced here.");return;}
        thread(chatID);if(store.message(m.optString("messageID"))==null){toast("That message isn't in the synced history.");return;}ui.post(()->showMessage(m));}

    // ---- Shared in this chat: photos & videos, links, and files, newest first and by month ----
    /** One thing shared in a chat: a photo, video or file (media), or a link (url), and the message it came in. */
    private static final class SharedItem{final JSONObject message,media;final String url;final long time;
        SharedItem(JSONObject message,JSONObject media,String url){this.message=message;this.media=media;this.url=url;this.time=PairedProtocol.time(message);}}
    private static final class Shared{final List<SharedItem> photos=new ArrayList<>(),links=new ArrayList<>(),files=new ArrayList<>(),songs=new ArrayList<>();boolean wrote;}
    /** Everything shared in a chat's synced history. A link sent more than once is listed once, at its newest. */
    private Shared sharedIn(String chat){Shared s=new Shared();JSONObject c=store.chat(chat);
        for(JSONObject m:store.mediaMessages(chat,600))for(JSONObject media:PairedProtocol.media(m)){String k=PairedProtocol.mediaKind(media);
            (k.equals("image")||k.equals("video")?s.photos:s.files).add(new SharedItem(m,media,null));}
        java.util.Set<String> seen=new HashSet<>();
        // A shared location's map link is a place, not a link someone sent.
        for(JSONObject m:store.linkMessages(chat,600)){if(PairedProtocol.location(m)!=null)continue;
            for(String url:ChatText.urls(PairedProtocol.text(m)))if(seen.add(url.toLowerCase(Locale.ROOT))){SharedItem it=new SharedItem(m,null,url);s.links.add(it);
                // Songs (and albums, artists, podcasts): in Links, and on their own in Songs.
                if(MusicApps.link(url)!=null)s.songs.add(it);}}
        if(!s.songs.isEmpty())HeardSongs.warm(this);
        if(c!=null)for(JSONObject m:store.messages(chat,200))if(PairedProtocol.outgoing(m,c)){s.wrote=true;break;}
        return s;}
    private String sharedChat="";private Shared sharedData;private long sharedAt;private int sharedTab;
    /** Reads what's shared in the background (it goes through the whole chat) and hands it over on the main thread. */
    private void loadShared(String chat,java.util.function.Consumer<Shared> then){
        if(sharedData!=null&&sharedChat.equals(chat)&&System.currentTimeMillis()-sharedAt<30_000){then.accept(sharedData);return;}
        decoder.execute(()->{Shared s=sharedIn(chat);ui.post(()->{sharedChat=chat;sharedData=s;sharedAt=System.currentTimeMillis();then.accept(s);});});}
    /** In Details: the newest photos, then how many photos, links and files, each opening its list. */
    private void fillSharedSummary(LinearLayout box,Shared s){box.removeAllViews();gap(box,20);box.addView(text("Shared",14,muted,true));gap(box,6);
        int recipes=recipeBox.count(chatId);
        if(s.photos.isEmpty()&&s.links.isEmpty()&&s.files.isEmpty()&&s.songs.isEmpty()){TextView none=text("Nothing shared in the synced history yet.",15,muted,false);none.setPadding(dp(8),dp(8),dp(8),dp(8));box.addView(none);recipesRow(box,recipes);return;}
        if(!s.photos.isEmpty()){int cols=4,g=dp(4),tile=(getResources().getDisplayMetrics().widthPixels-dp(16)-g*(cols-1))/cols;LinearLayout strip=row();
            for(int i=0;i<Math.min(cols,s.photos.size());i++){LinearLayout.LayoutParams tl=new LinearLayout.LayoutParams(tile,tile);if(i>0)tl.setMarginStart(g);strip.addView(sharedTile(s.photos.get(i),tile),tl);}
            box.addView(strip);gap(box,4);}
        // One line of small tiles, each opening its tab (recipes: the recipe box, just theirs).
        LinearLayout tiles=row();String id=chatId;
        sharedTileButton(tiles,R.drawable.ic_gallery,"Photos",s.photos.size(),()->sharedScreen(0));
        if(!s.songs.isEmpty())sharedTileButton(tiles,R.drawable.ic_music_note,"Songs",s.songs.size(),()->sharedScreen(3));
        sharedTileButton(tiles,R.drawable.ic_recipe,"Recipes",recipes,()->recipeBoxScreen(id));
        sharedTileButton(tiles,R.drawable.ic_link,"Links",s.links.size(),()->sharedScreen(1));
        sharedTileButton(tiles,R.drawable.ic_file,"Files",s.files.size(),()->sharedScreen(2));
        gap(box,4);box.addView(tiles,new LinearLayout.LayoutParams(-1,-2));}
    /** A small tile: icon, how many, what. One with none is dimmed and does nothing (except Recipes, which can look for some). */
    private void sharedTileButton(LinearLayout tiles,int icon,String label,int count,Runnable open){boolean any=count>0||label.equals("Recipes");
        LinearLayout t=vertical();t.setGravity(Gravity.CENTER_HORIZONTAL);t.setPadding(dp(4),dp(12),dp(4),dp(10));t.setBackground(shape(surface,16));
        ImageView i=new ImageView(this);i.setImageResource(icon);i.setImageTintList(ColorStateList.valueOf(any?chatSettings.theme(chatId).accent(dark):muted));t.addView(i,new LinearLayout.LayoutParams(dp(22),dp(22)));
        TextView n=text(count>999?String.format(Locale.US,"%,d",count):String.valueOf(count),16,any?ink:muted,true);n.setPadding(0,dp(6),0,0);n.setGravity(Gravity.CENTER_HORIZONTAL);t.addView(n);
        TextView l=text(label,12,muted,false);l.setSingleLine(true);l.setGravity(Gravity.CENTER_HORIZONTAL);t.addView(l);if(!any)t.setAlpha(0.6f);
        t.setContentDescription((label.equals("Photos")?"Photos & videos":label)+", "+count);if(any){pressDim(t);t.setOnClickListener(v->open.run());}
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);lp.setMargins(dp(3),0,dp(3),0);tiles.addView(t,lp);}
    /** Recipes from this chat: the recipe box, just theirs, always there (with "Look through the whole conversation" inside). */
    private void recipesRow(LinearLayout box,int recipes){LinearLayout r=row();r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(dp(8),dp(14),dp(8),dp(14));r.addView(text("Recipes",17,ink,false),new LinearLayout.LayoutParams(0,-2,1));
        r.addView(text((recipes==0?"None yet":String.valueOf(recipes))+"  \u203a",15,muted,false));r.setContentDescription("Recipes, "+(recipes==0?"none yet":String.valueOf(recipes)));pressable(r);String id=chatId;r.setOnClickListener(v->recipeBoxScreen(id));box.addView(r);}
    private void mediaScreen(){sharedScreen(0);}
    /** Photos & videos, songs (when there are any), links, and files shared in this chat, in tabs, newest first under month headings. */
    private void sharedScreen(int tab){JSONObject c=store.chat(chatId);if(c==null)return;String id=chatId;sharedTab=tab;base("media");header("Shared",this::details);
        LinearLayout tabs=row();tabs.setPadding(dp(12),0,dp(12),dp(8));HorizontalScrollView tabScroll=new HorizontalScrollView(this);tabScroll.setHorizontalScrollBarEnabled(false);tabScroll.addView(tabs);root.addView(tabScroll);
        historyLine=text("",13,chatSettings.theme(chatId).accent(dark),false);historyLine.setPadding(dp(20),0,dp(20),dp(10));pressable(historyLine);historyLine.setOnClickListener(v->historyTapped(id));root.addView(historyLine);drawHistoryLine(id);
        scroll=new ScrollView(this);scroll.setVerticalScrollBarEnabled(false);items=vertical();items.setPadding(dp(8),0,dp(8),dp(32));scroll.addView(items);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        TextView wait=text("Loading…",15,muted,false);wait.setGravity(Gravity.CENTER);wait.setPadding(dp(24),dp(48),dp(24),dp(24));items.addView(wait);
        loadShared(id,s->{if(!screen.equals("media")||!chatId.equals(id))return;drawSharedTabs(tabs,s,c);drawShared(s,c);});}
    /**
     * Shared page: it lists what's loaded, which for a long chat isn't all of it. While there's older history
     * on your phone, a line here loads the whole conversation, page by page (100 messages each), with Stop.
     */
    private TextView historyLine;private boolean historyLoading;private int historyPages;private String historyChat="";
    private void drawHistoryLine(String id){if(historyLine==null)return;boolean here=historyLoading&&historyChat.equals(id);
        if(!here&&store.page("messages:"+id,false).isEmpty()){historyLine.setVisibility(View.GONE);return;}
        historyLine.setVisibility(View.VISIBLE);
        historyLine.setText(here?"Loading the whole conversation from your phone\u2026 "+(historyPages==0?"":"about "+String.format(Locale.US,"%,d",historyPages*100)+" older messages so far ")+"\u00b7 Stop"
            :"This shows what\u2019s loaded so far \u00b7 Load the whole conversation");
        historyLine.setContentDescription(historyLine.getText()+(here?". Tap to stop.":". Tap to load it."));}
    private void historyTapped(String id){
        if(historyLoading){if(historyChat.equals(id)){historyLoading=false;historyLine.setText("Stopping\u2026");}else toast("Still loading another conversation.");return;}
        if(!PairedService.ready()){toast("Connect to Google Messages first.");return;}
        historyLoading=true;historyChat=id;historyPages=0;drawHistoryLine(id);
        Diagnostics.note("Loading a whole conversation's history");loadWholeHistory(id);}
    private void loadWholeHistory(String id){
        if(!historyLoading){historyDone(id,"");return;}
        String cursor=store.page("messages:"+id,false);if(cursor.isEmpty()){historyLoading=false;historyDone(id,"");return;}
        PairedService.loadMessages(id,cursor,(v,e)->{
            if(!e.isEmpty()){historyLoading=false;historyDone(id,"Couldn\u2019t load more from your phone. Try again in a moment; it carries on from where it stopped.");return;}
            historyPages++;if(screen.equals("media")&&chatId.equals(id))drawHistoryLine(id);
            ui.postDelayed(()->loadWholeHistory(id),250);});}
    private void historyDone(String id,String problem){
        Diagnostics.note("Whole-conversation history: "+historyPages+" pages"+(problem.isEmpty()?"":", stopped by a problem"));
        if(!problem.isEmpty())toast(problem);
        else if(store.page("messages:"+id,false).isEmpty())toast("Loaded the whole conversation, as far back as your phone shares it.");
        if(screen.equals("media")&&chatId.equals(id))sharedScreen(sharedTab);}
    private void drawSharedTabs(LinearLayout tabs,Shared s,JSONObject c){tabs.removeAllViews();String[] names={"Photos","Links","Files","Songs"};int[] counts={s.photos.size(),s.links.size(),s.files.size(),s.songs.size()};
        for(int k:new int[]{0,3,1,2}){if(k==3&&counts[3]==0&&sharedTab!=3)continue;int which=k;boolean on=k==sharedTab;TextView chip=text(names[k]+"  "+counts[k],14,on?onFab:ink,on);chip.setPadding(dp(14),dp(8),dp(14),dp(8));chip.setBackground(shape(on?fab:surface,18));
            chip.setContentDescription((k==0?"Photos and videos":names[k])+", "+counts[k]+(on?", selected":""));pressDim(chip);
            chip.setOnClickListener(v->{if(sharedTab==which)return;sharedTab=which;drawSharedTabs(tabs,s,c);drawShared(s,c);});
            LinearLayout.LayoutParams cl=new LinearLayout.LayoutParams(-2,-2);cl.setMarginEnd(dp(8));tabs.addView(chip,cl);}}
    private void drawShared(Shared s,JSONObject c){items.removeAllViews();scroll.scrollTo(0,0);List<SharedItem> list=sharedTab==0?s.photos:sharedTab==1?s.links:sharedTab==3?s.songs:s.files;
        if(list.isEmpty()){TextView e=text(sharedTab==0?"No photos or videos in the synced history yet.":sharedTab==1?"No links in the synced history yet.":sharedTab==3?"No songs in the synced history yet.":"No files or voice messages in the synced history yet.",15,muted,false);
            e.setGravity(Gravity.CENTER);e.setPadding(dp(24),dp(48),dp(24),dp(24));items.addView(e);return;}
        int cols=3,g=dp(4),tile=(getResources().getDisplayMetrics().widthPixels-dp(16)-g*(cols-1))/cols,previews=0;String month="";LinearLayout line=null;int inRow=0;
        // Link previews fetch the page, which tells its owner you looked: only where they're on and you know the people (as in the chat).
        boolean fetch=linkPreviewsOn()&&c!=null&&(PairedProtocol.allKnown(c)||s.wrote);
        if(sharedTab==3){drawSongs(s,c,fetch);return;}
        if(sharedTab==0)photoGrabRow(s,c);
        sharedTiles.clear();
        for(SharedItem it:list){String m=monthLabel(it.time);if(!m.equals(month)){month=m;items.addView(sectionLabel(m));line=null;}
            if(sharedTab==0){if(line==null||inRow==cols){line=row();LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=g;items.addView(line,lp);inRow=0;}
                LinearLayout.LayoutParams tl=new LinearLayout.LayoutParams(tile,tile);if(inRow>0)tl.setMarginStart(g);line.addView(sharedTile(it,tile),tl);inRow++;}
            else if(sharedTab==1)items.addView(linkRow(it,c,fetch&&previews++<30));
            else items.addView(fileRow(it,c));}}
    /** Songs tab: just the songs you haven't heard yet. */
    private boolean songsNotHeard;
    /**
     * Songs tab: every song, album, artist and podcast link sent here, newest first, named by its own
     * service, with whether a song someone sent has played on this phone since (HeardSongs). "Not heard
     * yet" narrows it to those; "Make it a playlist" puts the songs on the playlist page, like the recap.
     */
    private void drawSongs(Shared s,JSONObject c,boolean fetch){int unheard=0;for(SharedItem it:s.songs)if(unheardSong(it,c))unheard++;
        int accent=chatSettings.theme(chatId).accent(dark);
        LinearLayout bar=row();bar.setGravity(Gravity.CENTER_VERTICAL);bar.setPadding(dp(4),dp(2),dp(4),dp(6));
        for(int k=0;k<2;k++){boolean only=k==1,on=only==songsNotHeard;String label=only?"Not heard yet  "+unheard:"All";
            TextView chip=text(label,14,on?onFab:ink,on);chip.setPadding(dp(14),dp(8),dp(14),dp(8));chip.setBackground(shape(on?fab:surface,18));
            chip.setContentDescription((only?"Not heard yet, "+unheard:"All songs")+(on?", selected":""));pressDim(chip);
            chip.setOnClickListener(v->{if(songsNotHeard==only)return;songsNotHeard=only;drawShared(s,c);});
            LinearLayout.LayoutParams cl=new LinearLayout.LayoutParams(-2,-2);cl.setMarginEnd(dp(8));bar.addView(chip,cl);}
        bar.addView(new View(this),new LinearLayout.LayoutParams(0,1,1));
        Set<String> sent=playlistSent(chatId);int fresh=0,every=0;
        for(SharedItem it:s.songs)if(playlistSong(it)){every++;if(!sent.contains(MediaCache.hash(it.url)))fresh++;}
        int freshCount=fresh,everyCount=every;
        TextView make=text(sent.isEmpty()?"Make it a playlist":fresh==0?"Playlist up to date":"Update playlist \u00b7 "+fresh+" new",14,accent,true);make.setPadding(dp(10),dp(8),dp(6),dp(8));pressable(make);
        make.setContentDescription("Make it a playlist: the songs, on a page that adds them to Spotify, Apple Music, YouTube Music and more");
        make.setOnClickListener(v->{
            if(sent.isEmpty()){songsPlaylist(s,c,fetch,false);return;}
            List<String> labels=new ArrayList<>();List<Runnable> picks=new ArrayList<>();
            if(freshCount>0){labels.add("Add the "+freshCount+(freshCount==1?" new song":" new songs"));picks.add(()->songsPlaylist(s,c,fetch,true));}
            labels.add("Every song ("+everyCount+")");picks.add(()->songsPlaylist(s,c,fetch,false));
            menuSheet(freshCount>0?"Update the playlist":"Every song is in your playlist",labels,picks);});
        bar.addView(make);
        items.addView(bar);
        View auto=autoPlaylistRow(s,c);if(auto!=null)items.addView(auto);
        String month="";int names=0,shown=0;
        for(SharedItem it:s.songs){if(songsNotHeard&&!unheardSong(it,c))continue;String m=monthLabel(it.time);if(!m.equals(month)){month=m;items.addView(sectionLabel(m));}
            items.addView(songRow(it,c,fetch&&names++<80));shown++;}
        if(shown==0){TextView e=text("You've heard every song sent here.",15,muted,false);e.setGravity(Gravity.CENTER);e.setPadding(dp(24),dp(48),dp(24),dp(24));items.addView(e);}}
    /**
     * Songs tab: whose songs go to a YouTube playlist (YouTubePlaylists): a switch for the other person
     * in a one-to-one chat; the people to pick in a group. It's per person, so it covers any chat.
     */
    private View autoPlaylistRow(Shared s,JSONObject c){JSONObject other=PairedProtocol.other(c);
        LinearLayout r=row();r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(dp(8),dp(2),dp(8),dp(10));LinearLayout texts=vertical();
        if(other!=null){String number=PairedProtocol.number(other),name=PairedProtocol.title(c);if(number.isEmpty())return null;
            boolean on=YouTubePlaylists.ready(this)&&YouTubePlaylists.on(this,number);
            texts.addView(text("Add their songs to YouTube",15,ink,false));
            texts.addView(text(on?"Into \u201c"+YouTubePlaylists.playlistName(this,number)+"\u201d, from any chat":"A playlist of every song they send",13,muted,false));
            r.addView(texts,new LinearLayout.LayoutParams(0,-2,1));
            android.widget.Switch sw=new android.widget.Switch(this);sw.setChecked(on);sw.setContentDescription("Add their songs to YouTube");r.addView(sw);
            sw.setOnCheckedChangeListener((b,now)->{
                if(now&&!YouTubePlaylists.ready(this)){b.setChecked(false);youtubeSetup(()->drawShared(s,c));return;}
                YouTubePlaylists.set(this,number,name,now);
                if(now)offerPastSongs(s,c,java.util.Collections.singletonList(number),()->drawShared(s,c));else drawShared(s,c);});
            r.setOnClickListener(v->sw.toggle());}
        else{List<String[]> members=new ArrayList<>();org.json.JSONArray ps=c.optJSONArray("participants");
            if(ps!=null)for(int i=0;i<ps.length();i++){JSONObject p=ps.optJSONObject(i);if(p==null||p.optBoolean("isMe"))continue;String n=PairedProtocol.number(p);if(!n.isEmpty())members.add(new String[]{n,PairedProtocol.name(p)});}
            if(members.isEmpty())return null;
            int count=0;if(YouTubePlaylists.ready(this))for(String[] m:members)if(YouTubePlaylists.on(this,m[0]))count++;
            texts.addView(text("Add people's songs to YouTube",15,ink,false));
            texts.addView(text(count==0?"A playlist for each person you pick, from any chat":count+(count==1?" person":" people")+" on",13,muted,false));
            r.addView(texts,new LinearLayout.LayoutParams(0,-2,1));
            TextView pick=text("Choose",14,chatSettings.theme(chatId).accent(dark),true);pick.setPadding(dp(10),dp(8),dp(6),dp(8));r.addView(pick);
            r.setOnClickListener(v->{if(!YouTubePlaylists.ready(this)){youtubeSetup(()->drawShared(s,c));return;}
                String[] names=new String[members.size()];boolean[] picked=new boolean[members.size()];
                for(int i=0;i<members.size();i++){names[i]=members.get(i)[1];picked[i]=YouTubePlaylists.on(this,members.get(i)[0]);}
                boolean[] was=picked.clone();
                new AlertDialog.Builder(this).setTitle("Whose songs go to YouTube").setMultiChoiceItems(names,picked,(d,w,checked)->picked[w]=checked)
                    .setNegativeButton("Cancel",null).setPositiveButton("Done",(d,w)->{List<String> newly=new ArrayList<>();
                        for(int i=0;i<members.size();i++){if(picked[i]!=was[i])YouTubePlaylists.set(this,members.get(i)[0],members.get(i)[1],picked[i]);if(picked[i]&&!was[i])newly.add(members.get(i)[0]);}
                        if(newly.isEmpty())drawShared(s,c);else offerPastSongs(s,c,newly,()->drawShared(s,c));}).show();});}
        pressable(r);
        // Songs from someone who's on that aren't in their playlist yet (sent before it was on, or not matched by
        // an older version): one tap puts them in, without turning it off and on.
        Map<String,List<String>> missing=missingPlaylistSongs(s,c);int count=0;for(List<String> l:missing.values())count+=l.size();
        // Songs already in line that haven't gone in yet (a problem along the way): say so, and why, with Try now.
        int waitingHere=waitingPlaylistSongs(s,c);
        Map<String,List<String>> aside=asidePlaylistSongs(s,c);int asideCount=0;for(List<String> l:aside.values())asideCount+=l.size();
        if(count==0&&waitingHere==0&&asideCount==0)return r;
        LinearLayout box=vertical();box.addView(r);
        // Songs set aside (YouTube found no match): say so; a tap tries them again (after updating the script, it searches).
        if(asideCount>0){int n=asideCount;Set<String> whys=new HashSet<>();for(Map.Entry<String,List<String>> e:aside.entrySet())for(String u:e.getValue())whys.add(YouTubePlaylists.why(this,u,e.getKey()));
            String problem=YouTubePlaylists.problem(this),why;
            // Said as it is: the script's too old to search, there was no name to search by, or YouTube has nothing.
            if(whys.contains("old"))why=problem.contains("still the old one")?problem:"Update the script for YouTube to search for "+(n==1?"it":"them")+": Settings \u203a Music and podcasts \u203a YouTube playlists \u203a Set up again. Then Try again here.";
            else if(whys.contains("noname"))why=(n==1?"Its link doesn\u2019t say what song it is":"Their links don\u2019t say what songs they are")+", so there\u2019s nothing to search by. "+(n==1?"It":"They")+" may have been taken off the service it was shared from. Hold here to stop trying.";
            else if(whys.contains("noalbum"))why="The album\u2019s songs couldn\u2019t be found in Apple\u2019s catalog, which lists them. Try again later, or hold here to stop trying.";
            else if(whys.contains("notfound"))why="YouTube\u2019s search found nothing for "+(n==1?"it":"them")+". "+(n==1?"It":"They")+" may not be on YouTube.";
            else why=problem;
            TextView a=text(n+(n==1?" song":" songs")+" had no match on YouTube Music \u00b7 Try again"+(why.isEmpty()?"":"\n"+why),13,muted,false);
            a.setPadding(dp(8),0,dp(8),dp(10));pressable(a);a.setContentDescription(a.getText()+". Tap to try again.");
            // Hold: stop trying (not on YouTube, or a link that's gone), so the line goes away for good.
            a.setOnLongClickListener(v->{menuSheet(n==1?"This song":n+" songs",java.util.Arrays.asList("Try again","Stop trying"),java.util.Arrays.asList(
                ()->{YouTubePlaylists.retry(this,aside);toast("Trying again\u2026");ui.postDelayed(()->{if(screen.equals("media")&&sharedTab==3)drawShared(s,c);},8000);},
                ()->{YouTubePlaylists.giveUp(this,aside);toast("Stopped trying "+(n==1?"that song.":"those songs."));drawShared(s,c);}));return true;});
            a.setOnClickListener(v->{YouTubePlaylists.retry(this,aside);toast("Trying again\u2026");ui.postDelayed(()->{if(screen.equals("media")&&sharedTab==3)drawShared(s,c);},8000);});
            box.addView(a);}
        if(waitingHere>0){String problem=YouTubePlaylists.problem(this);
            TextView wait=text(waitingHere+(waitingHere==1?" song is":" songs are")+" waiting to go in \u00b7 Try now"+(problem.isEmpty()?"":"\n"+problem),13,muted,false);
            wait.setPadding(dp(8),0,dp(8),dp(10));pressable(wait);wait.setContentDescription(wait.getText()+". Tap to try now.");
            wait.setOnClickListener(v->{YouTubePlaylists.tryNow(this);toast("Trying now\u2026");ui.postDelayed(()->{if(screen.equals("media")&&sharedTab==3)drawShared(s,c);},8000);});
            box.addView(wait);}
        if(count==0)return box;
        int all=count;
        boolean albums=false;for(List<String> l:missing.values())for(String u:l){MusicLinks.Link k=MusicApps.link(u);JSONObject n=songName(u);if(k!=null&&k.kind==MusicLinks.Kind.ALBUM||n!=null&&"ALBUM".equals(n.optString("kind")))albums=true;}
        TextView fill=text("Add "+all+(albums?(all==1?" missing album":" missing songs and albums"):(all==1?" missing song":" missing songs"))+" to YouTube",14,chatSettings.theme(chatId).accent(dark),true);
        fill.setPadding(dp(8),0,dp(8),dp(12));pressable(fill);
        fill.setContentDescription("Add "+all+(all==1?" song":" songs")+" sent here that aren't in the YouTube playlist yet");
        fill.setOnClickListener(v->{for(Map.Entry<String,List<String>> e:missing.entrySet())YouTubePlaylists.add(this,e.getValue(),e.getKey());
            toast("Adding "+all+(all==1?" song\u2026":" songs\u2026"));drawShared(s,c);});
        box.addView(fill);return box;}
    /** By playlist: songs sent here by people who are on that were set aside (no match on YouTube). */
    private Map<String,List<String>> asidePlaylistSongs(Shared s,JSONObject c){Map<String,List<String>> out=new LinkedHashMap<>();if(!YouTubePlaylists.ready(this))return out;
        for(int i=s.songs.size()-1;i>=0;i--){SharedItem it=s.songs.get(i);if(PairedProtocol.outgoing(it.message,c))continue;String num=PairedProtocol.number(PairedProtocol.participant(c,it.message.optString("participantID")));
            if(num.isEmpty()||!YouTubePlaylists.on(this,num))continue;String pl=YouTubePlaylists.playlistName(this,num);if(YouTubePlaylists.setAside(this,it.url,pl))out.computeIfAbsent(pl,x->new ArrayList<>()).add(it.url);}
        return out;}
    /** The YouTube playlist a song someone sent here goes in, or "" (yours, or they're not on). */
    private String playlistOf(SharedItem it,JSONObject c){if(PairedProtocol.outgoing(it.message,c)||!YouTubePlaylists.ready(this))return "";
        String num=PairedProtocol.number(PairedProtocol.participant(c,it.message.optString("participantID")));
        return num.isEmpty()||!YouTubePlaylists.on(this,num)?"":YouTubePlaylists.playlistName(this,num);}
    /** Songs sent here by people who are on that are waiting to go in their playlist. */
    private int waitingPlaylistSongs(Shared s,JSONObject c){int n=0;if(!YouTubePlaylists.ready(this))return 0;
        for(SharedItem it:s.songs){if(PairedProtocol.outgoing(it.message,c))continue;String num=PairedProtocol.number(PairedProtocol.participant(c,it.message.optString("participantID")));
            if(num.isEmpty()||!YouTubePlaylists.on(this,num))continue;if(YouTubePlaylists.waiting(this,it.url,YouTubePlaylists.playlistName(this,num)))n++;}
        return n;}
    /** By playlist, oldest first: songs sent here by people who are on that aren't in their playlist, waiting, or set aside. */
    private Map<String,List<String>> missingPlaylistSongs(Shared s,JSONObject c){Map<String,List<String>> out=new LinkedHashMap<>();if(!YouTubePlaylists.ready(this))return out;
        for(int i=s.songs.size()-1;i>=0;i--){SharedItem it=s.songs.get(i);if(PairedProtocol.outgoing(it.message,c)||!playlistItem(it))continue;
            String num=PairedProtocol.number(PairedProtocol.participant(c,it.message.optString("participantID")));if(num.isEmpty()||!YouTubePlaylists.on(this,num))continue;
            String playlist=YouTubePlaylists.playlistName(this,num);if(YouTubePlaylists.handled(this,it.url,playlist))continue;
            out.computeIfAbsent(playlist,x->new ArrayList<>()).add(it.url);}
        return out;}
    /** Just turned on for these people: their songs already sent in this chat can go in too (oldest first). */
    private void offerPastSongs(Shared s,JSONObject c,List<String> numbers,Runnable then){Map<String,List<String>> byPlaylist=new LinkedHashMap<>();int total=0;Set<String> keys=new HashSet<>();for(String n:numbers)keys.add(Nicknames.key(n));
        for(int i=s.songs.size()-1;i>=0;i--){SharedItem it=s.songs.get(i);if(PairedProtocol.outgoing(it.message,c))continue;
            String num=PairedProtocol.number(PairedProtocol.participant(c,it.message.optString("participantID")));if(!keys.contains(Nicknames.key(num)))continue;
            if(!playlistItem(it))continue;
            byPlaylist.computeIfAbsent(YouTubePlaylists.playlistName(this,num),x->new ArrayList<>()).add(it.url);total++;}
        if(total==0){toast("New songs they send will be added.");then.run();return;}
        int all=total;
        new AlertDialog.Builder(this).setTitle("Add the songs already sent?")
            .setMessage(all+(all==1?" song or album":" songs and albums")+" sent here before can go in too (an album goes in track by track). New ones are added as they come."+(all>30?" YouTube allows about 200 songs a day, so this may take more than a day.":""))
            .setPositiveButton("Add them",(d,w)->{for(Map.Entry<String,List<String>> e:byPlaylist.entrySet())YouTubePlaylists.add(this,e.getValue(),e.getKey());toast("Adding "+all+(all==1?" song\u2026":" songs\u2026"));then.run();})
            .setNegativeButton("Just new ones",(d,w)->then.run()).setOnCancelListener(d->then.run()).show();}
    /** Settings › YouTube playlists: setting it up, or once it's on, who's on, setting it up again, or turning it off. */
    void youtubePlaylists(Runnable after){
        if(!YouTubePlaylists.ready(this)){youtubeSetup(after);return;}
        List<String[]> people=YouTubePlaylists.everyone(this);String channel=YouTubePlaylists.channel(this),problem=YouTubePlaylists.problem(this);int waiting=YouTubePlaylists.waiting(this);
        StringBuilder msg=new StringBuilder("Adding to "+(channel.isEmpty()?"your YouTube":channel+"\u2019s YouTube")+". ");
        if(people.isEmpty())msg.append("No one yet: turn it on for someone in a chat\u2019s Songs tab (Details \u203a Shared \u203a Songs).");
        else{msg.append(people.size()==1?"1 person: ":people.size()+" people: ");for(int i=0;i<people.size();i++)msg.append(i==0?"":", ").append(people.get(i)[1]);msg.append(".");}
        if(waiting>0)msg.append("\n\n").append(waiting).append(waiting==1?" song is":" songs are").append(" waiting to be added.");
        int skipped=YouTubePlaylists.skippedCount(this);
        if(skipped>0)msg.append("\n\n").append(skipped).append(skipped==1?" song":" songs").append(" had no exact match on YouTube Music.").append(YouTubePlaylists.oldScript(this)?" The newer script has YouTube search for them: tap Set up again for how to update it. They\u2019re added once it\u2019s updated.":"");
        else if(YouTubePlaylists.oldScript(this))msg.append("\n\nA newer script is available: it finds songs with no exact match on YouTube Music. Tap Set up again for how to update it.");
        if(!problem.isEmpty())msg.append("\n\nLast problem: ").append(problem);
        AlertDialog.Builder b=new AlertDialog.Builder(this).setTitle("YouTube playlists").setMessage(msg.toString())
            .setNeutralButton("Set up again",(d,w)->youtubeSetup(after))
            .setNegativeButton("Turn off",(d,w)->{YouTubePlaylists.forget(this);toast("YouTube playlists are off. The playlists stay in your YouTube.");after.run();});
        if(!people.isEmpty())b.setPositiveButton("People",(d,w)->youtubePeople(after));else b.setPositiveButton("OK",null);
        b.show();}
    private void youtubePeople(Runnable after){List<String[]> people=YouTubePlaylists.everyone(this);if(people.isEmpty())return;
        String[] names=new String[people.size()];boolean[] on=new boolean[people.size()];for(int i=0;i<people.size();i++){names[i]=people.get(i)[1]+" \u2192 "+people.get(i)[2];on[i]=true;}
        new AlertDialog.Builder(this).setTitle("Whose songs are added").setMultiChoiceItems(names,on,(d,w,checked)->on[w]=checked)
            .setNegativeButton("Cancel",null).setPositiveButton("Done",(d,w)->{for(int i=0;i<people.size();i++)if(!on[i])YouTubePlaylists.set(this,people.get(i)[0],people.get(i)[1],false);after.run();}).show();}
    /** Setting it up: the script to copy (with this phone's key), Apps Script to paste it in, then its link. */
    private void youtubeSetup(Runnable after){
        // Each step's button sits under that step, so none can end up hidden below a stack of dialog buttons.
        LinearLayout box=vertical();box.setPadding(dp(24),dp(4),dp(24),dp(12));AlertDialog[] d=new AlertDialog[1];
        java.util.function.BiConsumer<String,Boolean> para=(t,small)->{TextView v=text(t,small?13:15,small?muted:ink,false);v.setPadding(0,dp(small?4:8),0,dp(small?4:6));box.addView(v);};
        para.accept("Songs people send go into a YouTube playlist for each person, like Songs from Hannah Kay. YouTube Music shows them too. A small script in your own Google account does the adding, so it runs as you. Set it up once:",false);
        para.accept("1. Copy the script, open Apps Script, and paste it over what\u2019s there.",false);
        LinearLayout first=row();
        LinearLayout.LayoutParams half=new LinearLayout.LayoutParams(0,-2,1);half.setMargins(0,dp(2),dp(4),dp(4));
        first.addView(button("Copy script",false,()->{getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Message Center script",YouTubePlaylists.script(this)));toast("Script copied");}),half);
        LinearLayout.LayoutParams half2=new LinearLayout.LayoutParams(0,-2,1);half2.setMargins(dp(4),dp(2),0,dp(4));
        first.addView(button("Open Apps Script",false,()->openLink("https://script.new")),half2);box.addView(first);
        para.accept("2. In Apps Script: Services (+) \u203a YouTube Data API v3 \u203a Add.",false);
        para.accept("3. Deploy \u203a New deployment \u203a Select type \u203a Web app. Execute as: Me. Who has access: Anyone. Deploy, then allow it. Google warns that it isn\u2019t verified: it\u2019s your own script, so tap Advanced, then Go to it.",false);
        para.accept("4. Copy the Web app URL and paste it here.",false);
        LinearLayout.LayoutParams full=new LinearLayout.LayoutParams(-1,-2);full.setMargins(0,dp(2),0,dp(8));
        box.addView(button("Paste link",true,()->{if(d[0]!=null)d[0].dismiss();youtubeLink(after);}),full);
        para.accept("Updating the script you already have: paste the new one over it, then Deploy \u203a Manage deployments \u203a Edit (pencil) \u203a Version: New version \u203a Deploy. The link stays the same: tap Paste link and connect again.",true);
        para.accept("The script has your phone\u2019s private key in it, so only Message Center on your phone can add songs. It gets each song\u2019s YouTube ID and the playlist\u2019s name, nothing else.",true);
        ScrollView scroll=new ScrollView(this);scroll.addView(box);
        d[0]=new AlertDialog.Builder(this).setTitle("YouTube playlists").setView(scroll).setNegativeButton("Close",null).show();}
    private void youtubeLink(Runnable after){EditText e=new EditText(this);e.setHint("https://script.google.com/macros/s/\u2026/exec");e.setSingleLine(true);
        try{ClipData cd=getSystemService(ClipboardManager.class).getPrimaryClip();if(cd!=null&&cd.getItemCount()>0){String t=String.valueOf(cd.getItemAt(0).coerceToText(this)).trim();if(YouTubePlaylists.looksRight(t))e.setText(t);}}catch(Exception ignored){}
        // Connecting again after updating the script: the link stays the same.
        if(e.getText().length()==0&&YouTubePlaylists.ready(this))e.setText(YouTubePlaylists.link(this));
        FrameLayout wrap=new FrameLayout(this);wrap.setPadding(dp(20),dp(8),dp(20),0);wrap.addView(e);
        new AlertDialog.Builder(this).setTitle("Web app link").setView(wrap).setNegativeButton("Cancel",null).setPositiveButton("Connect",(dd,w)->{String u=e.getText().toString().trim();
            if(!YouTubePlaylists.looksRight(u)){toast("That isn\u2019t a web app link from Apps Script. It starts with https://script.google.com/macros/s/ and ends with /exec.");return;}
            toast("Checking the script\u2026");
            YouTubePlaylists.connect(this,u,(channel,error)->{
                if(error!=null){new AlertDialog.Builder(this).setTitle("Couldn\u2019t connect").setMessage(error).setPositiveButton("OK",null).show();return;}
                toast("Connected"+(channel.isEmpty()?"":" to "+channel)+". Turn it on for someone in a chat\u2019s Songs tab.");after.run();});}).show();}
    /** Its name as found, or null. */
    private JSONObject songName(String url){JSONObject n=MusicApps.peekName(this,url);return n==null||n.optString("title").isEmpty()&&n.optString("kind").isEmpty()?null:n;}
    /** Someone else sent it, it's a song or episode (as far as is known), and it hasn't played here since. */
    private boolean unheardSong(SharedItem it,JSONObject c){if(PairedProtocol.outgoing(it.message,c))return false;MusicLinks.Link l=MusicApps.link(it.url);JSONObject n=songName(it.url);
        if(!MusicApps.hearable(l,n))return false;return n==null||n.optString("title").isEmpty()||!HeardSongs.heard(this,n.optString("title"),n.optString("artist"),it.time);}
    /** "✓ Heard", "Not heard yet", or "" (yours, not something that plays, or not known yet). */
    private String heardState(SharedItem it,JSONObject c){if(PairedProtocol.outgoing(it.message,c))return "";JSONObject n=songName(it.url);
        if(n==null||n.optString("title").isEmpty()||!MusicApps.hearable(MusicApps.link(it.url),n))return "";
        return HeardSongs.heard(this,n.optString("title"),n.optString("artist"),it.time)?"\u2713 Heard":"Not heard yet";}
    private View songRow(SharedItem it,JSONObject c,boolean fetch){String url=it.url;MusicLinks.Link link=MusicApps.link(url);LinearLayout r=row();r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(dp(8),dp(10),dp(8),dp(10));pressable(r);
        FrameLayout icon=new FrameLayout(this);icon.setBackground(shape(surface,12));icon.setOutlineProvider(new ViewOutlineProvider(){@Override public void getOutline(View v,Outline o){o.setRoundRect(0,0,v.getWidth(),v.getHeight(),dp(12));}});icon.setClipToOutline(true);
        TextView note=text(link!=null&&MusicApps.podcast(link)?"\uD83C\uDF99":"\u266A",20,muted,true);note.setGravity(Gravity.CENTER);icon.addView(note,new FrameLayout.LayoutParams(-1,-1));
        ImageView pic=new ImageView(this);pic.setScaleType(ImageView.ScaleType.CENTER_CROP);pic.setVisibility(View.GONE);icon.addView(pic,new FrameLayout.LayoutParams(-1,-1));r.addView(icon,new LinearLayout.LayoutParams(dp(52),dp(52)));
        LinearLayout texts=vertical();texts.setPadding(dp(14),0,0,0);TextView title=text(ChatText.shortLink(url),15,ink,false);title.setMaxLines(2);title.setEllipsize(TextUtils.TruncateAt.END);texts.addView(title);
        TextView sub=text("",13,muted,false);sub.setSingleLine(true);sub.setEllipsize(TextUtils.TruncateAt.END);sub.setVisibility(View.GONE);texts.addView(sub);
        TextView who=text(sharedBy(it,c),12,muted,false);texts.addView(who);r.addView(texts,new LinearLayout.LayoutParams(0,-2,1));
        Runnable show=()->{JSONObject n=songName(url);JSONObject p=LinkPreviews.peekSaved(this,url);
            String t=n==null?"":n.optString("title");if(t.isEmpty()&&p!=null)t=p.optString("title");if(!t.isEmpty())title.setText(t);
            String kind=n!=null&&!n.optString("kind").isEmpty()?n.optString("kind"):link!=null&&link.kind!=null?link.kind.name():"";
            String what=kind.equals("ALBUM")?"Album":kind.equals("ARTIST")?"Artist":kind.equals("SHOW")?"Podcast":kind.equals("EPISODE")?"Episode":kind.equals("PLAYLIST")?"Playlist":"";
            String artist=n==null||kind.equals("ARTIST")?"":n.optString("artist"),line=artist.isEmpty()?what:what.isEmpty()?artist:what+" \u00b7 "+artist;
            sub.setText(line);sub.setVisibility(line.isEmpty()?View.GONE:View.VISIBLE);
            String state=heardState(it,c);String pl=playlistOf(it,c);
            // Which song it is that couldn't go in their YouTube playlist.
            if(!pl.isEmpty()&&YouTubePlaylists.setAside(this,url,pl))state=state.isEmpty()?"Not added to YouTube":state+" \u00b7 Not added to YouTube";
            who.setText(sharedBy(it,c)+(state.isEmpty()?"":" \u00b7 "+state));
            if(songsNotHeard&&!unheardSong(it,c))r.setVisibility(View.GONE);
            r.setContentDescription(title.getText()+(line.isEmpty()?"":", "+line)+". "+who.getText()+". Tap to play, hold for more.");};
        show.run();
        if(fetch&&MusicApps.peekName(this,url)==null)MusicApps.name(this,url,res->show.run());
        LinkPreviews.Done fill=p->{show.run();String image=p.optString("image");if(image.isEmpty())return;File file=new File(image);Bitmap now=MediaCache.peekCover(file,dp(52),dp(52));
            if(now!=null){pic.setImageBitmap(now);pic.setVisibility(View.VISIBLE);return;}
            decoder.execute(()->{Bitmap b=MediaCache.decodeToCover(file,dp(52),dp(52),false);if(b!=null)pic.post(()->{pic.setImageBitmap(b);pic.setVisibility(View.VISIBLE);});});};
        JSONObject ready=LinkPreviews.peekSaved(this,url);if(ready!=null)fill.done(ready);else if(fetch)LinkPreviews.load(this,url,fill);
        r.setOnClickListener(v->openSong(url));r.setOnLongClickListener(v->{sharedMenu(it);return true;});return r;}
    /** Plays a shared song in your music (or podcast) app, found there when it's from another service. */
    private void openSong(String url){MusicLinks.Link link=MusicApps.link(url);boolean podcast=link!=null&&MusicApps.podcast(link);MusicLinks.App app=MusicApps.chosen(this,podcast);
        if(link==null||MusicApps.off(this,podcast)||app==link.app){openLink(url);return;}
        if(app==null){chooseMusicApp(podcast,chosen->{if(chosen==null||chosen==link.app)openLink(url);else MusicApps.find(this,url,chosen,res->openMusic(res,chosen));});return;}
        JSONObject known=MusicApps.peek(this,url,app);
        if(known!=null&&!known.optString("how").equals("error")){MusicLinks.App opens=MusicLinks.App.named(known.optString("app"));openMusic(known,opens!=null?opens:app);return;}
        toast("Finding it in "+app.label+"\u2026");MusicApps.find(this,url,app,res->{MusicLinks.App opens=MusicLinks.App.named(res.optString("app"));openMusic(res,opens!=null?opens:app);});}
    /** The songs sent here (not albums, artists or podcasts), oldest first, on the playlist page; names not known yet are found first. */
    /**
     * Songs sent here that the playlist page has had (by this phone), so Update playlist sends only the
     * new ones to the playlist you made from it (TuneMyMusic can add to a playlist you already have).
     */
    private Set<String> playlistSent(String chat){Set<String> out=new HashSet<>();try{org.json.JSONArray a=new org.json.JSONArray(getSharedPreferences("paired",MODE_PRIVATE).getString("songs_sent:"+chat,"[]"));for(int i=0;i<a.length();i++)out.add(a.optString(i));}catch(Exception ignored){}return out;}
    private void markPlaylistSent(String chat,List<SharedItem> songs){Set<String> all=playlistSent(chat);for(SharedItem it:songs)all.add(MediaCache.hash(it.url));org.json.JSONArray a=new org.json.JSONArray();for(String h:all)a.put(h);getSharedPreferences("paired",MODE_PRIVATE).edit().putString("songs_sent:"+chat,a.toString()).apply();}
    /** A song or an album (an album goes in YouTube playlists track by track), as far as is known. */
    private boolean playlistItem(SharedItem it){JSONObject n=songName(it.url);MusicLinks.Link l=MusicApps.link(it.url);String kind=n!=null&&!n.optString("kind").isEmpty()?n.optString("kind"):l!=null&&l.kind!=null?l.kind.name():"";return kind.isEmpty()||kind.equals("SONG")||kind.equals("ALBUM");}
    /** A song (not an album, artist or podcast), as far as is known. */
    private boolean playlistSong(SharedItem it){JSONObject n=songName(it.url);MusicLinks.Link l=MusicApps.link(it.url);String kind=n!=null&&!n.optString("kind").isEmpty()?n.optString("kind"):l!=null&&l.kind!=null?l.kind.name():"";return kind.isEmpty()||kind.equals("SONG");}
    private void songsPlaylist(Shared s,JSONObject c,boolean fetch,boolean onlyNew){List<SharedItem> songs=new ArrayList<>(),unknown=new ArrayList<>();Set<String> sent=onlyNew?playlistSent(chatId):new HashSet<>();
        for(int i=s.songs.size()-1;i>=0;i--){SharedItem it=s.songs.get(i);if(onlyNew&&sent.contains(MediaCache.hash(it.url)))continue;JSONObject n=songName(it.url);MusicLinks.Link l=MusicApps.link(it.url);
            String kind=n!=null&&!n.optString("kind").isEmpty()?n.optString("kind"):l!=null&&l.kind!=null?l.kind.name():"";
            if(!kind.isEmpty()&&!kind.equals("SONG"))continue;songs.add(it);if(n==null||n.optString("title").isEmpty())unknown.add(it);}
        if(songs.isEmpty()){toast(onlyNew?"No new songs since the last update.":"No songs here yet, just albums, artists or podcasts.");return;}
        Runnable redraw=()->{if(screen.equals("media")&&sharedTab==3)drawShared(s,c);};
        if(unknown.isEmpty()||!fetch){openSongsPlaylist(songs,c,redraw);return;}
        toast("Getting the names of "+unknown.size()+(unknown.size()==1?" song\u2026":" songs\u2026"));int[] left={unknown.size()};boolean[] opened={false};
        Runnable go=()->{if(opened[0])return;opened[0]=true;openSongsPlaylist(songs,c,redraw);};
        for(SharedItem it:unknown)MusicApps.name(this,it.url,res->{if(--left[0]==0)go.run();});
        ui.postDelayed(go,30_000);}
    private void openSongsPlaylist(List<SharedItem> songs,JSONObject c,Runnable after){List<JSONObject> out=new ArrayList<>();Set<String> seen=new HashSet<>();List<SharedItem> included=new ArrayList<>();
        for(SharedItem it:songs){JSONObject n=songName(it.url);if(n==null||n.optString("title").isEmpty()||!(n.optString("kind").isEmpty()||n.optString("kind").equals("SONG")))continue;
            if(!seen.add((MusicLinks.core(n.optString("title"),true)+"|"+MusicLinks.norm(MusicLinks.firstArtist(n.optString("artist"))))))continue;
            boolean mine=PairedProtocol.outgoing(it.message,c);
            try{out.add(new JSONObject().put("title",n.optString("title")).put("artist",n.optString("artist")).put("video",n.optString("video")).put("mine",mine).put("by",mine?"":senderFirst(it.message,c)));included.add(it);}catch(Exception ignored){}
            if(out.size()==SharedQueue.LINK_SONGS)break;}
        if(out.isEmpty()){toast("Couldn't get these songs' names. Check the connection and try again.");return;}
        // Marked as in the playlist now: the next Update playlist sends only what's come since.
        markPlaylistSent(chatId,included);
        openLink(SharedQueue.playlistLink("Songs from "+PairedProtocol.title(c),out,System.currentTimeMillis()));
        after.run();}
    /** "November", or "November 2025" for another year. */
    private static String monthLabel(long time){java.util.Calendar now=java.util.Calendar.getInstance(),at=java.util.Calendar.getInstance();at.setTimeInMillis(time);
        String name=at.getDisplayName(java.util.Calendar.MONTH,java.util.Calendar.LONG,Locale.getDefault());
        return at.get(java.util.Calendar.YEAR)==now.get(java.util.Calendar.YEAR)?name:name+" "+at.get(java.util.Calendar.YEAR);}
    /** Who shared it and when: "You · Nov 8". */
    private String sharedBy(SharedItem it,JSONObject c){return (PairedProtocol.outgoing(it.message,c)?"You":senderFirst(it.message,c))+" · "+android.text.format.DateUtils.formatDateTime(this,it.time,android.text.format.DateUtils.FORMAT_SHOW_DATE|android.text.format.DateUtils.FORMAT_ABBREV_MONTH);}
    private View sharedTile(SharedItem it,int size){JSONObject media=it.media;boolean video=PairedProtocol.mediaKind(media).equals("video");FrameLayout box=new FrameLayout(this);box.setBackground(shape(surface,8));
        box.setOutlineProvider(new ViewOutlineProvider(){@Override public void getOutline(View v,Outline o){o.setRoundRect(0,0,v.getWidth(),v.getHeight(),dp(8));}});box.setClipToOutline(true);
        ImageView img=new ImageView(this);img.setScaleType(ImageView.ScaleType.CENTER_CROP);box.addView(img,new FrameLayout.LayoutParams(-1,-1));
        if(video){TextView play=text("▶",16,Color.WHITE,false);play.setGravity(Gravity.CENTER);play.setBackground(oval(0x99000000));box.addView(play,new FrameLayout.LayoutParams(dp(36),dp(36),Gravity.CENTER));}
        // What's happening with it, on the tile (asking your phone, couldn't load…), as in the chat, rather than a blank square.
        TextView state=text("",11,Color.WHITE,false);state.setGravity(Gravity.CENTER);state.setMaxLines(3);state.setPadding(dp(6),dp(3),dp(6),dp(3));state.setBackground(shape(0x99000000,8));state.setVisibility(View.GONE);
        FrameLayout.LayoutParams sl=new FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);sl.setMargins(dp(4),0,dp(4),dp(6));box.addView(state,sl);img.setTag(R.id.tile_state,state);
        box.setContentDescription((video?"Video":"Photo")+". Hold for more.");pressable(box);box.setOnClickListener(v->openMedia(media));box.setOnLongClickListener(v->{sharedMenu(it);return true;});
        loadPreview(media,img,video,size,size);sharedTiles.put(PhotoGrab.key(media),new Object[]{img,media,size});return box;}
    // ---- Download all photos (PhotoGrab) ----
    /** The Photos tab's tiles, by download name, so each fills in as its photo lands. */
    private final Map<String,Object[]> sharedTiles=new HashMap<>();
    private TextView photoGrabLine;private List<JSONObject> photoGrabList=new ArrayList<>();
    /**
     * Top of the Photos tab: download every photo here that isn't on the phone, in the background (asking your
     * phone for ones Google doesn't have any more). They stay full size for 30 days, then as small previews.
     */
    private void photoGrabRow(Shared s,JSONObject c){photoGrabList=new ArrayList<>();for(SharedItem it:s.photos)if("image".equals(PairedProtocol.mediaKind(it.media)))photoGrabList.add(it.media);
        if(photoGrabList.isEmpty())return;String id=chatId,name=c==null?"":PairedProtocol.title(c);LinearLayout group=menuGroup(items);
        View r=menuDetailRow(group,R.drawable.ic_download,0xff3b82f6,"Download all photos"," ",false,()->{
            if(PhotoGrab.busy(id)){PhotoGrab.stop();toast("Stopping\u2026");return;}
            if(!PairedService.ready()){toast("Connect to Google Messages first.");return;}
            if(!PhotoGrab.start(this,id,name,photoGrabList))toast("Still downloading another chat's photos.");});
        photoGrabLine=(TextView)((ViewGroup)((ViewGroup)r).getChildAt(1)).getChildAt(1);watchPhotoGrab();drawPhotoGrab();gap(items,8);}
    private void drawPhotoGrab(){if(photoGrabLine==null||!screen.equals("media")||sharedTab!=0)return;String id=chatId;
        if(PhotoGrab.busy(id))photoGrabLine.setText("Downloading\u2026 "+PhotoGrab.got+" of "+PhotoGrab.total+(PhotoGrab.missed>0?" \u00b7 "+PhotoGrab.missed+" couldn\u2019t be got":"")+" \u00b7 tap to stop");
        else{int missing=0;for(JSONObject m:photoGrabList)if(!MediaCache.file(this,m,false).isFile())missing++;
            photoGrabLine.setText(missing==0?"All "+photoGrabList.size()+" are on this phone, kept full size for 30 days":missing+" of "+photoGrabList.size()+" aren\u2019t on this phone \u00b7 kept 30 days once downloaded");}}
    private PhotoGrab.Watcher photoWatcher;
    private void watchPhotoGrab(){PhotoGrab.watcher=photoWatcher=new PhotoGrab.Watcher(){
        public boolean showing(String chat){return started&&screen.equals("media")&&chatId.equals(chat)&&!isFinishing();}
        public void progress(){ui.post(()->drawPhotoGrab());}
        public void landed(JSONObject media){ui.post(()->{Object[] t=sharedTiles.get(PhotoGrab.key(media));if(t!=null&&screen.equals("media")){int size=(Integer)t[2];ImageView img=(ImageView)t[0];img.setTag(null);loadPreview(media,img,false,size,size);}});}
        // Done: the Photos tab is drawn again from the messages as they are now (the phone's copies have new download names).
        public void done(String chat,int got,int missed){ui.post(()->{toast(PhotoGrab.summary(got,PhotoGrab.total));if(screen.equals("media")&&sharedTab==0)sharedScreen(0);else drawPhotoGrab();});}};}
    private View linkRow(SharedItem it,JSONObject c,boolean fetch){String url=it.url,host=ChatText.domain(url);LinearLayout r=row();r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(dp(8),dp(10),dp(8),dp(10));pressable(r);
        FrameLayout icon=new FrameLayout(this);icon.setBackground(shape(surface,12));icon.setOutlineProvider(new ViewOutlineProvider(){@Override public void getOutline(View v,Outline o){o.setRoundRect(0,0,v.getWidth(),v.getHeight(),dp(12));}});icon.setClipToOutline(true);
        // Until there's a picture: a link (or a note, for a song), not the site's first letter ("O" for open.spotify.com).
        ImageView glyph=new ImageView(this);glyph.setImageResource(MusicApps.link(url)!=null?R.drawable.ic_music_note:R.drawable.ic_link);glyph.setColorFilter(muted);glyph.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        icon.addView(glyph,new FrameLayout.LayoutParams(dp(24),dp(24),Gravity.CENTER));
        ImageView pic=new ImageView(this);pic.setScaleType(ImageView.ScaleType.CENTER_CROP);pic.setVisibility(View.GONE);icon.addView(pic,new FrameLayout.LayoutParams(-1,-1));r.addView(icon,new LinearLayout.LayoutParams(dp(52),dp(52)));
        LinearLayout texts=vertical();texts.setPadding(dp(14),0,0,0);TextView title=text(host.isEmpty()?url:host,15,ink,false);title.setMaxLines(2);title.setEllipsize(TextUtils.TruncateAt.END);texts.addView(title);
        TextView where=text(url.replaceFirst("(?i)^https?://(www\\.)?",""),13,muted,false);where.setSingleLine(true);where.setEllipsize(TextUtils.TruncateAt.MIDDLE);texts.addView(where);
        texts.addView(text(sharedBy(it,c),12,muted,false));r.addView(texts,new LinearLayout.LayoutParams(0,-2,1));
        LinkPreviews.Done fill=p->{String t=p.optString("title");if(!t.isEmpty())title.setText(t);String image=p.optString("image");
            if(image.isEmpty())return;File file=new File(image);Bitmap now=MediaCache.peekCover(file,dp(52),dp(52));if(now!=null){pic.setImageBitmap(now);pic.setVisibility(View.VISIBLE);return;}
            decoder.execute(()->{Bitmap b=MediaCache.decodeToCover(file,dp(52),dp(52),false);if(b!=null)pic.post(()->{pic.setImageBitmap(b);pic.setVisibility(View.VISIBLE);});});};
        JSONObject ready=LinkPreviews.peekSaved(this,url);if(ready!=null){if(!ready.optString("title").isEmpty())fill.done(ready);}else if(fetch)LinkPreviews.load(this,url,fill);
        r.setContentDescription(host+". "+sharedBy(it,c)+". Hold for more.");r.setOnClickListener(v->openLink(url));r.setOnLongClickListener(v->{sharedMenu(it);return true;});return r;}
    private View fileRow(SharedItem it,JSONObject c){JSONObject media=it.media;String name=PairedProtocol.string(media,"mediaName"),kind=PairedProtocol.mediaKind(media);
        LinearLayout r=row();r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(dp(8),dp(10),dp(8),dp(10));pressable(r);r.addView(roundIcon(kind.equals("audio")?R.drawable.ic_mic:R.drawable.ic_file,surface,ink,40));
        LinearLayout texts=vertical();texts.setPadding(dp(14),0,0,0);TextView n=text(name.isEmpty()?(kind.equals("audio")?"Voice message":"File"):name,15,ink,false);n.setSingleLine(true);n.setEllipsize(TextUtils.TruncateAt.MIDDLE);texts.addView(n);
        String sz=PairedProtocol.size(media.optLong("size"));texts.addView(text((sz.isEmpty()?"":sz+" · ")+sharedBy(it,c),13,muted,false));r.addView(texts,new LinearLayout.LayoutParams(0,-2,1));
        r.setOnClickListener(v->openMedia(media));r.setOnLongClickListener(v->{sharedMenu(it);return true;});return r;}
    /** Hold a shared item: jump to it in the chat, or copy/share/save it. */
    private void sharedMenu(SharedItem it){List<String> labels=new ArrayList<>();List<Runnable> actions=new ArrayList<>();JSONObject m=it.message;
        labels.add("Show in chat");actions.add(()->openMessage(m));
        if(it.url!=null){String url=it.url;labels.add("Copy link");actions.add(()->getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Link",url)));
            labels.add("Share link");actions.add(()->startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,url),null)));}
        else{JSONObject media=it.media;String kind=PairedProtocol.mediaKind(media),what=kind.equals("image")?"photo":kind.equals("video")?"video":kind.equals("audio")?"audio":"file";
            labels.add("Save "+what+" to phone");actions.add(()->withFile(media,"Downloading…",file->saveToPhone(file,media)));
            labels.add("Share "+what);actions.add(()->withFile(media,"Downloading…",file->share(file,media)));}
        menuSheet(it.url!=null?ChatText.domain(it.url):"",labels,actions);}
    private void openLink(String url){try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}catch(Exception e){toast("No browser is installed.");}}

    /** Inbox search also finds messages (not just chat names), searched in the background as you type. */
    /** The list redrawn once typing pauses briefly, not on every letter. */
    private final Runnable searchTyped=()->renderInbox();
    private void renderMessageHits(){if(items==null)return;SmartText.Search f=SmartText.parseSearch(query);boolean filters=SmartText.hasFilters(f);
        if(f.text.trim().length()<2&&!filters){searchedFor="";searchHits.clear();return;}String q=query;
        // A newer search makes an older one stop (or never start), and the last results stay up until the new ones land.
        if(!q.equals(searchedFor)){int g=++searchGeneration;decoder.execute(()->{if(g!=searchGeneration)return;int[] full={0};List<JSONObject> hits;try{hits=searchMessages(f,60,full,()->g!=searchGeneration);}catch(RuntimeException e){return;}if(hits==null)return;
                ui.post(()->{if(g!=searchGeneration)return;searchedFor=q;searchHits=hits;searchFull=full[0];if(screen.equals("inbox")&&query.equals(q))renderInbox();});});
            if(searchedFor.isEmpty()||searchHits.isEmpty())return;}
        if(searchHits.isEmpty()){if(filters||noChatHits){TextView none=text(filters?"No messages match.":"Nothing matches \u201c"+f.text.trim()+"\u201d.",15,muted,false);none.setGravity(Gravity.CENTER);none.setPadding(dp(24),dp(32),dp(24),dp(24));items.addView(none);}return;}
        // Everything typed first; then the closest (one word short), so a near miss still turns something up.
        if(searchFull>0)items.addView(sectionLabel("Messages"));
        for(int i=0;i<searchHits.size();i++){if(i==searchFull)items.addView(sectionLabel(searchFull>0?"Closest matches":"Closest matches (not every word)"));items.addView(messageResult(searchHits.get(i),true));}}
    /**
     * Words plus filters (from:name, has:photo, has:link, last:7d). The words are found forgivingly
     * (SearchMatch: any order, word starts, plain forms, one slip, "dates" for any date, in the message,
     * its translation, the chat's name or who sent it). Best first: everything typed, then one word short.
     * full[0] is set to how many have everything.
     */
    private List<JSONObject> searchMessages(SmartText.Search f,int max,int[] full){return searchMessages(f,max,full,()->false);}
    /** The same, giving up (null) once {@code stale} says a newer search has started. */
    private List<JSONObject> searchMessages(SmartText.Search f,int max,int[] full,java.util.function.BooleanSupplier stale){long since=f.days>0?System.currentTimeMillis()-f.days*86_400_000L:0;
        SearchMatch words=SearchMatch.of(f.text);int terms=words.terms();List<String> fragments=words.fragments();
        // Words in photos and voice messages (as typed) first: those copies carry what was read or heard.
        List<JSONObject> candidates=new ArrayList<>();Set<String> have=new HashSet<>(),inPictures=new HashSet<>();
        if(f.text.trim().length()>=2)for(JSONObject m:withPictureHits(new ArrayList<>(),f.text,"",200)){String id=m.optString("messageID");if(have.add(id)){inPictures.add(id);candidates.add(m);}}
        if(stale.getAsBoolean())return null;
        for(JSONObject m:terms==0||words.onlyKinds()?store.recent(4000,since):store.searchAny(fragments,3000))if(have.add(m.optString("messageID")))candidates.add(m);
        if(stale.getAsBoolean())return null;
        // A slip ("kuaai" for Kauai) isn't in that rough cut: when it finds little, the newest messages are scored as well.
        if(terms>0&&!words.onlyKinds()&&candidates.size()<50)for(JSONObject m:store.recent(3000,since))if(have.add(m.optString("messageID")))candidates.add(m);
        // Found by their translation, too.
        Map<String,String> translated=terms==0?new HashMap<>():SavedTranslations.matching(this,fragments,500);
        for(String id:translated.keySet())if(!have.contains(id)){JSONObject m=store.message(id);if(m!=null){candidates.add(m);have.add(id);}}
        long now=System.currentTimeMillis();java.util.TimeZone zone=java.util.TimeZone.getDefault();boolean kinds=words.anyKinds();List<Object[]> scored=new ArrayList<>();
        Map<String,JSONObject> chats=new HashMap<>();String from=f.from.toLowerCase(Locale.ROOT);int looked=0;
        for(JSONObject m:candidates){if(++looked%200==0&&stale.getAsBoolean())return null;if(since>0&&PairedProtocol.time(m)<since)continue;
            if(f.photo){boolean pic=false;for(JSONObject a:PairedProtocol.media(m)){String k=PairedProtocol.mediaKind(a);if(k.equals("image")||k.equals("video"))pic=true;}if(!pic)continue;}
            if(f.link&&ChatText.firstUrl(PairedProtocol.text(m)).isEmpty())continue;
            if(!from.isEmpty()){String cid=m.optString("conversationID");JSONObject c=chats.computeIfAbsent(cid,store::chat);
                String who=PairedProtocol.outgoing(m,c)?"you":senderName(m,c).toLowerCase(Locale.ROOT);String chatName=c==null?"":PairedProtocol.title(c).toLowerCase(Locale.ROOT);
                if(!who.contains(from)&&!chatName.contains(from))continue;}
            if(unreadOnly){JSONObject conversation=chats.computeIfAbsent(m.optString("conversationID"),store::chat);if(conversation==null||!chatSettings.unread(conversation))continue;}
            if(needsReplyOnly){JSONObject conversation=chats.computeIfAbsent(m.optString("conversationID"),store::chat);if(conversation==null||!needsReply(conversation))continue;}
            int score=terms;String id=m.optString("messageID");
            if(terms>0&&!inPictures.contains(id)){JSONObject c=chats.computeIfAbsent(m.optString("conversationID"),store::chat);String text=PairedProtocol.text(m);
                String hay=text+" "+translated.getOrDefault(id,"")+" "+(c==null?"":PairedProtocol.title(c))+(PairedProtocol.outgoing(m,c)?"":" "+senderName(m,c));
                Set<String> has=null;
                if(kinds){has=SearchMatch.kindsOf(text,now,zone);for(JSONObject a:PairedProtocol.media(m)){String k=PairedProtocol.mediaKind(a);if(k.equals("image"))has.add("photo");else if(k.equals("video"))has.add("video");}}
                score=words.score(hay,has);if(score<Math.max(1,terms-1))continue;}
            scored.add(new Object[]{m,score});}
        scored.sort((a,b)->{int s=Integer.compare((int)b[1],(int)a[1]);return s!=0?s:Long.compare(PairedProtocol.time((JSONObject)b[0]),PairedProtocol.time((JSONObject)a[0]));});
        List<JSONObject> out=new ArrayList<>();int all=0;
        for(Object[] s:scored){if(out.size()>=max)break;out.add((JSONObject)s[0]);if((int)s[1]>=terms)all++;}
        full[0]=all;return out;}
    private void pickFromFilter(EditText search){List<String> labels=new ArrayList<>();List<Runnable> actions=new ArrayList<>();
        for(JSONObject c:InboxOrder.sort(store.chats("",1),chatSettings::pinned)){if(labels.size()>=25)break;String name=PairedProtocol.title(c);String token="from:\""+name+"\"";
            labels.add(name);actions.add(()->{String t=search.getText().toString().replaceAll("from:(\"[^\"]*\"|\\S+)","").trim();String next=(t+" "+token).trim();search.setText(next);search.setSelection(next.length());});}
        menuSheet("Messages from",labels,actions);}

    // Scheduled send
    /** Long-press send: pick when to send. Text only; it goes out through the outbox at that time. */
    private void scheduleMessage(){translateOutgoing(true);}
    /**
     * Holding Send. In a chat that translates what you send: a small menu by the button, with Send
     * without translating (what you typed, as written) and Schedule. Elsewhere, Schedule, as always.
     */
    private void sendHeld(){String target=chatId.isEmpty()?"":chatSettings.sendLanguage(chatId);
        if(target.isEmpty()||composer==null||!TranslationPlan.outgoingText(composer.getText().toString())){scheduleMessage();return;}
        if(sendButton!=null)sendButton.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
        LinearLayout box=vertical();box.setPadding(dp(6),dp(6),dp(6),dp(6));box.setBackground(shape(card,16));box.setElevation(dp(8));
        android.widget.PopupWindow pop=new android.widget.PopupWindow(box,-2,-2,true);
        sheetItem(box,R.drawable.ic_send,"Send without translating",()->{pop.dismiss();sendAsWritten();}).setPadding(dp(14),dp(12),dp(18),dp(12));
        sheetItem(box,R.drawable.ic_clock,"Schedule in "+Translation.label(target),()->{pop.dismiss();scheduleMessage();}).setPadding(dp(14),dp(12),dp(18),dp(12));
        for(int i=0;i<box.getChildCount();i++)box.getChildAt(i).setLayoutParams(new LinearLayout.LayoutParams(-2,-2));
        box.measure(View.MeasureSpec.UNSPECIFIED,View.MeasureSpec.UNSPECIFIED);pop.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));pop.setOutsideTouchable(true);pop.setElevation(dp(8));
        pop.showAsDropDown(sendButton,sendButton.getWidth()-box.getMeasuredWidth(),-(sendButton.getHeight()+box.getMeasuredHeight()+dp(6)));}
    /** What you typed, sent as written: no translation, and no check (there's nothing to check). */
    private void sendAsWritten(){if(composer==null||translatingOutgoing||sendingText)return;cancelOutgoingTranslation();sendBody(composer.getText().toString());}
    private void scheduleBody(String text){if(text.isEmpty()){toast("Type a message first, then hold send to schedule it.");return;}
        java.util.Calendar now=java.util.Calendar.getInstance();List<String> labels=new ArrayList<>();List<Runnable> actions=new ArrayList<>();List<int[]> icons=new ArrayList<>();
        java.util.Calendar evening=(java.util.Calendar)now.clone();evening.set(java.util.Calendar.HOUR_OF_DAY,18);evening.set(java.util.Calendar.MINUTE,0);evening.set(java.util.Calendar.SECOND,0);
        if(evening.after(now)){long at=evening.getTimeInMillis();labels.add("Later today, "+timeOnly(at));actions.add(()->schedule(text,at));icons.add(ic(R.drawable.ic_clock,0xfff97316));}
        java.util.Calendar morning=(java.util.Calendar)now.clone();morning.add(java.util.Calendar.DAY_OF_YEAR,1);morning.set(java.util.Calendar.HOUR_OF_DAY,8);morning.set(java.util.Calendar.MINUTE,0);morning.set(java.util.Calendar.SECOND,0);
        long tomorrow=morning.getTimeInMillis();labels.add("Tomorrow, "+timeOnly(tomorrow));actions.add(()->schedule(text,tomorrow));icons.add(ic(R.drawable.ic_clock,0xfff59e0b));
        labels.add("Pick date & time…");actions.add(()->pickWhen(text));icons.add(ic(R.drawable.ic_event,0xff3b82f6));
        labels.add("Repeat…");actions.add(()->repeatMenu(text));icons.add(ic(R.drawable.ic_refresh,0xff10b981));menuSheet("Schedule message",labels,icons,actions);}
    /** Every day, weekday, week or month: then the date and time of the first one (its time of day is kept). */
    private void repeatMenu(String text){List<String> labels=new ArrayList<>();List<Runnable> actions=new ArrayList<>();
        labels.add("Every day");actions.add(()->repeatTime(text,RepeatPlan.DAILY,0,0));
        labels.add("Every weekday (Monday to Friday)");actions.add(()->repeatTime(text,RepeatPlan.WEEKDAYS,0,0));
        labels.add("Every week…");actions.add(()->repeatWeekday(text));
        labels.add("Every month…");actions.add(()->repeatMonthDay(text));
        menuSheet("Repeat",labels,java.util.Arrays.asList(ic(R.drawable.ic_refresh,0xff10b981),ic(R.drawable.ic_event,0xff3b82f6),ic(R.drawable.ic_event,0xff8b5cf6),ic(R.drawable.ic_event,0xffec4899)),actions);}
    /** Which day of the week, starting from the phone's first day of the week. */
    private void repeatWeekday(String text){java.util.Calendar cal=java.util.Calendar.getInstance();int start=cal.getFirstDayOfWeek();List<String> labels=new ArrayList<>();List<Runnable> actions=new ArrayList<>();
        for(int i=0;i<7;i++){int wd=(start-1+i)%7+1;cal.set(java.util.Calendar.DAY_OF_WEEK,wd);labels.add(cal.getDisplayName(java.util.Calendar.DAY_OF_WEEK,java.util.Calendar.LONG,java.util.Locale.getDefault()));actions.add(()->repeatTime(text,RepeatPlan.WEEKLY,wd,0));}
        menuSheet("Every week on",labels,actions);}
    /** Which day of the month: 1 to 31 in a grid, then the last day. */
    private void repeatMonthDay(String text){LinearLayout content=vertical();Dialog[] d=new Dialog[1];
        TextView t=text("Every month on the",18,ink,true);t.setPadding(dp(8),0,dp(8),dp(10));content.addView(t);
        android.widget.GridLayout grid=new android.widget.GridLayout(this);grid.setColumnCount(7);int accent=ChatTheme.of("default").accent(dark);
        for(int day=1;day<=31;day++){int pick=day;TextView cell=text(String.valueOf(day),15,ink,false);cell.setGravity(Gravity.CENTER);cell.setBackground(shape((accent&0x00ffffff)|0x1f000000,20));
            android.widget.GridLayout.LayoutParams lp=new android.widget.GridLayout.LayoutParams(android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED,1f),android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED,1f));
            lp.width=0;lp.height=dp(42);lp.setMargins(dp(3),dp(3),dp(3),dp(3));cell.setContentDescription(RepeatPlan.ordinal(day));
            cell.setOnClickListener(v->{d[0].dismiss();repeatTime(text,RepeatPlan.MONTHLY,0,pick);});grid.addView(cell,lp);}
        content.addView(grid,new LinearLayout.LayoutParams(-1,-2));
        TextView last=text("Last day of the month",15,accent,true);last.setGravity(Gravity.CENTER);last.setBackground(shape((accent&0x00ffffff)|0x1f000000,20));last.setPadding(0,dp(11),0,dp(11));
        last.setOnClickListener(v->{d[0].dismiss();repeatTime(text,RepeatPlan.MONTHLY,0,RepeatPlan.LAST);});
        LinearLayout.LayoutParams ll=new LinearLayout.LayoutParams(-1,-2);ll.setMargins(dp(3),dp(8),dp(3),0);content.addView(last,ll);
        TextView note=text("Days past the end of a shorter month go on its last day.",12,muted,false);note.setPadding(dp(8),dp(10),dp(8),0);content.addView(note);
        d[0]=sheet(content);}
    /** Then the time of day; the first one is the next such time from now. */
    private void repeatTime(String text,String repeat,int weekday,int day){
        android.app.TimePickerDialog picker=new android.app.TimePickerDialog(this,(tp,h,mi)->{
            long at=RepeatPlan.first(repeat,weekday,day,h,mi,System.currentTimeMillis(),java.util.TimeZone.getDefault());schedule(text,at,repeat,day);},
            9,0,android.text.format.DateFormat.is24HourFormat(this));
        picker.setTitle("What time?");picker.show();}
    String timeOnly(long at){return java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(new Date(at));}
    private void pickWhen(String text){pickWhen(text,"");}
    private void pickWhen(String text,String repeat){java.util.Calendar c=java.util.Calendar.getInstance();
        new android.app.DatePickerDialog(this,(dp,y,mo,d)->new android.app.TimePickerDialog(this,(tp,h,mi)->{java.util.Calendar at=java.util.Calendar.getInstance();at.set(y,mo,d,h,mi,0);
            if(at.getTimeInMillis()<System.currentTimeMillis()+30_000){toast("Pick a time in the future.");return;}schedule(text,at.getTimeInMillis(),repeat);},c.get(java.util.Calendar.HOUR_OF_DAY),(c.get(java.util.Calendar.MINUTE)/5+1)*5%60,android.text.format.DateFormat.is24HourFormat(this)).show(),
            c.get(java.util.Calendar.YEAR),c.get(java.util.Calendar.MONTH),c.get(java.util.Calendar.DAY_OF_MONTH)).show();}
    private void schedule(String text,long at){schedule(text,at,"");}
    private void schedule(String text,long at,String repeat){java.util.Calendar on=java.util.Calendar.getInstance();on.setTimeInMillis(at);schedule(text,at,repeat,on.get(java.util.Calendar.DAY_OF_MONTH));}
    private void schedule(String text,long at,String repeat,int day){Scheduled.add(this,chatId,text,replyId,at,repeat,day);drafts.remove(chatId);if(composer!=null)composer.setText("");cancelReply();renderMessages(true);
        if(!getSystemService(android.app.AlarmManager.class).canScheduleExactAlarms())
            new AlertDialog.Builder(this).setMessage("Scheduled. Android may send it a few minutes late while the phone sleeps unless Message Center is allowed to set exact alarms.")
                .setPositiveButton("Allow exact timing",(d,w)->{try{startActivity(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,Uri.parse("package:"+getPackageName())));}catch(Exception ignored){}}).setNegativeButton("OK",null).show();
        else toast(RepeatPlan.valid(repeat)?RepeatPlan.describe(repeat,day,at,java.util.TimeZone.getDefault())+". First one "+separatorStamp(at):"Scheduled for "+separatorStamp(at));}
    /** Scheduled messages for this chat, after the conversation, faded, with send now / delete. */
    // ---- Text them when I get there (see Arrivals and ArrivalPlan) ----
    private static final int ARRIVAL_PERMISSION=83,ARRIVAL_BACKGROUND=84;private String arrivalChat="";
    private String arrivalWho(String id){JSONObject c=store.chat(id);String t=c==null?"":PairedProtocol.title(c);return t.isEmpty()?"them":t;}
    /** Location permission (precise, then all the time), then where. Each step says why before Android asks. */
    private void arrivalText(String id){arrivalChat=id;
        if(checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED){
            if(checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED&&!shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION)&&getSharedPreferences("paired",MODE_PRIVATE).getBoolean("asked_arrival",false)){
                toast("Turn on “Use precise location” for Message Center under Permissions › Location.");openAppSettings();return;}
            new AlertDialog.Builder(this).setTitle("Text them when you get there").setMessage("Pick a place, and when you arrive Message Center texts "+arrivalWho(id)+" for you. It needs your precise location to notice you've arrived. It only checks for the places you set up, and your location stays on this phone.")
                .setPositiveButton("Continue",(d,w)->{getSharedPreferences("paired",MODE_PRIVATE).edit().putBoolean("asked_arrival",true).apply();requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION},ARRIVAL_PERMISSION);}).setNegativeButton("Not now",null).show();return;}
        if(checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION)!=PackageManager.PERMISSION_GRANTED){
            new AlertDialog.Builder(this).setTitle("Allow location all the time").setMessage("You'll usually arrive with your phone in your pocket, so Message Center needs location “all the time” to notice. On the next screen, choose “Allow all the time”. It only checks for the places you set up here.")
                .setPositiveButton("Continue",(d,w)->requestPermissions(new String[]{Manifest.permission.ACCESS_BACKGROUND_LOCATION},ARRIVAL_BACKGROUND)).setNegativeButton("Not now",null).show();return;}
        if(!getSystemService(android.location.LocationManager.class).isLocationEnabled()){toast("Turn on Location in your phone's settings first.");return;}
        List<String> labels=new ArrayList<>();List<Runnable> actions=new ArrayList<>();
        for(JSONObject p:Arrivals.places(this)){labels.add("📍 "+p.optString("name"));actions.add(()->arrivalDetails(id,p,-1));}
        labels.add("Where I am now…");actions.add(()->placeHere(p->arrivalDetails(id,p,0)));
        labels.add("Search for an address…");actions.add(()->searchPlace(p->arrivalDetails(id,p,-1)));
        menuSheet("Text "+arrivalWho(id)+" when I arrive at…",labels,actions);}
    /** Your location now (or the last one Android knows), or null; on the main thread. */
    private void currentLocation(java.util.function.Consumer<android.location.Location> done){android.location.LocationManager lm=getSystemService(android.location.LocationManager.class);
        String provider=lm.hasProvider(android.location.LocationManager.FUSED_PROVIDER)&&lm.isProviderEnabled(android.location.LocationManager.FUSED_PROVIDER)?android.location.LocationManager.FUSED_PROVIDER
            :lm.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER)?android.location.LocationManager.GPS_PROVIDER:android.location.LocationManager.NETWORK_PROVIDER;
        toast("Finding your location…");
        try{lm.getCurrentLocation(provider,null,getMainExecutor(),loc->{android.location.Location use=loc;
            if(use==null)for(String p:lm.getProviders(true)){try{android.location.Location last=lm.getLastKnownLocation(p);if(last!=null&&(use==null||last.getTime()>use.getTime()))use=last;}catch(SecurityException ignored){}}
            done.accept(use);});}
        catch(SecurityException|IllegalArgumentException e){done.accept(null);}}
    /** Saves where you are now as a place (you name it), then hands it on. */
    private void placeHere(java.util.function.Consumer<JSONObject> saved){currentLocation(loc->{if(loc==null){toast("Couldn't find your location. Try again outside or with Wi-Fi on.");return;}namePlace(loc.getLatitude(),loc.getLongitude(),Arrivals.places(this).isEmpty()?"Home":"",ArrivalPlan.RADIUS_M,saved);});}
    private void searchPlace(java.util.function.Consumer<JSONObject> saved){EditText q=input("Address or place name");q.setSingleLine(true);FrameLayout box=new FrameLayout(this);box.setPadding(dp(20),dp(8),dp(20),0);box.addView(q);
        new AlertDialog.Builder(this).setTitle("Find a place").setView(box).setNegativeButton("Cancel",null).setPositiveButton("Search",(d,w)->{String text=q.getText().toString().trim();if(text.isEmpty())return;
            if(!android.location.Geocoder.isPresent()){toast("Address search isn't available on this phone. Go there and choose “Where I am now”.");return;}
            toast("Searching…");new android.location.Geocoder(this).getFromLocationName(text,5,new android.location.Geocoder.GeocodeListener(){
                @Override public void onGeocode(List<android.location.Address> found){ui.post(()->{if(found.isEmpty()){toast("Nothing found for “"+text+"”.");return;}List<String> labels=new ArrayList<>();List<Runnable> actions=new ArrayList<>();
                    for(android.location.Address a:found){String line=a.getMaxAddressLineIndex()>=0?a.getAddressLine(0):text;labels.add(line);String suggest=a.getFeatureName()!=null&&!a.getFeatureName().matches("\\d+")?a.getFeatureName():text;
                        float size=ArrivalPlan.sizeFor(a.getThoroughfare()!=null?a.getThoroughfare():a.getSubThoroughfare(),a.getFeatureName(),a.getLocality());
                        actions.add(()->namePlace(a.getLatitude(),a.getLongitude(),suggest,size,saved));}
                    menuSheet("Which one?",labels,actions);});}
                @Override public void onError(String message){ui.post(()->toast("Address search didn't work. Check your connection, or go there and choose “Where I am now”."));}});}).show();q.requestFocus();}
    /** Names and saves a place, then hands it on. */
    private void namePlace(double lat,double lng,String suggested,float size,java.util.function.Consumer<JSONObject> saved){EditText name=input("Name it: Home, Work, Gym…");name.setSingleLine(true);name.setText(suggested);name.setSelection(name.getText().length());
        FrameLayout box=new FrameLayout(this);box.setPadding(dp(20),dp(8),dp(20),0);box.addView(name);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Save this place").setView(box).setNegativeButton("Cancel",null).setPositiveButton("Next",null).create();
        dialog.setOnShowListener(x->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{String n=name.getText().toString().trim();if(n.isEmpty()){name.setError("Give it a name");return;}
            dialog.dismiss();saved.accept(Arrivals.savePlace(this,n,lat,lng,size));}));dialog.show();name.requestFocus();}

    // ---- Quiet places: no peeks there, the side panel's handle flashes instead ----

    private static final int QUIET_PERMISSION=85,QUIET_BACKGROUND=86;private Runnable quietAfter;private String placePrivacyKey=QuietPlaces.KEY;
    /** Settings → Side panel → Quiet places: precise location all the time (each step says why first), then which of your places. */
    void quietPlaces(Runnable after){choosePrivacyPlaces(QuietPlaces.KEY,after);}
    void receiptPlaces(Runnable after){
        if(!Arrivals.allowed(this)&&!QuietPlaces.chosen(this,QuietPlaces.RECEIPTS).isEmpty()){
            new AlertDialog.Builder(this).setTitle("Pause read receipts here")
                .setMessage("Receipts are paused because Message Center can’t confirm your location. Allow location to resume outside your saved places, or edit the list to turn the rule off.")
                .setPositiveButton("Allow location",(d,w)->choosePrivacyPlaces(QuietPlaces.RECEIPTS,after))
                .setNeutralButton("Edit places",(d,w)->{rememberPrivacyKey(QuietPlaces.RECEIPTS);quietAfter=after;pickQuietPlaces();})
                .setNegativeButton("Cancel",null).show();return;}
        choosePrivacyPlaces(QuietPlaces.RECEIPTS,after);
    }
    private boolean receiptPlacesSelected(){return QuietPlaces.RECEIPTS.equals(placePrivacyKey);}
    private String placePrivacyTitle(){return receiptPlacesSelected()?"Pause read receipts here":"Quiet places";}
    /** Which list the place steps are for, kept across a permission prompt (the screen can be rebuilt behind it). */
    private void rememberPrivacyKey(String key){placePrivacyKey=key;getSharedPreferences("paired",MODE_PRIVATE).edit().putString("privacy_places_key",key).apply();}
    private void choosePrivacyPlaces(String key,Runnable after){rememberPrivacyKey(key);quietAfter=after;
        if(checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED){
            if(checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED&&!shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION)&&getSharedPreferences("paired",MODE_PRIVATE).getBoolean("asked_arrival",false)){
                toast("Turn on “Use precise location” for Message Center under Permissions › Location.");openAppSettings();return;}
            new AlertDialog.Builder(this).setTitle(placePrivacyTitle()).setMessage(receiptPlacesSelected()?"Message Center checks your location before requesting a receipt. It skips receipts for reads at your selected places or when it can’t confirm you’re away. Your location stays on this phone.":"At places you pick, like work, new texts won't slide out beside the side panel's handle. The handle just flashes. Message Center needs your precise location to tell where you are. It only looks when a text comes in, and your location stays on this phone.")
                .setPositiveButton("Continue",(d,w)->{getSharedPreferences("paired",MODE_PRIVATE).edit().putBoolean("asked_arrival",true).apply();requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION},QUIET_PERMISSION);}).setNegativeButton("Not now",null).show();return;}
        if(checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION)!=PackageManager.PERMISSION_GRANTED){
            new AlertDialog.Builder(this).setTitle("Allow location all the time").setMessage(receiptPlacesSelected()?"Queued receipts can retry while Message Center is in the background. Choose “Allow all the time” so it can check your location first.":"Texts usually come in while you're in another app, so Message Center needs location “all the time” to know you're at a quiet place. On the next screen, choose “Allow all the time”. It only looks when a text comes in.")
                .setPositiveButton("Continue",(d,w)->requestPermissions(new String[]{Manifest.permission.ACCESS_BACKGROUND_LOCATION},QUIET_BACKGROUND)).setNegativeButton("Not now",null).show();return;}
        pickQuietPlaces();}
    /** Your saved places to tick, and a way to add one. */
    private void pickQuietPlaces(){List<JSONObject> places=Arrivals.places(this);List<String> quiet=QuietPlaces.chosen(this,placePrivacyKey);
        String[] names=new String[places.size()];boolean[] on=new boolean[places.size()];
        for(int i=0;i<places.size();i++){names[i]=places.get(i).optString("name");on[i]=quiet.contains(names[i]);}
        Runnable add=()->menuSheet("Add a place",java.util.Arrays.asList("Where I am now…","Search for an address…"),java.util.Arrays.<Runnable>asList(
            ()->placeHere(this::quietPlaceAdded),()->searchPlace(this::quietPlaceAdded)));
        if(places.isEmpty()){add.run();return;}
        new AlertDialog.Builder(this).setTitle(placePrivacyTitle()).setMultiChoiceItems(names,on,(d,i,checked)->on[i]=checked)
            .setPositiveButton("Done",(d,w)->{List<String> keep=new ArrayList<>();for(int i=0;i<names.length;i++)if(on[i])keep.add(names[i]);QuietPlaces.set(this,placePrivacyKey,keep);
                toast(receiptPlacesSelected()?(keep.isEmpty()?"Receipt pause is off.":"Receipt pause places saved."):keep.isEmpty()?"No quiet places: new texts peek out everywhere.":"At "+String.join(", ",keep)+", new texts just flash the handle.");
                if(receiptPlacesSelected())PairedService.receiptRulesChanged();if(quietAfter!=null)quietAfter.run();})
            .setNeutralButton("Add a place…",(d,w)->add.run()).setNegativeButton("Cancel",null).show();}
    private void quietPlaceAdded(JSONObject place){List<String> quiet=QuietPlaces.chosen(this,placePrivacyKey);String name=place.optString("name");if(!quiet.contains(name))quiet.add(name);QuietPlaces.set(this,placePrivacyKey,quiet);
        toast(receiptPlacesSelected()?"Receipt pause place saved.":"At "+name+", new texts just flash the handle.");if(receiptPlacesSelected())PairedService.receiptRulesChanged();if(quietAfter!=null)quietAfter.run();}
    /** When (arriving or leaving), what to say, once or every time, and an optional check-in time for arrivals. */
    private void arrivalDetails(String id,JSONObject place,double metersAway){String where=place.optString("name");LinearLayout box=vertical();box.setPadding(dp(20),dp(8),dp(20),0);
        android.widget.RadioGroup when=new android.widget.RadioGroup(this);when.setOrientation(LinearLayout.HORIZONTAL);
        android.widget.RadioButton arrive=new android.widget.RadioButton(this),leave=new android.widget.RadioButton(this);arrive.setText("When I arrive");leave.setText("When I leave");
        for(android.widget.RadioButton r:new android.widget.RadioButton[]{arrive,leave}){r.setId(View.generateViewId());r.setTextColor(ink);when.addView(r,new LinearLayout.LayoutParams(0,-2,1));}
        arrive.setChecked(true);box.addView(when);gap(box,6);
        // How close counts as there: a town's point is only its middle, so a town is the whole town.
        TextView sizeLabel=text("Counts as there",13,muted,false);sizeLabel.setPadding(dp(4),0,0,0);box.addView(sizeLabel);
        android.widget.RadioGroup size=new android.widget.RadioGroup(this);float[] sizes={ArrivalPlan.RADIUS_M,ArrivalPlan.NEARBY_M,ArrivalPlan.TOWN_M};
        String[] sizeNames={"At the spot","Within 1 km","Anywhere in town"};float current=ArrivalPlan.snap(place.optDouble("radius",ArrivalPlan.RADIUS_M));
        for(int i=0;i<3;i++){android.widget.RadioButton r=new android.widget.RadioButton(this);r.setId(View.generateViewId());r.setText(sizeNames[i]);r.setTextColor(ink);r.setTag(sizes[i]);size.addView(r);if(sizes[i]==current)r.setChecked(true);}
        box.addView(size);gap(box,6);
        EditText message=input("Message");message.setText(ArrivalPlan.defaultText(where));box.addView(message);
        android.widget.CheckBox every=new android.widget.CheckBox(this);every.setText("Every time");every.setTextColor(ink);LinearLayout.LayoutParams el=new LinearLayout.LayoutParams(-2,-2);el.topMargin=dp(8);box.addView(every,el);
        // Check-in: "if I'm not there by…", for a one-time arrival text.
        android.widget.CheckBox check=new android.widget.CheckBox(this);check.setText("If I'm not there by…");check.setTextColor(ink);box.addView(check);
        LinearLayout lateBox=vertical();lateBox.setVisibility(View.GONE);long[] deadline={0};
        TextView time=text("Pick a time",16,chatSettings.theme(id).accent(dark),true);time.setPadding(dp(4),dp(6),dp(4),dp(10));pressable(time);lateBox.addView(time);
        EditText late=input("Text if I'm late");late.setText(ArrivalPlan.defaultLateText(where));lateBox.addView(late);box.addView(lateBox);
        Runnable pickTime=()->{java.util.Calendar soon=java.util.Calendar.getInstance();soon.add(java.util.Calendar.HOUR_OF_DAY,1);
            new android.app.TimePickerDialog(this,(tp,h,m)->{deadline[0]=ArrivalPlan.deadline(System.currentTimeMillis(),java.util.TimeZone.getDefault(),h,m);
                time.setText("By "+android.text.format.DateFormat.getTimeFormat(this).format(new java.util.Date(deadline[0]))+(deadline[0]-System.currentTimeMillis()>18*3_600_000L?" tomorrow":"")+" • change");},
                soon.get(java.util.Calendar.HOUR_OF_DAY),0,android.text.format.DateFormat.is24HourFormat(this)).show();};
        time.setOnClickListener(v->pickTime.run());
        check.setOnCheckedChangeListener((cb,on)->{lateBox.setVisibility(on?View.VISIBLE:View.GONE);if(on&&deadline[0]==0)pickTime.run();});
        TextView note=text("",13,muted,false);note.setPadding(dp(4),dp(4),dp(4),0);box.addView(note);
        String[] lastDefault={message.getText().toString()};
        Runnable sync=()->{boolean leaving=leave.isChecked(),repeat=every.isChecked();String fresh=leaving?ArrivalPlan.defaultLeaveText(where):ArrivalPlan.defaultText(where);
            // Swap the suggested words when switching, unless you've written your own.
            if(message.getText().toString().equals(lastDefault[0])){message.setText(fresh);lastDefault[0]=fresh;}
            every.setText(leaving?"Every time I leave here":"Every time I arrive here");boolean checkIn=!leaving&&!repeat;check.setVisibility(checkIn?View.VISIBLE:View.GONE);if(!checkIn)check.setChecked(false);
            note.setText((repeat?"Every time keeps going until you cancel it.":"Just once lasts a day.")+" Location stays on this phone; only the message is sent.");};
        when.setOnCheckedChangeListener((g,c2)->sync.run());every.setOnCheckedChangeListener((cb,on)->sync.run());sync.run();
        ScrollView sv=new ScrollView(this);sv.addView(box);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Text "+arrivalWho(id)+" • "+where).setView(sv).setNegativeButton("Cancel",null).setPositiveButton("Turn on",null).create();
        dialog.setOnShowListener(x->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{String text=message.getText().toString().trim();if(text.isEmpty()){message.setError("Write what to send");return;}
            boolean repeat=every.isChecked(),leaving=leave.isChecked(),checkIn=check.isChecked();String lateText=late.getText().toString().trim();
            if(checkIn&&deadline[0]<=System.currentTimeMillis()){toast("Pick the time you'll be there by.");pickTime.run();return;}
            if(checkIn&&lateText.isEmpty()){late.setError("Write what to send if you're late");return;}dialog.dismiss();
            View sizeChosen=size.findViewById(size.getCheckedRadioButtonId());float radius=sizeChosen==null?ArrivalPlan.RADIUS_M:(Float)sizeChosen.getTag();
            // The saved place remembers its size for next time.
            JSONObject spot=radius==ArrivalPlan.snap(place.optDouble("radius",ArrivalPlan.RADIUS_M))&&place.has("radius")?place:Arrivals.savePlace(this,where,place.optDouble("lat"),place.optDouble("lng"),radius);
            java.util.function.Consumer<Double> start=away->{String state=ArrivalPlan.startState(away,radius,leaving);
                JSONObject kind=new JSONObject();try{kind.put("chat",id).put("place",where).put("on",leaving?ArrivalPlan.LEAVE:ArrivalPlan.ARRIVE);}catch(Exception ignored){}
                boolean replacing=false;for(JSONObject o:Arrivals.forChat(this,id))if(ArrivalPlan.same(o,kind))replacing=true;
                Arrivals.add(this,id,spot,text,repeat,state,leaving,checkIn?deadline[0]:0,checkIn?lateText:"");String who=arrivalWho(id);
                toast((replacing?"Replaced the earlier one. ":"")+(leaving?(ArrivalPlan.AWAY_FIRST.equals(state)?"It'll text "+who+" when you leave "+where+", after you get there.":"It'll text "+who+" when you leave "+where+".")
                    :ArrivalPlan.AWAY_FIRST.equals(state)?"You're there now, so it'll text "+who+" the next time you arrive.":"It'll text "+who+" when you arrive at "+where+(checkIn?", or at the check-in time if you're not there.":".")));
                if(screen.equals("chat"))renderMessages(false);};
            if(metersAway>=0)start.accept(metersAway);
            else currentLocation(loc->start.accept(loc==null?-1:ArrivalPlan.meters(loc.getLatitude(),loc.getLongitude(),place.optDouble("lat"),place.optDouble("lng"))));}));
        dialog.show();}
    private void renderArrivals(ChatTheme theme){for(JSONObject a:Arrivals.forChat(this,chatId)){String id=a.optString("id");gap(items,8);
        LinearLayout line=row();line.setGravity(Gravity.END);TextView b=text(a.optString("text"),17,theme.onBubble(dark),false);b.setPadding(dp(16),dp(11),dp(16),dp(11));
        b.setMaxWidth(Math.round(getResources().getDisplayMetrics().widthPixels*0.72f));b.setBackground(shape(theme.bubble(dark),22));b.setAlpha(0.55f);line.addView(b);items.addView(line);b.setTextSize(17*textScale*chatZoom);b.setLineSpacing(0,1.1f);zoomTexts.add(b);
        boolean away=ArrivalPlan.AWAY_FIRST.equals(a.optString("state")),leaving=Arrivals.leaving(a);String place=a.optString("place");
        String when=leaving?"leave "+place+(away?" (after you get there)":""):(away?"next ":"")+"arrive at "+place;
        String checkIn=a.optLong("deadline")<=0?"":a.optBoolean("lateSent")?" • late text sent":a.optLong("arrivedAt")>0?"":a.optBoolean("lateMissed")?" • the check-in time passed without the late text going":" • if you're not there by "+android.text.format.DateFormat.getTimeFormat(this).format(new java.util.Date(a.optLong("deadline")))+": “"+a.optString("lateText")+"”";
        TextView s=text("🏁 Sends when you "+when+(a.optBoolean("everyTime")?" • every time":"")+checkIn+" • tap for options",12,muted,false);s.setGravity(Gravity.END);s.setPadding(0,dp(4),dp(6),0);items.addView(s,new LinearLayout.LayoutParams(-1,-2));
        // A one-time text can go now (you're there, or close enough); either can be canceled.
        View.OnClickListener act=v->{if(a.optBoolean("everyTime"))menuSheet("Text on arrival",java.util.Arrays.asList("Cancel it"),java.util.Arrays.<Runnable>asList(()->{Arrivals.cancel(this,id);renderMessages(false);}));
            else menuSheet("Text on arrival",java.util.Arrays.asList("Send it now","Cancel it"),java.util.Arrays.<Runnable>asList(()->{Arrivals.sendNow(this,id);renderMessages(false);},()->{Arrivals.cancel(this,id);renderMessages(false);}));};
        b.setOnClickListener(act);s.setOnClickListener(act);}}
    /** Settings: what's watching, and the places you've saved. */
    void arrivalSettings(){List<String> labels=new ArrayList<>();List<Runnable> actions=new ArrayList<>();
        for(JSONObject a:Arrivals.all(this)){String id=a.optString("id");labels.add("🏁 "+arrivalWho(a.optString("chat"))+(Arrivals.leaving(a)?" when you leave ":" at ")+a.optString("place")+(a.optBoolean("everyTime")?" (every time)":"")+(a.optLong("deadline")>0?" (with check-in)":"")+" • tap to cancel");actions.add(()->{Arrivals.cancel(this,id);toast("Canceled.");if(screen.equals("settings"))settings();});}
        for(JSONObject p:Arrivals.places(this)){String n=p.optString("name");labels.add("📍 Forget "+n);actions.add(()->{Arrivals.removePlace(this,n);toast("Forgot "+n+".");if(screen.equals("settings"))settings();});}
        if(labels.isEmpty()){toast("Set one up from a chat: ⊕ › Text on arrival.");return;}menuSheet("Text on arrival",labels,actions);}
    private void renderScheduled(ChatTheme theme){for(JSONObject o:Scheduled.forChat(this,chatId)){String id=o.optString("id");gap(items,8);
        LinearLayout line=row();line.setGravity(Gravity.END);TextView b=text(o.optString("text"),17,theme.onBubble(dark),false);b.setPadding(dp(16),dp(11),dp(16),dp(11));
        b.setMaxWidth(Math.round(getResources().getDisplayMetrics().widthPixels*0.72f));b.setBackground(shape(theme.bubble(dark),22));b.setAlpha(0.55f);line.addView(b);items.addView(line);b.setTextSize(17*textScale*chatZoom);b.setLineSpacing(0,1.1f);zoomTexts.add(b);
        boolean repeats=Scheduled.repeats(o);
        TextView s=text((repeats?"🔁 "+RepeatPlan.describe(o.optString("repeat"),o.optInt("day",1),o.optLong("at"),java.util.TimeZone.getDefault())+" · next "+separatorStamp(o.optLong("at")):"🕒 Scheduled for "+separatorStamp(o.optLong("at")))+" • tap for options",12,muted,false);s.setGravity(Gravity.END);s.setPadding(0,dp(4),dp(6),0);items.addView(s,new LinearLayout.LayoutParams(-1,-2));
        View.OnClickListener act=v->{if(repeats)menuSheet(RepeatPlan.label(o.optString("repeat"))+" text",java.util.Arrays.asList("Send now","Skip the next one","Stop repeating"),java.util.Arrays.<Runnable>asList(
                ()->{Scheduled.sendNow(this,id);renderMessages(false);},()->{Scheduled.skip(this,id);renderMessages(false);toast("Skipped. Next: "+nextStamp(id));},()->{Scheduled.remove(this,id);renderMessages(false);toast("Stopped repeating");}));
            else menuSheet("Scheduled message",java.util.Arrays.asList("Send now","Delete"),java.util.Arrays.<Runnable>asList(()->{Scheduled.sendNow(this,id);renderMessages(false);},()->{Scheduled.remove(this,id);renderMessages(false);}));};
        b.setOnClickListener(act);s.setOnClickListener(act);}}
    private String nextStamp(String id){for(JSONObject o:Scheduled.forChat(this,chatId))if(id.equals(o.optString("id")))return separatorStamp(o.optLong("at"));return "";}
    // ---- 1.0: promotions, unsubscribe, old codes, smart taps, quick replies, @ names, location, keywords, auto-reply, search ----
    private boolean promoOnly;private LinearLayout searchChips,quickRow;private HorizontalScrollView quickScroll;
    boolean unreadCountOn(){return getSharedPreferences("paired",MODE_PRIVATE).getBoolean("inbox_unread_count",true);}
    private TextView unreadBadge;
    /**
     * Messages waiting to be read across the inbox: for each unread conversation, what they've sent since
     * you last read it (at least one). Promotions (with their own count) and archived chats aren't included.
     */
    private int inboxUnread(){int total=0;boolean promos=promotionsSeparate();
        for(JSONObject c:store.chats("",1)){String id=c.optString("conversationID");if(pendingDeletes.contains(id)||!chatSettings.unread(c)||(promos&&promotion(c)))continue;
            total+=Math.max(1,store.incomingSince(id,chatSettings.seen(id),99));}
        return total;}
    /** The count beside Messages: on the main inbox list only, when there's something unread and it isn't turned off. */
    private void updateUnreadBadge(){if(unreadBadge==null)return;boolean main=screen.equals("inbox")&&folder==1&&!unknownOnly&&!promoOnly&&!needsReplyOnly&&!unreadOnly;
        int n=main&&unreadCountOn()?inboxUnread():0;unreadBadge.setVisibility(n>0?View.VISIBLE:View.GONE);
        if(n>0){unreadBadge.setText(n>99?"99+":String.valueOf(n));unreadBadge.setContentDescription(n+(n==1?" unread message":" unread messages"));}}
    boolean promotionsSeparate(){return getSharedPreferences("paired",MODE_PRIVATE).getBoolean("promotions_separate",true);}
    /** A one-to-one chat with a short code or business name that isn't a saved contact (a fresh verification code stays in the inbox). */
    /** From a business (short code, toll-free number, RCS business) or reading like marketing ("Reply STOP to opt out"), and not a contact. */
    private boolean promotion(JSONObject c){if(chatSettings.pinned(c)||Avatars.isGroup(c))return false;JSONObject other=PairedProtocol.other(c);if(other==null||PairedProtocol.known(other))return false;
        String id=c.optString("conversationID");
        if(!SmartText.businessSender(PairedProtocol.number(other))&&!PairedProtocol.promotional(store.messages(id,8),c))return false;
        JSONObject last=latestStored(id);return last==null||TextScan.code(PairedProtocol.text(last)).isEmpty()||System.currentTimeMillis()-PairedProtocol.time(last)>3_600_000L;}
    private View promotionsRow(List<JSONObject> promos){int unread=0;for(JSONObject c:promos)if(chatSettings.unread(c))unread++;
        LinearLayout entry=row();entry.setPadding(dp(4),dp(9),dp(4),dp(9));entry.setGravity(Gravity.CENTER_VERTICAL);pressable(entry);
        TextView icon=text("🏷",20,ink,false);icon.setGravity(Gravity.CENTER);icon.setBackground(oval(surface));entry.addView(icon,new LinearLayout.LayoutParams(dp(46),dp(46)));
        LinearLayout middle=vertical();middle.setPadding(dp(14),0,dp(8),0);TextView t=text("Promotions",16,ink,unread>0);t.setTextSize(16.5f*textScale);middle.addView(t);
        JSONObject latest=promos.get(0);TextView sub=text(PairedProtocol.title(latest)+" and "+(promos.size()-1)+" more",14,muted,false);if(promos.size()==1)sub.setText(PairedProtocol.title(latest));sub.setTextSize(14*textScale);sub.setSingleLine(true);sub.setEllipsize(TextUtils.TruncateAt.END);middle.addView(sub);
        entry.addView(middle,new LinearLayout.LayoutParams(0,-2,1));
        if(unread>0){TextView n=text(String.valueOf(unread),12,onFab,true);n.setGravity(Gravity.CENTER);n.setPadding(dp(8),dp(2),dp(8),dp(2));n.setBackground(shape(fab,10));entry.addView(n);}
        entry.setContentDescription("Promotions, "+promos.size()+" chats"+(unread>0?", "+unread+" unread":""));entry.setOnClickListener(v->{promoOnly=true;inbox();});return entry;}
    private void unsubscribe(String id,JSONObject c){String who=c==null?"this sender":PairedProtocol.title(c);
        new AlertDialog.Builder(this).setTitle("Unsubscribe from "+who+"?").setMessage("This sends STOP, which businesses must honor for marketing texts. Standard message rates may apply.")
            .setNegativeButton("Cancel",null).setPositiveButton("Send STOP",(d,w)->PairedService.sendOrQueue(this,id,"STOP","",(v,e)->{if(!e.isEmpty())error(e);else toast("Sent STOP to "+who);if(screen.equals("chat"))loadMessages(false);})).show();}
    /** Settings: remove verification-code messages older than a day or a week from Google Messages on your phone. */
    void clearOldCodes(){List<String> labels=java.util.Arrays.asList("Older than 1 day","Older than 1 week");long[] ages={86_400_000L,7*86_400_000L};List<Runnable> actions=new ArrayList<>();
        for(long age:ages)actions.add(()->decoder.execute(()->{long cutoff=System.currentTimeMillis()-age;List<JSONObject> codes=new ArrayList<>();
            for(JSONObject m:store.recent(20000,0)){if(PairedProtocol.time(m)>=cutoff||PairedProtocol.outgoing(m))continue;if(!ChatText.oneTimeCode(PairedProtocol.text(m)).isEmpty())codes.add(m);}
            ui.post(()->{if(codes.isEmpty()){toast("No old verification codes found.");return;}if(!PairedService.ready()){toast("Connect first, then try again.");return;}
                new AlertDialog.Builder(this).setMessage("Delete "+codes.size()+" old verification code "+(codes.size()==1?"message":"messages")+" from Google Messages on your phone?")
                    .setNegativeButton("Cancel",null).setPositiveButton("Delete",(d,w)->{toast("Deleting "+codes.size()+"…");deleteNext(codes,0,0);}).show();});}));
        menuSheet("Delete old verification codes",labels,actions);}
    /** Under a message with a tracking number: the carrier and number, and Track (opens the carrier's tracking page). Hold for the number. */
    private View trackCard(SmartText.Hit h,boolean outgoing,JSONObject m){LinearLayout line=row();line.setGravity(outgoing?Gravity.END:Gravity.START);
        String carrier=h.kind.equals("ups")?"UPS":h.kind.equals("usps")?"USPS":h.kind.equals("fedex")?"FedEx":h.kind.equals("amazon")?"Amazon":"Package";
        LinearLayout card=row();card.setBackground(shape(surface,18));card.setPadding(dp(12),dp(10),dp(14),dp(10));pressDim(card);
        card.addView(menuChip(R.drawable.ic_package,0xffb45309),new LinearLayout.LayoutParams(dp(32),dp(32)));
        LinearLayout texts=vertical();texts.setPadding(dp(12),0,dp(12),0);texts.addView(text(carrier+" package",14,ink,true));
        TextView number=text(h.value,12,muted,false);number.setSingleLine(true);number.setEllipsize(TextUtils.TruncateAt.MIDDLE);texts.addView(number);card.addView(texts,new LinearLayout.LayoutParams(0,-2,1));
        card.addView(text("Track \u203a",14,chatSettings.theme(chatId).accent(dark),true));
        card.setContentDescription("Track "+carrier+" package "+h.value);
        card.setOnClickListener(v->{try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(SmartText.trackingUrl(h))));}catch(Exception e){toast("No browser is installed.");}});
        card.setOnLongClickListener(v->{ClipboardManager clip=getSystemService(ClipboardManager.class);
            menuSheet(carrier+" "+h.value,java.util.Arrays.asList("Track package","Copy tracking number","Message options\u2026"),java.util.Arrays.<Runnable>asList(
                ()->{try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(SmartText.trackingUrl(h))));}catch(Exception e){toast("No browser is installed.");}},
                ()->{clip.setPrimaryClip(ClipData.newPlainText("Tracking number",h.value));toast("Copied");},()->messageSheet(m)));return true;});
        line.addView(card,new LinearLayout.LayoutParams(Math.round(getResources().getDisplayMetrics().widthPixels*0.66f),-2));return line;}
    /** The event to finish in your calendar app: when, a title, and notes. */
    static Intent calendarEvent(long start,long end,String title,String notes){return calendarEvent(start,end,title,notes,false);}
    /** Whole days (allDay): start and end are noon on the first and last day, so no time zone moves them to another date. */
    static Intent calendarEvent(long start,long end,String title,String notes,boolean allDay){
        Intent add=new Intent(Intent.ACTION_INSERT).setData(android.provider.CalendarContract.Events.CONTENT_URI)
            .putExtra(android.provider.CalendarContract.EXTRA_EVENT_BEGIN_TIME,start).putExtra(android.provider.CalendarContract.EXTRA_EVENT_END_TIME,end)
            .putExtra(android.provider.CalendarContract.Events.TITLE,title).putExtra(android.provider.CalendarContract.Events.DESCRIPTION,notes);
        if(allDay)add.putExtra(android.provider.CalendarContract.EXTRA_EVENT_ALL_DAY,true);
        return add;}
    static Intent calendarEvent(CalendarDraft e){return calendarEvent(e.start,e.end,e.title,e.notes,e.allDay);}
    /** The dates a message mentions, as events ("Friday" being the one after it was sent). */
    List<CalendarDraft> calendarDrafts(JSONObject m,JSONObject c){long sent=PairedProtocol.time(m);
        return CalendarDraft.all(PairedProtocol.text(m),c==null?"":PairedProtocol.title(c),sent>0?sent:System.currentTimeMillis(),java.util.TimeZone.getDefault());}
    /**
     * Hold a message → Add to calendar: the date it mentions ("Friday at 6" for an hour, "May 21-28" as whole
     * days, named for what it's for); several → a list to add each from; none → the next whole hour.
     */
    void messageToCalendar(JSONObject m,JSONObject c){List<CalendarDraft> found=calendarDrafts(m,c);
        if(found.size()==1){openCalendar(calendarEvent(found.get(0)));return;}
        CalendarDraft blank=CalendarDraft.nextHour(PairedProtocol.text(m),c==null?"":PairedProtocol.title(c),System.currentTimeMillis(),java.util.TimeZone.getDefault());
        if(found.isEmpty()){openCalendar(calendarEvent(blank));return;}
        // One row each (what, then when). The list stays up, so you come back from your calendar and add the next.
        LinearLayout content=vertical();Dialog[] d=new Dialog[1];
        TextView heading=text("Add to calendar",18,ink,true);heading.setPadding(dp(8),0,dp(8),dp(6));content.addView(heading);
        int tick=chatSettings.theme(chatId).accent(dark);
        for(CalendarDraft e:found){LinearLayout r=row();r.setPadding(dp(8),dp(12),dp(8),dp(12));r.setGravity(Gravity.CENTER_VERTICAL);
            ImageView icon=new ImageView(this);icon.setImageResource(R.drawable.ic_event);icon.setImageTintList(ColorStateList.valueOf(muted));r.addView(icon,new LinearLayout.LayoutParams(dp(22),dp(22)));
            LinearLayout words=vertical();words.setPadding(dp(18),0,dp(8),0);
            TextView what=text(e.title,17,ink,false);what.setSingleLine(true);what.setEllipsize(TextUtils.TruncateAt.END);words.addView(what);
            words.addView(text(e.when,14,muted,false));r.addView(words,new LinearLayout.LayoutParams(0,-2,1));
            TextView added=text("",18,tick,true);r.addView(added);
            pressable(r);r.setContentDescription("Add "+e.title+", "+e.when);
            r.setOnClickListener(v->{added.setText("\u2713");r.setContentDescription("Added "+e.title+", "+e.when);openCalendar(calendarEvent(e));});
            content.addView(r,new LinearLayout.LayoutParams(-1,-2));}
        sheetItem(content,R.drawable.ic_event,"Another time\u2026",()->{d[0].dismiss();openCalendar(calendarEvent(blank));});
        d[0]=sheet(content);}
    private void smartTap(SmartText.Hit h,JSONObject m,JSONObject c){
        if(h.kind.equals("date")||h.kind.equals("days")){
            for(CalendarDraft e:calendarDrafts(m,c))if(e.at==h.start){openCalendar(calendarEvent(e));return;}
            // The words shown aren't the message's own (a translation): just that day.
            String who=c==null?"":PairedProtocol.title(c);boolean days=h.kind.equals("days");
            openCalendar(calendarEvent(h.time,days?h.time:h.time+3_600_000L,who.isEmpty()?"Plans":"With "+who,PairedProtocol.text(m),days));return;}
        String url=h.kind.equals("flight")?SmartText.flightUrl(h):SmartText.trackingUrl(h);
        try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}catch(Exception e){toast("No browser is installed.");}}
    // Quick replies and @ names: one row of chips above the message box.
    private static final String DEFAULT_QUICK="On my way\nRunning a few minutes late\nCall you in 10\nCan't talk now, text me\nSounds good!\nThank you!";
    List<String> quickReplies(){List<String> out=new ArrayList<>();for(String line:getSharedPreferences("paired",MODE_PRIVATE).getString("quick_replies",DEFAULT_QUICK).split("\n"))if(!line.trim().isEmpty())out.add(line.trim());return out;}
    private void updateQuickRow(){if(isFinishing()||isDestroyed()||quickRow==null||composer==null)return;String t=composer.getText().toString();int cursor=Math.max(0,composer.getSelectionStart());
        JSONObject c=store.chat(chatId);
        // Typing @ in a group suggests members.
        java.util.regex.Matcher at=java.util.regex.Pattern.compile("(?:^|\\s)@([\\p{L}'-]*)$").matcher(t.substring(0,Math.min(cursor,t.length())));
        if(c!=null&&PairedProtocol.other(c)==null&&at.find()){String part=at.group(1).toLowerCase(Locale.ROOT);quickRow.removeAllViews();int start=at.start(1)-1;
            for(JSONObject p:PairedProtocol.members(c)){String first=PairedProtocol.firstName(p);if(first.isEmpty()||!first.toLowerCase(Locale.ROOT).startsWith(part))continue;
                quickRow.addView(quickChip("@"+first,()->{String now=composer.getText().toString();int end=Math.min(cursor,now.length());String next=now.substring(0,start)+"@"+first+" "+now.substring(end);composer.setText(next);composer.setSelection(Math.min(next.length(),start+first.length()+2));},null));}
            quickScroll.setVisibility(quickRow.getChildCount()>0?View.VISIBLE:View.GONE);return;}
        List<String> smart=t.trim().isEmpty()&&smartRepliesOn()?smartReplies(c):new ArrayList<>();boolean saved=composer.hasFocus()&&t.trim().isEmpty()&&quickRepliesOn();
        boolean show=saved||!smart.isEmpty();quickScroll.setVisibility(show?View.VISIBLE:View.GONE);if(!show)return;
        quickRow.removeAllViews();int accent=chatSettings.theme(chatId).accent(dark);
        for(String r:smart){View chip=quickChip(r,()->{composer.setText(r);composer.setSelection(r.length());composer.requestFocus();},null);((TextView)chip).setTextColor(accent);chip.setContentDescription("Suggested reply: "+r);quickRow.addView(chip);}
        if(!saved)return;
        for(String q:quickReplies())quickRow.addView(quickChip(q,()->{composer.setText(q);composer.setSelection(q.length());},()->removeQuickReply(q)));
        quickRow.addView(quickChip("+ Add",this::addQuickReply,null));}
    boolean smartRepliesOn(){return getSharedPreferences("paired",MODE_PRIVATE).getBoolean("smart_replies",true);}
    // Suggested replies per chat, for the newest message they're replies to (worked out once, off the main thread).
    private final Map<String,List<String>> smartFor=new HashMap<>();private final java.util.Set<String> smartAsked=new java.util.HashSet<>();
    /** Android's suggested replies to the newest message here, if it's theirs and from the last day; empty until worked out (the row redraws then). */
    private List<String> smartReplies(JSONObject c){if(c==null)return new ArrayList<>();String id=chatId;List<JSONObject> recent=store.messages(id,10);
        if(recent.isEmpty())return new ArrayList<>();JSONObject last=recent.get(recent.size()-1);
        if(PairedProtocol.outgoing(last,c)||System.currentTimeMillis()-PairedProtocol.time(last)>86_400_000L)return new ArrayList<>();
        String key=id+"|"+last.optString("messageID");List<String> hit=smartFor.get(key);if(hit!=null)return hit;
        if(smartAsked.add(key))decoder.execute(()->{List<String> found=SmartReplies.suggest(this,recent,c);
            ui.post(()->{smartFor.put(key,found);if(!found.isEmpty()&&screen.equals("chat")&&chatId.equals(id))updateQuickRow();});});
        return new ArrayList<>();}
    boolean quickRepliesOn(){return getSharedPreferences("paired",MODE_PRIVATE).getBoolean("quick_replies_on",true);}
    private View quickChip(String label,Runnable tap,Runnable longPress){TextView chip=text(label,14,ink,false);chip.setPadding(dp(14),dp(8),dp(14),dp(8));chip.setBackground(shape(surface,18));chip.setSingleLine(true);
        chip.setOnClickListener(v->tap.run());if(longPress!=null)chip.setOnLongClickListener(v->{longPress.run();return true;});
        LinearLayout.LayoutParams l=new LinearLayout.LayoutParams(-2,-2);l.setMarginEnd(dp(8));chip.setLayoutParams(l);return chip;}
    private void addQuickReply(){EditText e=input("A phrase you send often");e.setSingleLine(true);
        new AlertDialog.Builder(this).setTitle("Add quick reply").setView(e).setNegativeButton("Cancel",null).setPositiveButton("Add",(d,w)->{String v=e.getText().toString().trim().replace("\n"," ");if(v.isEmpty())return;
            List<String> list=new ArrayList<>(quickReplies());list.add(v);saveQuickReplies(list);updateQuickRow();}).show();}
    private void removeQuickReply(String q){new AlertDialog.Builder(this).setMessage("Remove \u201c"+q+"\u201d from quick replies?").setNegativeButton("Cancel",null)
        .setPositiveButton("Remove",(d,w)->{List<String> list=new ArrayList<>(quickReplies());list.remove(q);saveQuickReplies(list);updateQuickRow();}).show();}
    private void saveQuickReplies(List<String> list){getSharedPreferences("paired",MODE_PRIVATE).edit().putString("quick_replies",String.join("\n",list)).apply();}
    void editQuickReplies(){EditText e=input("One per line");e.setSingleLine(false);e.setMinLines(4);e.setText(String.join("\n",quickReplies()));
        new AlertDialog.Builder(this).setTitle("Quick replies").setMessage("Shown above the message box when it's empty. Tap one to use it; hold one to remove it.").setView(e)
            .setNeutralButton(quickRepliesOn()?"Turn off":"Turn on",(d,w)->{getSharedPreferences("paired",MODE_PRIVATE).edit().putBoolean("quick_replies_on",!quickRepliesOn()).apply();settings();})
            .setNegativeButton("Cancel",null).setPositiveButton("Save",(d,w)->{List<String> list=new ArrayList<>();for(String line:e.getText().toString().split("\n"))if(!line.trim().isEmpty())list.add(line.trim());saveQuickReplies(list);settings();}).show();}
    // Send my location
    private static final int LOCATION_PERMISSION=95;
    private void shareLocation(){if(checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED&&checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)!=PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION},LOCATION_PERMISSION);return;}
        android.location.LocationManager lm=getSystemService(android.location.LocationManager.class);
        if(!lm.isLocationEnabled()){toast("Turn on Location in your phone's settings first.");return;}
        String provider=lm.hasProvider(android.location.LocationManager.FUSED_PROVIDER)&&lm.isProviderEnabled(android.location.LocationManager.FUSED_PROVIDER)?android.location.LocationManager.FUSED_PROVIDER
            :lm.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER)?android.location.LocationManager.GPS_PROVIDER:android.location.LocationManager.NETWORK_PROVIDER;
        toast("Finding your location…");String chat=chatId;
        try{lm.getCurrentLocation(provider,null,getMainExecutor(),loc->{android.location.Location use=loc;
            if(use==null)for(String p:lm.getProviders(true)){try{android.location.Location last=lm.getLastKnownLocation(p);if(last!=null&&(use==null||last.getTime()>use.getTime()))use=last;}catch(SecurityException ignored){}}
            if(use==null){toast("Couldn't find your location. Try again outside or with Wi-Fi on.");return;}
            String ll=String.format(Locale.US,"%.5f,%.5f",use.getLatitude(),use.getLongitude());String link="My location: https://maps.google.com/?q="+ll;
            if(!screen.equals("chat")||!chatId.equals(chat)||composer==null)return;String now=composer.getText().toString().trim();composer.setText(now.isEmpty()?link:now+"\n"+link);composer.setSelection(composer.getText().length());});}
        catch(SecurityException e){toast("Location permission is needed to share where you are.");}}
    // Keyword alerts
    void editKeywords(){EditText e=input("Words or phrases, separated by commas");e.setText(getSharedPreferences("paired",MODE_PRIVATE).getString("alert_keywords",""));
        new AlertDialog.Builder(this).setTitle("Keyword alerts").setMessage("When a message contains one of these, you're notified even if that chat is muted or snoozed.").setView(e)
            .setNegativeButton("Cancel",null).setPositiveButton("Save",(d,w)->{getSharedPreferences("paired",MODE_PRIVATE).edit().putString("alert_keywords",e.getText().toString().trim()).apply();settings();}).show();}
    /** /where: location permission (precise, then all the time, since the phone's usually in a pocket when asked). Each step says why first. */
    private static final int WHERE_PERMISSION=85,WHERE_BACKGROUND=86;
    void whereLocation(){
        if(checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED){
            new AlertDialog.Builder(this).setTitle("/where needs your location").setMessage("When someone texts /where and your code word, Message Center texts back where your phone is, and tells you. It reads your location only then.")
                .setPositiveButton("Continue",(d,w)->requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION},WHERE_PERMISSION)).setNegativeButton("Not now",null).show();return;}
        if(checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION)!=PackageManager.PERMISSION_GRANTED){
            new AlertDialog.Builder(this).setTitle("Allow location all the time").setMessage("A /where usually comes while Message Center is in the background (or the phone's lost), so it needs location \u201call the time\u201d. On the next screen, choose \u201cAllow all the time\u201d.")
                .setPositiveButton("Continue",(d,w)->requestPermissions(new String[]{Manifest.permission.ACCESS_BACKGROUND_LOCATION},WHERE_BACKGROUND)).setNegativeButton("Not now",null).show();return;}
        if(FindMyPhone.word(this).isEmpty())toast("Set a code word too, so /where can be used.");}
    /** Settings: the /findme code word. One word (no spaces), any case; empty turns the code word off. */
    void editFindWord(Runnable after){EditText e=input("Code word");e.setText(FindMyPhone.word(this));e.setSingleLine(true);
        AlertDialog d=new AlertDialog.Builder(this).setTitle("Code word").setMessage("Anyone who texts /findme and this word makes your phone ring. One word, no spaces; capitals don't matter. Leave it empty to turn it off.").setView(e)
            .setNegativeButton("Cancel",null).setPositiveButton("Save",null).show();
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{if(!FindMyPhone.setWord(this,e.getText().toString())){e.setError("One word, no spaces");return;}d.dismiss();if(after!=null)after.run();});}
    // Busy auto-reply
    /** Offers to put the Busy tile in Quick Settings (Android asks to confirm). */
    void addBusyTile(){android.app.StatusBarManager bar=getSystemService(android.app.StatusBarManager.class);
        if(bar==null){toast("Pull down Quick Settings, tap the pencil to edit, and drag in the Busy tile.");return;}
        bar.requestAddTileService(new android.content.ComponentName(this,BusyTile.class),"Busy",android.graphics.drawable.Icon.createWithResource(this,R.drawable.ic_chat),getMainExecutor(),result->{
            if(result==android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED)toast("The Busy tile is already in Quick Settings.");
            else if(result==android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED)toast("Busy tile added. Pull down Quick Settings to use it.");
            else if(result!=android.app.StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED)toast("Pull down Quick Settings, tap the pencil to edit, and drag in the Busy tile.");});}
    private boolean autoReplyActive(){return PairedService.autoReplyUntil(this)>System.currentTimeMillis();}
    private View autoReplyBanner(){LinearLayout card=row();card.setPadding(dp(16),dp(10),dp(8),dp(10));card.setBackground(shape(fab,16));long until=PairedService.autoReplyUntil(this);
        TextView t=text("Auto-reply is on"+(until==Long.MAX_VALUE?"":" until "+(android.text.format.DateUtils.isToday(until)?"":new SimpleDateFormat("EEE ",Locale.getDefault()).format(new Date(until)))+timeOnly(until)),14,onFab,true);card.addView(t,new LinearLayout.LayoutParams(0,-2,1));
        TextView off=text("Turn off",14,onFab,false);off.setPadding(dp(10),dp(4),dp(8),dp(4));off.setOnClickListener(v->{PairedService.setAutoReply(this,0);renderInbox();});card.addView(off);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(dp(4),dp(4),dp(4),dp(8));card.setLayoutParams(lp);return card;}
    void autoReplyMenu(){java.util.Calendar morning=java.util.Calendar.getInstance();morning.add(java.util.Calendar.DAY_OF_YEAR,1);morning.set(java.util.Calendar.HOUR_OF_DAY,8);morning.set(java.util.Calendar.MINUTE,0);morning.set(java.util.Calendar.SECOND,0);
        long now=System.currentTimeMillis();List<String> labels=new ArrayList<>(java.util.Arrays.asList("On for 1 hour","On for 3 hours","On until tomorrow, "+timeOnly(morning.getTimeInMillis()),"On until I turn it off","Edit the reply…"));
        long[] untils={now+3_600_000L,now+3*3_600_000L,morning.getTimeInMillis(),Long.MAX_VALUE};List<Runnable> actions=new ArrayList<>();
        for(long u:untils)actions.add(()->{PairedService.setAutoReply(this,u);toast("Auto-reply on");settings();});
        actions.add(()->{EditText e=input("Reply text");e.setText(PairedService.autoReplyText(this));new AlertDialog.Builder(this).setTitle("Auto-reply").setView(e).setNegativeButton("Cancel",null)
            .setPositiveButton("Save",(d,w)->{String v=e.getText().toString().trim();if(!v.isEmpty())getSharedPreferences("paired",MODE_PRIVATE).edit().putString("autoreply_text",v).apply();settings();}).show();});
        if(autoReplyActive()){labels.add("Turn off");actions.add(()->{PairedService.setAutoReply(this,0);settings();});}
        menuSheet("Busy auto-reply",labels,actions);}
    // ---- 0.9: forward, select, mark all read, theme, text size, backup ----
    float textScale=1f;
    /** This chat's own text size (pinch it), and the message texts it applies to. */
    private float chatZoom=1f;private final java.util.Set<TextView> zoomTexts=java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());private TextView zoomBadge;
    private boolean forwardingNow,selecting;private final LinkedHashMap<String,JSONObject> chosen=new LinkedHashMap<>();
    private LinearLayout selectionBar;private FrameLayout chatFrame;static final int RESTORE_BACKUP=93;
    static String scaleLabel(float s){return s<1f?"Small":s<1.15f?"Default":s<1.3f?"Large":"Larger";}
    /** Forward: copies the text and downloads the attachments, then you pick the chat (like sharing in). */
    private void forward(List<JSONObject> messages){if(bubble()){toast("Open this chat in Message Center to forward.");return;}List<JSONObject> list=new ArrayList<>(messages);list.sort((a,b)->Long.compare(PairedProtocol.time(a),PairedProtocol.time(b)));
        StringBuilder text=new StringBuilder();List<JSONObject> media=new ArrayList<>();
        for(JSONObject m:list){String t=PairedProtocol.text(m);String quoted=ChatText.replyFallbackBody(t);if(quoted!=null)t=quoted;
            JSONObject place=PairedProtocol.location(m);if(place!=null&&!place.optString("text").isEmpty())t=t.isEmpty()?place.optString("text"):t+"\n"+place.optString("text");
            if(!t.isEmpty()){if(text.length()>0)text.append('\n');text.append(t);}media.addAll(PairedProtocol.media(m));}
        String body=text.toString();if(media.isEmpty()){startForward(body,new ArrayList<>(),0);return;}
        boolean[] cancelled={false};ProgressBar spinner=new ProgressBar(this);spinner.setPadding(0,dp(16),0,dp(16));
        AlertDialog wait=new AlertDialog.Builder(this).setMessage("Getting "+(media.size()==1?"the attachment":media.size()+" attachments")+" ready…").setView(spinner).setNegativeButton("Cancel",(d,w)->cancelled[0]=true).show();
        Outgoing[] files=new Outgoing[media.size()];int[] left={media.size()},missing={0};
        for(int i=0;i<media.size();i++){int at=i;JSONObject a=media.get(i);
            MediaCache.fetch(this,a,false,(file,err)->{if(cancelled[0])return;if(file==null){missing[0]++;if(--left[0]==0){wait.dismiss();startForward(body,files,missing[0]);}return;}
                decoder.execute(()->{Outgoing copy=null;try{copy=copyFile(file,PairedProtocol.string(a,"mediaName"),PairedProtocol.string(a,"mimeType"));}catch(Exception ignored){}
                    Outgoing o=copy;ui.post(()->{if(cancelled[0]){if(o!=null)o.file.delete();return;}if(o==null)missing[0]++;else files[at]=o;if(--left[0]==0){wait.dismiss();startForward(body,files,missing[0]);}});});});}}
    private void startForward(String body,Outgoing[] files,int missing){List<Outgoing> list=new ArrayList<>();for(Outgoing o:files)if(o!=null)list.add(o);startForward(body,list,missing);}
    private void startForward(String body,List<Outgoing> files,int missing){
        if(body.isEmpty()&&files.isEmpty()){toast(missing>0?"The attachment isn't downloaded yet, so it can't be forwarded.":"Nothing to forward.");return;}
        for(Outgoing o:incoming)o.file.delete();incoming.clear();incoming.addAll(files);incomingText=body.isEmpty()?null:body;forwardingNow=true;
        if(missing>0)toast(missing==1?"One attachment isn't downloaded yet and was left out.":missing+" attachments aren't downloaded yet and were left out.");
        if(selecting)stopSelecting();if(bubble()){startActivity(new Intent(this,PairedActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));return;}
        folder=1;unknownOnly=false;promoOnly=false;needsReplyOnly=false;unreadOnly=false;inbox();}
    private Outgoing copyFile(File source,String name,String mime) throws Exception{if(name==null||name.isEmpty())name="attachment";if(mime==null||mime.isEmpty())mime="application/octet-stream";
        File dir=new File(getCacheDir(),"outgoing");if(!dir.isDirectory())dir.mkdirs();File target=new File(dir,java.util.UUID.randomUUID()+"-"+name.replaceAll("[^A-Za-z0-9._-]","_"));
        java.nio.file.Files.copy(source.toPath(),target.toPath());return new Outgoing(target,name,mime);}
    /** Selection mode: tap messages to pick them, then copy, forward, star, or delete them together. */
    private void startSelecting(JSONObject m){selecting=true;chosen.clear();chosen.put(m.optString("messageID"),m);renderMessages(false);showSelectionBar();}
    private void stopSelecting(){selecting=false;chosen.clear();if(selectionBar!=null&&chatFrame!=null)chatFrame.removeView(selectionBar);selectionBar=null;if(screen.equals("chat"))renderMessages(false);}
    private void toggleChosen(JSONObject m){String id=m.optString("messageID");if(chosen.remove(id)==null)chosen.put(id,m);if(chosen.isEmpty()){stopSelecting();return;}renderMessages(false);showSelectionBar();}
    private View selectable(View row,JSONObject m){FrameLayout f=new FrameLayout(this);f.addView(row,new FrameLayout.LayoutParams(-1,-2));boolean on=chosen.containsKey(m.optString("messageID"));
        View cover=new View(this);cover.setBackground(shape(on?((fab&0x00ffffff)|0x66000000):0x00000000,16));cover.setContentDescription(on?"Selected message":"Message, tap to select");
        cover.setOnClickListener(v->toggleChosen(m));cover.setOnLongClickListener(v->{toggleChosen(m);return true;});f.addView(cover,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);f.setLayoutParams(lp);return f;}
    private void showSelectionBar(){if(chatFrame==null)return;if(selectionBar!=null)chatFrame.removeView(selectionBar);
        LinearLayout bar=row();bar.setPadding(dp(8),dp(6),dp(8),dp(6));bar.setBackground(shape(card,18));bar.setElevation(dp(6));
        bar.addView(icon(R.drawable.ic_back,ink,"Stop selecting",this::stopSelecting));
        TextView count=text(chosen.size()+" selected",16,ink,true);count.setPadding(dp(6),0,dp(6),0);bar.addView(count,new LinearLayout.LayoutParams(0,-2,1));
        List<JSONObject> list=new ArrayList<>(chosen.values());list.sort((a,b)->Long.compare(PairedProtocol.time(a),PairedProtocol.time(b)));
        boolean allStarred=true;for(JSONObject m:list)if(!starred.has(m.optString("messageID")))allStarred=false;boolean unstar=allStarred;
        String[] labels={"Copy","Forward",unstar?"Unstar":"Star","Delete"};
        Runnable[] actions={()->copySelected(list),()->forward(list),()->{for(JSONObject m:list)if(starred.has(m.optString("messageID"))==unstar)starred.toggle(m);toast(unstar?"Unstarred":"Starred");stopSelecting();},()->deleteSelected(list)};
        for(int i=0;i<labels.length;i++){Runnable a=actions[i];TextView b=text(labels[i],14,labels[i].equals("Delete")?danger:ink,true);b.setPadding(dp(10),dp(10),dp(10),dp(10));pressable(b);b.setOnClickListener(v->a.run());bar.addView(b);}
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-1,-2,Gravity.TOP);lp.setMargins(dp(8),dp(4),dp(8),0);chatFrame.addView(bar,lp);selectionBar=bar;}
    private void copySelected(List<JSONObject> list){JSONObject c=store.chat(chatId);StringBuilder b=new StringBuilder();List<JSONObject> media=new ArrayList<>();
        for(JSONObject m:list){media.addAll(PairedProtocol.media(m));String body=copyBody(m);if(body.isEmpty())continue;if(b.length()>0)b.append('\n');if(list.size()>1)b.append(PairedProtocol.outgoing(m,c)?"You":senderName(m,c)).append(": ");b.append(body);}
        stopSelecting();copyToClipboard(b.toString(),media);}
    /** What a message says, without "Photo"-style labels for attachments (those are copied as the files themselves). */
    private static String copyBody(JSONObject m){String typed=PairedProtocol.text(m),quoted=ChatText.replyFallbackBody(typed);String t=quoted!=null?quoted:typed;
        JSONObject place=PairedProtocol.location(m);if(place!=null&&!place.optString("text").isEmpty())t=t.isEmpty()?place.optString("text"):t+"\n"+place.optString("text");
        return t.isEmpty()&&PairedProtocol.media(m).isEmpty()?displayBody(m):t;}
    /**
     * Puts text and attachments on the clipboard together: text first (for apps that only paste
     * text), then each photo or video as a file other apps can paste. Downloads any that aren't
     * here yet; iPhone HEIC pictures (Genmoji) are copied as PNG, which every app can paste.
     */
    private void copyToClipboard(String text,List<JSONObject> media){
        if(media.isEmpty()){if(text.isEmpty())return;getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Message",text));return;}
        boolean[] cancelled={false};AlertDialog[] wait={null};
        boolean missing=false;for(JSONObject a:media)if(!MediaCache.file(this,a,false).isFile())missing=true;
        if(missing&&!PairedService.ready()){toast("Connect to Google Messages to download the attachment first.");return;}
        if(missing){ProgressBar spinner=new ProgressBar(this);spinner.setPadding(0,dp(16),0,dp(16));
            wait[0]=new AlertDialog.Builder(this).setMessage(media.size()==1?"Getting the attachment…":"Getting "+media.size()+" attachments…").setView(spinner).setNegativeButton("Cancel",(d,w)->cancelled[0]=true).show();}
        File[] files=new File[media.size()];int[] left={media.size()};
        Runnable finish=()->{if(wait[0]!=null)wait[0].dismiss();if(cancelled[0])return;
            decoder.execute(()->{List<Uri> uris=new ArrayList<>();for(int i=0;i<files.length;i++)if(files[i]!=null){Uri u=clipUri(files[i],media.get(i));if(u!=null)uris.add(u);}
                ui.post(()->{if(uris.isEmpty()&&text.isEmpty()){toast("The attachment couldn't be downloaded.");return;}
                    android.content.ContentResolver cr=getContentResolver();ClipData clip=text.isEmpty()?null:ClipData.newPlainText("Message",text);
                    for(Uri u:uris){if(clip==null)clip=ClipData.newUri(cr,"Message attachment",u);else clip.addItem(cr,new ClipData.Item(u));}
                    getSystemService(ClipboardManager.class).setPrimaryClip(clip);
                    if(uris.size()<media.size())toast((media.size()-uris.size())+" attachment"+(media.size()-uris.size()==1?"":"s")+" couldn't be copied.");});});};
        for(int i=0;i<media.size();i++){int at=i;MediaCache.fetch(this,media.get(i),false,(file,err)->{files[at]=file;if(--left[0]==0)finish.run();});}
    }
    /** A link to an attachment for the clipboard; HEIC pictures become a PNG copy (keeping transparency). */
    private Uri clipUri(File file,JSONObject media){
        if(PairedProtocol.mediaKind(media).equals("image")&&HeifDecoder.heif(file)){
            String base=displayName(media).replaceAll("\\.[^.]*$","");File png=new File(MediaCache.dir(this),"clip-"+file.getName().replaceAll("\\.[^.]*$","")+".png");
            if(!png.isFile()){Bitmap b=HeifDecoder.decode(file,4096);if(b==null)b=MediaCache.decode(file,2560,false);
                if(b!=null)try(java.io.FileOutputStream out=new java.io.FileOutputStream(png)){b.compress(Bitmap.CompressFormat.PNG,100,out);}catch(Exception e){png.delete();}}
            if(png.isFile())return MediaProvider.uri(png,base+".png");
        }
        return shareUri(file,media);}
    private void deleteSelected(List<JSONObject> list){int n=list.size();
        new AlertDialog.Builder(this).setMessage("Delete "+(n==1?"this message":n+" messages")+"? They're removed from Google Messages on your phone, not from the other person's phone.")
            .setNegativeButton("Cancel",null).setPositiveButton("Delete",(d,w)->{stopSelecting();deleteNext(list,0,0);}).show();}
    private void deleteNext(List<JSONObject> list,int i,int failed){if(i>=list.size()){renderMessages(false);if(failed>0)toast(failed+" couldn't be deleted. Check your connection.");return;}
        String mid=list.get(i).optString("messageID");PairedService.execute(c->{c.deleteMessage(mid);return "";},(v,e)->{if(e.isEmpty())store.deleteMessage(mid);deleteNext(list,i+1,failed+(e.isEmpty()?0:1));});}
    /** Mark every chat in the inbox read (read receipts go only to chats where you turned them on). */
    private void markAllRead(){List<String> ids=new ArrayList<>();for(JSONObject c:store.chats("",1))if(chatSettings.unread(c))ids.add(c.optString("conversationID"));
        if(ids.isEmpty()){toast("Everything's already read.");return;}
        new AlertDialog.Builder(this).setMessage("Mark "+(ids.size()==1?"1 conversation":ids.size()+" conversations")+" as read?").setNegativeButton("Cancel",null)
            .setPositiveButton("Mark read",(d,w)->{for(String id:ids)PairedService.markReadFromNotification(this,id,()->{});ui.postDelayed(()->{if(screen.equals("inbox"))renderInbox();},300);toast("Marked "+ids.size()+" as read");}).show();}
    /** Light, dark, or match the phone; Android applies it to every screen of the app (and remembers it). */
    /**
     * Background, card, surface (incoming bubbles, fields), text and secondary text. Black is for
     * OLED screens: true black (those pixels switch off), soft white text so it doesn't glow, and
     * very dark gray bubbles so they still read as bubbles.
     */
    static int[] palette(boolean dark,boolean black){
        if(black)return new int[]{0xff000000,0xff121214,0xff1c1c1e,0xfff2f2f4,0xff98989f};
        return dark?new int[]{0xff111318,0xff1d2026,0xff23252b,0xffe3e2e9,0xffabaeb8}:new int[]{0xfff8f9fc,Color.WHITE,0xffe9edf4,0xff1a1b20,0xff5d5f67};}
    void appTheme(String mode){getSharedPreferences("paired",MODE_PRIVATE).edit().putString("theme",mode).apply();applyThemeSetting(this);}
    static void applyThemeSetting(Context context){String mode=context.getSharedPreferences("paired",MODE_PRIVATE).getString("theme","system");
        context.getSystemService(android.app.UiModeManager.class).setApplicationNightMode(mode.equals("light")?android.app.UiModeManager.MODE_NIGHT_NO:mode.equals("dark")||mode.equals("black")?android.app.UiModeManager.MODE_NIGHT_YES:android.app.UiModeManager.MODE_NIGHT_AUTO);}
    /** Saves starred messages, nicknames, reminders, scheduled messages, chat settings, and app settings to Downloads/Message Center. */
    void backupNow(){toast("Backing up…");decoder.execute(()->{String result;Uri item=null;
        try{String json=Backup.export(this);String name="message-center-backup-"+new SimpleDateFormat("yyyy-MM-dd-HHmm",Locale.US).format(new Date())+".json";
            ContentValues v=new ContentValues();v.put(MediaStore.MediaColumns.DISPLAY_NAME,name);v.put(MediaStore.MediaColumns.MIME_TYPE,"application/json");
            v.put(MediaStore.MediaColumns.RELATIVE_PATH,Environment.DIRECTORY_DOWNLOADS+"/Message Center");v.put(MediaStore.MediaColumns.IS_PENDING,1);
            item=getContentResolver().insert(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),v);if(item==null)throw new java.io.IOException("insert");
            try(java.io.OutputStream out=getContentResolver().openOutputStream(item)){out.write(json.getBytes(java.nio.charset.StandardCharsets.UTF_8));}
            ContentValues done=new ContentValues();done.put(MediaStore.MediaColumns.IS_PENDING,0);getContentResolver().update(item,done,null,null);
            result="Saved to Downloads/Message Center/"+name+"\n\nIt includes your starred messages' text, nicknames, reminders, and scheduled messages, so keep it private. Your messages stay in Google Messages, and your Google sign-in isn't included.";}
        catch(Exception e){if(item!=null)getContentResolver().delete(item,null,null);item=null;result="The backup could not be saved.";}
        String r=result;Uri saved=item;ui.post(()->{if(saved==null){error(r);return;}
            new AlertDialog.Builder(this).setTitle("Backup saved").setMessage(r).setPositiveButton("Share",(d,w)->{try{startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("application/json").putExtra(Intent.EXTRA_STREAM,saved).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),"Share backup"));}catch(Exception ex){toast("No app can share this.");}})
                .setNegativeButton("Done",null).show();});});}
    private void restoreBackup(Uri uri){
        new AlertDialog.Builder(this).setTitle("Restore this backup?").setMessage("Starred messages, nicknames, reminders, scheduled messages, and chat settings are replaced with the ones in the backup.")
            .setNegativeButton("Cancel",null).setPositiveButton("Restore",(d,w)->decoder.execute(()->{String result;
                try(java.io.InputStream in=getContentResolver().openInputStream(uri)){if(in==null)throw new java.io.IOException("open");byte[] data=in.readNBytes(5<<20);
                    int n=Backup.restore(this,new String(data,java.nio.charset.StandardCharsets.UTF_8));result="Restored "+n+" items.";}
                catch(IllegalArgumentException e){result=e.getMessage();}catch(Exception e){result="That file couldn't be read as a Message Center backup.";}
                String r=result;ui.post(()->{starred=new Starred(this);recipeBox=new RecipeBox(this);chatSettings=new ChatSettings(this);applyThemeSetting(this);toast(r);settings();});})).show();}
    // ---- 0.8: reminders, export, nicknames ----
    /** A reminder notification opens the chat at its message. */
    private void showFromIntent(Intent intent){String mid=intent==null?null:intent.getStringExtra("message");if(mid==null||mid.isEmpty())return;intent.removeExtra("message");
        ui.postDelayed(()->{JSONObject m=store.message(mid);if(m!=null&&screen.equals("chat"))showMessage(m);},250);}
    private void remindMenu(JSONObject m){java.util.Calendar now=java.util.Calendar.getInstance();List<String> labels=new ArrayList<>();List<Runnable> actions=new ArrayList<>();List<int[]> icons=new ArrayList<>();
        long hour=now.getTimeInMillis()+3_600_000L;labels.add("In 1 hour");actions.add(()->remind(m,hour));icons.add(ic(R.drawable.ic_clock,0xfff97316));
        java.util.Calendar tonight=(java.util.Calendar)now.clone();tonight.set(java.util.Calendar.HOUR_OF_DAY,20);tonight.set(java.util.Calendar.MINUTE,0);tonight.set(java.util.Calendar.SECOND,0);
        if(tonight.getTimeInMillis()>now.getTimeInMillis()+30*60_000L){long t=tonight.getTimeInMillis();labels.add("Tonight, "+timeOnly(t));actions.add(()->remind(m,t));icons.add(ic(R.drawable.ic_clock,0xff6366f1));}
        java.util.Calendar morning=(java.util.Calendar)now.clone();morning.add(java.util.Calendar.DAY_OF_YEAR,1);morning.set(java.util.Calendar.HOUR_OF_DAY,8);morning.set(java.util.Calendar.MINUTE,0);morning.set(java.util.Calendar.SECOND,0);
        long t2=morning.getTimeInMillis();labels.add("Tomorrow, "+timeOnly(t2));actions.add(()->remind(m,t2));icons.add(ic(R.drawable.ic_clock,0xfff59e0b));
        labels.add("Pick date & time…");actions.add(()->pickDateTime(at->remind(m,at)));icons.add(ic(R.drawable.ic_event,0xff3b82f6));
        JSONObject existing=Reminders.forMessage(this,m.optString("messageID"));if(existing!=null){labels.add("Remove reminder");actions.add(()->{Reminders.remove(this,existing.optString("id"));toast("Reminder removed");renderMessages(false);});icons.add(ic(R.drawable.ic_delete,0xffef4444));}
        menuSheet("Remind me about this message",labels,icons,actions);}
    private void remind(JSONObject m,long at){JSONObject c=store.chat(chatId);String who=PairedProtocol.outgoing(m,c)?"You":senderName(m,c);
        String title=c==null?who:(PairedProtocol.other(c)==null?PairedProtocol.title(c)+" • "+who:PairedProtocol.title(c));String text=displayBody(m);
        Reminders.add(this,chatId,m.optString("messageID"),title,text.isEmpty()?"Message":text,at);renderMessages(false);
        if(!getSystemService(android.app.AlarmManager.class).canScheduleExactAlarms())toast("Reminder set. Allow \"Alarms & reminders\" for exact timing.");else toast("I'll remind you "+separatorStamp(at));}
    private void pickDateTime(java.util.function.LongConsumer done){java.util.Calendar c=java.util.Calendar.getInstance();
        new android.app.DatePickerDialog(this,(dpk,y,mo,d)->new android.app.TimePickerDialog(this,(tp,h,mi)->{java.util.Calendar at=java.util.Calendar.getInstance();at.set(y,mo,d,h,mi,0);
            if(at.getTimeInMillis()<System.currentTimeMillis()+30_000){toast("Pick a time in the future.");return;}done.accept(at.getTimeInMillis());},c.get(java.util.Calendar.HOUR_OF_DAY),0,android.text.format.DateFormat.is24HourFormat(this)).show(),
            c.get(java.util.Calendar.YEAR),c.get(java.util.Calendar.MONTH),c.get(java.util.Calendar.DAY_OF_MONTH)).show();}
    /** Saves every synced message in a chat as a text file in Downloads/Message Center. */
    private void exportChat(String id){JSONObject c=store.chat(id);if(c==null)return;String title=PairedProtocol.title(c);toast("Exporting…");
        decoder.execute(()->{String result;Uri item=null;
            try{List<JSONObject> list=store.messages(id,100_000);java.text.DateFormat f=java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM,java.text.DateFormat.SHORT);
                StringBuilder b=new StringBuilder();b.append(title).append("\nExported from Message Center on ").append(f.format(new Date())).append(" • ").append(list.size()).append(" messages synced to this phone\n\n");
                for(JSONObject m:list){String event=PairedProtocol.event(m,c);if(event.isEmpty()&&PairedProtocol.notice(m))continue;String body=event.isEmpty()?displayBody(m):"— "+event+" —";if(body.isEmpty())continue;
                    b.append('[').append(f.format(new Date(PairedProtocol.time(m)))).append("] ");if(event.isEmpty())b.append(PairedProtocol.outgoing(m,c)?"You":senderName(m,c)).append(": ");b.append(body).append('\n');
                    for(String[] r:PairedProtocol.reactors(m))b.append("    ").append(r[0]).append(' ').append(PairedProtocol.isMe(c,r[1])?"You":PairedProtocol.person(c,r[1],null)).append('\n');}
                String name=("Chat - "+title.replaceAll("[\\\\/:*?\"<>|]","_")+" - "+new SimpleDateFormat("yyyy-MM-dd",Locale.US).format(new Date())+".txt");
                ContentValues v=new ContentValues();v.put(MediaStore.MediaColumns.DISPLAY_NAME,name);v.put(MediaStore.MediaColumns.MIME_TYPE,"text/plain");
                v.put(MediaStore.MediaColumns.RELATIVE_PATH,Environment.DIRECTORY_DOWNLOADS+"/Message Center");v.put(MediaStore.MediaColumns.IS_PENDING,1);
                item=getContentResolver().insert(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),v);if(item==null)throw new java.io.IOException("insert");
                try(java.io.OutputStream out=getContentResolver().openOutputStream(item)){out.write(b.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));}
                ContentValues done=new ContentValues();done.put(MediaStore.MediaColumns.IS_PENDING,0);getContentResolver().update(item,done,null,null);result="Saved to Downloads/Message Center/"+name;}
            catch(Exception e){if(item!=null)getContentResolver().delete(item,null,null);item=null;result="The chat could not be exported.";}
            String r=result;Uri saved=item;ui.post(()->{if(saved==null){error(r);return;}
                new AlertDialog.Builder(this).setMessage(r).setPositiveButton("Share",(d,w)->{try{startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM,saved).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),"Share chat"));}catch(Exception ex){toast("No app can share this.");}})
                    .setNegativeButton("Done",null).show();});});}
    /** A name for this person on this phone only. */
    private void setNickname(JSONObject p){String number=PairedProtocol.number(p);if(number.isEmpty()){toast("This person has no number to attach a nickname to.");return;}
        EditText e=input("Nickname");e.setSingleLine(true);e.setText(Nicknames.get(number));
        new AlertDialog.Builder(this).setTitle("Nickname").setMessage("Shown instead of their name in this app, on this phone only. Leave empty to use their contact name.").setView(e)
            .setPositiveButton("Save",(d,w)->{Nicknames.set(this,number,e.getText().toString());rowCache.clear();MessagesWidget.update(this);if(screen.equals("details"))details();else if(screen.equals("inbox"))renderInbox();})
            .setNegativeButton("Cancel",null).show();}
    // ---- 0.8: undo send, undo delete, voice speed ----
    /** Seconds a sent message waits so it can be taken back (Settings → Undo send); 0 turns it off. */
    private static final int UNDO_SEND_MAX=300;
    boolean undoSendOn(){return getSharedPreferences("paired",MODE_PRIVATE).getBoolean("undo_send",true);}
    int undoSendSeconds(){return Math.max(1,Math.min(UNDO_SEND_MAX,getSharedPreferences("paired",MODE_PRIVATE).getInt("undo_send_seconds",5)));}
    private long undoSendMs(){return undoSendSeconds()*1000L;}
    void chooseUndoSend(){EditText e=input("Seconds");e.setSingleLine(true);e.setInputType(InputType.TYPE_CLASS_NUMBER);
        e.setText(String.valueOf(undoSendOn()?undoSendSeconds():0));e.selectAll();
        AlertDialog d=new AlertDialog.Builder(this).setTitle("Undo send").setMessage("Seconds a message waits after you tap send, so you can tap it to take it back. 0 turns it off (up to "+UNDO_SEND_MAX+"). It still sends if you close the app.").setView(e)
            .setPositiveButton("Save",(x,w)->{int n;try{n=Integer.parseInt(e.getText().toString().trim());}catch(NumberFormatException bad){toast("Enter a number of seconds.");return;}
                if(n<0||n>UNDO_SEND_MAX){toast("Enter 0 to "+UNDO_SEND_MAX+" seconds.");return;}
                android.content.SharedPreferences.Editor edit=getSharedPreferences("paired",MODE_PRIVATE).edit();if(n==0)edit.putBoolean("undo_send",false);else edit.putBoolean("undo_send",true).putInt("undo_send_seconds",n);
                edit.apply();if(screen.equals("settings"))settings();})
            .setNegativeButton("Cancel",null).create();
        d.setOnShowListener(x->{e.requestFocus();if(d.getWindow()!=null)d.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);});d.show();}
    /** The undo window passed: send it (or keep it queued until the connection is back). */
    private void releaseHeld(String id){JSONObject o=outbox.get(id);if(o==null||!Outbox.HOLD.equals(o.optString("state")))return;outbox.setState(id,Outbox.WAITING,"");PairedService.flushOutboxNow(this);if(screen.equals("chat"))renderMessages(false);}
    /** Takes a just-sent message back and puts its text in the message box again. */
    private void undoSend(String id){JSONObject o=outbox.get(id);if(o==null||!Outbox.HOLD.equals(o.optString("state"))){toast("Already sent");return;}outbox.remove(id);
        if(screen.equals("chat")&&chatId.equals(o.optString("chat"))&&composer!=null){String now=composer.getText().toString(),wrote=o.optString("wrote",o.optString("text"));composer.setText(now.isEmpty()?wrote:wrote+" "+now);composer.setSelection(composer.getText().length());
            JSONObject target=o.optString("reply").isEmpty()?null:store.message(o.optString("reply"));if(target!=null)startReply(target);renderMessages(false);}
        toast("Message not sent");}
    private final Set<String> pendingDeletes=new HashSet<>();private View undoBar;
    /** A bar at the bottom with Undo; the action happens when it times out. */
    private void showUndo(String message,long ms,Runnable undo,Runnable commit){ViewGroup host=findViewById(android.R.id.content);if(undoBar!=null)host.removeView(undoBar);
        LinearLayout bar=row();bar.setPadding(dp(18),dp(12),dp(8),dp(12));bar.setBackground(shape(dark?0xffe3e2e9:0xff2f3036,14));bar.setElevation(dp(6));
        TextView t=text(message,15,dark?0xff1a1b20:Color.WHITE,false);bar.addView(t,new LinearLayout.LayoutParams(0,-2,1));
        TextView u=text("Undo",15,dark?0xff3b5bd9:0xffa8c7fa,true);u.setPadding(dp(14),dp(6),dp(14),dp(6));bar.addView(u);
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM);lp.setMargins(dp(12),0,dp(12),dp(96));host.addView(bar,lp);undoBar=bar;
        boolean[] done={false};Runnable finish=()->{if(done[0])return;done[0]=true;host.removeView(bar);if(undoBar==bar)undoBar=null;commit.run();};
        u.setOnClickListener(v->{if(done[0])return;done[0]=true;host.removeView(bar);if(undoBar==bar)undoBar=null;undo.run();});ui.postDelayed(finish,ms);}
    /** Voice messages: 1×, 1.5×, or 2×, remembered between messages. */
    private float voiceSpeed(){return getSharedPreferences("paired",MODE_PRIVATE).getFloat("voice_speed",1f);}
    private void cycleVoiceSpeed(TextView chip){float next=voiceSpeed()==1f?1.5f:voiceSpeed()==1.5f?2f:1f;getSharedPreferences("paired",MODE_PRIVATE).edit().putFloat("voice_speed",next).apply();
        chip.setText(speedLabel(next));if(player!=null&&!playingId.isEmpty()){try{boolean was=player.isPlaying();player.setPlaybackParams(player.getPlaybackParams().setSpeed(next));if(!was)player.pause();}catch(Exception ignored){}reportVoice();}}
    private static String speedLabel(float s){return s==1f?"1×":s==1.5f?"1.5×":"2×";}
    // ---- 0.8: unknown senders, snooze, mention alerts, safe sharing ----
    private boolean unknownOnly,chatTrusted=true;
    /** A one-to-one chat with a number that isn't saved in your contacts. */
    private boolean unknownSender(JSONObject c){JSONObject other=PairedProtocol.other(c);return other!=null&&!PairedProtocol.known(other);}
    /** Only content from other apps: never a raw file path or this app's own storage (another app could point a share at it). */
    private boolean safeIncoming(Uri u){if(u==null)return false;String scheme=u.getScheme(),auth=u.getAuthority();
        if(!"content".equals(scheme))return false;return auth==null||!auth.startsWith(getPackageName());}
    private String snoozeLabel(String id){long until=chatSettings.snoozedUntil(id);if(chatSettings.untilQuiet(id))return "it's quiet";
        boolean today=android.text.format.DateUtils.isToday(until),far=until-System.currentTimeMillis()>6*86_400_000L;
        return (today?"":new SimpleDateFormat(far?"EEE, MMM d, ":"EEE ",Locale.getDefault()).format(new Date(until)))+timeOnly(until);}
    /** Pause this chat's notifications for a while: briefly (@-mentions still come through), or privately for longer (nothing does). */
    private void snoozeMenu(String id){List<String> labels=new ArrayList<>();List<Runnable> actions=new ArrayList<>();long now=System.currentTimeMillis();
        java.util.Calendar morning=java.util.Calendar.getInstance();morning.add(java.util.Calendar.DAY_OF_YEAR,1);morning.set(java.util.Calendar.HOUR_OF_DAY,8);morning.set(java.util.Calendar.MINUTE,0);morning.set(java.util.Calendar.SECOND,0);
        // Until it's quiet: off while the chat keeps going, back on by itself after half an hour without new messages.
        labels.add("Until it's quiet (30 minutes without messages)");actions.add(()->{chatSettings.snoozeUntilQuiet(id);PairedService.clearNotification(this,id);
            toast("Quiet until this chat has no new messages for 30 minutes. @-mentions still notify you.");refreshAfterSetting();});
        long[] times={now+3_600_000L,now+8*3_600_000L,morning.getTimeInMillis()};String[] names={"For 1 hour","For 8 hours","Until tomorrow, "+timeOnly(morning.getTimeInMillis())};
        for(int i=0;i<times.length;i++){long until=times[i];labels.add(names[i]);actions.add(()->{chatSettings.setSnooze(id,until);PairedService.clearNotification(this,id);toast("Snoozed until "+snoozeLabel(id)+". @-mentions still notify you.");refreshAfterSetting();});}
        // Longer, and private: nothing from the chat pops up (not even @-mentions), on the lock screen or in the car.
        long monday=ChatSettings.mondayMorning(now,java.util.TimeZone.getDefault());
        labels.add("Until "+new SimpleDateFormat("EEEE",Locale.getDefault()).format(new Date(monday))+", "+timeOnly(monday)+" · private");actions.add(()->snoozePrivately(id,monday));
        labels.add("For a week · private");actions.add(()->snoozePrivately(id,now+7*86_400_000L));
        labels.add("Until a date and time… · private");actions.add(()->pickDateTime(until->snoozePrivately(id,until)));
        if(chatSettings.snoozed(id)){labels.add("Turn off snooze");actions.add(()->{chatSettings.setSnooze(id,0);toast("Notifications on for this chat");refreshAfterSetting();});}
        menuSheet("Snooze notifications",labels,actions);}
    /** Snoozed with nothing coming through until then: no notifications from this chat at all, so nothing in Android Auto either. */
    private void snoozePrivately(String id,long until){chatSettings.setSnooze(id,until,true);PairedService.clearNotification(this,id);
        toast("Snoozed until "+snoozeLabel(id)+". Nothing from this chat will pop up until then, on your phone or in Android Auto, not even @-mentions.");refreshAfterSetting();}
    private void refreshAfterSetting(){if(screen.equals("details"))details();else if(screen.equals("inbox"))renderInbox();}
    /** Settings: which names count as an @mention of you (alerts even in muted or snoozed chats). */
    void editMentionNames(){EditText e=input("Your first name, or names separated by commas");e.setText(getSharedPreferences("paired",MODE_PRIVATE).getString("mention_name",""));
        new AlertDialog.Builder(this).setTitle("Mention alerts").setMessage("When someone writes @ and one of these names in a group, you're notified even if the chat is muted or snoozed.").setView(e)
            .setPositiveButton("Save",(d,w)->{getSharedPreferences("paired",MODE_PRIVATE).edit().putString("mention_name",e.getText().toString().trim()).apply();settings();}).setNegativeButton("Cancel",null).show();}
    // ---- Voice message transcripts ----
    private final Set<String> transcribing=new HashSet<>();private JSONObject pendingTranscription;
    /** "Transcribing… 40%" labels on screen, updated without redrawing the chat. */
    private final Map<String,TextView> transcribingLabels=new HashMap<>();private final Map<String,String> transcribeProgress=new HashMap<>();
    /** Under a voice message: a Transcribe link, "Transcribing…", or the saved transcript. */
    /** Under a voice message: a Transcribe link, "Transcribing…", or the transcript (which folds to one line, and opens again, as you choose). */
    private View transcriptView(JSONObject m,JSONObject media,boolean outgoing,ChatTheme theme){String id=PairedProtocol.string(media,"mediaID"),saved=Transcriber.saved(this,id);
        LinearLayout line=row();line.setGravity(outgoing?Gravity.END:Gravity.START);line.setPadding(dp(14),dp(5),dp(14),0);TextView t;
        if(saved!=null){LinearLayout box=vertical();box.setGravity(outgoing?Gravity.END:Gravity.START);foldableTranscript(box,m,id,saved,"Transcript",outgoing,theme);line.addView(box);return line;}
        else if(transcribing.contains(id)){t=text("Transcribing…"+transcribeProgress.getOrDefault(id,""),13,muted,false);transcribingLabels.put(id,t);}
        else if(id.isEmpty())return line;
        else if(Transcriber.partial(this,id)!=null){
            // Stopped partway: what it got, where it got to, and a way to carry on from there.
            Transcriber.Partial part=Transcriber.partial(this,id);LinearLayout box=vertical();box.setGravity(outgoing?Gravity.END:Gravity.START);
            if(!part.text.isEmpty())foldableTranscript(box,m,id,part.text,"Transcript so far",outgoing,theme);
            TextView more=text("Stopped at "+Transcriber.clock(part.untilMs)+(part.totalMs>0?" of "+Transcriber.clock(part.totalMs):"")+" · Finish transcribing",13,theme.accent(dark),true);more.setPadding(0,dp(4),0,dp(2));
            more.setContentDescription("Transcription stopped at "+Transcriber.clock(part.untilMs)+". Finish transcribing from there.");more.setOnClickListener(v->transcribe(media));box.addView(more);
            line.addView(box);return line;}
        else {t=text("Transcribe",14,theme.accent(dark),true);t.setPadding(0,dp(2),0,dp(2));t.setContentDescription("Transcribe this voice message");t.setOnClickListener(v->transcribe(media));}
        line.addView(t);return line;}
    /**
     * A transcript and its Hide / Show link. Folded, it's one line ("Transcript: the first words…");
     * tapping that, or Show, opens it, and tapping the open text, or Hide, folds it again. It changes
     * in place (the chat isn't redrawn), and each transcript keeps how you left it.
     */
    private void foldableTranscript(LinearLayout box,JSONObject m,String id,String words,String label,boolean outgoing,ChatTheme theme){
        int wide=Math.round(getResources().getDisplayMetrics().widthPixels*0.72f);
        TextView t=text("",14,ink,false);t.setTypeface(Typeface.create(Typeface.DEFAULT,Typeface.ITALIC));
        t.setGravity(outgoing?Gravity.END:Gravity.START);t.setOnLongClickListener(v->{messageSheet(m);return true;});
        TextView toggle=text("",13,theme.accent(dark),true);
        // Folded: one line, with Show at its end. Open: the whole text, with Hide under it.
        LinearLayout holder=new LinearLayout(this);holder.setGravity((outgoing?Gravity.END:Gravity.START)|Gravity.CENTER_VERTICAL);holder.addView(t);holder.addView(toggle);
        Runnable[] show=new Runnable[1];
        show[0]=()->{boolean folded=Transcriber.folded(this,id);
            if(folded){holder.setOrientation(LinearLayout.HORIZONTAL);t.setText(label+": "+words);t.setMaxLines(1);t.setEllipsize(android.text.TextUtils.TruncateAt.END);t.setTextColor(muted);t.setMaxWidth(wide-dp(56));
                toggle.setText("· Show");toggle.setPadding(dp(6),dp(2),0,dp(2));
                t.setContentDescription(label+", folded: "+words+". Tap to show it all.");toggle.setContentDescription("Show the transcript");}
            else{holder.setOrientation(LinearLayout.VERTICAL);t.setText(words);t.setMaxLines(Integer.MAX_VALUE);t.setEllipsize(null);t.setTextColor(ink);t.setMaxWidth(wide);
                toggle.setText("Hide");toggle.setPadding(0,dp(3),0,dp(1));
                t.setContentDescription(label+": "+words+". Tap to fold it.");toggle.setContentDescription("Hide the transcript");}};
        View.OnClickListener flip=v->{Transcriber.fold(this,id,!Transcriber.folded(this,id));show[0].run();};
        t.setOnClickListener(flip);toggle.setOnClickListener(flip);show[0].run();
        box.addView(holder);}
    private void transcribe(JSONObject media){
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){pendingTranscription=media;
            toast("Android's speech recognizer needs microphone access, even to read a message. Nothing is recorded.");requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},78);return;}
        String id=PairedProtocol.string(media,"mediaID");if(id.isEmpty()||transcribing.contains(id))return;
        // Names from this chat help the recognizer spell them (and hear them at all).
        List<String> names=new ArrayList<>();JSONObject c=store.chat(chatId);
        if(c!=null)for(JSONObject p:PairedProtocol.members(c)){String n=PairedProtocol.name(p);if(!n.isEmpty()&&!n.startsWith("+")){names.add(n);String first=n.split("\\s+")[0];if(!names.contains(first))names.add(first);}
            String nick=Nicknames.get(PairedProtocol.number(p));if(!nick.isEmpty()&&!names.contains(nick))names.add(nick);}
        withFile(media,"Downloading…",file->{transcribing.add(id);renderMessages(false);
            Transcriber.transcribe(this,file,id,names,resumed,(done,total)->{String at=total>1?" "+Math.round(100f*done/total)+"%":"";transcribeProgress.put(id,at);
                TextView l=transcribingLabels.get(id);if(l!=null&&l.isAttachedToWindow())l.setText("Transcribing…"+at);},
                (text,err)->{transcribing.remove(id);transcribeProgress.remove(id);transcribingLabels.remove(id);renderMessages(false);if(!err.isEmpty())error(err);});});}

    // ---- 0.6: reliability, outbox, contacts, management, search, voice, sharing, links ----
    private Outbox outbox;
    private JSONObject contacts;private boolean contactsFailed;private List<PhoneContacts.Entry> phoneContacts;private boolean groupMode;private String addingTo="";private String contactQuery="";
    /** The new group's screens: the search box, the picked people as chips, the Next button, the name typed so far and their colors. */
    private EditText contactSearch,groupNameInput;private LinearLayout pickedChips;private TextView groupNext;private String groupName="";private final Map<String,String> pickedHex=new HashMap<>();private final Map<String,String> picked=new LinkedHashMap<>();
    private final List<Outgoing> incoming=new ArrayList<>();private String incomingText;
    private MediaRecorder recorder;private File recording;private long recordStart;private LinearLayout recordBar,composeRow;private ImageView sendButton;private TextView recordClock;private Waveform recordWave;private View recordDot;
    private final Runnable recordTick=this::updateRecordClock;


    boolean batteryRestricted(){return !getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName());}
    /** Android's own prompt to stop putting this app to sleep, so messages arrive on time. */
    void allowBackground(){
        try{startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,Uri.parse("package:"+getPackageName())));}
        catch(Exception e){try{startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));}catch(Exception ignored){toast("Open Settings → Apps → Message Center → Battery.");}}}
    void openAppSettings(){startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())));}
    private View batteryCard;
    /** Shown until you allow it or tap Not now; ColorOS can keep reporting "restricted" even after you allow it. */
    private boolean showBatteryCard(){android.content.SharedPreferences sp=getSharedPreferences("paired",MODE_PRIVATE);
        return batteryRestricted()&&!sp.getBoolean("battery_hint_dismissed",false)&&!sp.getBoolean("battery_hint_done",false);}
    private View batteryBanner(){LinearLayout card=vertical();card.setPadding(dp(18),dp(14),dp(18),dp(10));card.setBackground(shape(surface,20));
        card.addView(text("Keep messages arriving on time",16,ink,true));gap(card,4);
        card.addView(text("Android can pause Message Center in the background, which delays or drops notifications. Allow it to run in the background.",14,muted,false));
        LinearLayout actions=row();actions.setGravity(Gravity.END);TextView later=text("Not now",15,muted,true);later.setPadding(dp(12),dp(10),dp(12),dp(6));
        later.setOnClickListener(v->{getSharedPreferences("paired",MODE_PRIVATE).edit().putBoolean("battery_hint_dismissed",true).apply();inbox();});
        TextView allow=text("Allow",15,fab==0?ink:onFab,true);allow.setPadding(dp(18),dp(8),dp(18),dp(8));allow.setBackground(shape(fab,16));allow.setOnClickListener(v->{getSharedPreferences("paired",MODE_PRIVATE).edit().putBoolean("battery_hint_done",true).apply();allowBackground();});
        actions.addView(later);actions.addView(allow);gap(card,8);card.addView(actions,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(dp(12),dp(4),dp(12),dp(8));card.setLayoutParams(lp);return card;}

    /** Saved messages for this chat, shown at the end with their state; tap to retry or delete. */
    private void renderOutbox(ChatTheme theme,List<JSONObject> queued){
        for(JSONObject o:queued){String state=o.optString("state");gap(items,8);
            // Translated before it went: shown as it's going, with what you wrote a tap away (as once it's sent).
            String qid="o:"+o.optString("id");SentOriginals.Original wrote=SentOriginals.find(this,chatId,o.optString("text"));boolean wroteShown=wrote!=null&&showingWritten.contains(qid);
            LinearLayout line=row();line.setGravity(Gravity.END);TextView b=text(wroteShown?wrote.text:o.optString("text"),17,theme.onBubble(dark),false);b.setPadding(dp(16),dp(11),dp(16),dp(11));
            b.setMaxWidth(Math.round(getResources().getDisplayMetrics().widthPixels*0.72f));b.setBackground(shape(theme.bubble(dark),22));b.setAlpha(0.7f);line.addView(b);items.addView(line);
            // The same text size as sent messages (your text size and this chat's pinch zoom), so it doesn't jump when it goes.
            b.setTextSize(17*textScale*chatZoom);b.setLineSpacing(0,1.1f);zoomTexts.add(b);
            if(wrote!=null){String in=Translation.label(wrote.to);TextView toggle=text(wroteShown?"What you wrote · Show what was sent":"Sent in "+in+" · Show what you wrote",12,theme.accent(dark),false);
                toggle.setPadding(dp(14),dp(6),dp(14),dp(6));toggle.setMinHeight(dp(36));toggle.setGravity(Gravity.END);pressable(toggle);
                toggle.setContentDescription(wroteShown?"Showing what you wrote. Show what was sent in "+in:"Sent in "+in+". Show what you wrote");
                toggle.setOnClickListener(v->{if(!showingWritten.remove(qid))showingWritten.add(qid);renderMessages(false);});items.addView(toggle,new LinearLayout.LayoutParams(-1,-2));}
            String oid=o.optString("id");motion(line,"o:"+oid,LIFT,motionOutbox.add(oid)&&motionReady);
            // What it's waiting for, in plain words: the signal (it couldn't reach Google), the reconnect, or Google confirming delivery.
            String label=Outbox.label(o,PairedService.ready(),PairedService.status(this),System.currentTimeMillis());boolean act=state.equals(Outbox.FAILED)||state.equals(Outbox.NOT_TRANSLATED)||label.startsWith("Not confirmed");
            TextView s=text(label,12,act?danger:muted,state.equals(Outbox.FAILED));s.setGravity(Gravity.END);s.setPadding(0,dp(4),dp(6),0);items.addView(s,new LinearLayout.LayoutParams(-1,-2));
            View.OnClickListener open=v->outboxOptions(o);b.setOnClickListener(open);s.setOnClickListener(open);}}
    private void outboxOptions(JSONObject o){String id=o.optString("id"),state=o.optString("state");if(state.equals(Outbox.SENDING)||state.equals(Outbox.SENT))return;
        if(state.equals(Outbox.HOLD)){undoSend(id);return;}
        if(state.equals(Outbox.TRANSLATING)){undoTranslating(o);toast("Message not sent");return;}
        if(state.equals(Outbox.NOT_TRANSLATED)){notTranslatedOptions(o);return;}
        String msg=state.equals(Outbox.UNSURE)?"Google has this message but hasn't confirmed it was delivered. That usually happens by itself once the signal's back. Send it again only if you're sure it didn't go, or they may get it twice."
            :state.equals(Outbox.WAITING)&&o.optInt("tries")>0?"It couldn't reach Google (weak or no signal), so it hasn't gone anywhere. It sends by itself when the connection's back."
            :state.equals(Outbox.WAITING)?"It sends by itself as soon as Message Center is connected.":o.optString("error");
        new AlertDialog.Builder(this).setMessage(msg.isEmpty()?"This message hasn't been sent yet.":msg).setPositiveButton(state.equals(Outbox.WAITING)?"Send now":"Send again",(d,w)->PairedService.retryOutbox(this,id))
            .setNegativeButton("Delete",(d,w)->{outbox.remove(id);renderMessages(false);}).setNeutralButton("Cancel",null).show();}
    /** A message Google reports as failed: send its text again, then remove the failed copy. */
    /** Why Google Messages says a message didn't send, in a sentence. */
    private static String whyNotSent(JSONObject m){return switch(PairedProtocol.status(m)){
        case "OUTGOING_FAILED_TOO_LARGE"->"It was too large to send.";
        case "OUTGOING_FAILED_RECIPIENT_LOST_RCS"->"They can't get RCS messages right now.";
        case "OUTGOING_FAILED_EMERGENCY_NUMBER"->"Messages to emergency numbers can't be sent from here.";
        case "OUTGOING_CANCELED"->"It was canceled.";
        default->"Google Messages on your phone couldn't send it.";};}
    private void retryFailed(JSONObject m){PendingMedia attached=echoFor(m.optString("messageID"));if(attached!=null){pendingOptions(attached);return;}
        String text=PairedProtocol.text(m);List<JSONObject> media=PairedProtocol.media(m);
        if(!media.isEmpty()){retryFailedMedia(m,media,text);return;}
        boolean waiting=new AutoResend(this).pending(m.optString("messageID"));
        new AlertDialog.Builder(this).setMessage(waiting?"Your phone couldn't send this (usually no cell signal). It goes again by itself once when the signal's back, or you can send it now.":"Send this message again?").setPositiveButton("Send again",(d,w)->{
            // Handled by you now: it won't also go again by itself.
            new AutoResend(this).cancel(m.optString("messageID"));
            PairedService.sendOrQueue(this,chatId,text,"",(v,e)->{if(!e.isEmpty()){error(e);return;}
                String mid=m.optString("messageID");if(!mid.isEmpty()&&!"queued".equals(v))PairedService.execute(c->{c.deleteMessage(mid);return "";},(x,err)->{if(err.isEmpty())store.deleteMessage(mid);loadMessages(false);});
                else loadMessages(false);});}).setNegativeButton("Cancel",null).show();}

    /**
     * Sends a failed photo (or file) again: it's fetched back, made to fit a picture message if it
     * was too large (or the chat is SMS/MMS), sent like a new one, and the failed copy removed.
     */
    private void retryFailedMedia(JSONObject m,List<JSONObject> media,String caption){boolean tooBig=PairedProtocol.status(m).equals("OUTGOING_FAILED_TOO_LARGE");String id=chatId;
        new AlertDialog.Builder(this).setTitle("Not sent").setMessage(whyNotSent(m)+(tooBig?" It will be sent again smaller.":""))
            .setPositiveButton("Send again",(d,w)->{JSONObject c=store.chat(id);if(c==null)return;Outgoing[] parts=new Outgoing[media.size()];int[] left={media.size()};
                for(int i=0;i<media.size();i++){JSONObject part=media.get(i);int at=i;
                    withFile(part,"Getting it ready…",file->{try{File dir=new File(getCacheDir(),"outgoing");if(!dir.isDirectory())dir.mkdirs();
                            String name=PairedProtocol.string(part,"mediaName");if(name.isEmpty())name="attachment";File copy=new File(dir,java.util.UUID.randomUUID()+"-"+name.replaceAll("[^A-Za-z0-9._-]","_"));
                            java.nio.file.Files.copy(file.toPath(),copy.toPath());String mime=PairedProtocol.string(part,"mimeType");
                            Outgoing o=new Outgoing(copy,name,mime.isEmpty()?"application/octet-stream":mime);o.small=tooBig;parts[at]=o;}catch(Exception e){error("That attachment couldn't be read to send again.");}
                        if(--left[0]==0){List<Outgoing> batch=new ArrayList<>();for(Outgoing o:parts)if(o!=null)batch.add(o);
                            // In their original order; the failed copy is removed once the new one is accepted.
                            if(!batch.isEmpty())queueAttachments(c,batch,caption,"",m.optString("messageID"),false);}});}})
            .setNegativeButton("Cancel",null).show();}

    /** What this chat's notifications show, apart from the setting for all chats: e.g. just "New message" for one chat. */
    private void chatNotificationContent(String id){String all=NotificationPrivacy.label(NotificationPrivacy.mode(this)).toLowerCase(Locale.ROOT);
        List<String> labels=java.util.Arrays.asList("Same as all chats ("+all+")","Name and message","Name only","Nothing (just “New message”)");String[] values={"",NotificationPrivacy.ALL,NotificationPrivacy.NAME,NotificationPrivacy.NONE};
        List<Runnable> actions=new ArrayList<>();
        for(String v:values)actions.add(()->{NotificationPrivacy.setOwn(this,id,v);PairedService.refreshChatNotifications(this);
            if(v.equals(NotificationPrivacy.NONE))toast("Notifications from this chat will just say “New message”.");if(screen.equals("details"))details();});
        menuSheet("This chat's notifications show",labels,actions);}

    // Contacts and new conversations
    /** Picking someone works offline too (a chat you have opens at once; a new one waits for the connection). */
    private void newMessage(){startNewChat();}
    /** The new-conversation screen, and everyone to pick from loading into it: your contacts, Google's list and your chats. */
    private void startNewChat(){addingTo="";picked.clear();groupMode=false;contactQuery="";people=null;frequentPeople=null;newChat();
        peopleChanged();loadPhoneContacts();if(contacts==null){loadContacts();if(!PairedService.ready())loadContactsWhenConnected(0);}}
    /** Not connected yet: the phone's contacts show now, and Google Messages' list is asked for again once the connection's up. */
    private void loadContactsWhenConnected(int tries){if(isFinishing()||isDestroyed()||contacts!=null||!screen.equals("newchat"))return;
        if(PairedService.ready()){loadContacts();return;}if(tries<30)ui.postDelayed(()->loadContactsWhenConnected(tries+1),1000);}
    /** Google Messages' contacts: its "frequent" list, and the first few hundred of the rest. */
    private void loadContacts(){contactsFailed=false;PairedService.execute(c->c.contacts(),(raw,e)->{if(!e.isEmpty()){contactsFailed=true;if(screen.equals("newchat"))renderContacts();return;}
        try{contacts=new JSONObject(raw);}catch(Exception ex){contactsFailed=true;}peopleChanged();});}
    /** This phone's contacts (everyone, unlike Google's list), read in the background each time you start a conversation. */
    private void loadPhoneContacts(){if(!PhoneContacts.allowed(this))return;decoder.execute(()->{List<PhoneContacts.Entry> all=PhoneContacts.all(this);
        ui.post(()->{phoneContacts=all;peopleChanged();});});}
    /**
     * Everyone to search (and Google's frequent people), worked out in the background whenever
     * contacts arrive, so typing a name never waits for it. Null until the first is ready.
     */
    private List<Person> people,frequentPeople;private int peopleBuild,peopleReady;
    private void peopleChanged(){int build=++peopleBuild;List<PhoneContacts.Entry> phone=phoneContacts;JSONObject google=contacts;
        decoder.execute(()->{List<Person> all,top;try{List<JSONObject> chats=new ArrayList<>();for(int folder:new int[]{1,2})chats.addAll(store.chats("",folder));
                Map<String,String> known=knownNames(phone,google,chats);all=everyone(phone,google,chats,known);top=frequent(google,known);}
            catch(Exception e){Diagnostics.note("Couldn't list contacts to search");all=new ArrayList<>();top=new ArrayList<>();}
            List<Person> a=all,t=top;ui.post(()->{if(build!=peopleBuild)return;people=a;frequentPeople=t;peopleReady=build;if(screen.equals("newchat"))renderContacts();});});}
    private void newChat(){remember();base("newchat");JSONObject adding=addingTo.isEmpty()?null:store.chat(addingTo);if(adding==null)addingTo="";
        if(adding!=null){String id=addingTo;header("Add to "+PairedProtocol.title(adding),()->{addingTo="";thread(id);details();});}
        else header(groupMode?"New group":"New conversation",()->{if(groupMode){groupMode=false;picked.clear();pickedHex.clear();groupName="";newChat();}else inbox();});
        EditText search=input(groupMode||adding!=null?"Add people by name or number":"Type a name or phone number");search.setSingleLine(true);search.setText(contactQuery);contactSearch=search;
        LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(-1,-2);sp.setMargins(dp(16),0,dp(16),dp(8));root.addView(search,sp);
        // Who's in the group so far, as chips you can tap to take back out.
        pickedChips=null;groupNext=null;
        if(groupMode){android.widget.HorizontalScrollView hs=new android.widget.HorizontalScrollView(this);hs.setHorizontalScrollBarEnabled(false);hs.setClipToPadding(false);
            pickedChips=row();pickedChips.setPadding(dp(16),0,dp(16),dp(6));hs.addView(pickedChips);root.addView(hs,new LinearLayout.LayoutParams(-1,-2));renderPicked();}
        // A recycling list: only the rows on screen are drawn, so a letter never waits behind hundreds of them.
        contactList=new android.widget.ListView(this);contactList.setDivider(null);contactList.setSelector(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        contactList.setCacheColorHint(Color.TRANSPARENT);contactList.setPadding(dp(8),0,dp(8),dp(96));contactList.setClipToPadding(false);
        contactEntries.clear();contactsShownFor=null;contactList.setAdapter(contactAdapter);root.addView(contactList,new LinearLayout.LayoutParams(-1,0,1));
        if(groupMode){groupNext=text("",16,onFab,true);groupNext.setGravity(Gravity.CENTER);groupNext.setPadding(0,dp(14),0,dp(14));pressDim(groupNext);
            groupNext.setOnClickListener(v->{if(picked.size()>=2)nameGroup();});
            LinearLayout.LayoutParams np=new LinearLayout.LayoutParams(-1,-2);np.setMargins(dp(16),dp(4),dp(16),dp(12));root.addView(groupNext,np);updateGroupNext();}
        search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int st,int c,int a){}public void onTextChanged(CharSequence s,int st,int b,int c){contactQuery=s.toString();ui.removeCallbacks(contactsTyped);ui.post(contactsTyped);}public void afterTextChanged(Editable e){}});
        renderContacts();search.requestFocus();}
    /** Keystrokes that come together (typing fast) redraw the list once. */
    private final Runnable contactsTyped=this::renderContacts;
    /** Someone you can start a conversation with: from your phone's contacts, Google's list, or a chat you're in. Search keys are worked out once. */
    private static final class Person{final String name,number,formatted,hex,folded,digits,nick;final boolean unnamed;
        Person(String name,String number,String formatted,String hex){this.name=name;this.number=number;this.formatted=formatted;this.hex=hex;folded=ContactSearch.fold(name);digits=ChatText.digits(number);
            nick=ContactSearch.fold(Nicknames.get(number));unnamed=ContactSearch.numberLike(name);}}
    static final int CONTACTS_PERMISSION=81,CALL_LOG_PERMISSION=97;
    // ---- Calls in chats: a quiet line for each call with the person, from the phone's call log (never sent anywhere) ----
    /** Calls with the person in the open chat (callsChat), newest last. */
    private List<JSONObject> chatCalls=new ArrayList<>();private String callsChat="",callsSeen="";private android.database.ContentObserver callWatch;
    boolean callsOn(){return getSharedPreferences("paired",MODE_PRIVATE).getBoolean("show_calls",true)&&checkSelfPermission(Manifest.permission.READ_CALL_LOG)==PackageManager.PERMISSION_GRANTED;}
    /** Reads this chat's calls from the call log in the background, then redraws the chat if they changed. One-on-one chats only. */
    private void loadCalls(String chat){if(!chat.equals(callsChat)){chatCalls=new ArrayList<>();callsChat=chat;callsSeen="";}
        JSONObject c=store.chat(chat);String number=c==null||PairedProtocol.other(c)==null?"":PairedProtocol.number(PairedProtocol.other(c));if(!callsOn()||number.isEmpty())return;
        decoder.execute(()->{List<JSONObject> found=new ArrayList<>();StringBuilder key=new StringBuilder();
            try(android.database.Cursor q=getContentResolver().query(android.provider.CallLog.Calls.CONTENT_URI,new String[]{android.provider.CallLog.Calls._ID,android.provider.CallLog.Calls.NUMBER,android.provider.CallLog.Calls.DATE,
                    android.provider.CallLog.Calls.DURATION,android.provider.CallLog.Calls.TYPE,android.provider.CallLog.Calls.FEATURES},null,null,android.provider.CallLog.Calls.DATE+" DESC")){
                int read=0;while(q!=null&&q.moveToNext()&&read++<3000&&found.size()<300){String n=q.getString(1);if(!CallLines.sameNumber(n,number))continue;
                    found.add(0,CallLines.item(q.getLong(0),q.getLong(2),q.getInt(4),q.getLong(3),(q.getInt(5)&android.provider.CallLog.Calls.FEATURES_VIDEO)!=0,n));key.append(q.getLong(0)).append(':').append(q.getLong(3)).append(',');}}
            catch(Exception e){Diagnostics.note("Couldn't read the call log");}
            String k=key.toString();runOnUiThread(()->{if(!chat.equals(callsChat)||k.equals(callsSeen))return;chatCalls=found;callsSeen=k;if(screen.equals("chat")&&chat.equals(chatId))renderMessages(false);});});}
    /** Messages with calls slotted in where they happened (calls before the oldest message drawn are left out). */
    static List<JSONObject> withCalls(List<JSONObject> messages,List<JSONObject> calls,long from){List<JSONObject> out=new ArrayList<>(messages.size()+calls.size());int j=0;
        List<JSONObject> shown=new ArrayList<>();for(JSONObject call:calls)if(PairedProtocol.time(call)>=from)shown.add(call);
        for(JSONObject m:messages){long t=PairedProtocol.time(m);while(j<shown.size()&&PairedProtocol.time(shown.get(j))<=t)out.add(shown.get(j++));out.add(m);}
        while(j<shown.size())out.add(shown.get(j++));return out;}
    /** "Outgoing call · 4 min 12 sec · 3:42 PM", centered like a note; missed calls in red. Tap to call back. */
    private View callLine(JSONObject call){int type=call.optInt("callType");boolean missed=CallLines.missed(type);int tone=missed?danger:muted;String when=timeOfDay(PairedProtocol.time(call));
        LinearLayout r=row();r.setGravity(Gravity.CENTER);r.setPadding(dp(16),dp(5),dp(16),dp(5));
        ImageView ic=new ImageView(this);ic.setImageResource(call.optBoolean("video")?R.drawable.ic_videocam:R.drawable.ic_call);ic.setImageTintList(ColorStateList.valueOf(tone));r.addView(ic,new LinearLayout.LayoutParams(dp(15),dp(15)));
        TextView t=text(CallLines.label(call)+" · "+when,12,tone,false);t.setPadding(dp(6),0,0,0);r.addView(t);
        String number=call.optString("number");r.setContentDescription(CallLines.label(call)+", "+when+". Tap to call back.");pressable(r);
        r.setOnClickListener(v->callNumber(number));return r;}
    /** While a chat's open, a call ending (it lands in the call log) shows up in it straight away. */
    private void watchCalls(boolean on){android.content.ContentResolver r=getContentResolver();if(callWatch!=null){try{r.unregisterContentObserver(callWatch);}catch(Exception ignored){}callWatch=null;}
        if(!on||!callsOn())return;callWatch=new android.database.ContentObserver(ui){@Override public void onChange(boolean self){if(screen.equals("chat")&&!chatId.isEmpty())loadCalls(chatId);}};
        try{r.registerContentObserver(android.provider.CallLog.Calls.CONTENT_URI,true,callWatch);}catch(Exception e){callWatch=null;}}
    /**
     * The new-conversation list: its fixed rows (Create group, Use a number, labels, notes) as views,
     * and people, whose rows are made only as they scroll into view and reused after.
     */
    private android.widget.ListView contactList;private final List<Object> contactEntries=new ArrayList<>();
    /** What the list was last drawn for: a new search starts back at the top. */
    private String contactsShownFor;
    private final android.widget.BaseAdapter contactAdapter=new android.widget.BaseAdapter(){
        public int getCount(){return contactEntries.size();}public Object getItem(int i){return contactEntries.get(i);}public long getItemId(int i){return i;}
        @Override public int getViewTypeCount(){return 1;}
        // Fixed rows are never handed to another position.
        @Override public int getItemViewType(int i){return contactEntries.get(i) instanceof View?android.widget.AdapterView.ITEM_VIEW_TYPE_IGNORE:0;}
        public View getView(int i,View reuse,android.view.ViewGroup parent){Object e=contactEntries.get(i);if(e instanceof View)return (View)e;
            ContactHolder h=reuse!=null&&reuse.getTag() instanceof ContactHolder?(ContactHolder)reuse.getTag():new ContactHolder();h.bind((Person)e);return h.view;}};
    /** One person's row, made once and shown for whoever scrolls into its place. */
    private final class ContactHolder{final LinearLayout view;final FrameLayout face;final ImageView outline;final TextView letter,name,detail,check;Person person;
        ContactHolder(){view=row();view.setPadding(dp(8),dp(8),dp(8),dp(8));pressable(view);
            face=new FrameLayout(PairedActivity.this);
            // Known only by their number: a person outline, not the number's first digit.
            outline=new ImageView(PairedActivity.this);outline.setImageResource(R.drawable.ic_person);outline.setImageTintList(ColorStateList.valueOf(Color.WHITE));int pad=Math.round(dp(44)*0.22f);outline.setPadding(pad,pad,pad,pad);
            face.addView(outline,new FrameLayout.LayoutParams(-1,-1));
            letter=text("",Math.round(44*0.42f),Color.WHITE,false);letter.setGravity(Gravity.CENTER);face.addView(letter,new FrameLayout.LayoutParams(-1,-1));
            view.addView(face,new LinearLayout.LayoutParams(dp(44),dp(44)));
            LinearLayout texts=vertical();texts.setPadding(dp(16),0,dp(8),0);name=text("",17,ink,false);detail=text("",14,muted,false);texts.addView(name);texts.addView(detail);
            view.addView(texts,new LinearLayout.LayoutParams(0,-2,1));
            if(groupMode){check=text("",18,onFab,true);check.setGravity(Gravity.CENTER);view.addView(check,new LinearLayout.LayoutParams(dp(26),dp(26)));}else check=null;
            view.setTag(this);view.setOnClickListener(v->tapped());}
        String label(){return person.name.startsWith("Use ")?person.number:person.name;}
        void bind(Person p){person=p;face.setBackground(oval(PairedProtocol.color(p.hex,Avatars.fallbackColor(p.name))));
            outline.setVisibility(p.unnamed?View.VISIBLE:View.GONE);letter.setVisibility(p.unnamed?View.GONE:View.VISIBLE);if(!p.unnamed)letter.setText(PairedProtocol.initial(p.name));
            name.setText(p.name);boolean more=!p.formatted.isEmpty()&&!p.formatted.equals(p.name);detail.setText(more?p.formatted:"");detail.setVisibility(more?View.VISIBLE:View.GONE);
            if(check!=null){boolean on=picked.containsKey(p.number);tick(check,on);view.setContentDescription(label()+(on?", in the group":""));}}
        void tapped(){Person p=person;if(p==null)return;if(check==null){if(!addingTo.isEmpty())confirmAddMember(p.number,label());else startChat(p.number);return;}
            String label=label();boolean on=!picked.containsKey(p.number);if(on){picked.put(p.number,label);pickedHex.put(p.number,p.hex);}else{picked.remove(p.number);pickedHex.remove(p.number);}
            view.setContentDescription(label+(on?", in the group":""));
            // Picked from a search: the search empties for the next person. Picked from the list: it stays where it was.
            if(!contactQuery.trim().isEmpty()&&contactSearch!=null)contactSearch.setText("");else tick(check,on);
            renderPicked();updateGroupNext();}}
    private void renderContacts(){if(contactList==null||!screen.equals("newchat"))return;List<Object> list=new ArrayList<>();String q=contactQuery.trim(),number=ChatText.normalizeNumber(q);
        if(!groupMode&&addingTo.isEmpty()&&q.isEmpty()){LinearLayout g=row();g.setPadding(dp(8),dp(10),dp(8),dp(10));pressable(g);FrameLayout face=new FrameLayout(this);face.setBackground(oval(fab));
            ImageView icon=new ImageView(this);icon.setImageResource(R.drawable.ic_people);icon.setImageTintList(ColorStateList.valueOf(onFab));icon.setPadding(dp(10),dp(10),dp(10),dp(10));
            face.addView(icon,new FrameLayout.LayoutParams(-1,-1));g.addView(face,new LinearLayout.LayoutParams(dp(44),dp(44)));
            LinearLayout texts=vertical();texts.setPadding(dp(16),0,dp(8),0);texts.addView(text("Create group",17,ink,false));texts.addView(text("Two or more people",14,muted,false));g.addView(texts);
            g.setOnClickListener(v->{groupMode=true;picked.clear();pickedHex.clear();groupName="";contactQuery="";newChat();});list.add(g);}
        // Picked people stay in their places in the list, ticked (and up top as chips).
        Set<String> shown=new HashSet<>();
        if(!number.isEmpty()&&!picked.containsKey(number)){list.add(contactRow("Use "+number,number,"",""));shown.add(number);}
        // Without the contacts permission, only Google's partial list can be searched; one row to fix that.
        if(!PhoneContacts.allowed(this))list.add(allowContactsRow());
        String ql=ContactSearch.fold(q),qd=ChatText.digits(q);
        List<Person> rows=new ArrayList<>();int frequent=0;
        if(q.isEmpty()&&frequentPeople!=null)for(Person p:frequentPeople)if(shown.add(p.number))rows.add(p);
        frequent=rows.size();
        // Best matches first (by how well they match); ties keep the list's own (alphabetical) order. Everyone who matches is listed.
        List<List<Person>> byScore=new ArrayList<>();for(int i=0;i<4;i++)byScore.add(new ArrayList<>());
        if(people!=null)for(Person p:people){if(shown.contains(p.number))continue;int sc=ContactSearch.score(p.folded,p.nick,p.digits,ql,qd);if(sc<0)continue;byScore.get(Math.min(sc,3)).add(p);shown.add(p.number);}
        for(List<Person> group:byScore)rows.addAll(group);
        boolean loading=people==null||phoneContacts==null&&PhoneContacts.allowed(this)||contacts==null&&!contactsFailed;
        if(rows.isEmpty()){
            if(loading)list.add(sectionLabel("Loading contacts…"));
            else if(!q.isEmpty()&&number.isEmpty()){TextView none=text("No one called “"+q+"”. Type their number to message them.",15,muted,false);none.setPadding(dp(8),dp(16),dp(8),dp(8));list.add(none);}}
        if(contactsFailed&&phoneContacts==null){TextView note=text("Google Messages didn't send its contact list. You can still type a number.",13,muted,false);note.setPadding(dp(8),dp(12),dp(8),dp(4));list.add(note);}
        for(int i=0;i<rows.size();i++){if(i==0&&frequent>0)list.add(sectionLabel("Frequent"));if(i==frequent)list.add(sectionLabel(q.isEmpty()?"All contacts":"Contacts"));list.add(rows.get(i));}
        contactEntries.clear();contactEntries.addAll(list);contactAdapter.notifyDataSetChanged();
        if(!q.equals(contactsShownFor)){contactsShownFor=q;contactList.setSelection(0);}}
    /**
     * Everyone to search: this phone's contacts, then anyone else from Google's list or your chats,
     * one row per number. Google often sends a number with no name, so names are filled in from
     * your contacts, your nicknames, the chat's own name and the people in your chats; anyone still
     * known only by number goes after everyone with a name, instead of crowding the top.
     */
    private List<Person> everyone(List<PhoneContacts.Entry> phone,JSONObject google,List<JSONObject> chats,Map<String,String> known){List<Person> out=new ArrayList<>();Set<String> seen=new HashSet<>(),keys=new HashSet<>();
        if(phone!=null)for(PhoneContacts.Entry e:phone){String detail=e.label.isEmpty()?e.formatted:e.label+" · "+e.formatted;
            if(seen.add(e.name+"\n"+e.number)){out.add(named(new Person(e.name,e.number,detail,""),known));keys.add(ContactSearch.key(e.number));}}
        Set<String> phoneKeys=new HashSet<>(keys);List<Person> more=new ArrayList<>();
        if(google!=null){org.json.JSONArray all=google.optJSONArray("all");if(all!=null)more.addAll(googlePeople(all));}
        more.addAll(peopleFromChats(chats));
        for(Person p:more){String k=ContactSearch.key(p.number);if(k.isEmpty()||phoneKeys.contains(k)||!keys.add(k))continue;out.add(named(p,known));}
        java.text.Collator order=java.text.Collator.getInstance();order.setStrength(java.text.Collator.PRIMARY);
        out.sort((a,b)->{if(a.unnamed!=b.unnamed)return a.unnamed?1:-1;return a.unnamed?a.number.compareTo(b.number):order.compare(a.name,b.name);});
        return out;}
    /** Google's frequent people (up to 20), by their best names. */
    private static List<Person> frequent(JSONObject google,Map<String,String> known){List<Person> out=new ArrayList<>();Set<String> seen=new HashSet<>();
        org.json.JSONArray top=google==null?null:google.optJSONArray("top");if(top==null)return out;
        for(Person g:googlePeople(top)){if(out.size()>=20)break;if(seen.add(g.number))out.add(named(g,known));}
        return out;}
    /** Number key → a real name, strongest source first: your contacts, then a 1:1 chat's name, then names Google gives people in your chats or its list. */
    private static Map<String,String> knownNames(List<PhoneContacts.Entry> phone,JSONObject google,List<JSONObject> chats){Map<String,String> names=new HashMap<>();
        if(phone!=null)for(PhoneContacts.Entry e:phone)nameFor(names,e.number,e.name);
        for(JSONObject c:chats){JSONObject o=PairedProtocol.other(c);if(o!=null)nameFor(names,PairedProtocol.number(o),PairedProtocol.string(c,"name"));}
        for(JSONObject c:chats)for(JSONObject p:PairedProtocol.members(c)){String full=PairedProtocol.string(p,"fullName");nameFor(names,PairedProtocol.number(p),full.isEmpty()?PairedProtocol.string(p,"firstName"):full);}
        if(google!=null)for(String list:new String[]{"top","all"}){org.json.JSONArray a=google.optJSONArray(list);if(a!=null)for(int i=0;i<a.length();i++){JSONObject ct=a.optJSONObject(i);JSONObject num=ct==null?null:ct.optJSONObject("number");
            if(num!=null)nameFor(names,PairedProtocol.string(num,"number"),ct.optString("name"));}}
        return names;}
    private static void nameFor(Map<String,String> names,String number,String name){String k=ContactSearch.key(number);if(!k.isEmpty()&&!ContactSearch.numberLike(name))names.putIfAbsent(k,name.trim());}
    /** The person with their best name: your nickname for them, else a real name if theirs is only a number. */
    private static Person named(Person p,Map<String,String> known){String nick=Nicknames.get(p.number);if(!nick.isEmpty()&&!nick.equals(p.name))return new Person(nick,p.number,p.formatted,p.hex);
        if(!p.unnamed)return p;String name=known.get(ContactSearch.key(p.number));return name==null?p:new Person(name,p.number,p.formatted,p.hex);}
    private static List<Person> googlePeople(org.json.JSONArray list){List<Person> out=new ArrayList<>();
        for(int i=0;i<list.length();i++){JSONObject ct=list.optJSONObject(i);if(ct==null)continue;String name=ct.optString("name");JSONObject num=ct.optJSONObject("number");
            String raw=num==null?"":PairedProtocol.string(num,"number"),n=ChatText.normalizeNumber(raw);if(n.isEmpty()&&raw.startsWith("+"))n=raw;if(n.isEmpty())continue;
            String formatted=num==null?n:num.optString("formattedNumber",n);out.add(new Person(name.isEmpty()?formatted:name,n,formatted,ct.optString("avatarHexColor")));}
        return out;}
    /** People from your conversations (including archived ones), so anyone you've messaged can be found even if they aren't a contact. */
    private static List<Person> peopleFromChats(List<JSONObject> chats){List<Person> out=new ArrayList<>();Set<String> seen=new HashSet<>();
        for(JSONObject c:chats)for(JSONObject p:PairedProtocol.members(c)){String raw=PairedProtocol.number(p),n=ChatText.normalizeNumber(raw);
            if(n.isEmpty()&&raw.startsWith("+"))n=raw;if(n.isEmpty()||!seen.add(n))continue;String name=PairedProtocol.name(p),formatted=p.optString("formattedNumber",n);
            out.add(new Person(name.isEmpty()?formatted:name,n,formatted,p.optString("avatarHexColor")));}
        return out;}
    private View allowContactsRow(){LinearLayout r=row();r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(dp(8),dp(10),dp(8),dp(10));pressable(r);
        // The same round icon as Create group above it.
        FrameLayout face=new FrameLayout(this);face.setBackground(oval(fab));ImageView icon=new ImageView(this);icon.setImageResource(R.drawable.ic_contact);icon.setImageTintList(ColorStateList.valueOf(onFab));icon.setPadding(dp(10),dp(10),dp(10),dp(10));
        face.addView(icon,new FrameLayout.LayoutParams(-1,-1));r.addView(face,new LinearLayout.LayoutParams(dp(44),dp(44)));
        LinearLayout texts=vertical();texts.setPadding(dp(16),0,dp(8),0);texts.addView(text("Search all your contacts",17,ink,false));
        texts.addView(text("Google Messages only shares some of them. Allow contacts to search everyone on this phone; they stay here.",14,muted,false));r.addView(texts,new LinearLayout.LayoutParams(0,-2,1));
        r.setOnClickListener(v->askForContacts());return r;}
    /** The contacts permission; if Android won't ask again, its settings page for this app. */
    private void askForContacts(){android.content.SharedPreferences prefs=getSharedPreferences("paired",MODE_PRIVATE);
        if(shouldShowRequestPermissionRationale(Manifest.permission.READ_CONTACTS)||!prefs.getBoolean("asked_contacts",false)){prefs.edit().putBoolean("asked_contacts",true).apply();requestPermissions(new String[]{Manifest.permission.READ_CONTACTS},CONTACTS_PERMISSION);return;}
        toast("Turn on Contacts under Permissions.");try{startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.fromParts("package",getPackageName(),null)));}catch(Exception ignored){}}
    private TextView sectionLabel(String label){TextView t=text(label,14,muted,true);t.setPadding(dp(8),dp(14),dp(8),dp(6));return t;}
    private View contactRow(String name,String number,String formatted,String hex){LinearLayout r=row();r.setPadding(dp(8),dp(8),dp(8),dp(8));pressable(r);
        JSONObject p=new JSONObject();try{p.put("avatarHexColor",hex);}catch(Exception ignored){}r.addView(personAvatar(p,name,44));
        LinearLayout texts=vertical();texts.setPadding(dp(16),0,dp(8),0);texts.addView(text(name,17,ink,false));if(!formatted.isEmpty()&&!formatted.equals(name))texts.addView(text(formatted,14,muted,false));
        r.addView(texts,new LinearLayout.LayoutParams(0,-2,1));
        if(groupMode){TextView check=text("",18,onFab,true);check.setGravity(Gravity.CENTER);tick(check,picked.containsKey(number));r.addView(check,new LinearLayout.LayoutParams(dp(26),dp(26)));
            String label=name.startsWith("Use ")?number:name;r.setContentDescription(label+(picked.containsKey(number)?", in the group":""));
            r.setOnClickListener(v->{boolean on=!picked.containsKey(number);if(on){picked.put(number,label);pickedHex.put(number,hex);}else{picked.remove(number);pickedHex.remove(number);}
                r.setContentDescription(label+(on?", in the group":""));
                // Picked from a search: the search empties for the next person. Picked from the list: it stays where it was.
                if(!contactQuery.trim().isEmpty()&&contactSearch!=null)contactSearch.setText("");else tick(check,on);
                renderPicked();updateGroupNext();});}
        else r.setOnClickListener(v->{if(!addingTo.isEmpty())confirmAddMember(number,name.startsWith("Use ")?number:name);else startChat(number);});
        return r;}
    /** A contact's tick in the new group's list: filled when they're in, an empty ring when not. */
    private void tick(TextView check,boolean on){check.setText(on?"✓":"");if(on)check.setBackground(oval(fab));else{GradientDrawable ring=shape(Color.TRANSPARENT,13);ring.setStroke(dp(2),muted);check.setBackground(ring);}}
    /** The picked people as chips (a face, a first name and ×); tapping one takes them back out. */
    private void renderPicked(){if(pickedChips==null)return;pickedChips.removeAllViews();((View)pickedChips.getParent()).setVisibility(picked.isEmpty()?View.GONE:View.VISIBLE);
        for(Map.Entry<String,String> e:new ArrayList<>(picked.entrySet())){String number=e.getKey(),name=e.getValue();
            LinearLayout chip=row();chip.setPadding(dp(4),dp(4),dp(10),dp(4));chip.setBackground(shape(surface,18));pressDim(chip);
            JSONObject p=new JSONObject();try{p.put("avatarHexColor",pickedHex.getOrDefault(number,""));}catch(Exception ignored){}chip.addView(personAvatar(p,name,28));
            String first=ContactSearch.numberLike(name)?name:name.trim().split("\\s+")[0];TextView t=text(first,14,ink,false);t.setPadding(dp(8),0,dp(6),0);t.setSingleLine(true);chip.addView(t);
            ImageView x=new ImageView(this);x.setImageResource(R.drawable.ic_close);x.setImageTintList(ColorStateList.valueOf(muted));chip.addView(x,new LinearLayout.LayoutParams(dp(16),dp(16)));
            chip.setContentDescription("Remove "+name+" from the group");
            chip.setOnClickListener(v->{picked.remove(number);pickedHex.remove(number);renderPicked();updateGroupNext();renderContacts();});
            LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-2,-2);cp.rightMargin=dp(8);pickedChips.addView(chip,cp);}
        View hs=(View)pickedChips.getParent();hs.post(()->((android.widget.HorizontalScrollView)hs).fullScroll(View.FOCUS_RIGHT));}
    /** The new group's Next button: how many more to pick, or how many are in. */
    private void updateGroupNext(){if(groupNext==null)return;int n=picked.size();boolean ready=n>=2;
        groupNext.setText(n==0?"Pick at least 2 people":n==1?"Pick 1 more person":"Next · "+n+" people");
        groupNext.setTextColor(ready?onFab:muted);groupNext.setBackground(shape(ready?fab:surface,18));groupNext.setEnabled(ready);}
    /** The new group as a chat, for drawing its picture before it exists. */
    private JSONObject draftGroup(){JSONObject c=new JSONObject();try{org.json.JSONArray people=new org.json.JSONArray();
            people.put(new JSONObject().put("ID",new JSONObject().put("participantID","me")).put("isMe",true));
            for(Map.Entry<String,String> e:picked.entrySet())people.put(new JSONObject().put("ID",new JSONObject().put("participantID","draft:"+e.getKey()).put("number",e.getKey()))
                .put("fullName",e.getValue()).put("avatarHexColor",pickedHex.getOrDefault(e.getKey(),"")));
            c.put("conversationID","draft-group").put("isGroupChat",true).put("participants",people);}catch(Exception ignored){}return c;}
    /**
     * The new group's last step, a screen of its own: its picture, a name (optional; everyone sees it,
     * and picture-message groups can't have one), who's in it (take someone out, or go back for
     * more), and Create, which shows it's working and keeps any error on screen to try again.
     */
    private void nameGroup(){remember();base("namegroup");header("Name your group",()->{groupMode=true;contactQuery="";newChat();});
        ScrollView sc=new ScrollView(this);LinearLayout content=vertical();content.setPadding(dp(16),dp(8),dp(16),dp(24));sc.addView(content);root.addView(sc,new LinearLayout.LayoutParams(-1,0,1));
        ImageView pic=roundImage(Avatars.group(this,draftGroup(),dp(96)));pic.setContentDescription("The group's picture, from the people in it");
        LinearLayout.LayoutParams pp=new LinearLayout.LayoutParams(dp(96),dp(96));pp.gravity=Gravity.CENTER_HORIZONTAL;content.addView(pic,pp);gap(content,20);
        EditText name=input("Group name");name.setSingleLine(true);name.setTextSize(20);name.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(100)});
        name.setText(groupName);name.setSelection(name.getText().length());name.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);groupNameInput=name;
        name.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence x,int a,int b,int c){}public void onTextChanged(CharSequence x,int a,int b,int c){groupName=x.toString();}public void afterTextChanged(Editable e){}});
        content.addView(name,new LinearLayout.LayoutParams(-1,-2));gap(content,8);
        TextView about=text("Optional. Everyone in the group sees it. Picture-message (MMS) groups can't have a name.",13,muted,false);about.setPadding(dp(8),0,dp(8),0);content.addView(about);gap(content,24);
        content.addView(text(picked.size()+(picked.size()==1?" person":" people")+", plus you",14,muted,true));gap(content,4);
        for(Map.Entry<String,String> e:new ArrayList<>(picked.entrySet())){String number=e.getKey(),who=e.getValue();
            LinearLayout r=row();r.setPadding(dp(4),dp(8),dp(4),dp(8));JSONObject p=new JSONObject();try{p.put("avatarHexColor",pickedHex.getOrDefault(number,""));}catch(Exception ignored){}r.addView(personAvatar(p,who,40));
            LinearLayout texts=vertical();texts.setPadding(dp(14),0,dp(8),0);texts.addView(text(who,16,ink,false));if(!who.equals(number))texts.addView(text(number,13,muted,false));r.addView(texts,new LinearLayout.LayoutParams(0,-2,1));
            ImageView x=icon(R.drawable.ic_close,muted,"Remove "+who,()->{picked.remove(number);pickedHex.remove(number);nameGroup();});r.addView(x);content.addView(r);}
        LinearLayout more=row();more.setPadding(dp(4),dp(8),dp(4),dp(8));pressable(more);FrameLayout plus=new FrameLayout(this);plus.setBackground(oval(surface));
        ImageView add=new ImageView(this);add.setImageResource(R.drawable.ic_add);add.setImageTintList(ColorStateList.valueOf(ink));add.setPadding(dp(9),dp(9),dp(9),dp(9));plus.addView(add,new FrameLayout.LayoutParams(-1,-1));
        more.addView(plus,new LinearLayout.LayoutParams(dp(40),dp(40)));TextView addText=text("Add people",16,ink,false);addText.setPadding(dp(14),0,0,0);more.addView(addText);
        more.setOnClickListener(v->{groupMode=true;contactQuery="";newChat();});content.addView(more);
        TextView problem=text("",14,danger,false);problem.setPadding(dp(24),dp(4),dp(24),dp(4));problem.setVisibility(View.GONE);root.addView(problem);
        boolean ready=picked.size()>=2;TextView create=text(ready?"Create group":"Add at least 2 people",16,ready?onFab:muted,true);create.setGravity(Gravity.CENTER);create.setPadding(0,dp(14),0,dp(14));
        create.setBackground(shape(ready?fab:surface,18));create.setEnabled(ready);pressDim(create);
        LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,-2);cp.setMargins(dp(16),dp(4),dp(16),dp(12));root.addView(create,cp);
        create.setOnClickListener(v->createGroup(create,problem));
        name.setOnEditorActionListener((v,action,ev)->{if(action==android.view.inputmethod.EditorInfo.IME_ACTION_DONE){hideKeyboard(v);return true;}return false;});
        if(ready)name.post(()->{name.requestFocus();getSystemService(InputMethodManager.class).showSoftInput(name,0);});}
    private void createGroup(TextView create,TextView problem){if(picked.size()<2)return;
        if(!PairedService.ready()){problem.setText("Not connected to Google Messages. Connect, then create the group.");problem.setVisibility(View.VISIBLE);return;}
        String numbers=String.join(",",picked.keySet()),title=groupName.trim();
        create.setEnabled(false);create.setText("Creating…");create.setAlpha(0.7f);problem.setVisibility(View.GONE);
        PairedService.execute(c->c.createGroup(numbers,title),(raw,e)->{
            Runnable again=()->{create.setEnabled(true);create.setText("Create group");create.setAlpha(1f);};
            if(!e.isEmpty()){again.run();problem.setText("Couldn't create the group: "+e);problem.setVisibility(View.VISIBLE);return;}
            try{JSONObject chat=new JSONObject(raw);store.chat(chat);picked.clear();pickedHex.clear();groupName="";groupMode=false;thread(chat.getString("conversationID"));}
            catch(Exception ex){again.run();problem.setText("The group was made, but couldn't be opened. It's in your conversations.");problem.setVisibility(View.VISIBLE);}});}

    // Conversation management
    private void archive(JSONObject c,boolean on){String id=c.optString("conversationID");
        PairedService.execute(cl->{cl.archiveChat(id,on);return "";},(v,e)->{if(!e.isEmpty()){error(e);return;}setStatus(c,on?"ARCHIVED":"ACTIVE");toast(on?"Archived":"Moved to inbox");if(!screen.equals("inbox"))inbox();else renderInbox();});}
    private void setStatus(JSONObject c,String status){try{JSONObject copy=new JSONObject(c.toString());copy.put("status",status);store.chat(copy);}catch(Exception ignored){}}
    private void toggleMute(String id){boolean on=!chatSettings.muted(id);chatSettings.setMuted(id,on);toast(on?"Notifications muted for this chat":"Notifications on for this chat");
        if(on)PairedService.clearNotification(this,id);if(PairedService.ready())PairedService.execute(c->{c.muteChat(id,on);return "";},(v,e)->{});if(screen.equals("details"))details();else if(screen.equals("inbox"))renderInbox();}
    private void toggleUnread(String id){boolean on=!chatSettings.markedUnread(id);chatSettings.setMarkedUnread(id,on);if(on&&!screen.equals("inbox"))inbox();else renderInbox();}
    /** Hides the chat right away and deletes it from your phone after a few seconds, unless Undo is tapped. */
    private void deleteChat(JSONObject c){String id=c.optString("conversationID");pendingDeletes.add(id);if(!screen.equals("inbox"))inbox();else renderInbox();
        showUndo("Conversation deleted",6000,()->{pendingDeletes.remove(id);if(screen.equals("inbox"))renderInbox();},
            ()->PairedService.execute(cl->{cl.deleteChat(c.toString());return "";},(v,e)->{pendingDeletes.remove(id);if(!e.isEmpty()){error(e);if(screen.equals("inbox"))renderInbox();return;}
                store.deleteChat(id);PairedService.chatGone(this,id);if(screen.equals("inbox"))renderInbox();}));}
    private void block(JSONObject c){String id=c.optString("conversationID");boolean blocked=c.optString("status").equals("BLOCKED_FOLDER")||c.optString("status").equals("SPAM_FOLDER");
        if(blocked){PairedService.execute(cl->{cl.blockChat(c.toString(),"unblock");return "";},(v,e)->{if(!e.isEmpty()){error(e);return;}setStatus(c,"ACTIVE");toast("Unblocked");inbox();});return;}
        new AlertDialog.Builder(this).setTitle("Block "+PairedProtocol.title(c)+"?").setMessage("You won't get messages or notifications from this conversation. You can unblock it from ⋮ → Blocked & spam.")
            .setNegativeButton("Cancel",null).setNeutralButton("Block & report spam",(d,w)->doBlock(c,id,"report")).setPositiveButton("Block",(d,w)->doBlock(c,id,"block")).show();}
    private void doBlock(JSONObject c,String id,String action){PairedService.execute(cl->{cl.blockChat(c.toString(),action);return "";},(v,e)->{if(!e.isEmpty()){error(e);return;}
        setStatus(c,action.equals("report")?"SPAM_FOLDER":"BLOCKED_FOLDER");PairedService.chatGone(this,id);toast(action.equals("report")?"Blocked and reported":"Blocked");inbox();});}
    private void deleteMessage(JSONObject m){String mid=m.optString("messageID");if(mid.isEmpty())return;
        new AlertDialog.Builder(this).setMessage("Delete this message? It's removed from Google Messages on your phone, not from the other person's phone.")
            .setNegativeButton("Cancel",null).setPositiveButton("Delete",(d,w)->PairedService.execute(c->{c.deleteMessage(mid);return "";},(v,e)->{if(!e.isEmpty()){error(e);return;}store.deleteMessage(mid);renderMessages(false);})).show();}

    // Search inside a chat
    private void searchChat(){LinearLayout content=vertical();EditText q=input("Search this conversation");q.setSingleLine(true);content.addView(clearable(q));gap(content,8);
        LinearLayout results=vertical();ScrollView rs=new ScrollView(this);rs.addView(results);content.addView(rs,new LinearLayout.LayoutParams(-1,Math.round(getResources().getDisplayMetrics().heightPixels*0.45f)));
        TextView hint=text("Searches synced messages, voice message transcripts and indexed text in downloaded pictures. Use Details → Load older messages to include more history.",13,muted,false);results.addView(hint);
        Dialog d=sheet(content);String id=chatId;JSONObject c=store.chat(id);int[] generation={0};
        q.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int st,int cc,int a){}public void afterTextChanged(Editable e){}
            public void onTextChanged(CharSequence s,int st,int b,int cc){String query=s.toString();int g=++generation[0];
                decoder.execute(()->{List<JSONObject> found=query.trim().length()<2?new ArrayList<>():withPictureHits(store.search(id,query,60),query,id,60);ui.post(()->{if(g!=generation[0])return;results.removeAllViews();
                    if(query.trim().length()<2){results.addView(hint);return;}if(found.isEmpty()){results.addView(text("No matches in synced messages",14,muted,false));return;}
                    for(JSONObject m:found){LinearLayout r=vertical();r.setPadding(dp(4),dp(10),dp(4),dp(10));pressable(r);
                        r.addView(text((PairedProtocol.outgoing(m,c)?"You":senderName(m,c))+" • "+separatorStamp(PairedProtocol.time(m)),12,muted,false));
                        TextView t=text(m.has("_photoText")?"Text in picture: "+m.optString("_photoText"):m.has("_transcript")?"Voice message: "+m.optString("_transcript"):PairedProtocol.text(m),15,ink,false);t.setMaxLines(3);t.setEllipsize(TextUtils.TruncateAt.END);r.addView(t);
                        r.setOnClickListener(v->{d.dismiss();showMessage(m);});results.addView(r);}});});}});
        q.requestFocus();}
    private void showMessage(JSONObject m){if(!screen.equals("chat"))return;long when=PairedProtocol.time(m);
        boolean drawn=drawnUntil>0?when<=drawnUntil&&store.countBetween(chatId,when,drawnUntil)<=limit:store.countSince(chatId,when)<=limit;
        // Far back: a window around it (40 newer messages below it, older ones above), not everything since.
        if(!drawn){long until=store.timeAfter(chatId,when,40);if(until==0){drawnUntil=0;limit=store.countSince(chatId,when)+20;}else{drawnUntil=until;limit=WINDOW;}}
        // Placed by the redraw itself, once it's laid out (as when coming back to a chat). A timer could
        // fire before a long chat was laid out, jump to nothing, and leave the chat at its newest message.
        String mid=m.optString("messageID");anchorOlder=false;restoreSpot=new Spot(mid,dp(96));renderMessages(false);
        flashWhenPlaced(mid,0);}
    /** The message just jumped to dims and brightens once, after the chat has been placed there. */
    private void flashWhenPlaced(String id,int tries){if(scroll==null)return;scroll.postDelayed(()->{if(placing!=null&&tries<20){flashWhenPlaced(id,tries+1);return;}
        View v=messageViews.get(id);if(v==null||!v.isShown())return;v.animate().alpha(0.35f).setDuration(180).withEndAction(()->v.animate().alpha(1f).setDuration(420).start()).start();},150);}

    // Voice messages
    private List<JSONObject> withPictureHits(List<JSONObject> messages,String words,String chat,int max){
        List<JSONObject> out=new ArrayList<>(messages);Set<String> seen=new HashSet<>();for(JSONObject m:out)seen.add(m.optString("messageID"));
        for(JSONObject m:PhotoText.matches(this,store,words,chat,max))if(seen.add(m.optString("messageID")))out.add(m);
        // Voice messages, by what was said in them.
        for(JSONObject m:Transcriber.matches(this,store,words,chat,max))if(seen.add(m.optString("messageID")))out.add(m);
        out.sort((a,b)->Long.compare(PairedProtocol.time(b),PairedProtocol.time(a)));return out.size()>max?new ArrayList<>(out.subList(0,max)):out;
    }
    private void readPhotoText(JSONObject media){withFile(media,"Getting the photo…",file->{toast("Recognizing text on this phone…");PhotoText.scan(this,media,file,true,(recognized,error)->{
        if(isFinishing()||isDestroyed())return;String shown=!error.isEmpty()?error:recognized.trim().isEmpty()?"No clear text was found in this picture. Printed text in screenshots and documents reads best.":recognized;
        TextView result=text(shown,16,ink,false);result.setTextIsSelectable(true);result.setPadding(dp(18),dp(12),dp(18),dp(12));ScrollView scroll=new ScrollView(this);scroll.addView(result);
        AlertDialog.Builder dialog=new AlertDialog.Builder(this).setTitle("Text in picture").setView(scroll).setNegativeButton("Close",null);
        if(error.isEmpty()&&!recognized.trim().isEmpty())dialog.setPositiveButton("Copy text",(d,w)->{getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Picture text",recognized));toast("Picture text copied");});dialog.show();});});}
    void savedAttachments(){List<String> labels=new ArrayList<>();List<Runnable> actions=new ArrayList<>();
        for(JSONObject j:new MediaOutbox(this).all()){JSONObject c=store.chat(j.optString("chat"));labels.add((c==null?"Conversation":PairedProtocol.title(c))+" • "+MediaOutbox.label(j,PairedService.ready()));String id=j.optString("chat");actions.add(()->thread(id));}
        if(labels.isEmpty()){toast("No saved attachments are waiting.");return;}menuSheet("Saved attachments",labels,actions);}
    private void updateComposeButton(){if(sendButton==null||composer==null)return;sendButton.setEnabled(!translatingOutgoing);sendButton.setAlpha(translatingOutgoing?.6f:1f);
        if(translatingOutgoing){sendButton.setImageResource(R.drawable.ic_clock);sendButton.setContentDescription("Translating message");return;}
        if(dictation!=null){sendButton.setImageResource(R.drawable.ic_stop);sendButton.setContentDescription("Stop dictating");return;}
        boolean mic=micShowing();sendButton.setImageResource(mic?R.drawable.ic_mic:R.drawable.ic_send);sendButton.setContentDescription(mic?"Dictate a message. Press and hold to record a voice message.":"Send");}
    /** The button shows the mic when there's nothing to send yet. */
    private boolean micShowing(){if(composer==null)return false;boolean files=false;for(Outgoing o:outgoing)if(!o.sending)files=true;return composer.getText().toString().trim().isEmpty()&&!files;}
    /** Tap: dictate (mic), stop dictating, or send. Press and hold the mic to record a voice message instead. */
    /** Loading chats or messages is underway (one at a time). A load that never answers stops counting after a minute, so nothing waits on it forever. */
    private long busySince;
    private boolean isBusy(){if(busy&&System.currentTimeMillis()-busySince>60_000){busy=false;Diagnostics.note("A load took over a minute; stopped waiting for it");}return busy;}
    private void sendOrRecord(){if(dictation!=null){stopDictation();return;}if(micShowing())startDictation();else send();}

    // ---- Dictation: tap the mic, talk, and the words go into the message box ----
    private android.speech.SpeechRecognizer dictation;private int dictateStart,dictateEnd;private String composerHint="";
    private void startDictation(){if(dictation!=null||composer==null)return;
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},79);return;}
        if(!android.speech.SpeechRecognizer.isRecognitionAvailable(this)){error("Speech to text isn't available on this phone. Install or update the Google app, then try again. Press and hold the mic to record a voice message instead.");return;}
        android.speech.SpeechRecognizer r;try{r=android.speech.SpeechRecognizer.createSpeechRecognizer(this);}catch(Exception e){error("Speech to text couldn't start.");return;}
        dictation=r;composer.requestFocus();int at=Math.max(0,composer.getSelectionEnd());if(at>composer.length())at=composer.length();dictateStart=dictateEnd=at;
        r.setRecognitionListener(new android.speech.RecognitionListener(){
            @Override public void onReadyForSpeech(Bundle b){if(dictation==r&&composer!=null)composer.setHint("Listening…");}
            @Override public void onBeginningOfSpeech(){}
            @Override public void onRmsChanged(float v){}
            @Override public void onBufferReceived(byte[] b){}
            @Override public void onEndOfSpeech(){}
            @Override public void onPartialResults(Bundle b){if(dictation==r)dictated(b);}
            @Override public void onResults(Bundle b){if(dictation==r){dictated(b);stopDictation();}}
            @Override public void onEvent(int t,Bundle b){}
            @Override public void onError(int code){if(dictation!=r)return;stopDictation();
                if(code==android.speech.SpeechRecognizer.ERROR_NO_MATCH||code==android.speech.SpeechRecognizer.ERROR_SPEECH_TIMEOUT)toast("Didn't catch that. Tap the mic and try again.");
                else if(code==android.speech.SpeechRecognizer.ERROR_NETWORK||code==android.speech.SpeechRecognizer.ERROR_NETWORK_TIMEOUT||code==android.speech.SpeechRecognizer.ERROR_SERVER)toast("Speech to text needs a connection right now.");
                else if(code==android.speech.SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)toast("The Google app needs microphone access for speech to text.");
                else if(code!=android.speech.SpeechRecognizer.ERROR_CLIENT)toast("Speech to text stopped (error "+code+").");}});
        Intent listen=new Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL,android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(android.speech.RecognizerIntent.EXTRA_PARTIAL_RESULTS,true).putExtra(android.speech.RecognizerIntent.EXTRA_CALLING_PACKAGE,getPackageName());
        try{r.startListening(listen);}catch(Exception e){stopDictation();error("Speech to text couldn't start.");return;}
        updateComposeButton();}
    /** Puts what's been heard so far at the cursor, replacing the previous guess. */
    private void dictated(Bundle b){if(composer==null)return;java.util.ArrayList<String> heard=b.getStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION);
        if(heard==null||heard.isEmpty()||heard.get(0).trim().isEmpty())return;Editable e=composer.getText();
        int start=Math.min(dictateStart,e.length()),end=Math.max(start,Math.min(dictateEnd,e.length()));
        String words=ChatText.dictation(e.subSequence(0,start).toString(),heard.get(0));
        e.replace(start,end,words);dictateStart=start;dictateEnd=start+words.length();composer.setSelection(dictateEnd);}
    private void stopDictation(){android.speech.SpeechRecognizer r=dictation;dictation=null;if(r!=null){try{r.cancel();}catch(Exception ignored){}try{r.destroy();}catch(Exception ignored){}}
        if(composer!=null)composer.setHint(composerHint);updateComposeButton();}
    private void startRecording(){if(recorder!=null)return;
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED){requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},77);return;}
        if(player!=null&&!playingId.isEmpty())pauseVoice();
        File dir=new File(getCacheDir(),"outgoing");if(!dir.isDirectory())dir.mkdirs();recording=new File(dir,java.util.UUID.randomUUID()+"-voice.m4a");
        try{recorder=new MediaRecorder(this);recorder.setAudioSource(MediaRecorder.AudioSource.MIC);recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            recorder.setAudioSamplingRate(44100);recorder.setAudioEncodingBitRate(64000);recorder.setAudioChannels(1);recorder.setMaxDuration(10*60*1000);recorder.setOutputFile(recording.getPath());
            recorder.setOnInfoListener((r,what,extra)->{if(what==MediaRecorder.MEDIA_RECORDER_INFO_MAX_DURATION_REACHED)finishRecording(started);});recorder.prepare();recorder.start();}
        catch(Exception e){if(recorder!=null){recorder.release();recorder=null;}recording.delete();error("The microphone could not be started.");return;}
        recordStart=System.currentTimeMillis();if(recordWave!=null)recordWave.liveMode();if(recordBar!=null){recordBar.setVisibility(View.VISIBLE);composeRow.setVisibility(View.GONE);}updateRecordClock();
        // Keeps recording if the phone locks or you leave, with Stop and Send in its notification.
        JSONObject to=store.chat(chatId);VoiceRecordService.start(this,recordControls,to!=null&&NotificationPrivacy.showName(this,chatId)?PairedProtocol.title(to):"",recordStart);}
    private final VoiceRecordService.Controls recordControls=send->{if(recorder!=null)finishRecording(send);};
    /** Every 80 ms while recording: the time, how loud you are (into the live waveform), and the dot's pulse. */
    private void updateRecordClock(){ui.removeCallbacks(recordTick);if(recorder==null||recordClock==null)return;long ms=System.currentTimeMillis()-recordStart,s=ms/1000;
        recordClock.setText(String.format(Locale.US,"%d:%02d",s/60,s%60));recordClock.setContentDescription("Recording, "+s+" seconds");
        if(recordWave!=null){int amp=0;try{amp=recorder.getMaxAmplitude();}catch(Exception ignored){}recordWave.push((float)Math.sqrt(amp/32767f));}
        if(recordDot!=null)recordDot.setAlpha(0.35f+0.65f*(float)(0.5+0.5*Math.cos(ms*2*Math.PI/1200.0)));
        if(started)ui.postDelayed(recordTick,80);}
    /** Stops recording; keep=true adds it to the message (sent right away when send=true). */
    private void finishRecording(boolean send){if(recorder==null)return;ui.removeCallbacks(recordTick);VoiceRecordService.stop(this,recordControls);boolean ok=System.currentTimeMillis()-recordStart>700;
        try{recorder.stop();}catch(Exception e){ok=false;}recorder.release();recorder=null;if(recordBar!=null){recordBar.setVisibility(View.GONE);composeRow.setVisibility(View.VISIBLE);}
        if(!ok){recording.delete();toast("Too short to send");return;}
        outgoing.add(new Outgoing(recording,"Voice message.m4a","audio/mp4"));outgoingChat=chatId;renderAttachments();updateComposeButton();
        if(send){JSONObject c=store.chat(chatId);if(c!=null)sendAttachments(c,"",replyId);}}
    private void cancelRecording(){if(recorder==null)return;ui.removeCallbacks(recordTick);VoiceRecordService.stop(this,recordControls);try{recorder.stop();}catch(Exception ignored){}recorder.release();recorder=null;recording.delete();
        if(recordBar!=null){recordBar.setVisibility(View.GONE);composeRow.setVisibility(View.VISIBLE);}}
    // ---- Calling ----
    static final int CALL_PERMISSION=103;private String pendingCall="";
    /**
     * A Call button rings them straight away once Message Center may place calls. The first time,
     * Android asks; say no and it opens the phone app with the number filled in instead (as it did
     * before), until you allow it in Android's settings.
     */
    void callNumber(String number){
        if(number==null||number.trim().isEmpty())return;
        android.content.SharedPreferences p=getSharedPreferences("paired",MODE_PRIVATE);
        int how=CallPlan.choose(checkSelfPermission(Manifest.permission.CALL_PHONE)==PackageManager.PERMISSION_GRANTED,p.getBoolean(CallPlan.ASKED,false));
        if(how==CallPlan.ASK){pendingCall=number;p.edit().putBoolean(CallPlan.ASKED,true).apply();requestPermissions(new String[]{Manifest.permission.CALL_PHONE},CALL_PERMISSION);return;}
        Uri tel=Uri.fromParts("tel",number.trim(),null);
        if(how==CallPlan.CALL)try{startActivity(new Intent(Intent.ACTION_CALL,tel));return;}catch(Exception e){Diagnostics.note("Calling straight away failed: "+e.getClass().getSimpleName());}
        try{startActivity(new Intent(Intent.ACTION_DIAL,tel));}catch(Exception e){toast("No phone app is available.");}
    }
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] results){super.onRequestPermissionsResult(request,permissions,results);GivenNames.forget();
        if(request==CALL_PERMISSION){String n=pendingCall;pendingCall="";if(!n.isEmpty())callNumber(n);return;}
        if(request==WHERE_PERMISSION){if(checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED||checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED)whereLocation();else toast("Without location, /where answers that it can't share it.");return;}
        if(request==WHERE_BACKGROUND){if(results.length>0&&results[0]==PackageManager.PERMISSION_GRANTED)whereLocation();else toast("Choose \u201cAllow all the time\u201d for Location, so /where works while Message Center is in the background.");return;}
        if(request==77){if(results.length>0&&results[0]==PackageManager.PERMISSION_GRANTED)startRecording();else toast("Message Center needs the microphone to record voice messages.");}
        if(request==79){if(results.length>0&&results[0]==PackageManager.PERMISSION_GRANTED)startDictation();else toast("Message Center needs the microphone for speech to text.");}
        if(request==CALL_LOG_PERMISSION){boolean yes=results.length>0&&results[0]==PackageManager.PERMISSION_GRANTED;
            toast(yes?"Calls will show in your chats.":"Calls can't show in chats without access to your call log.");if(yes)watchCalls(true);if(screen.equals("settings"))settings();return;}
        if(request==QUIET_PERMISSION||request==QUIET_BACKGROUND)placePrivacyKey=getSharedPreferences("paired",MODE_PRIVATE).getString("privacy_places_key",placePrivacyKey);
        if(request==QUIET_PERMISSION){boolean any=false;for(int r:results)if(r==PackageManager.PERMISSION_GRANTED)any=true;if(any)choosePrivacyPlaces(placePrivacyKey,quietAfter);else toast(receiptPlacesSelected()?"Location is needed to know when you're at one of these places.":"Location is needed to know when you're at a quiet place.");return;}
        if(request==QUIET_BACKGROUND){if(results.length>0&&results[0]==PackageManager.PERMISSION_GRANTED)choosePrivacyPlaces(placePrivacyKey,quietAfter);else toast(receiptPlacesSelected()?"Choose “Allow all the time” for Location, so a receipt sent while you're in another app knows where you are.":"Choose “Allow all the time” for Location, so a text that comes in while you're in another app knows where you are.");return;}
        if(request==ARRIVAL_PERMISSION){boolean any=false;for(int r:results)if(r==PackageManager.PERMISSION_GRANTED)any=true;if(any)arrivalText(arrivalChat);else toast("Location is needed to text them when you arrive.");return;}
        if(request==ARRIVAL_BACKGROUND){if(results.length>0&&results[0]==PackageManager.PERMISSION_GRANTED)arrivalText(arrivalChat);else toast("Choose “Allow all the time” for Location, so the text can go while your phone is in your pocket.");return;}
        if(request==LOCATION_PERMISSION){boolean any=false;for(int r:results)if(r==PackageManager.PERMISSION_GRANTED)any=true;if(any)shareLocation();else toast("Location permission is needed to share where you are.");return;}
        if(request==CONTACTS_PERMISSION&&results.length>0&&results[0]==PackageManager.PERMISSION_GRANTED){phoneChecked.clear();rowCache.clear();
            if(screen.equals("inbox"))renderInbox();else if(screen.equals("settings"))settings();else if(screen.equals("newchat"))loadPhoneContacts();}
        if(request==CONTACTS_PERMISSION&&screen.equals("newchat"))renderContacts();
        if(request==SHARE_CONTACT_PERMISSION){if(results.length>0&&results[0]==PackageManager.PERMISSION_GRANTED){phoneChecked.clear();rowCache.clear();showContactPicker();}
            else{toast("Without contacts access, Android's own picker is used.");systemContactPicker();}return;}
        if(request==78){JSONObject pending=pendingTranscription;pendingTranscription=null;if(results.length>0&&results[0]==PackageManager.PERMISSION_GRANTED&&pending!=null)transcribe(pending);else if(pending!=null)toast("Transcription needs microphone access.");}}
    // ---- Voice messages: the card, and playing them ----
    /** The parts of a voice message card on screen, so playback can update them without redrawing the chat. */
    private static final class VoiceCard{final JSONObject message,media;final String id;final boolean outgoing;final ImageView icon;final ProgressBar spinner;final FrameLayout button;
        final Waveform wave;final TextView time,speed;final View dot;long ms;int iconShown;
        VoiceCard(JSONObject message,JSONObject media,String id,boolean outgoing,FrameLayout button,ImageView icon,ProgressBar spinner,Waveform wave,TextView time,TextView speed,View dot){
            this.message=message;this.media=media;this.id=id;this.outgoing=outgoing;this.button=button;this.icon=icon;this.spinner=spinner;this.wave=wave;this.time=time;this.speed=speed;this.dot=dot;}}
    private final Map<String,VoiceCard> voiceCards=new HashMap<>();
    /** Voice messages in the chat in order, as [mediaID, messageID]: when one ends, an unplayed one right after it from the same person plays next. */
    private final List<String[]> voiceOrder=new ArrayList<>();
    private MediaPlayer player;private String playingId="",preparingId="";private final Runnable playTick=this::voiceTick;
    /** The playing voice message's chat, who sent it and their picture, for its notification and the lock screen (blank and none when the chat's kept private). */
    private String playingChat="",playingFrom="";private Bitmap playingFace;
    /** The notification's and lock screen's buttons. */
    private final VoicePlayService.Controls voiceControls=new VoicePlayService.Controls(){
        @Override public void play(){if(player!=null&&!playingId.isEmpty())resumeVoice();}
        @Override public void pause(){pauseVoice();}
        @Override public void seek(long ms){if(player==null||playingId.isEmpty())return;try{player.seekTo((int)Math.max(0,ms));}catch(Exception ignored){}bindVoice(playingId);reportVoice();}
        @Override public void skip(long by){if(player==null||playingId.isEmpty())return;long at,len;try{at=player.getCurrentPosition();len=player.getDuration();}catch(Exception e){return;}seek(Math.max(0,Math.min(len>0?len-200:at+by,at+by)));}
        @Override public void stop(){stopAudio();}};
    /** Tells the notification and lock screen where the voice message is. */
    private void reportVoice(){if(player==null||playingId.isEmpty())return;boolean on;long at,len;
        try{on=player.isPlaying();at=player.getCurrentPosition();len=player.getDuration();}catch(Exception e){return;}
        VoicePlayService.show(this,voiceControls,playingChat,playingFrom,playingFace,on,at,len,voiceSpeed());}
    private android.media.AudioFocusRequest focusRequest;private boolean noisyOn;
    private final android.content.BroadcastReceiver noisy=new android.content.BroadcastReceiver(){@Override public void onReceive(Context c,Intent i){pauseVoice();}};
    private static final android.media.AudioAttributes SPEECH=new android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_MEDIA).setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH).build();

    private ImageView roundIcon(int drawable,int background,int tint,int sizeDp){ImageView i=new ImageView(this);i.setImageResource(drawable);i.setImageTintList(ColorStateList.valueOf(tint));
        i.setBackground(oval(background));int pad=Math.round(sizeDp*0.24f);i.setPadding(dp(pad),dp(pad),dp(pad),dp(pad));i.setLayoutParams(new LinearLayout.LayoutParams(dp(sizeDp),dp(sizeDp)));return i;}

    /**
     * A voice message: a round play button, the waveform (drag it to move through the message),
     * the length (or time played), a dot until you've played one sent to you, and the speed while
     * it's playing. The waveform and length are worked out from the audio once it's on the phone.
     */
    private View voiceCard(JSONObject m,JSONObject media,boolean outgoing,ChatTheme theme){String id=PairedProtocol.string(media,"mediaID");
        int fg=outgoing?theme.onBubble(dark):ink,accent=outgoing?fg:theme.accent(dark),onAccent=outgoing?theme.bubble(dark):theme.onAccent(dark);
        LinearLayout card=row();card.setGravity(Gravity.CENTER_VERTICAL);card.setPadding(dp(8),dp(8),dp(12),dp(8));card.setBackground(shape(outgoing?theme.bubble(dark):surface,26));
        FrameLayout button=new FrameLayout(this);button.setBackground(oval(accent));pressDim(button);
        ImageView icon=new ImageView(this);icon.setImageResource(R.drawable.ic_play);icon.setImageTintList(ColorStateList.valueOf(onAccent));icon.setPadding(dp(10),dp(10),dp(10),dp(10));button.addView(icon,new FrameLayout.LayoutParams(-1,-1));
        ProgressBar spinner=new ProgressBar(this,null,android.R.attr.progressBarStyleSmall);spinner.setIndeterminateTintList(ColorStateList.valueOf(onAccent));spinner.setVisibility(View.GONE);
        button.addView(spinner,new FrameLayout.LayoutParams(dp(22),dp(22),Gravity.CENTER));card.addView(button,new LinearLayout.LayoutParams(dp(42),dp(42)));
        LinearLayout mid=vertical();mid.setPadding(dp(10),dp(2),0,0);
        Waveform wave=new Waveform(this);wave.setColors(fg,(fg&0x00ffffff)|(outgoing?0x66000000:0x55000000));
        int waveW=Math.min(dp(190),Math.round(getResources().getDisplayMetrics().widthPixels*0.42f));mid.addView(wave,new LinearLayout.LayoutParams(waveW,dp(30)));
        LinearLayout under=row();under.setGravity(Gravity.CENTER_VERTICAL);TextView time=text("",12,outgoing?fg:muted,false);time.setFontFeatureSettings("tnum");under.addView(time);
        View dot=new View(this);dot.setBackground(oval(theme.accent(dark)));LinearLayout.LayoutParams dl=new LinearLayout.LayoutParams(dp(7),dp(7));dl.setMarginStart(dp(7));under.addView(dot,dl);
        mid.addView(under);card.addView(mid);
        TextView speed=text(speedLabel(voiceSpeed()),12,fg,true);speed.setPadding(dp(9),dp(4),dp(9),dp(4));speed.setBackground(shape((fg&0x00ffffff)|0x22000000,12));speed.setFontFeatureSettings("tnum");
        speed.setContentDescription("Playback speed");speed.setOnClickListener(v->cycleVoiceSpeed(speed));LinearLayout.LayoutParams sl=new LinearLayout.LayoutParams(-2,-2);sl.setMarginStart(dp(10));sl.gravity=Gravity.CENTER_VERTICAL;card.addView(speed,sl);
        VoiceCard vc=new VoiceCard(m,media,id,outgoing,button,icon,spinner,wave,time,speed,dot);
        VoiceNotes.Info info=VoiceNotes.saved(this,id);if(info!=null){wave.setPeaks(info.peaks);vc.ms=info.ms;}else prepareVoiceInfo(vc);
        if(!id.isEmpty()){voiceCards.put(id,vc);voiceOrder.add(new String[]{id,m.optString("messageID"),m.optString("participantID")});}
        button.setOnClickListener(v->toggleVoice(media,m));card.setOnClickListener(v->toggleVoice(media,m));card.setOnLongClickListener(v->{messageSheet(m);return true;});
        wave.setOnSeek((f,done)->seekVoice(vc,f,done));
        bindVoice(vc);return card;}
    /** Shows a card as it is now: playing, paused, loading or idle; where it's at; and whether you've played it. */
    private void bindVoice(VoiceCard vc){boolean active=vc.id.equals(playingId)&&player!=null,loading=vc.id.equals(preparingId),playing=active&&player.isPlaying();
        vc.icon.setVisibility(loading?View.INVISIBLE:View.VISIBLE);vc.spinner.setVisibility(loading?View.VISIBLE:View.GONE);
        // Called 20 times a second while playing, so only what changed is touched.
        int icon=playing?R.drawable.ic_pause:R.drawable.ic_play;if(vc.iconShown!=icon){vc.icon.setImageResource(icon);vc.iconShown=icon;}
        long at=0,len=vc.ms;if(active){try{at=player.getCurrentPosition();if(player.getDuration()>0)len=player.getDuration();}catch(Exception ignored){}}
        vc.wave.setProgress(active&&len>0?at/(float)len:0f);
        if(!vc.wave.dragging())setIfChanged(vc.time,active?VoiceNotes.clock(at):len>0?VoiceNotes.clock(len):"Voice message");
        setIfChanged(vc.speed,speedLabel(voiceSpeed()));vc.speed.setVisibility(active?View.VISIBLE:View.GONE);
        vc.dot.setVisibility(!vc.outgoing&&!VoiceNotes.played(this,vc.id)&&!active?View.VISIBLE:View.GONE);
        String what=len>0?"Voice message, "+VoiceNotes.clock(len):"Voice message";
        vc.button.setContentDescription(loading?"Loading "+what:(playing?"Pause ":"Play ")+what.substring(0,1).toLowerCase(Locale.ROOT)+what.substring(1));}
    private void bindVoice(String id){VoiceCard vc=voiceCards.get(id);if(vc!=null)bindVoice(vc);}
    private static void setIfChanged(TextView t,String value){if(!t.getText().toString().equals(value))t.setText(value);}
    /** The waveform and length, from the audio: worked out now if it's on the phone, or once it's downloaded (voice messages are small). */
    private void prepareVoiceInfo(VoiceCard vc){File cached=MediaCache.file(this,vc.media,false);
        VoiceNotes.Ready ready=info->{VoiceCard now=voiceCards.get(vc.id);if(now==null)return;now.ms=info.ms;now.wave.setPeaks(info.peaks);bindVoice(now);};
        if(cached.isFile()){VoiceNotes.analyze(this,cached,vc.id,ready);return;}
        if(!PairedService.ready()||!MediaCache.hasFull(vc.media)||MediaCache.needsPhone(vc.media))return;
        MediaCache.fetch(this,vc.media,false,(file,error)->{if(file!=null)VoiceNotes.analyze(this,file,vc.id,ready);});}
    /** Play or pause; a different message stops the one playing. */
    private void toggleVoice(JSONObject media,JSONObject m){String id=PairedProtocol.string(media,"mediaID");
        if(player!=null&&id.equals(playingId)){if(player.isPlaying())pauseVoice();else resumeVoice();return;}
        startVoice(media,m,0f);}
    private void startVoice(JSONObject media,JSONObject m,float fraction){String id=PairedProtocol.string(media,"mediaID");
        // The one playing stops; its notification stays for this one (so going on to the next, off screen, keeps it).
        String was=playingId;releaseVoice(false);playingId="";if(!was.isEmpty())bindVoice(was);preparingId=id;bindVoice(id);
        JSONObject c=store.chat(chatId);boolean mine=c!=null&&PairedProtocol.outgoing(m,c),open=c!=null&&NotificationPrivacy.showName(this,chatId);
        playingChat=chatId;playingFrom=!open?"":mine?"you":senderName(m,c);
        playingFace=open&&!mine?Avatars.face(this,m.optString("participantID"),dp(96)):null;
        File cached=MediaCache.file(this,media,false);
        if(cached.isFile()){playVoice(cached,media,fraction);return;}
        // An old message only on the phone goes through the usual "getting it from your phone" wait.
        if(MediaCache.needsPhone(media)||!PairedService.ready()){preparingId="";bindVoice(id);withFile(media,"Downloading…",file->{preparingId=id;playVoice(file,media,fraction);});return;}
        MediaCache.fetch(this,media,false,(file,error)->{if(!id.equals(preparingId))return;
            if(file==null){preparingId="";bindVoice(id);error(error);return;}playVoice(file,media,fraction);});}
    /** Prepares the player off the main thread, then starts at fraction of the way through. */
    private void playVoice(File file,JSONObject media,float fraction){String id=PairedProtocol.string(media,"mediaID");
        MediaPlayer mp=new MediaPlayer();player=mp;playingId="";
        try{mp.setAudioAttributes(SPEECH);mp.setDataSource(file.getPath());}catch(Exception e){releaseVoice();preparingId="";bindVoice(id);openExternally(file,media);return;}
        mp.setOnPreparedListener(p->{if(player!=p||!id.equals(preparingId))return;preparingId="";playingId=id;
            if(fraction>0&&p.getDuration()>0)p.seekTo(Math.round(fraction*p.getDuration()));
            VoiceNotes.markPlayed(this,id);
            // Its length, if the waveform isn't there yet.
            VoiceCard vc=voiceCards.get(id);if(vc!=null&&vc.ms<=0)vc.ms=p.getDuration();if(VoiceNotes.saved(this,id)==null)VoiceNotes.analyze(this,file,id,info->{VoiceCard now=voiceCards.get(id);if(now!=null){now.ms=info.ms;now.wave.setPeaks(info.peaks);bindVoice(now);}});
            resumeVoice();});
        mp.setOnCompletionListener(p->{if(player==p)voiceEnded(id);});
        mp.setOnErrorListener((p,what,extra)->{if(player!=p)return true;releaseVoice();preparingId="";bindVoice(id);toast("This voice message can't be played here. Opening it in another app.");openExternally(file,media);return true;});
        try{mp.prepareAsync();}catch(Exception e){releaseVoice();preparingId="";bindVoice(id);openExternally(file,media);}}
    private void resumeVoice(){if(player==null)return;
        // Other audio (music, a podcast) pauses while it plays and picks back up after.
        android.media.AudioManager am=getSystemService(android.media.AudioManager.class);
        if(focusRequest==null)focusRequest=new android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(SPEECH)
            .setOnAudioFocusChangeListener(change->{if(change==android.media.AudioManager.AUDIOFOCUS_LOSS||change==android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)pauseVoice();},ui).build();
        am.requestAudioFocus(focusRequest);
        // Headphones unplugged or disconnected: pause rather than play out loud.
        if(!noisyOn){registerReceiver(noisy,new IntentFilter(android.media.AudioManager.ACTION_AUDIO_BECOMING_NOISY),Context.RECEIVER_NOT_EXPORTED);noisyOn=true;}
        try{player.start();if(voiceSpeed()!=1f)player.setPlaybackParams(player.getPlaybackParams().setSpeed(voiceSpeed()));}catch(Exception ignored){}bindVoice(playingId);voiceTick();reportVoice();}
    private void pauseVoice(){if(player!=null){try{if(player.isPlaying())player.pause();}catch(Exception ignored){}}letGoOfAudio();bindVoice(playingId);ui.removeCallbacks(playTick);reportVoice();}
    /** Drag the waveform: the time follows your finger; letting go plays from there (or moves a paused one there). */
    private void seekVoice(VoiceCard vc,float f,boolean done){boolean active=vc.id.equals(playingId)&&player!=null;long len=vc.ms;
        if(active){try{if(player.getDuration()>0)len=player.getDuration();}catch(Exception ignored){}}
        if(!done){if(len>0)vc.time.setText(VoiceNotes.clock(Math.round(f*len)));return;}
        if(active){try{player.seekTo(Math.round(f*len));}catch(Exception ignored){}bindVoice(vc);reportVoice();return;}
        startVoice(vc.media,vc.message,f);}
    private void voiceTick(){ui.removeCallbacks(playTick);if(player==null||playingId.isEmpty())return;bindVoice(playingId);
        // Off screen, the card rests (the notification keeps its own time); it catches up on coming back.
        boolean playing;try{playing=player.isPlaying();}catch(Exception e){playing=false;}if(playing&&started)ui.postDelayed(playTick,50);}
    /** One ended: back to the start, and an unplayed voice message right after it from the same person plays next. */
    private void voiceEnded(String id){
        for(int i=0;i+1<voiceOrder.size();i++){if(!voiceOrder.get(i)[0].equals(id))continue;String[] next=voiceOrder.get(i+1);VoiceCard vc=voiceCards.get(next[0]);
            if(vc!=null&&!vc.outgoing&&next[2].equals(voiceOrder.get(i)[2])&&!VoiceNotes.played(this,next[0])&&adjacent(voiceOrder.get(i)[1],next[1])){startVoice(vc.media,vc.message,0f);bindVoice(id);return;}break;}
        stopAudio();bindVoice(id);}
    /** Whether two messages are next to each other in the chat (nothing said in between). */
    private boolean adjacent(String a,String b){View va=messageViews.get(a),vb=messageViews.get(b);if(va==null||vb==null||va.getParent()!=items||vb.getParent()!=items)return false;
        int ia=items.indexOfChild(va),ib=items.indexOfChild(vb);if(ia<0||ib<=ia)return false;
        for(int k=ia+1;k<ib;k++)if(messageViews.containsValue(items.getChildAt(k)))return false;return true;}
    private void letGoOfAudio(){if(focusRequest!=null)getSystemService(android.media.AudioManager.class).abandonAudioFocusRequest(focusRequest);
        if(noisyOn){try{unregisterReceiver(noisy);}catch(Exception ignored){}noisyOn=false;}}
    private void releaseVoice(){releaseVoice(true);}
    /** Lets go of the player; drop=true takes its notification and lock screen controls away too. */
    private void releaseVoice(boolean drop){ui.removeCallbacks(playTick);if(player!=null){try{player.release();}catch(Exception ignored){}player=null;}letGoOfAudio();if(drop)VoicePlayService.gone(this,voiceControls);}
    private void stopAudio(){String was=playingId;releaseVoice();playingId="";if(!was.isEmpty())bindVoice(was);}

    // Sharing into the app
    /** Text, photos, or files shared from another app: copied in, then a chat is chosen (or opened directly from Android's share sheet). */
    private boolean receiveShare(Intent intent){String action=intent==null?null:intent.getAction();if(!Intent.ACTION_SEND.equals(action)&&!Intent.ACTION_SEND_MULTIPLE.equals(action))return false;
        if(!new SessionVault(this).exists()){toast("Connect Message Center to Google Messages first.");return false;}
        CharSequence text=intent.getCharSequenceExtra(Intent.EXTRA_TEXT);incomingText=text==null?null:text.toString();List<Uri> uris=new ArrayList<>();
        if(Intent.ACTION_SEND.equals(action)){Uri u=intent.getParcelableExtra(Intent.EXTRA_STREAM,Uri.class);if(u!=null)uris.add(u);}
        else {ArrayList<Uri> list=intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM,Uri.class);if(list!=null)uris.addAll(list);}
        int before=uris.size();uris.removeIf(u->!safeIncoming(u));if(uris.size()<before)toast("Skipped a file that can't be shared from there.");
        String shortcut=intent.getStringExtra(Intent.EXTRA_SHORTCUT_ID);String target=shortcut!=null&&shortcut.startsWith("chat-")?shortcut.substring(5):"";
        // A song shared from a music app while the shared queue's on: add it to the queue (no text to anyone), or share it as usual.
        String song=incomingText;
        if(uris.isEmpty()&&target.isEmpty()&&song!=null&&!SharedQueue.chat(this).isEmpty()&&!SharedQueue.songLinks(song).isEmpty()){incomingText=null;incoming.clear();
            ui.post(()->menuSheet("Shared song",java.util.Arrays.asList("Add to the shared queue","Send it in a conversation"),java.util.Arrays.<Runnable>asList(
                ()->{int n=SharedQueue.addMine(this,song);toast(n==1?"Added to the queue":"Added "+n+" songs to the queue");},
                ()->{incomingText=song;folder=1;inbox();})));
            return true;}
        incoming.clear();
        decoder.execute(()->{List<Outgoing> copied=new ArrayList<>();String problem=null;for(Uri u:uris){try{copied.add(copyIn(u));}catch(Exception e){problem=e.getMessage();}}String p=problem;
            ui.post(()->{incoming.addAll(copied);if(p!=null)toast(p);if(!target.isEmpty()&&store.chat(target)!=null)thread(target);else{folder=1;inbox();}});});
        return true;}
    /** Your own song for the shared queue, pasted here (the link you copied is filled in): no text to anyone. */
    private void addToQueue(){EditText link=new EditText(this);link.setHint("Song link (Spotify, Apple Music, YouTube…)");link.setSingleLine(true);link.setInputType(android.text.InputType.TYPE_TEXT_VARIATION_URI|android.text.InputType.TYPE_CLASS_TEXT);
        try{android.content.ClipboardManager cm=getSystemService(android.content.ClipboardManager.class);android.content.ClipData clip=cm==null?null:cm.getPrimaryClip();
            CharSequence copied=clip!=null&&clip.getItemCount()>0?clip.getItemAt(0).getText():null;if(copied!=null&&!SharedQueue.songLinks(copied.toString()).isEmpty())link.setText(copied);}catch(Exception ignored){}
        android.widget.FrameLayout box=new android.widget.FrameLayout(this);box.setPadding(dp(22),dp(8),dp(22),0);box.addView(link);
        new AlertDialog.Builder(this).setTitle("Add a song").setMessage("It joins the queue as yours. Nobody gets a text.").setView(box)
            .setPositiveButton("Add",(d,w)->{int n=SharedQueue.addMine(this,link.getText().toString());toast(n==0?"That isn't a song link it knows.":n==1?"Added to the queue":"Added "+n+" songs to the queue");})
            .setNegativeButton("Cancel",null).show();}
    private boolean hasIncoming(){return !incoming.isEmpty()||(incomingText!=null&&!incomingText.isEmpty());}
    private void applyIncoming(){if(!hasIncoming()||composer==null)return;forwardingNow=false;outgoingChat=chatId;outgoing.addAll(incoming);incoming.clear();
        if(incomingText!=null){String now=composer.getText().toString();composer.setText(now.isEmpty()?incomingText:now+" "+incomingText);composer.setSelection(composer.getText().length());incomingText=null;}
        renderAttachments();updateComposeButton();}
    private View shareBanner(){LinearLayout card=row();card.setPadding(dp(18),dp(12),dp(10),dp(12));card.setBackground(shape(fab,18));
        int n=incoming.size();String verb=forwardingNow?"Forwarding":"Sharing";TextView t=text(n==0?(forwardingNow?"Forwarding • pick a conversation":"Pick a conversation to share to"):verb+" "+n+(n==1?" item":" items")+" • pick a conversation",15,onFab,true);card.addView(t,new LinearLayout.LayoutParams(0,-2,1));
        TextView cancel=text("Cancel",15,onFab,false);cancel.setPadding(dp(10),dp(4),dp(8),dp(4));cancel.setOnClickListener(v->{for(Outgoing o:incoming)o.file.delete();incoming.clear();incomingText=null;forwardingNow=false;inbox();});card.addView(cancel);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(dp(12),dp(4),dp(12),dp(8));card.setLayoutParams(lp);return card;}

    // Links
    boolean linkPreviewsOn(){return getSharedPreferences("paired",MODE_PRIVATE).getBoolean("link_previews",true);}
    /** Title and picture for the first link in a message, under its bubble; tap opens the link. */
    private View linkCard(String url,boolean outgoing,JSONObject m,Runnable shown){LinearLayout line=row();line.setGravity(outgoing?Gravity.END:Gravity.START);line.setVisibility(View.GONE);
        LinearLayout card=vertical();card.setBackground(shape(surface,18));card.setOutlineProvider(new ViewOutlineProvider(){@Override public void getOutline(View v,Outline o){o.setRoundRect(0,0,v.getWidth(),v.getHeight(),dp(18));}});card.setClipToOutline(true);
        int width=Math.round(getResources().getDisplayMetrics().widthPixels*0.66f);line.addView(card,new LinearLayout.LayoutParams(width,-2));
        LinkPreviews.Done fill=p->{card.removeAllViews();String image=p.optString("image");int iw=p.optInt("imageW"),ih=p.optInt("imageH");
            // Big pictures go on top; small ones (logos, square product shots under 300px) sit beside the title instead of being stretched.
            boolean hero=!image.isEmpty()&&iw>=300&&ih>=150,thumb=!image.isEmpty()&&!hero;int heroH=hero?Math.max(dp(110),Math.min(dp(190),Math.round(width*(float)ih/iw))):0;
            // The picture's space is there from the start (so nothing in the chat moves when it arrives), and a
            // picture already decoded is put straight in, so a redraw (a new message, a receipt) doesn't blink it.
            if(hero){ImageView img=new ImageView(this);img.setScaleType(ImageView.ScaleType.CENTER_CROP);img.setBackgroundColor(bg);card.addView(img,new LinearLayout.LayoutParams(-1,heroH));
                File pic=new File(image);Bitmap now=MediaCache.peekCover(pic,width,heroH);
                if(now!=null)img.setImageBitmap(now);
                else decoder.execute(()->{Bitmap b=MediaCache.decodeToCover(pic,width,heroH,false);img.post(()->{if(b!=null)img.setImageBitmap(b);else img.setVisibility(View.GONE);});});}
            LinearLayout body=row();body.setGravity(Gravity.CENTER_VERTICAL);body.setPadding(dp(14),dp(10),dp(14),dp(12));
            if(thumb){ImageView img=new ImageView(this);img.setScaleType(ImageView.ScaleType.CENTER_CROP);img.setBackground(shape(bg,10));
                img.setOutlineProvider(new ViewOutlineProvider(){@Override public void getOutline(View v,Outline o){o.setRoundRect(0,0,v.getWidth(),v.getHeight(),dp(10));}});img.setClipToOutline(true);
                LinearLayout.LayoutParams tl=new LinearLayout.LayoutParams(dp(56),dp(56));tl.setMarginEnd(dp(12));body.addView(img,tl);
                File pic=new File(image);Bitmap now=MediaCache.peekCover(pic,dp(56),dp(56));
                if(now!=null)img.setImageBitmap(now);else decoder.execute(()->{Bitmap b=MediaCache.decodeToCover(pic,dp(56),dp(56),false);if(b!=null)img.post(()->img.setImageBitmap(b));});}
            LinearLayout texts=vertical();TextView title=text(p.optString("title"),15,ink,true);title.setMaxLines(2);title.setEllipsize(TextUtils.TruncateAt.END);texts.addView(title);
            String desc=p.optString("description");if(!desc.isEmpty()&&!desc.equals(p.optString("title"))){TextView d=text(desc,13,ink,false);d.setAlpha(0.8f);d.setMaxLines(2);d.setEllipsize(TextUtils.TruncateAt.END);d.setPadding(0,dp(2),0,0);texts.addView(d);}
            String site=p.optString("site");TextView sv=text(site.isEmpty()?ChatText.domain(url):site,13,muted,false);sv.setPadding(0,dp(2),0,0);texts.addView(sv);
            // A song someone sent that has played on this phone since it came.
            if(!outgoing&&heardHere(url,m))sv.setText(sv.getText()+" \u00b7 \u2713 Heard");
            // A song from someone whose songs go to a YouTube playlist that didn't go in: a note only you see, with Try again.
            if(!outgoing){View yt=playlistNote(url,m);if(yt!=null)texts.addView(yt);}
            else if(!outgoing&&MusicApps.link(url)!=null&&MusicApps.hearable(MusicApps.link(url),null)&&MusicApps.peekName(this,url)==null)
                MusicApps.name(this,url,res->{if(heardHere(url,m)&&!sv.getText().toString().endsWith("Heard"))sv.setText(sv.getText()+" \u00b7 \u2713 Heard");});
            body.addView(texts,new LinearLayout.LayoutParams(0,-2,1));card.addView(body);card.setContentDescription("Link preview: "+p.optString("title")+". Tap to open, hold to copy or share.");
            View music=musicRow(url,m);if(music!=null)card.addView(music,new LinearLayout.LayoutParams(-1,-2));line.setVisibility(View.VISIBLE);if(shown!=null)shown.run();};
        card.setOnClickListener(v->{try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}catch(Exception e){toast("No browser is available.");}});
        // Holding the preview: the same choices as holding the link in the text (copy, share, open, the message's options).
        card.setOnLongClickListener(v->{linkSheet(url,m);return true;});
        JSONObject ready=LinkPreviews.peekSaved(this,url);if(ready!=null){if(!ready.optString("title").isEmpty())fill.done(ready);}else LinkPreviews.load(this,url,fill);
        return line;}
    /**
     * Under a song from someone who's on for YouTube playlists, when it didn't go in their playlist (no match,
     * or still failing after a couple of tries): says so, here on your phone only, and tapping tries again.
     * Nothing shows when it went in, or while it's on its way.
     */
    private View playlistNote(String url,JSONObject m){if(!YouTubePlaylists.ready(this)||MusicApps.link(url)==null)return null;JSONObject c=store.chat(m.optString("conversationID"));if(c==null)return null;
        String num=PairedProtocol.number(PairedProtocol.participant(c,m.optString("participantID")));if(num.isEmpty()||!YouTubePlaylists.on(this,num))return null;
        String pl=YouTubePlaylists.playlistName(this,num),st=YouTubePlaylists.status(this,url,pl);int tries=0;try{if(st.startsWith("waiting:"))tries=Integer.parseInt(st.substring(8));}catch(Exception ignored){}
        String say=st.equals("aside")?"\u26a0 Couldn\u2019t add this to your YouTube playlist \u00b7 Try again":tries>=2?"\u26a0 Not in your YouTube playlist yet \u00b7 Try now":"";
        if(say.isEmpty())return null;
        TextView t=text(say,12,muted,false);t.setPadding(0,dp(4),0,0);t.setContentDescription(say.substring(2)+". Only you see this. Tap to try again.");
        t.setOnClickListener(v->{YouTubePlaylists.retryOne(this,url,pl);t.setText("Trying again\u2026");t.setOnClickListener(null);});
        return t;}
    /** A song (or episode) link in this message has played on this phone since the message came (HeardSongs). */
    private boolean heardHere(String url,JSONObject m){MusicLinks.Link l=MusicApps.link(url);if(l==null)return false;JSONObject n=songName(url);
        return n!=null&&!n.optString("title").isEmpty()&&MusicApps.hearable(l,n)&&HeardSongs.heard(this,n.optString("title"),n.optString("artist"),PairedProtocol.time(m));}
    /**
     * Under a song's (album's, artist's, podcast's) preview: "Open in Spotify", found there even when
     * the link is from Apple Music or YouTube Music. The first tap asks which app you listen with.
     * The row's height is set from the start, so nothing in the chat moves when the match arrives.
     */
    private View musicRow(String url,JSONObject m){MusicLinks.Link link=MusicApps.link(url);if(link==null)return null;boolean podcast=MusicApps.podcast(link);
        if(MusicApps.off(this,podcast))return null;MusicLinks.App app=MusicApps.chosen(this,podcast);if(app!=null&&app==link.app)return null;
        JSONObject known=app==null?null:MusicApps.peek(this,url,app);if(known!=null&&known.optString("how").equals("none"))return null;
        // A YouTube Music playlist may be a podcast or just someone's playlist: the row waits until it's known.
        boolean unsure=link.app==MusicLinks.App.YOUTUBE_MUSIC&&link.kind==MusicLinks.Kind.SHOW&&known==null;if(unsure&&app==null)return null;
        int accent=chatSettings.theme(chatId).accent(dark);
        LinearLayout wrap=vertical();View rule=new View(this);rule.setBackgroundColor((muted&0x00ffffff)|0x33000000);wrap.addView(rule,new LinearLayout.LayoutParams(-1,Math.max(1,dp(0.5f))));
        if(unsure)wrap.setVisibility(View.GONE);
        LinearLayout r=row();r.setPadding(dp(14),0,dp(14),0);wrap.addView(r,new LinearLayout.LayoutParams(-1,dp(44)));
        ImageView icon=new ImageView(this);android.graphics.drawable.Drawable own=app!=null&&MusicApps.installed(this,app)?appIcon(app.pkg):null;
        if(own!=null)icon.setImageDrawable(own);else{icon.setImageResource(podcast?R.drawable.ic_mic:R.drawable.ic_play);icon.setImageTintList(ColorStateList.valueOf(accent));}
        LinearLayout.LayoutParams il=new LinearLayout.LayoutParams(dp(22),dp(22));il.setMarginEnd(dp(10));r.addView(icon,il);
        TextView label=text(app==null?"Open in…":"Open in "+app.label,14,accent,true);label.setSingleLine(true);label.setEllipsize(TextUtils.TruncateAt.END);r.addView(label,new LinearLayout.LayoutParams(0,-2,1));
        TextView how=text("",13,muted,false);how.setSingleLine(true);how.setPadding(dp(8),0,0,0);r.addView(how);
        JSONObject[] found={known};boolean[] openWhenFound={false};
        Runnable show=()->{if(app==null){how.setText("Choose app");r.setContentDescription("Open in your "+(podcast?"podcast":"music")+" app. Choose which one.");return;}
            JSONObject f=found[0];if(f!=null&&f.optString("how").equals("none")){wrap.setVisibility(View.GONE);return;}
            if(f!=null&&!f.optString("how").equals("error"))wrap.setVisibility(View.VISIBLE);
            String state=f==null?"Finding…":f.optString("how").equals("error")?"Tap to try again":MusicApps.how(f);
            // A link that turned out to be a podcast opens in your podcast app.
            MusicLinks.App opens=f!=null&&MusicLinks.App.named(f.optString("app"))!=null?MusicLinks.App.named(f.optString("app")):app;
            if(opens!=app){label.setText("Open in "+opens.label);android.graphics.drawable.Drawable its=MusicApps.installed(this,opens)?appIcon(opens.pkg):null;if(its!=null){icon.setImageTintList(null);icon.setImageDrawable(its);}}
            how.setText(state);r.setContentDescription("Open in "+opens.label+(state.isEmpty()?"":". "+state)+".");};
        show.run();
        Runnable lookUp=()->MusicApps.find(this,url,app,res->{found[0]=res;show.run();if(openWhenFound[0]){openWhenFound[0]=false;MusicLinks.App opens=MusicLinks.App.named(res.optString("app"));openMusic(res,opens!=null?opens:app);}});
        if(app!=null&&known==null)lookUp.run();
        r.setOnClickListener(v->{
            if(app==null){chooseMusicApp(podcast,chosen->{renderMessages(false);if(chosen!=null)MusicApps.find(this,url,chosen,res->openMusic(res,chosen));});return;}
            JSONObject f=found[0];
            if(f==null){openWhenFound[0]=true;return;}
            if(f.optString("how").equals("error")){found[0]=null;openWhenFound[0]=true;show.run();lookUp.run();return;}
            MusicLinks.App opens=MusicLinks.App.named(f.optString("app"));openMusic(f,opens!=null?opens:app);});
        r.setOnLongClickListener(v->{linkSheet(url,m);return true;});
        return wrap;}
    /** Opens what was found, if this screen is still the one in front (a slow lookup shouldn't jump into another app later). */
    private void openMusic(JSONObject found,MusicLinks.App app){if(!resumed)return;String how=found.optString("how");
        if(how.equals("none")){toast("Couldn't find this in "+app.label+".");return;}
        if(how.equals("error")){toast("Couldn't reach "+app.label+" to find this. Check the connection and try again.");return;}
        if(!MusicApps.open(this,found,app))toast("Couldn't open "+app.label+".");}
    private android.graphics.drawable.Drawable appIcon(String pkg){try{return getPackageManager().getApplicationIcon(pkg);}catch(Exception e){return null;}}
    /** Which app songs (or podcasts) open in: the ones on this phone first. */
    void chooseMusicApp(boolean podcast,java.util.function.Consumer<MusicLinks.App> then){List<String> labels=new ArrayList<>();List<Runnable> actions=new ArrayList<>();
        for(MusicLinks.App a:MusicApps.choices(this,podcast)){labels.add(a.label+(a.pkg.isEmpty()?" (on the web)":MusicApps.installed(this,a)?"":" (not on this phone)"));
            actions.add(()->{MusicApps.choose(this,podcast,a);if(then!=null)then.accept(a);});}
        labels.add(podcast?"Leave podcast links as they are":"Leave music links as they are");actions.add(()->{MusicApps.choose(this,podcast,null);if(then!=null)then.accept(null);});
        menuSheet(podcast?"Open podcasts in":"Open music in",labels,actions);}
    ScrollView settingsScroll;int pendingSettingsY;
    // A song pasted into a one-to-one chat goes as the same song on the other person's service.
    private LinearLayout musicNote;private TextView musicNoteText,musicUndo;private String musicChat="",musicFrom="",musicTo="",musicPending="",musicPendingApp="";
    private final java.util.Set<String> musicKept=new java.util.HashSet<>();private boolean sendAfterMusic;private final Runnable musicCheck=this::checkMusicInDraft;
    /**
     * A song link in the message box, from another service than the one this person uses (set in the
     * chat's details, or learned from the songs they send): it's swapped for the same song on theirs,
     * with Undo. Only an exact match is swapped in; otherwise the link goes as it is.
     */
    private void checkMusicInDraft(){if(composer==null||musicNote==null||!screen.equals("chat"))return;String id=chatId;
        String url=ChatText.firstUrl(composer.getText().toString());
        if(url.isEmpty()){musicKept.clear();musicFrom="";musicTo="";if(!sendAfterMusic)hideMusicNote();return;}
        if(url.equals(musicTo)||url.equals(musicPending)||musicKept.contains(url))return;
        if(!musicFrom.isEmpty()&&!composer.getText().toString().contains(musicTo)){musicFrom="";musicTo="";hideMusicNote();}
        MusicLinks.App from=MusicApps.musicService(url);if(from==null)return;
        JSONObject c=store.chat(id);JSONObject other=c==null?null:PairedProtocol.other(c);if(other==null)return;
        MusicLinks.App theirs=MusicApps.theirs(chatSettings,store,id);if(theirs==null||theirs==from)return;
        String name=PairedProtocol.firstName(other);musicPending=url;musicPendingApp=theirs.label;showMusicNote("Finding it on "+theirs.label+" for "+name+"\u2026",false);
        MusicApps.find(this,url,theirs,7000,res->{if(!url.equals(musicPending))return;musicPending="";
            boolean here=composer!=null&&screen.equals("chat")&&chatId.equals(id);
            String now=here?composer.getText().toString():"";int at=now.indexOf(url);
            if(here&&at>=0&&res.optString("how").equals("exact")&&!res.optString("url").isEmpty()){String to=res.optString("url");
                int sel=composer.getSelectionStart(),end=at+url.length();composer.getText().replace(at,end,to);
                if(sel>=end)composer.setSelection(Math.min(composer.length(),sel+to.length()-url.length()));
                musicFrom=url;musicTo=to;showMusicNote("Changed to "+theirs.label+" for "+name+": the same song",true);}
            // No exact match: never a link they can't use. The song's song.link page opens it in their app if it's there, and plays it anywhere if not.
            else if(here&&at>=0&&!res.optString("universal").isEmpty()&&musicFallback()){String to=res.optString("universal");
                int sel=composer.getSelectionStart(),end=at+url.length();composer.getText().replace(at,end,to);
                if(sel>=end)composer.setSelection(Math.min(composer.length(),sel+to.length()-url.length()));
                musicFrom=url;musicTo=to;showMusicNote("No exact "+theirs.label+" link, so it goes as a song.link page: "+name+" can open it in "+theirs.label+" if it's there, or play it anywhere",true);}
            else if(here&&at>=0)showMusicNote(res.optString("how").equals("error")?"Couldn't reach "+theirs.label+", so the link goes as it is":"Couldn't find an exact "+theirs.label+" link, so yours goes as it is",false);
            if(sendAfterMusic){sendAfterMusic=false;if(here)send();}});}
    /** Whether a song with no exact match goes as its song.link page (Settings → Apps; on unless turned off). */
    boolean musicFallback(){return getSharedPreferences("paired",MODE_PRIVATE).getBoolean("music_songlink",true);}
    private void showMusicNote(String text,boolean undo){if(musicNote==null)return;musicNoteText.setText(text);musicUndo.setVisibility(undo?View.VISIBLE:View.GONE);musicNote.setVisibility(View.VISIBLE);musicNote.setContentDescription(text);}
    private void hideMusicNote(){if(musicNote!=null)musicNote.setVisibility(View.GONE);}
    /** Back to the link as you pasted it (and it stays that way in this message). */
    private void undoMusic(){if(composer==null||musicTo.isEmpty())return;String now=composer.getText().toString();int at=now.indexOf(musicTo);
        musicKept.add(musicFrom);if(at>=0)composer.getText().replace(at,at+musicTo.length(),musicFrom);musicFrom="";musicTo="";hideMusicNote();}
    /** The music app the person in this chat uses: learned from the songs they send, or set here. */
    private String theirMusicLabel(String id){String set=chatSettings.theirMusic(id);if(set.equals("off"))return "off";
        MusicLinks.App manual=MusicLinks.App.named(set);if(manual!=null)return manual.label;
        MusicLinks.App known=MusicApps.theirs(chatSettings,store,id);return known==null?"not known yet":known.label+" (from songs they've sent)";}
    private void chooseTheirMusic(String id,String name){List<String> labels=new ArrayList<>();List<Runnable> actions=new ArrayList<>();
        MusicLinks.App learned=MusicLinks.App.named(chatSettings.learnedMusic(id));
        labels.add("Go by the songs they send"+(learned==null?"":" ("+learned.label+")"));actions.add(()->{chatSettings.setTheirMusic(id,"");details();});
        for(MusicLinks.App a:MusicLinks.App.values()){if(!a.music)continue;labels.add(a.label);actions.add(()->{chatSettings.setTheirMusic(id,a.name());details();});}
        labels.add("Don't change songs I send");actions.add(()->{chatSettings.setTheirMusic(id,"off");details();});
        menuSheet(name+"'s music app",labels,actions);}
        /** The settings screens (SettingsScreen draws them into this screen). */
    final SettingsScreen settingsScreen=new SettingsScreen(this);
    void openSettings(){settingsScreen.openSettings();}
    void openSettingsPage(String page){settingsScreen.openSettingsPage(page);}
    void settingsBack(){settingsScreen.settingsBack();}
    void settings(){settingsScreen.settings();}
    void reportProblem(String what){settingsScreen.reportProblem(what);}
    void addSettingRow(LinearLayout group,View row){settingsScreen.addSettingRow(group,row);}
    Dialog pickFontFor(String area,String label){return settingsScreen.pickFontFor(area,label);}
    void useFont(Uri uri){settingsScreen.useFont(uri);}
    /** Scrolls to y once the content has been laid out (scrolling before that is ignored). */
    void restoreScroll(ScrollView s,int y){if(y<=0)return;s.getViewTreeObserver().addOnGlobalLayoutListener(new android.view.ViewTreeObserver.OnGlobalLayoutListener(){int tries;
        @Override public void onGlobalLayout(){View c=s.getChildAt(0);if(c!=null&&c.getHeight()>0){s.scrollTo(0,y);s.getViewTreeObserver().removeOnGlobalLayoutListener(this);}else if(++tries>5)s.getViewTreeObserver().removeOnGlobalLayoutListener(this);}});}
    void signIn(){remember();new AlertDialog.Builder(this).setTitle("Connect on this phone").setMessage("Sign in to the Google account selected in Google Messages → Device pairing. The app keeps the Google session on this phone, encrypted with Android Keystore after pairing, and sends it only to Google.\n\nApprove the matching emoji in Google Messages when asked. A new pairing replaces this app's synced cache. Google may reject sign-in in an embedded browser; this test does not bypass that restriction.")
        .setNegativeButton("Cancel",null).setPositiveButton("Sign in",(d,w)->login()).show();}
    @android.annotation.SuppressLint("SetJavaScriptEnabled")
    private void login(){base("login");pairSubmitted=false;signedInPolls=0;loginSkips=0;header("Connect Google",()->{destroyLogin();inbox();});
        LinearLayout bar=row();loginAddress=text("Google sign-in • accounts.google.com",13,muted,false);loginAddress.setSingleLine(true);loginAddress.setEllipsize(android.text.TextUtils.TruncateAt.END);
        bar.addView(loginAddress,new LinearLayout.LayoutParams(0,-2,1));bar.addView(button("Continue ›",false,this::continueLogin));root.addView(bar);gap(root,8);
        setRecentsScreenshotEnabled(false);login=new WebView(this);login.getSettings().setJavaScriptEnabled(true);login.getSettings().setDomStorageEnabled(true);
        login.getSettings().setAllowFileAccess(false);login.getSettings().setAllowContentAccess(false);login.getSettings().setMixedContentMode(android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW);login.getSettings().setSafeBrowsingEnabled(true);
        CookieManager cm=CookieManager.getInstance();cm.setAcceptCookie(true);cm.setAcceptThirdPartyCookies(login,true);
        // Keep WebView's real user agent. No browser impersonation or SSL bypass.
        login.setWebViewClient(new WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest request){
                // Only top-level pages are restricted; Google's own frames inside a page must load or its buttons stop working.
                if(!request.isForMainFrame())return false;Uri u=request.getUrl();
                if(GoogleLogin.allowed(u.getScheme(),u.getHost()))return false;
                if(loginAddress!=null)loginAddress.setText("Blocked a non-Google page • "+(u.getHost()==null?u.getScheme():u.getHost()));return true;}
            @Override public void onPageFinished(WebView v,String url){Uri u=Uri.parse(url);
                if(loginAddress!=null&&!pairSubmitted)loginAddress.setText("Google sign-in • "+GoogleLogin.describe(u.getHost(),u.getPath()));
                if(GoogleLogin.isConfig(u.getScheme(),u.getHost(),u.getPath()))finishLogin();}
        });root.addView(login,new LinearLayout.LayoutParams(-1,0,1));
        cm.removeAllCookies(done->{if(login!=null){login.loadUrl(GoogleLogin.START);loginTimer.removeCallbacks(loginPoll);loginTimer.postDelayed(loginPoll,LOGIN_POLL_MS);}});
    }
    private boolean signedIn(){return GoogleLogin.signedIn(CookieManager.getInstance().getCookie("https://accounts.google.com"));}
    /** Moves on once Google has signed the account in, so optional prompts or a stalled redirect cannot block pairing. */
    private void pollLogin(){if(login==null||pairSubmitted)return;
        signedInPolls=signedIn()?signedInPolls+1:0;
        Uri u=Uri.parse(String.valueOf(login.getUrl()));boolean onConfig=GoogleLogin.isConfig(u.getScheme(),u.getHost(),u.getPath());
        if(onConfig&&signedInPolls>=GoogleLogin.STABLE_POLLS)finishLogin();
        else if(GoogleLogin.shouldSkipAhead(onConfig,signedInPolls,loginSkips)){loginSkips++;signedInPolls=0;loginAddress.setText("Signed in • skipping optional Google prompts…");login.loadUrl(GoogleLogin.CONFIG);}
        if(login!=null&&!pairSubmitted)loginTimer.postDelayed(loginPoll,LOGIN_POLL_MS);}
    private void continueLogin(){if(login==null||pairSubmitted)return;
        if(!signedIn()){toast("Google hasn't finished signing you in yet. Finish the current step, or go back and start again.");return;}
        loginAddress.setText("Signed in • continuing to pairing…");login.loadUrl(GoogleLogin.CONFIG);}
    private void finishLogin(){if(pairSubmitted||login==null)return;CookieManager cm=CookieManager.getInstance();
        try{JSONObject cookies=new JSONObject();for(String origin:new String[]{"https://accounts.google.com","https://www.google.com","https://messages.google.com"}){
            String raw=cm.getCookie(origin);if(raw==null)continue;for(String pair:raw.split(";")){int eq=pair.indexOf('=');if(eq>0){String key=pair.substring(0,eq).trim();if(GoogleLogin.cookieAllowed(key))cookies.put(key,pair.substring(eq+1));}}}
            if(cookies.has("SID")&&cookies.has("SAPISID")){pairSubmitted=true;loginTimer.removeCallbacks(loginPoll);PairedService.pair(PairedActivity.this,cookies.toString());destroyLogin();pairing();}
        }catch(Exception e){pairSubmitted=true;loginTimer.removeCallbacks(loginPoll);error("Google sign-in could not be completed. Go back and try again.");}
    }
    private void destroyLogin(){loginTimer.removeCallbacks(loginPoll);loginAddress=null;getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);setRecentsScreenshotEnabled(true);if(login!=null){login.stopLoading();((ViewGroup)login.getParent()).removeView(login);login.destroy();login=null;}}
    private void askNotifications(){if(checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED && !getSharedPreferences("paired",MODE_PRIVATE).getBoolean("asked_notifications",false)){getSharedPreferences("paired",MODE_PRIVATE).edit().putBoolean("asked_notifications",true).apply();requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},101);}}
    private void pairing(){base("pair");header("Pair this phone",null);connection();String emoji=PairedService.emoji();shownEmoji=emoji;TextView symbol=text(emoji.isEmpty()?"…":emoji,72,ink,false);symbol.setGravity(Gravity.CENTER);root.addView(symbol);gap(root,16);
        note(root,"Open Google Messages → Device pairing and approve the matching emoji. Return here afterward.\n\nIf Google reports no device, check that Device pairing uses the same Google account you just signed into.");root.addView(button("Open Google Messages",true,this::openGoogle));gap(root,8);root.addView(button("Back to inbox",false,this::inbox));}
    void openGoogle(){Intent intent=getPackageManager().getLaunchIntentForPackage("com.google.android.apps.messaging");if(intent!=null)startActivity(intent);else toast("Google Messages is not installed.");}
    @Override protected void onDestroy(){if(RecipeLook.watcher!=null&&RecipeLook.watcher==recipeWatcher)RecipeLook.watcher=null;if(PhotoGrab.watcher!=null&&PhotoGrab.watcher==photoWatcher)PhotoGrab.watcher=null;translationEpoch.incrementAndGet();ui.removeCallbacks(autoVisibleTranslations);ui.removeCallbacks(translationRedraw);cancelOutgoingTranslation();stopInline();if(drafts!=null)drafts.prefs().unregisterOnSharedPreferenceChangeListener(draftChanged);destroyLogin();cancelRecording();stopAudio();decoder.shutdownNow();super.onDestroy();}
}
