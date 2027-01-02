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

/**
 * The settings screens (the main page, each page's rows, settings search, fonts, chat heads and
 * the unread pill's setup), moved out of PairedActivity, which hosts them: host is the screen they
 * draw into, and everything they use there is reached through it.
 */
final class SettingsScreen {
    final PairedActivity host;
    SettingsScreen(PairedActivity host) { this.host = host; }

/** Which settings page is showing: "" for the main page, else messages, media, notifications, automation, appearance, apps, connection or data. */
    String settingsPage="",settingsQuery="",settingsShown=null;boolean keepSettingsPage;
    /** While searching settings: what was typed (rows that don't match aren't added), and the page being searched. */
    String settingsFilter,settingsFilterPage="";final List<View[]> settingsGroups=new ArrayList<>();
    static final String[] SETTINGS_PAGES={"messages","translation","media","notifications","automation","appearance","apps","connection","data"};
    static String settingsTitle(String page){switch(page){case "messages":return "Messages";case "translation":return "Translation";case "media":return "Photos & media";case "notifications":return "Notifications";
        case "automation":return "Automation";case "appearance":return "Appearance";case "apps":return "Apps";case "connection":return "Connection";case "data":return "Data & about";default:return "Settings";}}
    /** Words people might search for that a setting's own words don't say. */
    static String settingKeywords(String title){switch(title){case "Theme":return "dark light black mode night colors";case "Text size":return "font bigger smaller larger";case "Font":return "typeface custom upload ttf otf letters fonts";case "Floating chats":return "bubbles chat heads see-through transparent overlay float";case "Upload a font":return "typeface custom ttf otf letters fonts";case "Unread count":return "badge number total inbox";case "Chat color":return "theme bubble colour all chats every conversation";case "Calls in chats":return "phone call log duration missed";
        case "Language packs on mobile data":return "translation language pack download mobile data cellular wifi wi-fi metered";
        case "Translation quality":return "translation translator offline model stronger better natural accurate download language";case "Translate incoming messages":return "translation receive received automatic detect language english spanish";case "Read messages in":return "translation reading language incoming";case "Undo send":return "unsend delay take back cancel";case "Typing indicators":return "typing privacy";case "Read receipts":return "seen read privacy";case "Pause read receipts here":return "location address saved places seen privacy";case "Bubbles":return "floating chat heads";
        case "Busy auto-reply":return "away driving automatic reply";case "Notifications":return "sound vibration alerts";case "Background activity":return "battery optimization";
        case "Quiet places":return "location work office school gym flash handle peek silent quiet place side panel";case "YouTube playlists":return "youtube music playlist songs friends automatic add apps script";case "Widget order":return "home screen widget unread pinned newest first sort";case "Widget message text":return "home screen widget preview privacy hide messages";case "Side panel":return "edge swipe panels sidebar handle drawer unread pinned chats conversations quick reply overlay float";case "Show unread count":return "side panel handle badge number unread";case "Hide pop-up banners":return "banner heads-up pop up popup notification side panel shade quiet";case "Missed messages":return "side panel handle green missed unread question reply reminder remind dismiss bubble week";case "Peek at new texts":return "side panel handle peek preview new message slide";case "Side panel position":return "side panel handle move drag place edge left right";
        case "Back up app data":return "backup export save";case "Restore from a backup":return "import backup";case "Photo quality":return "pictures compress size";case "GIF search":return "gifs giphy tenor animated search keyboard";case "Catch-me-up summaries":return "summary summarize summarise recap tldr catch up ai gemma unread group";
        case "Video quality":return "compress size";case "Hide Google Messages' copy":return "duplicate double twice two notifications google messages";case "Music app":return "spotify apple youtube tidal deezer amazon soundcloud song songs convert links open in";case "Podcast app":return "pocket casts antennapod podcast addict show episode";case "Maps app for addresses":return "google maps waze directions";case "Calendar app for dates":return "event schedule";case "What notifications show":return "privacy preview";case "On the lock screen":return "lock screen locked preview privacy hide unlock";default:return "";}}
    /** Opens settings at the main page, from anywhere. */
    void openSettings(){settingsPage="";settingsQuery="";settings();}
    void openSettingsPage(String page){settingsPage=page;settingsQuery="";keepSettingsPage=true;settings();}
    /** Back from a settings page (or a search) to the main page; from the main page to the inbox. */
    void settingsBack(){if(!settingsPage.isEmpty()||!settingsQuery.isEmpty()){settingsPage="";settingsQuery="";settings();}else host.inbox();}
    /** Draws the settings page that's showing (and keeps your place on it when it's redrawn after a change). */
    void settings(){if(!host.screen.equals("settings")&&!keepSettingsPage){settingsPage="";settingsQuery="";}keepSettingsPage=false;
        String shown=settingsPage+"|"+(settingsQuery.isEmpty()?"":"search");
        int keep=host.screen.equals("settings")&&host.settingsScroll!=null&&shown.equals(settingsShown)?host.settingsScroll.getScrollY():host.pendingSettingsY;host.pendingSettingsY=0;settingsShown=shown;
        host.remember();host.base("settings");host.header(settingsTitle(settingsPage),this::settingsBack);
        if(settingsPage.isEmpty()||settingsPage.equals("connection"))host.connection();
        ScrollView sc=new ScrollView(host);host.settingsScroll=sc;LinearLayout content=host.vertical();content.setPadding(host.dp(4),0,host.dp(4),host.dp(32));sc.addView(content);host.root.addView(sc,new LinearLayout.LayoutParams(-1,0,1));
        if(settingsPage.isEmpty()){EditText search=host.input("Search settings");search.setSingleLine(true);search.setText(settingsQuery);search.setSelection(search.length());search.setContentDescription("Search settings");
            LinearLayout.LayoutParams sl=new LinearLayout.LayoutParams(-1,-2);sl.setMargins(0,host.dp(2),0,host.dp(6));content.addView(host.clearable(search),sl);
            LinearLayout body=host.vertical();content.addView(body,new LinearLayout.LayoutParams(-1,-2));settingsHome(body);
            search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int b,int c){}public void onTextChanged(CharSequence s,int a,int b,int c){}
                public void afterTextChanged(Editable e){settingsQuery=e.toString();settingsShown=settingsPage+"|"+(settingsQuery.isEmpty()?"":"search");body.removeAllViews();settingsHome(body);}});}
        else settingsPageRows(settingsPage,content);
        if(settingsQuery.isEmpty())host.keyboardDown();
        host.restoreScroll(sc,keep);}
    /** The main page: who you're connected as, then each page with what's set there; or, while searching, the settings that match. */
    void settingsHome(LinearLayout body){String q=settingsQuery.trim();
        if(!q.isEmpty()){settingsFilter=q;int before=body.getChildCount();
            for(String page:SETTINGS_PAGES){settingsFilterPage=settingsTitle(page);settingsGroups.clear();settingsPageRows(page,body);
                for(View[] g:settingsGroups)if(((LinearLayout)g[1]).getChildCount()==0){body.removeView(g[0]);body.removeView(g[1]);}}
            settingsFilter=null;settingsFilterPage="";settingsGroups.clear();
            if(body.getChildCount()==before){TextView none=host.text("No settings match “"+q+"”.",15,host.muted,false);none.setGravity(Gravity.CENTER);none.setPadding(host.dp(24),host.dp(32),host.dp(24),host.dp(24));body.addView(none);}
            return;}
        android.content.SharedPreferences prefs=host.getSharedPreferences("paired",android.content.Context.MODE_PRIVATE);
        // Who this is connected as.
        LinearLayout hero=host.row();hero.setPadding(host.dp(16),host.dp(16),host.dp(16),host.dp(16));hero.setBackground(host.shape(host.pageCard(),24));hero.setElevation(host.dp(2));host.pressDim(hero);
        ImageView logo=host.menuChip(R.drawable.ic_chat,host.BLUE);logo.setPadding(host.dp(11),host.dp(11),host.dp(11),host.dp(11));logo.setBackground(host.shape(host.BLUE,16));hero.addView(logo,new LinearLayout.LayoutParams(host.dp(52),host.dp(52)));
        LinearLayout who=host.vertical();who.setPadding(host.dp(14),0,host.dp(4),0);who.addView(host.text("Message Center",18,host.ink,true));
        TextView state=host.text(PairedService.status(host),13,host.muted,false);state.setPadding(0,host.dp(2),0,0);who.addView(state);TextView version=host.text("Version "+BuildConfig.VERSION_NAME,12,host.muted,false);version.setPadding(0,host.dp(2),0,0);who.addView(version);
        hero.addView(who,new LinearLayout.LayoutParams(0,-2,1));hero.addView(host.text("›",20,host.muted,false));hero.setContentDescription("Connection: "+PairedService.status(host));hero.setOnClickListener(v->openSettingsPage("connection"));
        LinearLayout.LayoutParams hl=new LinearLayout.LayoutParams(-1,-2);hl.setMargins(host.dp(1),host.dp(8),host.dp(1),host.dp(6));body.addView(hero,hl);
        // Each page, with a word on what's set there.
        String typing=prefs.getBoolean("send_typing",true)?"Typing shown":"Typing hidden",undo=host.undoSendOn()?"undo send "+host.undoSendSeconds()+" s":"no undo send";
        LinearLayout pages=settingsGroup(body,null);
        settingRow(pages,R.drawable.ic_chat,0xff3b82f6,"Messages",typing+" · "+undo+" · suggested replies, effects, previews",null,()->openSettingsPage("messages"));
        String reading=host.chatSettings.readLanguage();
        settingRow(pages,R.drawable.ic_translate,0xff3b82f6,"Translation",reading.isEmpty()?"Incoming messages · off":"Incoming messages · read in "+Translation.label(reading),null,()->openSettingsPage("translation"));
        settingRow(pages,R.drawable.ic_gallery,0xfff59e0b,"Photos & media","Photos "+PhotoQuality.label(host.photoQuality()).toLowerCase(Locale.ROOT)+" · videos "+PhotoQuality.label(host.videoQuality()).toLowerCase(Locale.ROOT)+" · text in pictures "+(PhotoText.enabled(host)?"on":"off"),null,()->openSettingsPage("media"));
        boolean allowed=host.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED;int nudge=Nudges.minutes(host);
        settingRow(pages,R.drawable.ic_bell,0xff8b5cf6,"Notifications",(allowed?NotificationPrivacy.label(NotificationPrivacy.mode(host)):"Off")+" · "+(nudge<=0?"no reminders":"reminders every "+(nudge==60?"hour":(nudge/60)+" hours"))+" · alerts, bubbles",null,()->openSettingsPage("notifications"));
        long arUntil=PairedService.autoReplyUntil(host);int arrivals=Arrivals.all(host).size();
        settingRow(pages,R.drawable.ic_bolt,0xff14b8a6,"Automation",(arUntil>System.currentTimeMillis()?"Busy reply on":"Busy reply off")+" · "+(arrivals>0?arrivals+" arrival "+(arrivals==1?"text":"texts"):"arrival texts")+" · codes",null,()->openSettingsPage("automation"));
        String themeMode=prefs.getString("theme","system");
        settingRow(pages,R.drawable.ic_palette,0xffec4899,"Appearance",(themeMode.equals("light")?"Light":themeMode.equals("dark")?"Dark":themeMode.equals("black")?"Black":"Matches phone")+" · text "+host.scaleLabel(host.textScale).toLowerCase(Locale.ROOT)+" · chat color"+(Fonts.has(host)?" · "+Fonts.inUse(host):""),null,()->openSettingsPage("appearance"));
        MusicLinks.App music=MusicApps.chosen(host,false);
        settingRow(pages,R.drawable.ic_apps,0xff0ea5e9,"Apps",(music!=null?"Music in "+music.label+" · podcasts":"Music, podcasts")+", maps & calendar",null,()->openSettingsPage("apps"));
        boolean restricted=host.batteryRestricted();
        settingRow(pages,R.drawable.ic_link,0xff22c55e,"Connection",restricted?"Background activity needs your OK":"Reconnect, pair again, background activity",null,()->openSettingsPage("connection"));
        settingRow(pages,R.drawable.ic_backup,0xff64748b,"Data & about","Back up, restore, report a problem, updates",null,()->openSettingsPage("data"));}
    /** One settings page's rows (also used, filtered, by search). */
    void settingsPageRows(String page,LinearLayout content){android.content.SharedPreferences prefs=host.getSharedPreferences("paired",android.content.Context.MODE_PRIVATE);
        switch(page){
        case "messages":{LinearLayout g=settingsGroup(content,"While you chat");
            settingSwitch(g,R.drawable.ic_keyboard,0xff3b82f6,"Typing indicators","Let others see when you're typing",prefs.getBoolean("send_typing",true),on->prefs.edit().putBoolean("send_typing",on).apply());
            int phone=host.chatSettings.phoneReceipts();
            settingRow(g,R.drawable.ic_eye,0xff6366f1,"Read receipts","Chosen per chat: ⋮ in the chat, or its Details",null,()->new AlertDialog.Builder(host).setTitle("Read receipts")
                .setMessage("Off for every chat unless you turn them on for that chat (⋮ in the chat, or tap its name at the top for Details). When on, opening the chat here marks it read on your phone and Google Messages sends a receipt. When off, the chat isn't marked read, so it stays unread in Google Messages.\n\nGoogle Messages' own \"Send read receipts\" setting: "+(phone==1?"on.":phone==0?"off, so no receipts are sent for any chat.":"not reported yet.")+"\n\nPins and chat themes are kept in this app only; pinning here doesn't change Google Messages.").setPositiveButton("OK",null).show());
            List<String> receiptPlaces=QuietPlaces.names(host,QuietPlaces.RECEIPTS);
            settingRow(g,R.drawable.ic_place,0xff6366f1,"Pause read receipts here","Choose saved places where Message Center skips read receipts",
                receiptPlaces.isEmpty()?"Off":QuietPlaces.receiptsBlind(host)?"Paused everywhere: location is off or not allowed all the time":String.join(", ",receiptPlaces),()->host.receiptPlaces(this::settings));
            settingRow(g,R.drawable.ic_undo,0xfff97316,"Undo send","How long you have to take a message back after tapping send",host.undoSendOn()?host.undoSendSeconds()+(host.undoSendSeconds()==1?" second":" seconds"):"Off",host::chooseUndoSend);
            settingSwitch(g,R.drawable.ic_sparkle,0xffa855f7,"Suggested replies","Replies to tap above the message box, worked out on this phone",host.smartRepliesOn(),on->prefs.edit().putBoolean("smart_replies",on).apply());
            settingRow(g,R.drawable.ic_sparkle,0xffa855f7,"Catch-me-up summaries","A few lines on what was said in a chat, written on this phone",SummaryModel.ready(host)?"Ready":SummaryModel.pending(host)?"Downloading":"Not downloaded",host::summarySettings);
            settingRow(g,R.drawable.ic_send,0xff0ea5e9,"Quick replies","Saved phrases above the message box",host.quickRepliesOn()?host.quickReplies().size()+" saved":"Off",host::editQuickReplies);
            TaskApps.App taskApp=TaskApps.chosen(host);
            settingRow(g,R.drawable.ic_task,0xff10b981,"Tasks","Where a message goes when you tap Task (long-press the message)",taskApp==null?"Not chosen":taskApp.label,()->host.chooseTaskApp(null));
            settingSwitch(g,R.drawable.ic_car,0xff64748b,"Say when a reply was spoken","Replies you dictate in Android Auto end with “— sent by voice”, so typos make sense",PairedService.voiceNoteOn(host),on->prefs.edit().putBoolean("voice_note",on).apply());
            LinearLayout show=settingsGroup(content,"What chats show");
            settingSwitch(show,R.drawable.ic_sparkle,0xffa855f7,"Message effects","Balloons, Slam, invisible ink and other effects iPhones send, and phrases like “Happy birthday”",host.effectsOn(),on->prefs.edit().putBoolean("message_effects",on).apply());
            settingSwitch(show,R.drawable.ic_link,0xff14b8a6,"Link previews","Only for contacts and chats you've written in",host.linkPreviewsOn(),on->prefs.edit().putBoolean("link_previews",on).apply());
            settingSwitch(show,R.drawable.ic_call,0xff22c55e,"Calls in chats","A line for each call with the person and how long it lasted. Only on this phone, never sent",host.callsOn(),on->{
                prefs.edit().putBoolean("show_calls",on).apply();if(on&&host.checkSelfPermission(Manifest.permission.READ_CALL_LOG)!=PackageManager.PERMISSION_GRANTED)host.requestPermissions(new String[]{Manifest.permission.READ_CALL_LOG},host.CALL_LOG_PERMISSION);});
            settingSwitch(show,R.drawable.ic_tag,0xfff59e0b,"Separate promotions","Texts from businesses and short codes go in Promotions",host.promotionsSeparate(),on->prefs.edit().putBoolean("promotions_separate",on).apply());
            settingRow(show,R.drawable.ic_archive,0xff2e7d5b,"Swipe actions","What swiping a chat in the list does",
                "\u2190 "+PairedActivity.swipeName(host.swipeAction(true),true)+" \u00b7 "+PairedActivity.swipeName(host.swipeAction(false),true)+" \u2192",()->host.chooseSwipes(this::settings));
            if(!Avatars.canUsePhonePhotos(host))settingRow(show,R.drawable.ic_contact,0xff22c55e,"Use names and photos from contacts","Full first names (like \"Hannah Kay\") and contact photos",null,()->{if(host.shouldShowRequestPermissionRationale(Manifest.permission.READ_CONTACTS)||!prefs.getBoolean("asked_contacts",false)){prefs.edit().putBoolean("asked_contacts",true).apply();host.requestPermissions(new String[]{Manifest.permission.READ_CONTACTS},host.CONTACTS_PERMISSION);}
                else host.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+host.getPackageName())));});
            break;}
        case "translation":{String read=host.chatSettings.readLanguage(),last=host.chatSettings.lastReadLanguage();
            LinearLayout engine=settingsGroup(content,"Translator");host.qualityStatusView=settingRow(engine,R.drawable.ic_translate,0xff8b5cf6,"Translation quality",QualityTranslation.status(host),null,host::qualitySettings);host.ui.removeCallbacks(host.qualitySettingsTick);host.ui.postDelayed(host.qualitySettingsTick,1500);
            LinearLayout receive=settingsGroup(content,"Messages I receive");
            settingSwitch(receive,R.drawable.ic_translate,0xff3b82f6,"Translate incoming messages","For every chat. Detects the language automatically.",!read.isEmpty(),on->{host.setReadingLanguage(on?(last.isEmpty()?Translation.defaultLanguage(host):last):"");settings();});
            if(!read.isEmpty())settingRow(receive,R.drawable.ic_eye,0xff3b82f6,"Read messages in","Other languages appear translated inside the message bubble",Translation.label(read),()->host.languagePicker("Read messages in",read,false,false,code->{host.setReadingLanguage(code);settings();}));
            settingSwitch(engine,R.drawable.ic_download,0xff10b981,"Language packs on mobile data","Off: they wait for Wi-Fi, or you're asked. Each is about 20–40 MB.",Translation.mobileData(host),on->{Translation.setMobileData(host,on);settings();});
            if(settingsFilter==null){host.note(content,read.isEmpty()?"Received messages appear as written. You can still translate a message by long-pressing it.":"Applies to all chats. Tap Show original to see the original message. Translation runs on this phone; language packs download once.");
                host.note(content,"To translate messages you send, choose a Sending language in that chat's Details. Each chat can have its own language.");}
            break;}
        case "media":{LinearLayout send=settingsGroup(content,"What you send");
            settingRow(send,R.drawable.ic_gallery,0xfff59e0b,"Photo quality","Photos prepare on this phone while you type",PhotoQuality.label(host.photoQuality()),host::choosePhotoQuality);
            settingRow(send,R.drawable.ic_videocam,0xffef4444,"Video quality",VideoPlan.describe(host.videoQuality()),PhotoQuality.label(host.videoQuality()),host::chooseVideoQuality);
            settingRow(send,R.drawable.ic_gif,0xff8b5cf6,"GIF search","Search GIPHY with the GIF button beside ⊕. What you search for goes to GIPHY",!GifSearch.ownKey(host).isEmpty()?"Your key":GifSearch.builtIn()?"On":"Not set up",()->host.gifKey(false));
            settingRow(send,R.drawable.ic_file,0xff64748b,"Saved attachments","Queued photos and videos survive closing the app; unconfirmed sends wait for review",String.valueOf(new MediaOutbox(host).all().size()),host::savedAttachments);
            LinearLayout get=settingsGroup(content,"What you receive");
            settingSwitch(get,R.drawable.ic_download,0xff3b82f6,"Download full-quality photos","Off shows previews only and uses less data",host.fullPhotos(),on->prefs.edit().putBoolean("full_photos",on).apply());
            long keptBytes=0;java.io.File[] keptFiles=MediaCache.kept(host).listFiles();if(keptFiles!=null)for(java.io.File f:keptFiles)keptBytes+=f.length();
            settingRow(get,R.drawable.ic_gallery,0xfff59e0b,"Downloaded photos & videos","Kept full size on this phone for 30 days after they download. Then a small preview stays in the chat, and a tap downloads it again (if Google or your phone still has it).",android.text.format.Formatter.formatShortFileSize(host,keptBytes),null);
            settingSwitch(get,R.drawable.ic_search,0xff8b5cf6,"Search text in pictures","Reads printed English text in downloaded photos, on this phone (open-source Tesseract)",PhotoText.enabled(host),on->{prefs.edit().putBoolean("photo_text",on).apply();if(on)PhotoText.indexDownloaded(host,true);else PhotoText.clear(host);host.searchedFor="";});
            int indexed;try(PhotoText index=new PhotoText(host)){indexed=index.count();}
            settingRow(get,R.drawable.ic_refresh,0xff14b8a6,"Scan downloaded pictures","Includes older pictures already downloaded here; does not download remote photos",indexed+" indexed",()->{PhotoText.indexDownloaded(host,true);host.toast("Indexing downloaded pictures. Search results update as they finish.");});
            break;}
        case "notifications":{LinearLayout alerts=settingsGroup(content,null);
            boolean allowed=host.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED;
            settingRow(alerts,R.drawable.ic_bell,0xff8b5cf6,"Notifications",allowed?"Sound, vibration and per-chat options":"Turn on to hear about new messages",allowed?"On":"Off",()->{if(!allowed)host.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},101);else host.startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,host.getPackageName()));});
            String shows=NotificationPrivacy.mode(host);
            int ownChats=NotificationPrivacy.ownCount(host);String ownNote=ownChats==0?" Change it for one chat in its Details.":" "+ownChats+(ownChats==1?" chat has":" chats have")+" its own (in Details).";
            settingRow(alerts,R.drawable.ic_eye,0xff6366f1,"What notifications show",(shows.equals(NotificationPrivacy.ALL)?"Who it's from and what they said.":shows.equals(NotificationPrivacy.NAME)?"Who it's from, not what they said.":"Just “New message”. Bubbles are off, since they show who it is.")+ownNote,NotificationPrivacy.label(shows),()->{
                List<String> labels=java.util.Arrays.asList("Name and message","Name only","Nothing (just “New message”)");String[] values={NotificationPrivacy.ALL,NotificationPrivacy.NAME,NotificationPrivacy.NONE};List<Runnable> actions=new ArrayList<>();
                for(String v:values)actions.add(()->{NotificationPrivacy.set(host,v);PairedService.refreshChatNotifications(host);if(host.screen.equals("settings"))settings();});
                host.menuSheet("What notifications show",labels,actions);});
            String lock=NotificationPrivacy.lockMode(host);
            settingRow(alerts,R.drawable.ic_lock,0xff0ea5e9,"On the lock screen",lock.equals(NotificationPrivacy.NAME)?"Who it's from, not what they said, until you unlock.":lock.equals(NotificationPrivacy.NONE)?"Just “New message” until you unlock.":"Shows the same as when your phone is unlocked.",NotificationPrivacy.lockLabel(lock),()->{
                List<String> labels=java.util.Arrays.asList("Same as when unlocked","Name only","Nothing (just “New message”)");String[] values={NotificationPrivacy.SAME,NotificationPrivacy.NAME,NotificationPrivacy.NONE};List<Runnable> actions=new ArrayList<>();
                for(String v:values)actions.add(()->{NotificationPrivacy.setLockMode(host,v);PairedService.refreshChatNotifications(host);if(host.screen.equals("settings"))settings();});
                host.menuSheet("While your phone is locked, notifications show",labels,actions);});
            settingSwitch(alerts,R.drawable.ic_notification,0xff22c55e,"Hide Google Messages' copy",
                NowPlayingAccess.live==null?"Needs notification access (Settings › Apps › Special access) to clear Google Messages' duplicate notification.":"Once a text is here, its Google Messages notification is cleared. If it isn't here yet, Google's stays. Kept in the car."+(GoogleCopies.cleared>0?" Cleared "+GoogleCopies.cleared+" since the app started.":""),
                GoogleCopies.on(host),on->GoogleCopies.set(host,on));
            boolean heads=ChatHeads.on(host);
            boolean floatingOff=ChatHeads.off(host);
            settingRow(alerts,R.drawable.ic_chat,0xff14b8a6,"Floating chats",floatingOff?"The side panel's handle shows who's waiting instead":heads?"How see-through they are at each step is below":"Chats that float over other apps. Chat heads can be see-through instead",floatingOff?"Off":heads?"Chat heads":"Android's bubbles",this::chooseFloatingStyle);
            settingRow(alerts,R.drawable.ic_notification,0xff64748b,"Hide \"Message Center is running\"","Android requires it while connected. Turn it off and messages still arrive; you're told if the connection drops.",null,()->{try{host.startActivity(PairedService.channelSettings(host,PairedService.RUNNING));}catch(Exception e){host.openAppSettings();}});
            if(heads)chatHeadSettings(content);
            LinearLayout words=settingsGroup(content,"Alerts that get through");
            String keywords=prefs.getString("alert_keywords","");
            settingRow(words,R.drawable.ic_search,0xfff59e0b,"Keyword alerts","Notify for these words, even in muted chats",keywords.isEmpty()?"None":keywords,host::editKeywords);
            String mentionNames=prefs.getString("mention_name","");
            settingRow(words,R.drawable.ic_at,0xff3b82f6,"Mention alerts","Notify when someone @mentions you",mentionNames.isEmpty()?"Off":"@"+mentionNames,host::editMentionNames);
            LinearLayout remind=settingsGroup(content,"Reminders");
            // The unread side panel: a handle on the screen's edge, over any app.
            boolean edgeOn=EdgePanel.enabled(host),overlay=EdgePanel.overlayAllowed(host);
            settingSwitch(remind,R.drawable.ic_chat,0xff8b5cf6,"Side panel","A slim handle on the screen, over any app. Swipe in to see your chats, pinned first, and reply. While it's on, new messages show here instead of popping up as banners (they still sound, and wait in the notification shade; in the car they pop up for Android Auto).",edgeOn,on->{
                EdgePanel.setEnabled(host,on);if(on&&!EdgePanel.overlayAllowed(host)){host.toast("Allow Message Center to display over other apps for the side panel.");askOverlay();}settings();});
            if(edgeOn){
                if(!overlay)settingRow(remind,R.drawable.ic_chat,0xffef4444,"Show above other apps","The side panel needs this to appear over your other apps","Allow",this::askOverlay);
                settingRow(remind,R.drawable.ic_settings,0xff64748b,"Keep it on when the app's closed","If the handle disappears after you swipe Message Center away, your phone is closing it. In App info › Battery, allow background activity (Unrestricted) and auto launch, if your phone has it; you can also lock Message Center in Recents.",
                    host.batteryRestricted()?"Allow":"Open App info",()->{if(host.batteryRestricted())host.allowBackground();else host.openAppSettings();});
                settingSwitch(remind,R.drawable.ic_bell,0xff16a34a,"Missed messages","The handle turns green (or your color) while anything from the past week is waiting on you: unread, or the last word is theirs and you haven't replied or reacted. Groups too. It's under Missed at the top of the panel until you answer or tap its ×. Long-press a chat in the panel to be reminded later.",EdgeReminders.missed(host),on->{host.getSharedPreferences("paired",android.content.Context.MODE_PRIVATE).edit().putBoolean(EdgeReminders.MISSED,on).apply();EdgePanel.refresh(host);});
                settingSwitch(remind,R.drawable.ic_eye,0xfff59e0b,"Peek at new texts","The handle slides out the name and first words of a new text for a few seconds. Not while your phone is locked, or when notifications hide the message.",EdgeReminders.peek(host),on->{host.getSharedPreferences("paired",android.content.Context.MODE_PRIVATE).edit().putBoolean(EdgeReminders.PEEK,on).apply();settings();});
                if(EdgeReminders.peek(host)){List<String> quiet=QuietPlaces.names(host,QuietPlaces.KEY);
                    settingRow(remind,R.drawable.ic_eye,0xff64748b,"Quiet places","At places you pick, like work, new texts don't slide out; the handle just flashes. Uses the places you've saved for arrival texts, or add one.",quiet.isEmpty()?"None":String.join(", ",quiet),()->host.quietPlaces(this::settings));}
                settingSwitch(remind,R.drawable.ic_chat,0xff3b82f6,"Show unread count","The number of unread chats on the handle. Off, the handle still brightens when something's unread.",EdgePanel.showsCount(host),on->EdgePanel.setShowsCount(host,on));
                settingRow(remind,R.drawable.ic_palette,0xffec4899,"Side panel colors","The handle's color when something's missed, when something's unread, and when there's nothing new",edgeColorName(EdgePanel.MISSED_COLOR)+" · "+edgeColorName(EdgePanel.UNREAD_COLOR)+" · "+edgeColorName(EdgePanel.IDLE_COLOR),this::chooseEdgeColors);
                String where=EdgePanel.onRight(host)?"Right edge":"Left edge";
                settingRow(remind,R.drawable.ic_settings,0xff14b8a6,"Side panel position","Drag the handle up or down its edge, or most of the way across to switch edges. It always lands on an edge, so it stays out of your way; Back still works along the rest of that edge.",where,()->host.menuSheet("Side panel position",
                    java.util.Arrays.asList("Right edge","Left edge","Put it back where it started"),java.util.Arrays.<Runnable>asList(()->{EdgePanel.setSide(host,true);settings();},()->{EdgePanel.setSide(host,false);settings();},()->{EdgePanel.resetSpot(host);host.toast("The handle is back on the right edge, a third of the way down.");settings();})));
            }
            int nudge=Nudges.minutes(host);
            TextView reminderLine=settingRow(remind,R.drawable.ic_clock,0xffef4444,"Unread reminders",nudge>0?"Checking…":"For pinned chats you haven't read",nudge<=0?"Off":nudge==60?"Every hour":"Every "+(nudge/60)+" hours",()->{
                List<String> labels=java.util.Arrays.asList("Every hour","Every 2 hours","Every 4 hours","Off");int[] values={60,120,240,0};List<Runnable> actions=new ArrayList<>();
                for(int v:values)actions.add(()->{host.decoder.execute(()->Nudges.setMinutes(host,v));host.ui.postDelayed(()->{if(host.screen.equals("settings"))settings();},150);});
                host.menuSheet("Remind me about unread pinned chats",labels,actions);});
            if(nudge>0){if(settingsFilter==null)host.decoder.execute(()->{Nudges.reschedule(host);String line=Nudges.summary(host);host.ui.post(()->reminderLine.setText(line+"\nUp to 3 times, not 10 PM–8 AM, not for muted or snoozed chats."));});
                settingRow(remind,R.drawable.ic_send,0xff64748b,"Send a test reminder",null,null,()->{Nudges.test(host);host.toast("Sent. Check your notifications.");});}
            break;}
        case "automation":{LinearLayout busy=settingsGroup(content,"When you're busy");
            long arUntil=PairedService.autoReplyUntil(host);boolean arOn=arUntil>System.currentTimeMillis();
            settingRow(busy,R.drawable.ic_bolt,0xff14b8a6,"Busy auto-reply",arOn?"“"+PairedService.autoReplyText(host)+"”":"Answers saved contacts once an hour while you're busy",arOn?(arUntil==Long.MAX_VALUE?"On":"Until "+host.timeOnly(arUntil)):"Off",host::autoReplyMenu);
            settingRow(busy,R.drawable.ic_add,0xff64748b,"Busy tile","Turn busy auto-reply on or off from the pull-down shade",null,host::addBusyTile);
            LinearLayout places=settingsGroup(content,"Places");
            int arrivals=Arrivals.all(host).size(),placeCount=Arrivals.places(host).size();
            settingRow(places,R.drawable.ic_arrive,0xff22c55e,"Text on arrival","Texts someone when you get to a place you pick (set it up from a chat's ⊕)",arrivals>0?arrivals+" on":placeCount>0?placeCount+(placeCount==1?" place":" places"):"Off",host::arrivalSettings);
            LinearLayout find=settingsGroup(content,"Text commands");
            String findWord=FindMyPhone.word(host);
            settingSwitch(find,R.drawable.ic_bell,0xffef4444,"/findme","Someone you've pinned texts /findme, or anyone texts /findme and your code word. Your phone chimes at full volume for 2 minutes, even on silent",FindMyPhone.on(host),on->FindMyPhone.setOn(host,on));
            if(FindMyPhone.on(host)&&!FindMyPhone.canFullScreen(host))settingRow(find,R.drawable.ic_notification,0xffef4444,"Allow the lock screen alert","So /findme shows \u201cHere I am!\u201d over the lock screen. Android asks once",null,()->{
                try{host.startActivity(new android.content.Intent(android.provider.Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,android.net.Uri.parse("package:"+host.getPackageName())));}catch(Exception e){host.toast("Settings › Apps › Special app access › Full screen notifications › Message Center");}});
            settingSwitch(find,R.drawable.ic_bolt,0xfff97316,"/urgent","Someone you've pinned texts /urgent and a message: your phone rings for a few seconds, even on silent, and shows it",TextCommands.on(host,TextCommands.URGENT),on->TextCommands.setOn(host,TextCommands.URGENT,on));
            settingSwitch(find,R.drawable.ic_clock,0xff8b5cf6,"/remind","Someone you've pinned texts /remind and what and when (\u201c/remind call mom at 5\u201d): you get a reminder then",TextCommands.on(host,TextCommands.REMIND),on->TextCommands.setOn(host,TextCommands.REMIND,on));
            settingSwitch(find,R.drawable.ic_info,0xff3b82f6,"/help","Someone you've pinned texts /help: they get the list of commands they can use",TextCommands.on(host,TextCommands.HELP),on->TextCommands.setOn(host,TextCommands.HELP,on));
            settingRow(find,R.drawable.ic_key,0xfff59e0b,"Code word","For /findme from anyone. One word, any case",findWord.isEmpty()?"Not set":findWord,()->host.editFindWord(this::settings));
            settingRow(find,R.drawable.ic_volume_on,0xff64748b,"Test the chime","Press a volume key or tap the alert to stop",null,()->FindMyPhone.ring(host));
            TextView findNote=host.text("They work in one-on-one chats (/findme in groups too). Anything not allowed arrives as a normal text.",12,host.muted,false);findNote.setPadding(host.dp(14),host.dp(2),host.dp(14),host.dp(12));find.addView(findNote);
            LinearLayout codes=settingsGroup(content,"Verification codes");
            settingSwitch(codes,R.drawable.ic_copy,0xff3b82f6,"Auto-copy verification codes","New codes go straight to the clipboard",PairedService.autoCopyCodes(host),on->prefs.edit().putBoolean("auto_copy_codes",on).apply());
            settingSwitch(codes,R.drawable.ic_key,0xfff59e0b,"Delete codes after a day","Verification texts from businesses (not your contacts or group chats) are deleted, in Google Messages too",PairedService.autoDeleteCodes(host),on->prefs.edit().putBoolean("auto_delete_codes",on).apply());
            settingRow(codes,R.drawable.ic_delete,0xffef4444,"Delete old verification codes now",null,null,host::clearOldCodes);
            break;}
        case "appearance":{LinearLayout looks=settingsGroup(content,"Look");
            String themeMode=prefs.getString("theme","system");
            settingRow(looks,R.drawable.ic_palette,0xffec4899,"Theme",themeMode.equals("black")?"True black for OLED screens: those pixels switch off":null,themeMode.equals("light")?"Light":themeMode.equals("dark")?"Dark":themeMode.equals("black")?"Black":"Match phone",
                ()->host.menuSheet("Theme",java.util.Arrays.asList("Match phone","Light","Dark","Black (saves battery on OLED)"),java.util.Arrays.<Runnable>asList(()->{host.appTheme("system");settings();},()->{host.appTheme("light");settings();},()->{host.appTheme("dark");settings();},()->{host.appTheme("black");settings();})));
            // The home screen widget: which chats come first, and whether it shows their messages.
            settingRow(looks,R.drawable.ic_apps,0xff14b8a6,"Widget order","Which chats the home screen widget shows first",MessagesWidget.orderLabel(host),
                ()->{List<Runnable> picks=new ArrayList<>();for(String o:MessagesWidget.ORDERS)picks.add(()->{MessagesWidget.setOrder(host,o);settings();});
                    host.menuSheet("Widget order",java.util.Arrays.asList(MessagesWidget.ORDER_LABELS),picks);});
            settingSwitch(looks,R.drawable.ic_eye,0xff64748b,"Widget message text","Each chat's newest message under its name. Off, the widget shows just names",MessagesWidget.previews(host),on->MessagesWidget.setPreviews(host,on));
            settingRow(looks,R.drawable.ic_chat,0xff3b82f6,"Chat color","For every chat. Any chat can still have its own (⋮ → Theme in that chat)",ChatTheme.of(host.chatSettings.allTheme()).label,()->host.chooseTheme(""));
            settingSwitch(looks,R.drawable.ic_done_all,0xff0ea5e9,"Unread count","How many messages are unread, next to Messages at the top",host.unreadCountOn(),on->prefs.edit().putBoolean("inbox_unread_count",on).apply());
            settingRow(looks,R.drawable.ic_text_size,0xff8b5cf6,"Text size",null,host.scaleLabel(host.textScale),()->{float[] sizes={0.9f,1f,1.15f,1.3f};List<Runnable> actions=new ArrayList<>();
                for(float f:sizes)actions.add(()->{prefs.edit().putFloat("text_scale",f).apply();settings();});
                host.menuSheet("Text size",java.util.Arrays.asList("Small","Default","Large","Larger"),actions);});
            fontSettings(content);
            break;}
        case "apps":{
            LinearLayout apps=settingsGroup(content,"Music and podcasts");
            settingRow(apps,R.drawable.ic_play,0xff22c55e,"Music app","Songs from any service open here: “Open in…” under the link",MusicApps.label(host,false),()->host.chooseMusicApp(false,a->{if(host.screen.equals("settings"))settings();}));
            settingSwitch(apps,R.drawable.ic_link,0xff14b8a6,"Universal links when there's no match","A song you send that isn't on the other person's app goes as its song.link page, which opens in any app",host.musicFallback(),on->prefs.edit().putBoolean("music_songlink",on).apply());
            // Songs people send, into a YouTube playlist for each person (a script in your own Google account adds them).
            settingRow(apps,R.drawable.ic_play,0xffef4444,"YouTube playlists","Songs people send go into a playlist for each person, like Songs from Hannah Kay",
                !YouTubePlaylists.ready(host)?"Set up":YouTubePlaylists.problem(host).isEmpty()?"On":"Needs a look",()->host.youtubePlaylists(this::settings));
            settingRow(apps,R.drawable.ic_mic,0xffa855f7,"Podcast app","Shows and episodes from any app open here",MusicApps.label(host,true),()->host.chooseMusicApp(true,a->{if(host.screen.equals("settings"))settings();}));
            LinearLayout places=settingsGroup(content,"Addresses and dates");
            settingRow(places,R.drawable.ic_place,0xffef4444,"Maps app for addresses","Tap an address in a message to open it",host.mapsAppLabel(),()->host.chooseMapsApp(pkg->{if(host.screen.equals("settings"))settings();}));
            settingRow(places,R.drawable.ic_event,0xff3b82f6,"Calendar app for dates","Tap a date or time in a message to add it",host.calendarAppLabel(),()->host.chooseCalendarApp(pkg->{if(host.screen.equals("settings"))settings();}));
            break;}
        case "connection":{LinearLayout link=settingsGroup(content,"Google Messages");
            settingRow(link,R.drawable.ic_refresh,0xff22c55e,"Reconnect","Restart the connection to Google Messages. It also does this on its own when it gets stuck.",null,()->{PairedService.restart(host);new android.os.Handler().postDelayed(()->{if(host.screen.equals("settings"))settings();},400);});
            boolean restricted=host.batteryRestricted();
            settingRow(link,R.drawable.ic_battery,0xfff59e0b,"Background activity",restricted?"Battery optimization is on. Allow background activity so messages keep arriving.":"Battery optimization is off. On ColorOS, also allow auto-launch for Message Center and Google Messages.",restricted?"Fix":"OK",restricted?host::allowBackground:host::openAppSettings);
            boolean rest=Rest.on(host);
            settingSwitch(link,R.drawable.ic_battery,0xff22c55e,"Rest while the screen's off","Saves battery: disconnects 5 minutes after the screen goes off, and a new text reconnects it, a few seconds late. Stays on in the car.",rest,on->{Rest.set(host,on);settings();});
            if(rest)settingRow(link,R.drawable.ic_bell,0xff22c55e,"Wake-up signal",Rest.state(host),!NowPlaying.allowed(host)?"Allow":"Notifications",()->{
                if(!NowPlaying.allowed(host)){try{host.startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,NowPlaying.access(host).flattenToString()));}
                    catch(Exception e){try{host.startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));}catch(Exception ignored){host.toast("Open Android's settings → Notifications → Device & app notifications.");}}}
                else try{host.startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,Rest.GOOGLE_MESSAGES));}catch(Exception e){host.toast("Open Android's settings → Apps → Google Messages → Notifications.");}});
            settingRow(link,R.drawable.ic_open,0xff3b82f6,"Open Google Messages","It must stay your default texting app",null,host::openGoogle);
            settingRow(link,R.drawable.ic_link,0xff8b5cf6,"Sign in / pair again",null,null,host::signIn);
            LinearLayout stop=settingsGroup(content,"Disconnect");
            settingRow(stop,R.drawable.ic_stop,0xff64748b,"Stop background connection","Messages stop arriving here until you reconnect",null,()->{PairedService.disconnect(host,false);settings();});
            TextView forget=settingRow(stop,R.drawable.ic_delete,0xffdc2626,"Forget pairing and synced messages",null,null,()->new AlertDialog.Builder(host).setTitle("Forget this connection?").setMessage("Removes this app's pairing and synced cache from this phone. Your Google Messages chats stay in Google Messages. Remove Message Center in Google's Device pairing list to revoke it there too.").setNegativeButton("Cancel",null).setPositiveButton("Forget",(d,w)->{PairedService.disconnect(host,true);CookieManager.getInstance().removeAllCookies(null);host.inbox();}).show());
            ((TextView)((LinearLayout)forget.getParent()).getChildAt(0)).setTextColor(host.danger);
            break;}
        case "data":{LinearLayout data=settingsGroup(content,"Your data");
            settingRow(data,R.drawable.ic_backup,0xff3b82f6,"Back up app data","Starred messages, nicknames, notes, reminders and settings, to Downloads",null,host::backupNow);
            settingRow(data,R.drawable.ic_history,0xff14b8a6,"Restore from a backup",null,null,()->{try{host.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"application/json","text/plain","application/octet-stream"}),host.RESTORE_BACKUP);}catch(Exception e){host.toast("No file picker is available.");}});
            LinearLayout about=settingsGroup(content,"About");
            settingRow(about,R.drawable.ic_info,0xff64748b,"Message Center","Connects this phone directly to Google. Older history loads in pages and may be incomplete.",BuildConfig.VERSION_NAME,null);
            settingRow(about,R.drawable.ic_download,0xff22c55e,"Updates on GitHub",null,null,()->host.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/bags156/message-center/releases"))));
            LinearLayout trouble=settingsGroup(content,"Troubleshooting");
            settingRow(trouble,R.drawable.ic_bug,0xffef4444,"Report a problem","Makes a file with what went wrong for you to send",null,()->reportProblem(""));
            settingRow(trouble,R.drawable.ic_music_note,0xffa855f7,"Test the shared queue","Made-up friends send songs, and it checks the queue plays them right",null,this::queueTest);
            settingRow(trouble,R.drawable.ic_bolt,0xfff59e0b,"Processor use","Which parts of the app have used the processor since it started",null,this::processorUse);
            break;}
        default:break;}}
    /** Where the app's processor time has gone since it started, by part (numbers only). */
    void processorUse(){String text=CpuUse.report();TextView t=host.text(text,15,host.ink,false);t.setTextIsSelectable(true);t.setPadding(host.dp(24),host.dp(12),host.dp(24),0);
        android.widget.ScrollView s=new android.widget.ScrollView(host);s.addView(t);
        new AlertDialog.Builder(host).setTitle("Processor use").setView(s).setNegativeButton("Close",null)
            .setPositiveButton("Copy",(d,w)->host.getSystemService(android.content.ClipboardManager.class).setPrimaryClip(android.content.ClipData.newPlainText("Processor use",text))).show();}
    /** Asks what happened, then bundles diagnostics (no message text) into a file to send however you like. */
    void reportProblem(String what){LinearLayout content=host.vertical();content.setPadding(host.dp(20),host.dp(8),host.dp(20),0);
        EditText e=host.input("What went wrong? (optional)");e.setSingleLine(false);e.setMinLines(2);e.setText(what);content.addView(e);
        File bad=Diagnostics.lastBadFile();android.widget.CheckBox include=new android.widget.CheckBox(host);
        if(bad!=null){include.setText("Include the picture or video that wouldn't open ("+PairedProtocol.size(bad.length())+")");include.setChecked(true);include.setTextColor(host.ink);content.addView(include);}
        TextView fine=host.text("Includes the app's version, your phone model, the connection history and the app's error log. No message text. You choose where to send it next (email, Drive…).",13,host.muted,false);fine.setPadding(0,host.dp(10),0,0);content.addView(fine);
        new AlertDialog.Builder(host).setTitle("Report a problem").setView(content).setNegativeButton("Cancel",null).setPositiveButton("Create report",(d,w)->{String note=e.getText().toString().trim();boolean withFile=bad!=null&&include.isChecked();
            String details="Connection: "+PairedService.status(host)+(PairedService.ready()?" (ready)":" (not ready)")+"\n"+PairedService.backgroundSummary()+"\n"+BatteryWatch.report(host)+"\nPicture decoder: "+(HeifDecoder.lastProblem.isEmpty()?"no problems":HeifDecoder.lastProblem)
                +"\nNotifications allowed: "+(host.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED)+"\nBattery optimized: "+host.batteryRestricted()+"\nReminders: "+Nudges.summary(host).replace('\n',' ')
                +"\nNotifications show: "+NotificationPrivacy.label(NotificationPrivacy.mode(host))+"; on the lock screen: "+NotificationPrivacy.lockLabel(NotificationPrivacy.lockMode(host))+"; chats with their own choice: "+NotificationPrivacy.ownCount(host)
                +"\nAndroid Auto now: "+CarLink.describe(host);
            host.decoder.execute(()->{try{File zip=Diagnostics.buildReport(host,note,details,withFile);Uri uri=MediaProvider.uri(zip,zip.getName());
                host.ui.post(()->{Intent send=new Intent(Intent.ACTION_SEND).setType("application/zip").putExtra(Intent.EXTRA_STREAM,uri).putExtra(Intent.EXTRA_SUBJECT,"Message Center problem report").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    send.setClipData(ClipData.newRawUri(zip.getName(),uri));host.startActivity(Intent.createChooser(send,"Send the report"));});}
            catch(Exception x){host.ui.post(()->host.toast("Couldn't make the report: "+x.getMessage()));}});}).show();}
    /** A group of settings on one raised, rounded card, under a small label (none when title is null). While searching, labelled with the page it's on. */
    LinearLayout settingsGroup(LinearLayout content,String title){String label=settingsFilter!=null?settingsFilterPage+(title==null?"":" · "+title):title;
        TextView h=null;if(label!=null){h=host.text(label,13,host.muted,true);h.setPadding(host.dp(16),host.dp(18),host.dp(16),host.dp(8));content.addView(h);}
        LinearLayout g=host.vertical();g.setBackground(host.shape(host.pageCard(),22));g.setClipToOutline(true);g.setElevation(host.dp(2));
        LinearLayout.LayoutParams gl=new LinearLayout.LayoutParams(-1,-2);gl.setMargins(host.dp(1),label==null?host.dp(8):0,host.dp(1),host.dp(2));content.addView(g,gl);
        if(settingsFilter!=null)settingsGroups.add(new View[]{h==null?new View(host):h,g});return g;}
    void addSettingRow(LinearLayout group,View row){if(group.getChildCount()>0){View line=new View(host);line.setBackgroundColor((host.ink&0x00ffffff)|0x14000000);LinearLayout.LayoutParams ll=new LinearLayout.LayoutParams(-1,Math.max(1,host.dp(1)/2));ll.setMarginStart(host.dp(60));group.addView(line,ll);}
        group.addView(row,new LinearLayout.LayoutParams(-1,-2));}
    /** Whether a setting is one of the search's results: every word typed is in its name, description, value or page (or words people use for it). */
    boolean settingShown(String title,String sub,String value){if(settingsFilter==null)return true;
        String hay=ContactSearch.fold(title+" "+(sub==null?"":sub)+" "+(value==null?"":value)+" "+settingsFilterPage+" "+settingKeywords(title));
        for(String w:settingsFilter.trim().split("\\s+")){String f=ContactSearch.fold(w);if(!f.isEmpty()&&!hay.contains(f))return false;}return true;}
    LinearLayout settingLine(int icon,int color,String title,String sub,TextView[] lineOut){LinearLayout r=host.row();r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(host.dp(14),host.dp(12),host.dp(14),host.dp(12));r.setMinimumHeight(host.dp(62));
        if(icon!=0)r.addView(host.menuChip(icon,color),new LinearLayout.LayoutParams(host.dp(32),host.dp(32)));
        LinearLayout texts=host.vertical();texts.setPadding(icon!=0?host.dp(14):host.dp(2),0,host.dp(4),0);texts.addView(host.text(title,16,host.ink,false));
        TextView line=host.text(sub==null?"":sub,13,host.muted,false);line.setPadding(0,host.dp(2),0,0);line.setVisibility(sub==null?View.GONE:View.VISIBLE);line.setMaxLines(4);line.setEllipsize(TextUtils.TruncateAt.END);texts.addView(line);
        r.addView(texts,new LinearLayout.LayoutParams(0,-2,1));lineOut[0]=line;return r;}
    /** A setting: a colored icon, its name, an optional line under it, and its current value with a › when tapping it changes it. Returns the line so it can update. */
    /** The shared queue's test: made-up friends in a pretend chat, real songs in your music app (QueueTest). */
    private void queueTest(){QueueTest t=QueueTest.current();if(t!=null){queueTestProgress(t,false);return;}
        if(SharedQueue.player(host)==null){host.toast("Install a music app (like YouTube Music) first.");return;}
        String app=SharedQueue.playerName(host);LinearLayout content=host.vertical();content.setPadding(host.dp(24),host.dp(8),host.dp(24),0);
        content.addView(host.text("Made-up friends send 4 song links into a pretend group chat. Nothing is sent to anyone. The queue plays them in "+app+" for real, and the test lets a song end and plays one of its own, checking each part. Partway through, it asks you to press Next in "+app+" yourself. It takes about 2 minutes, with sound.\n\nFirst, play any song in "+app+".",15,host.ink,false));
        android.widget.CheckBox lock=new android.widget.CheckBox(host);lock.setText("Also check with the phone locked (you'll be asked to lock it)");lock.setTextColor(host.ink);content.addView(lock);
        if(!SharedQueue.chat(host).isEmpty())content.addView(host.text("This turns off the shared queue that's on in your chat.",13,host.muted,false));
        new AlertDialog.Builder(host).setTitle("Test the shared queue").setView(content).setNegativeButton("Cancel",null).setPositiveButton("Start",(d,w)->queueTestProgress(null,lock.isChecked())).show();}
    private void queueTestProgress(QueueTest running,boolean withLock){TextView out=host.text("Starting\u2026",15,host.ink,false);out.setPadding(host.dp(24),host.dp(8),host.dp(24),host.dp(8));out.setTextIsSelectable(true);out.setLineSpacing(0,1.2f);
        ScrollView sc=new ScrollView(host);sc.addView(out);
        AlertDialog d=new AlertDialog.Builder(host).setTitle("Shared queue test").setView(sc).setNegativeButton("Close",null).setNeutralButton("Stop test",null).create();
        QueueTest.Listener l=(text,done)->{out.setText(text.isEmpty()?"Starting\u2026":text);sc.post(()->sc.fullScroll(View.FOCUS_DOWN));android.widget.Button b=d.getButton(AlertDialog.BUTTON_NEUTRAL);if(b!=null&&done)b.setVisibility(View.GONE);};
        d.setOnShowListener(x->d.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->{QueueTest t=QueueTest.current();if(t!=null)t.stop();}));
        d.setOnDismissListener(x->{QueueTest t=QueueTest.current();if(t!=null)t.listen(null);});
        d.show();
        if(running!=null)running.listen(l);else QueueTest.begin(host,withLock,l);}
    TextView settingRow(LinearLayout group,int icon,int color,String title,String sub,String value,Runnable tap){TextView[] line=new TextView[1];LinearLayout r=settingLine(icon,color,title,sub,line);
        // A long value ("Name and message") goes under the name, so the name isn't squeezed onto two lines.
        boolean below=value!=null&&value.length()>14;
        if(below){TextView v=host.text(value,14,host.ink,true);v.setPadding(0,host.dp(2),0,0);v.setSingleLine(true);v.setEllipsize(TextUtils.TruncateAt.END);((LinearLayout)line[0].getParent()).addView(v,1);}
        String shown=(value==null||below?"":value)+(tap==null?"":(value==null||value.isEmpty()||below?"":"  ")+"›");
        if(!shown.isEmpty()){TextView v=host.text(shown,14,host.muted,false);v.setPadding(host.dp(10),0,0,0);v.setMaxWidth(host.dp(160));v.setSingleLine(true);v.setEllipsize(TextUtils.TruncateAt.MIDDLE);r.addView(v);}
        if(tap!=null){host.pressable(r);r.setOnClickListener(x->tap.run());}
        r.setContentDescription(title+(value==null?"":", "+value)+(sub==null?"":". "+sub));
        if(settingShown(title,sub,value))addSettingRow(group,r);return line[0];}
    /** An on/off setting with a switch; changing it saves at once and leaves the screen where it is. */
    /** Floating chats as Android's bubbles, or as Message Center's own chat heads (which can be see-through). */
    void chooseFloatingStyle(){boolean heads=ChatHeads.on(host),off=ChatHeads.off(host);
        host.menuSheet("Floating chats",java.util.Arrays.asList((heads||off?"":"\u2713 ")+"Android's bubbles",(heads?"\u2713 ":"")+"Message Center's chat heads (see-through)",(off?"\u2713 ":"")+"Off (use the side panel)"),java.util.Arrays.<Runnable>asList(
            ()->{host.getSharedPreferences("paired",android.content.Context.MODE_PRIVATE).edit().putString(ChatHeads.STYLE,"android").apply();PairedService.floatingStyleChanged(host);settings();},
            ()->{host.getSharedPreferences("paired",android.content.Context.MODE_PRIVATE).edit().putString(ChatHeads.STYLE,ChatHeads.HEADS).apply();PairedService.floatingStyleChanged(host);settings();
                if(!ChatHeads.allowed(host)){host.toast("Allow Message Center to display over other apps for chat heads.");askOverlay();}},
            ()->{host.getSharedPreferences("paired",android.content.Context.MODE_PRIVATE).edit().putString(ChatHeads.STYLE,ChatHeads.OFF).apply();PairedService.floatingStyleChanged(host);settings();
                if(!EdgePanel.enabled(host))host.toast("Floating chats are off. Turn on the side panel below to see who's waiting on its handle.");}));}
    /** Colors you can choose for the side panel's handle. */
    private static final String[] EDGE_COLOR_NAMES={"Green","Blue","Purple","Pink","Red","Orange","Yellow","Teal","White","Gray"};
    private static final int[] EDGE_COLORS={0xff22c55e,0xff3b82f6,0xff8b5cf6,0xffec4899,0xffef4444,0xfff97316,0xfffacc15,0xff14b8a6,0xffffffff,0xffa8b0bc};
    String edgeColorName(String which){int c=EdgePanel.color(host,which);for(int i=0;i<EDGE_COLORS.length;i++)if(EDGE_COLORS[i]==c)return EDGE_COLOR_NAMES[i];return "Custom";}
    /** Settings → Notifications → Side panel colors: missed, unread and nothing new, each with its color. */
    void chooseEdgeColors(){LinearLayout list=host.vertical();android.app.Dialog[] dialog=new android.app.Dialog[1];
        TextView heading=host.text("Side panel colors",18,host.ink,true);heading.setPadding(host.dp(8),0,host.dp(8),host.dp(6));list.addView(heading);
        TextView sub=host.text("The handle shows these, and the panel uses them for missed and unread chats.",13,host.muted,false);sub.setPadding(host.dp(8),0,host.dp(8),host.dp(8));list.addView(sub);
        String[] keys={EdgePanel.MISSED_COLOR,EdgePanel.UNREAD_COLOR,EdgePanel.IDLE_COLOR};String[] labels={"Something's missed","Something's unread","Nothing new"};
        for(int i=0;i<keys.length;i++){String key=keys[i],label=labels[i];LinearLayout r=host.row();r.setPadding(host.dp(16),host.dp(10),host.dp(16),host.dp(10));PairedActivity.pressable(r);r.setTag("edge-color:"+key);
            View swatch=new View(host);swatch.setBackground(host.oval(EdgePanel.color(host,key)));r.addView(swatch,new LinearLayout.LayoutParams(host.dp(28),host.dp(28)));
            TextView name=host.text(label,16,host.ink,false);name.setPadding(host.dp(16),0,0,0);r.addView(name,new LinearLayout.LayoutParams(0,-2,1));
            r.addView(host.text(edgeColorName(key),14,host.muted,false));r.setContentDescription(label+": "+edgeColorName(key));
            r.setOnClickListener(v->{dialog[0].dismiss();chooseEdgeColor(key,label);});list.addView(r);}
        TextView reset=host.text("Use the usual colors",15,0xff3b82f6,true);reset.setPadding(host.dp(16),host.dp(14),host.dp(16),host.dp(10));PairedActivity.pressable(reset);
        reset.setOnClickListener(v->{for(String k:keys)EdgePanel.setColor(host,k,null);dialog[0].dismiss();settings();});list.addView(reset);
        dialog[0]=host.sheet(list);}
    void chooseEdgeColor(String key,String label){LinearLayout list=host.vertical();android.app.Dialog[] dialog=new android.app.Dialog[1];
        TextView heading=host.text(label,18,host.ink,true);heading.setPadding(host.dp(8),0,host.dp(8),host.dp(6));list.addView(heading);
        int now=EdgePanel.color(host,key);
        for(int i=0;i<EDGE_COLORS.length;i++){int value=EDGE_COLORS[i];String name=EDGE_COLOR_NAMES[i];LinearLayout r=host.row();r.setPadding(host.dp(16),host.dp(10),host.dp(16),host.dp(10));PairedActivity.pressable(r);r.setTag("edge-pick:"+name);
            View swatch=new View(host);GradientDrawable sw=host.oval(value);sw.setStroke(Math.max(1,host.dp(1)),0x33808080);swatch.setBackground(sw);r.addView(swatch,new LinearLayout.LayoutParams(host.dp(28),host.dp(28)));
            TextView t=host.text(name,16,host.ink,value==now);t.setPadding(host.dp(16),0,0,0);r.addView(t,new LinearLayout.LayoutParams(0,-2,1));
            if(value==now)r.addView(host.text("✓",18,host.ink,true));r.setContentDescription(name+(value==now?", chosen":""));
            r.setOnClickListener(v->{EdgePanel.setColor(host,key,value);dialog[0].dismiss();settings();chooseEdgeColors();});list.addView(r);}
        dialog[0]=host.sheet(list);}
    void askOverlay(){try{host.startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+host.getPackageName())));}catch(Exception e){host.toast("Open Settings → Apps → Message Center → Display over other apps.");}}
    /** Settings → Notifications, with chat heads on: how see-through they are, the permission, and which chats float. */
    void chatHeadSettings(LinearLayout content){LinearLayout group=settingsGroup(content,"Chat heads");
        boolean may=ChatHeads.allowed(host);
        if(!may)settingRow(group,R.drawable.ic_lock,0xffef4444,"Display over other apps","Chat heads need this to float over other apps",null,this::askOverlay);
        // Each step: how solid the heads are (a head beside each slider shows it), and how long the first two last.
        headStep(group,0,"When a message comes in","How strong a head is when a new message arrives");
        headStep(group,1,"Then, settled","After that, while the message is still fresh");
        headStep(group,2,"Then, faded","Until you touch it again (touching one starts these steps over)");
        settingRow(group,R.drawable.ic_chat,0xff14b8a6,"Which chats float","The ones Android's bubble settings let float (all, or those you picked), and any you open as a bubble",null,()->host.startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_BUBBLE_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,host.getPackageName())));
        if(!ChatHeads.heads().isEmpty())settingRow(group,R.drawable.ic_close,0xff64748b,"Close all chat heads","Or drag them onto the \u2715 at the bottom of the screen",null,()->{ChatHeads.clear(host);settings();});}
    /** One step of a chat head's fading: its strength slider, and (for the first two) how long it lasts. */
    void headStep(LinearLayout group,int step,String title,String about){
        String key=step==0?ChatHeads.NEW:step==1?ChatHeads.MID:ChatHeads.OPACITY;int now=ChatHeads.strength(host,step);
        LinearLayout box=host.vertical();box.setPadding(host.dp(16),host.dp(12),host.dp(16),host.dp(8));
        LinearLayout top=host.row();top.addView(host.text(title,16,host.ink,false),new LinearLayout.LayoutParams(0,-2,1));TextView value=host.text(now+"%",14,host.muted,false);top.addView(value);box.addView(top);
        TextView sub=host.text(about,13,host.muted,false);sub.setPadding(0,host.dp(2),0,host.dp(4));box.addView(sub);
        LinearLayout slide=host.row();ImageView sample=new ImageView(host);sample.setImageResource(R.drawable.ic_chat);sample.setImageTintList(android.content.res.ColorStateList.valueOf(Color.WHITE));
        sample.setBackground(host.oval(ChatTheme.of(host.chatSettings.allTheme()).accent(host.dark)));sample.setPadding(host.dp(9),host.dp(9),host.dp(9),host.dp(9));sample.setAlpha(now/100f);sample.setContentDescription("How a chat head looks "+title.toLowerCase(java.util.Locale.ROOT));
        android.widget.SeekBar bar=new android.widget.SeekBar(host);bar.setMax(100-ChatHeads.MIN_OPACITY);bar.setProgress(now-ChatHeads.MIN_OPACITY);bar.setContentDescription(title+": chat heads' strength");bar.setSplitTrack(false);
        slide.addView(bar,new LinearLayout.LayoutParams(0,host.dp(40),1));LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(host.dp(40),host.dp(40));sp.setMarginStart(host.dp(10));slide.addView(sample,sp);box.addView(slide);
        bar.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener(){
            @Override public void onProgressChanged(android.widget.SeekBar b,int p,boolean user){int v=p+ChatHeads.MIN_OPACITY;value.setText(v+"%");sample.setAlpha(v/100f);
                if(user){host.getSharedPreferences("paired",android.content.Context.MODE_PRIVATE).edit().putInt(key,v).apply();ChatHeads.refresh(host);ChatHeads.preview(host,step);}}
            @Override public void onStartTrackingTouch(android.widget.SeekBar b){}
            @Override public void onStopTrackingTouch(android.widget.SeekBar b){}});
        if(step<2){int secs=ChatHeads.seconds(host,step);int[] choices=step==0?new int[]{2,5,10,30,60}:new int[]{30,60,120,300,600,1800};
            TextView lasts=host.text("For "+duration(secs)+"  \u203a",14,ChatTheme.of(host.chatSettings.allTheme()).accent(host.dark),false);lasts.setPadding(0,host.dp(2),0,host.dp(6));lasts.setContentDescription(title+": lasts "+duration(secs)+". Tap to change.");
            lasts.setOnClickListener(v->{List<String> labels=new ArrayList<>();List<Runnable> actions=new ArrayList<>();
                for(int c:choices){labels.add((c==secs?"\u2713 ":"")+duration(c));actions.add(()->{host.getSharedPreferences("paired",android.content.Context.MODE_PRIVATE).edit().putInt(step==0?ChatHeads.NEW_SECS:ChatHeads.MID_SECS,c).apply();settings();});}
                host.menuSheet(title+": for how long",labels,actions);});
            box.addView(lasts);}
        box.setContentDescription(title);if(settingShown(title,"see-through transparent opacity strength chat heads bubbles "+about,null))addSettingRow(group,box);}
    static String duration(int secs){return secs<60?secs+(secs==1?" second":" seconds"):secs%60==0?(secs/60)+(secs==60?" minute":" minutes"):(secs/60)+" min "+(secs%60)+" s";}
    static final int PICK_FONT=89;
    /**
     * Settings → Appearance: your uploaded fonts (each in its own lettering, with where it's used; a
     * bin to delete it), and which font each part of the app uses.
     */
    void fontSettings(LinearLayout content){LinearLayout group=settingsGroup(content,"Your fonts");List<Fonts.Entry> fonts=Fonts.library(host);
        for(Fonts.Entry e:fonts){Typeface face=Fonts.sample(host,e.id);Fonts.Entry checked=Fonts.entry(host,e.id);List<String> used=Fonts.usedFor(host,e.id);
            String usage=face==null?"This file won't load as a font":used.isEmpty()?"Not used yet":used.size()==Fonts.AREAS.size()?"Used everywhere":"Used for "+joinAnd(used);
            if(face!=null&&checked!=null&&checked.moved>0)usage+=" · Demo version: no "+checked.examples+(checked.moved>3?"…":"")+" (the phone's font fills in)";
            fontRow(group,e,face,usage);}
        settingRow(group,R.drawable.ic_add,0xfff97316,"Upload a font","A .ttf or .otf file. Your fonts stay here, to use wherever you like",null,()->{
            try{host.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),PICK_FONT);}catch(Exception x){host.toast("No file picker is available.");}});
        if(fonts.isEmpty())return;
        LinearLayout where=settingsGroup(content,"Font for each part");
        int[] icons={R.drawable.ic_chat,R.drawable.ic_keyboard,R.drawable.ic_apps,R.drawable.ic_text_size,R.drawable.ic_more,R.drawable.ic_settings,R.drawable.ic_app};
        int[] colors={0xff3b82f6,0xff0ea5e9,0xff22c55e,0xff8b5cf6,0xfff59e0b,0xff64748b,0xffec4899};
        for(int i=0;i<Fonts.AREAS.size();i++){String[] a=Fonts.AREAS.get(i);
            settingRow(where,icons[i],colors[i],a[1],a[2],Fonts.nameOf(host,Fonts.fontFor(host,a[0])),()->pickFontFor(a[0],a[1]));}}
    static String joinAnd(List<String> items){if(items.size()<=1)return items.isEmpty()?"":items.get(0);return String.join(", ",items.subList(0,items.size()-1))+" and "+items.get(items.size()-1);}
    /** An uploaded font: its name in its own lettering, where it's used, a bin to delete it. Tapping it offers to use it everywhere. */
    void fontRow(LinearLayout group,Fonts.Entry e,Typeface face,String usage){TextView[] line=new TextView[1];
        LinearLayout r=settingLine(R.drawable.ic_font,0xfff97316,e.name,usage,line);
        TextView title=(TextView)((LinearLayout)line[0].getParent()).getChildAt(0);
        // The name shows the font as it is, and the line under it stays plain, whatever font this page is in.
        title.setTypeface(face!=null?face:Typeface.DEFAULT);title.setTextSize(18);Fonts.area(title,"keep");Fonts.area(line[0],"keep");
        Runnable delete=()->host.menuSheet("Delete "+e.name+"?",java.util.Collections.singletonList("Delete"),java.util.Collections.<Runnable>singletonList(()->{
            Fonts.delete(host,e.id);Fonts.apply(host,host.frame,"settings");settings();host.toast(e.name+" deleted");}));
        r.addView(host.icon(R.drawable.ic_delete,host.muted,"Delete "+e.name,delete));
        host.pressable(r);r.setOnClickListener(v->{if(face==null){delete.run();return;}
            host.menuSheet(e.name,java.util.Arrays.asList("Use everywhere","Delete"),java.util.Arrays.<Runnable>asList(()->{Fonts.useEverywhere(host,e.id);Fonts.apply(host,host.frame,"settings");settings();},delete));});
        r.setContentDescription(e.name+". "+usage);
        if(settingShown("Font",e.name,usage))addSettingRow(group,r);}
    /** Choose the font for one part of the app: the phone's own or any uploaded one, each shown in its own lettering. */
    Dialog pickFontFor(String area,String label){LinearLayout content=host.vertical();Dialog[] d=new Dialog[1];String now=Fonts.fontFor(host,area);
        TextView heading=host.text("Font for "+label,20,host.ink,true);heading.setPadding(host.dp(8),host.dp(4),host.dp(8),host.dp(10));content.addView(heading);
        List<String[]> options=new ArrayList<>();options.add(new String[]{"","Phone's font"});for(Fonts.Entry e:Fonts.library(host))if(Fonts.sample(host,e.id)!=null)options.add(new String[]{e.id,e.name});
        LinearLayout list=host.vertical();ScrollView sc=new ScrollView(host);sc.setVerticalScrollBarEnabled(false);sc.addView(list);
        for(String[] o:options){LinearLayout r=host.row();r.setPadding(host.dp(12),host.dp(12),host.dp(12),host.dp(12));r.setMinimumHeight(host.dp(56));
            TextView name=host.text(o[1],19,host.ink,false);name.setTypeface(o[0].isEmpty()?Typeface.DEFAULT:Fonts.sample(host,o[0]));Fonts.area(name,"keep");r.addView(name,new LinearLayout.LayoutParams(0,-2,1));
            if(o[0].equals(now)){ImageView mark=new ImageView(host);mark.setImageResource(R.drawable.ic_check);mark.setColorFilter(ChatTheme.of(host.chatSettings.allTheme()).accent(host.dark));r.addView(mark,new LinearLayout.LayoutParams(host.dp(24),host.dp(24)));}
            r.setContentDescription(o[1]+(o[0].equals(now)?", in use":""));host.pressable(r);
            r.setOnClickListener(v->{d[0].dismiss();Fonts.setFontFor(host,area,o[0]);Fonts.apply(host,host.frame,"settings");settings();});list.addView(r);}
        content.addView(sc,new LinearLayout.LayoutParams(-1,-2));int max=Math.round(host.getResources().getDisplayMetrics().heightPixels*0.6f);
        sc.post(()->{if(sc.getHeight()>max){ViewGroup.LayoutParams lp=sc.getLayoutParams();lp.height=max;sc.setLayoutParams(lp);}});
        d[0]=host.sheet(content);return d[0];}
    /** Takes the picked file as the app's font (checking it is one first). */
    void useFont(Uri uri){String picked="font";try(android.database.Cursor q=host.getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){if(q!=null&&q.moveToFirst()&&!q.isNull(0))picked=q.getString(0);}catch(Exception ignored){}
        String name=picked;host.decoder.execute(()->{try{Fonts.Entry done=Fonts.install(host,uri,name);boolean used=!Fonts.usedFor(host,done.id).isEmpty();
            host.ui.post(()->{Fonts.apply(host,host.frame,"settings");if(host.screen.equals("settings"))settings();host.toast(used?done.name+" is in use. Change where under Font for each part.":done.name+" added. Pick where to use it under Font for each part.");});}
            catch(Exception e){host.ui.post(()->host.toast(e.getMessage()!=null?e.getMessage():"That font couldn't be used."));}});}
    void settingSwitch(LinearLayout group,int icon,int color,String title,String sub,boolean on,java.util.function.Consumer<Boolean> change){TextView[] line=new TextView[1];LinearLayout r=settingLine(icon,color,title,sub,line);host.pressable(r);
        android.widget.Switch sw=new android.widget.Switch(host);sw.setChecked(on);sw.setContentDescription(title);
        int[][] states={{android.R.attr.state_checked},{}};
        sw.setThumbTintList(new ColorStateList(states,new int[]{host.BLUE,host.dark?0xffb8bcc6:0xfff4f5f8}));sw.setTrackTintList(new ColorStateList(states,new int[]{(host.BLUE&0x00ffffff)|0x80000000,(host.muted&0x00ffffff)|0x60000000}));
        sw.setOnCheckedChangeListener((b,checked)->change.accept(checked));r.setOnClickListener(x->sw.toggle());r.addView(sw);
        if(settingShown(title,sub,on?"on":"off"))addSettingRow(group,r);}
}
