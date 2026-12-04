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
 * the unread pill's setup), moved out of PairedActivity, which hosts them: a is the screen they
 * draw into, and everything they use there is reached through it.
 */
final class SettingsScreen {
    final PairedActivity a;
    SettingsScreen(PairedActivity a) { this.a = a; }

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
        case "Translation quality":return "translation translator offline model stronger better natural accurate download language";case "Translate incoming messages":return "translation receive received automatic detect language english spanish";case "Read messages in":return "translation reading language incoming";case "Undo send":return "unsend delay take back cancel";case "Typing indicators":return "typing privacy";case "Read receipts":return "seen read privacy";case "Bubbles":return "floating chat heads";
        case "Busy auto-reply":return "away driving automatic reply";case "Notifications":return "sound vibration alerts";case "Background activity":return "battery optimization";
        case "Pill size & position":return "notch camera cutout island width height size horizontal vertical offset rounding corners preview opacity transparent background accessibility taps";
        case "Back up app data":return "backup export save";case "Restore from a backup":return "import backup";case "Photo quality":return "pictures compress size";
        case "Video quality":return "compress size";case "Music app":return "spotify apple youtube tidal deezer amazon soundcloud song songs convert links open in";case "Podcast app":return "pocket casts antennapod podcast addict show episode";case "Maps app for addresses":return "google maps waze directions";case "Calendar app for dates":return "event schedule";case "What notifications show":return "privacy preview";case "On the lock screen":return "lock screen locked preview privacy hide unlock";default:return "";}}
    /** Opens settings at the main page, from anywhere. */
    void openSettings(){settingsPage="";settingsQuery="";settings();}
    void openSettingsPage(String page){settingsPage=page;settingsQuery="";keepSettingsPage=true;settings();}
    /** Back from a settings page (or a search) to the main page; from the main page to the inbox. */
    void settingsBack(){if(!settingsPage.isEmpty()||!settingsQuery.isEmpty()){settingsPage="";settingsQuery="";settings();}else a.inbox();}
    /** Draws the settings page that's showing (and keeps your place on it when it's redrawn after a change). */
    void settings(){if(!a.screen.equals("settings")&&!keepSettingsPage){settingsPage="";settingsQuery="";}keepSettingsPage=false;
        String shown=settingsPage+"|"+(settingsQuery.isEmpty()?"":"search");
        int keep=a.screen.equals("settings")&&a.settingsScroll!=null&&shown.equals(settingsShown)?a.settingsScroll.getScrollY():a.pendingSettingsY;a.pendingSettingsY=0;settingsShown=shown;
        a.remember();a.base("settings");a.header(settingsTitle(settingsPage),this::settingsBack);
        if(settingsPage.isEmpty()||settingsPage.equals("connection"))a.connection();
        ScrollView sc=new ScrollView(a);a.settingsScroll=sc;LinearLayout content=a.vertical();content.setPadding(a.dp(4),0,a.dp(4),a.dp(32));sc.addView(content);a.root.addView(sc,new LinearLayout.LayoutParams(-1,0,1));
        if(settingsPage.isEmpty()){EditText search=a.input("Search settings");search.setSingleLine(true);search.setText(settingsQuery);search.setSelection(search.length());search.setContentDescription("Search settings");
            LinearLayout.LayoutParams sl=new LinearLayout.LayoutParams(-1,-2);sl.setMargins(0,a.dp(2),0,a.dp(6));content.addView(a.clearable(search),sl);
            LinearLayout body=a.vertical();content.addView(body,new LinearLayout.LayoutParams(-1,-2));settingsHome(body);
            search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int b,int c){}public void onTextChanged(CharSequence s,int a,int b,int c){}
                public void afterTextChanged(Editable e){settingsQuery=e.toString();settingsShown=settingsPage+"|"+(settingsQuery.isEmpty()?"":"search");body.removeAllViews();settingsHome(body);}});}
        else settingsPageRows(settingsPage,content);
        if(settingsQuery.isEmpty())a.keyboardDown();
        a.restoreScroll(sc,keep);}
    /** The main page: who you're connected as, then each page with what's set there; or, while searching, the settings that match. */
    void settingsHome(LinearLayout body){String q=settingsQuery.trim();
        if(!q.isEmpty()){settingsFilter=q;int before=body.getChildCount();
            for(String page:SETTINGS_PAGES){settingsFilterPage=settingsTitle(page);settingsGroups.clear();settingsPageRows(page,body);
                for(View[] g:settingsGroups)if(((LinearLayout)g[1]).getChildCount()==0){body.removeView(g[0]);body.removeView(g[1]);}}
            settingsFilter=null;settingsFilterPage="";settingsGroups.clear();
            if(body.getChildCount()==before){TextView none=a.text("No settings match “"+q+"”.",15,a.muted,false);none.setGravity(Gravity.CENTER);none.setPadding(a.dp(24),a.dp(32),a.dp(24),a.dp(24));body.addView(none);}
            return;}
        android.content.SharedPreferences prefs=a.getSharedPreferences("paired",MODE_PRIVATE);
        // Who this is connected as.
        LinearLayout hero=a.row();hero.setPadding(a.dp(16),a.dp(16),a.dp(16),a.dp(16));hero.setBackground(a.shape(a.pageCard(),24));hero.setElevation(a.dp(2));a.pressDim(hero);
        ImageView logo=a.menuChip(R.drawable.ic_chat,a.BLUE);logo.setPadding(a.dp(11),a.dp(11),a.dp(11),a.dp(11));logo.setBackground(a.shape(a.BLUE,16));hero.addView(logo,new LinearLayout.LayoutParams(a.dp(52),a.dp(52)));
        LinearLayout who=a.vertical();who.setPadding(a.dp(14),0,a.dp(4),0);who.addView(a.text("Message Center",18,a.ink,true));
        TextView state=a.text(PairedService.status(a),13,a.muted,false);state.setPadding(0,a.dp(2),0,0);who.addView(state);TextView version=a.text("Version "+BuildConfig.VERSION_NAME,12,a.muted,false);version.setPadding(0,a.dp(2),0,0);who.addView(version);
        hero.addView(who,new LinearLayout.LayoutParams(0,-2,1));hero.addView(a.text("›",20,a.muted,false));hero.setContentDescription("Connection: "+PairedService.status(a));hero.setOnClickListener(v->openSettingsPage("connection"));
        LinearLayout.LayoutParams hl=new LinearLayout.LayoutParams(-1,-2);hl.setMargins(a.dp(1),a.dp(8),a.dp(1),a.dp(6));body.addView(hero,hl);
        // Each page, with a word on what's set there.
        String typing=prefs.getBoolean("send_typing",true)?"Typing shown":"Typing hidden",undo=a.undoSendOn()?"undo send "+a.undoSendSeconds()+" s":"no undo send";
        LinearLayout pages=settingsGroup(body,null);
        settingRow(pages,R.drawable.ic_chat,0xff3b82f6,"Messages",typing+" · "+undo+" · suggested replies, effects, previews",null,()->openSettingsPage("messages"));
        String reading=a.chatSettings.readLanguage();
        settingRow(pages,R.drawable.ic_translate,0xff3b82f6,"Translation",reading.isEmpty()?"Incoming messages · off":"Incoming messages · read in "+Translation.label(reading),null,()->openSettingsPage("translation"));
        settingRow(pages,R.drawable.ic_gallery,0xfff59e0b,"Photos & media","Photos "+PhotoQuality.label(a.photoQuality()).toLowerCase(Locale.ROOT)+" · videos "+PhotoQuality.label(a.videoQuality()).toLowerCase(Locale.ROOT)+" · text in pictures "+(PhotoText.enabled(a)?"on":"off"),null,()->openSettingsPage("media"));
        boolean allowed=a.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED;int nudge=Nudges.minutes(a);
        settingRow(pages,R.drawable.ic_bell,0xff8b5cf6,"Notifications",(allowed?NotificationPrivacy.label(NotificationPrivacy.mode(a)):"Off")+" · "+(nudge<=0?"no reminders":"reminders every "+(nudge==60?"hour":(nudge/60)+" hours"))+" · alerts, bubbles",null,()->openSettingsPage("notifications"));
        long arUntil=PairedService.autoReplyUntil(a);int arrivals=Arrivals.all(a).size();
        settingRow(pages,R.drawable.ic_bolt,0xff14b8a6,"Automation",(arUntil>System.currentTimeMillis()?"Busy reply on":"Busy reply off")+" · "+(arrivals>0?arrivals+" arrival "+(arrivals==1?"text":"texts"):"arrival texts")+" · codes",null,()->openSettingsPage("automation"));
        String themeMode=prefs.getString("theme","system");
        settingRow(pages,R.drawable.ic_palette,0xffec4899,"Appearance",(themeMode.equals("light")?"Light":themeMode.equals("dark")?"Dark":themeMode.equals("black")?"Black":"Matches phone")+" · text "+a.scaleLabel(a.textScale).toLowerCase(Locale.ROOT)+" · chat color"+(Fonts.has(a)?" · "+Fonts.inUse(a):""),null,()->openSettingsPage("appearance"));
        MusicLinks.App music=MusicApps.chosen(a,false);
        settingRow(pages,R.drawable.ic_apps,0xff0ea5e9,"Apps",(music!=null?"Music in "+music.label+" · podcasts":"Music, podcasts")+", maps & calendar",null,()->openSettingsPage("apps"));
        boolean restricted=a.batteryRestricted();
        settingRow(pages,R.drawable.ic_link,0xff22c55e,"Connection",restricted?"Background activity needs your OK":"Reconnect, pair again, background activity",null,()->openSettingsPage("connection"));
        settingRow(pages,R.drawable.ic_backup,0xff64748b,"Data & about","Back up, restore, report a problem, updates",null,()->openSettingsPage("data"));}
    /** One settings page's rows (also used, filtered, by search). */
    void settingsPageRows(String page,LinearLayout content){android.content.SharedPreferences prefs=a.getSharedPreferences("paired",MODE_PRIVATE);
        switch(page){
        case "messages":{LinearLayout g=settingsGroup(content,"While you chat");
            settingSwitch(g,R.drawable.ic_keyboard,0xff3b82f6,"Typing indicators","Let others see when you're typing",prefs.getBoolean("send_typing",true),on->prefs.edit().putBoolean("send_typing",on).apply());
            int phone=a.chatSettings.phoneReceipts();
            settingRow(g,R.drawable.ic_eye,0xff6366f1,"Read receipts","Chosen per chat: long-press a chat to turn them on",null,()->new AlertDialog.Builder(a).setTitle("Read receipts")
                .setMessage("Off for every chat unless you turn them on for that chat (long-press it in the list, or tap its name at the top of the chat). When on, opening the chat here marks it read on your phone and Google Messages sends a receipt. When off, the chat isn't marked read, so it stays unread in Google Messages.\n\nGoogle Messages' own \"Send read receipts\" setting: "+(phone==1?"on.":phone==0?"off, so no receipts are sent for any chat.":"not reported yet.")+"\n\nPins and chat themes are kept in this app only; pinning here doesn't change Google Messages.").setPositiveButton("OK",null).show());
            settingRow(g,R.drawable.ic_undo,0xfff97316,"Undo send","How long you have to take a message back after tapping send",a.undoSendOn()?a.undoSendSeconds()+(a.undoSendSeconds()==1?" second":" seconds"):"Off",a::chooseUndoSend);
            settingSwitch(g,R.drawable.ic_sparkle,0xffa855f7,"Suggested replies","Replies to tap above the message box, worked out on this phone",a.smartRepliesOn(),on->prefs.edit().putBoolean("smart_replies",on).apply());
            settingRow(g,R.drawable.ic_send,0xff0ea5e9,"Quick replies","Saved phrases above the message box",a.quickRepliesOn()?a.quickReplies().size()+" saved":"Off",a::editQuickReplies);
            TaskApps.App taskApp=TaskApps.chosen(a);
            settingRow(g,R.drawable.ic_task,0xff10b981,"Tasks","Where “Create task” sends a message (long-press it)",taskApp==null?"Not chosen":taskApp.label,()->a.chooseTaskApp(null));
            settingSwitch(g,R.drawable.ic_car,0xff64748b,"Say when a reply was spoken","Replies you dictate in Android Auto end with “— sent by voice”, so typos make sense",PairedService.voiceNoteOn(a),on->prefs.edit().putBoolean("voice_note",on).apply());
            LinearLayout show=settingsGroup(content,"What chats show");
            settingSwitch(show,R.drawable.ic_sparkle,0xffa855f7,"Message effects","Balloons, Slam, invisible ink and other effects iPhones send, and phrases like “Happy birthday”",a.effectsOn(),on->prefs.edit().putBoolean("message_effects",on).apply());
            settingSwitch(show,R.drawable.ic_link,0xff14b8a6,"Link previews","Only for contacts and chats you've written in",a.linkPreviewsOn(),on->prefs.edit().putBoolean("link_previews",on).apply());
            settingSwitch(show,R.drawable.ic_call,0xff22c55e,"Calls in chats","A line for each call with the person and how long it lasted. Only on this phone, never sent",a.callsOn(),on->{
                prefs.edit().putBoolean("show_calls",on).apply();if(on&&a.checkSelfPermission(Manifest.permission.READ_CALL_LOG)!=PackageManager.PERMISSION_GRANTED)a.requestPermissions(new String[]{Manifest.permission.READ_CALL_LOG},a.CALL_LOG_PERMISSION);});
            settingSwitch(show,R.drawable.ic_tag,0xfff59e0b,"Separate promotions","Texts from businesses and short codes go in Promotions",a.promotionsSeparate(),on->prefs.edit().putBoolean("promotions_separate",on).apply());
            if(!Avatars.canUsePhonePhotos(a))settingRow(show,R.drawable.ic_contact,0xff22c55e,"Use names and photos from contacts","Full first names (like \"Hannah Kay\") and contact photos",null,()->{if(a.shouldShowRequestPermissionRationale(Manifest.permission.READ_CONTACTS)||!prefs.getBoolean("asked_contacts",false)){prefs.edit().putBoolean("asked_contacts",true).apply();a.requestPermissions(new String[]{Manifest.permission.READ_CONTACTS},a.CONTACTS_PERMISSION);}
                else a.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+a.getPackageName())));});
            break;}
        case "translation":{String read=a.chatSettings.readLanguage(),last=a.chatSettings.lastReadLanguage();
            LinearLayout engine=settingsGroup(content,"Translator");a.qualityStatusView=settingRow(engine,R.drawable.ic_translate,0xff8b5cf6,"Translation quality",QualityTranslation.status(a),null,a::qualitySettings);a.ui.removeCallbacks(a.qualitySettingsTick);a.ui.postDelayed(a.qualitySettingsTick,1500);
            LinearLayout receive=settingsGroup(content,"Messages I receive");
            settingSwitch(receive,R.drawable.ic_translate,0xff3b82f6,"Translate incoming messages","For every chat. Detects the language automatically.",!read.isEmpty(),on->{a.setReadingLanguage(on?(last.isEmpty()?Translation.defaultLanguage(a):last):"");settings();});
            if(!read.isEmpty())settingRow(receive,R.drawable.ic_eye,0xff3b82f6,"Read messages in","Other languages appear translated inside the message bubble",Translation.label(read),()->a.languagePicker("Read messages in",read,false,false,code->{a.setReadingLanguage(code);settings();}));
            settingSwitch(engine,R.drawable.ic_download,0xff10b981,"Language packs on mobile data","Off: they wait for Wi-Fi, or you're asked. Each is about 20–40 MB.",Translation.mobileData(a),on->{Translation.setMobileData(a,on);settings();});
            if(settingsFilter==null){a.note(content,read.isEmpty()?"Received messages appear as written. You can still translate a message by holding it.":"Applies to all chats. Tap Show original to see the original message. Translation runs on this phone; language packs download once.");
                a.note(content,"To translate messages you send, choose a Sending language in that chat's Details. Each chat can have its own language.");}
            break;}
        case "media":{LinearLayout send=settingsGroup(content,"What you send");
            settingRow(send,R.drawable.ic_gallery,0xfff59e0b,"Photo quality","Photos prepare on this phone while you type",PhotoQuality.label(a.photoQuality()),a::choosePhotoQuality);
            settingRow(send,R.drawable.ic_videocam,0xffef4444,"Video quality",VideoPlan.describe(a.videoQuality()),PhotoQuality.label(a.videoQuality()),a::chooseVideoQuality);
            settingRow(send,R.drawable.ic_file,0xff64748b,"Saved attachments","Queued photos and videos survive closing the app; unconfirmed sends wait for review",String.valueOf(new MediaOutbox(a).all().size()),a::savedAttachments);
            LinearLayout get=settingsGroup(content,"What you receive");
            settingSwitch(get,R.drawable.ic_download,0xff3b82f6,"Download full-quality photos","Off shows previews only and uses less data",a.fullPhotos(),on->prefs.edit().putBoolean("full_photos",on).apply());
            settingSwitch(get,R.drawable.ic_search,0xff8b5cf6,"Search text in pictures","Reads printed English text in downloaded photos, on this phone (open-source Tesseract)",PhotoText.enabled(a),on->{prefs.edit().putBoolean("photo_text",on).apply();if(on)PhotoText.indexDownloaded(a,true);else PhotoText.clear(a);a.searchedFor="";});
            int indexed;try(PhotoText index=new PhotoText(a)){indexed=index.count();}
            settingRow(get,R.drawable.ic_refresh,0xff14b8a6,"Scan downloaded pictures","Includes older pictures already downloaded here; does not download remote photos",indexed+" indexed",()->{PhotoText.indexDownloaded(a,true);a.toast("Indexing downloaded pictures. Search results update as they finish.");});
            break;}
        case "notifications":{LinearLayout alerts=settingsGroup(content,null);
            boolean allowed=a.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED;
            settingRow(alerts,R.drawable.ic_bell,0xff8b5cf6,"Notifications",allowed?"Sound, vibration and per-chat options":"Turn on to hear about new messages",allowed?"On":"Off",()->{if(!allowed)a.requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},101);else a.startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,a.getPackageName()));});
            String shows=NotificationPrivacy.mode(a);
            int ownChats=NotificationPrivacy.ownCount(a);String ownNote=ownChats==0?" Change it for one chat in its Details.":" "+ownChats+(ownChats==1?" chat has":" chats have")+" its own (in Details).";
            settingRow(alerts,R.drawable.ic_eye,0xff6366f1,"What notifications show",(shows.equals(NotificationPrivacy.ALL)?"Who it's from and what they said.":shows.equals(NotificationPrivacy.NAME)?"Who it's from, not what they said.":"Just “New message”. Bubbles are off, since they show who it is.")+ownNote,NotificationPrivacy.label(shows),()->{
                List<String> labels=java.util.Arrays.asList("Name and message","Name only","Nothing (just “New message”)");String[] values={NotificationPrivacy.ALL,NotificationPrivacy.NAME,NotificationPrivacy.NONE};List<Runnable> actions=new ArrayList<>();
                for(String v:values)actions.add(()->{NotificationPrivacy.set(a,v);PairedService.refreshChatNotifications(a);if(a.screen.equals("settings"))settings();});
                a.menuSheet("What notifications show",labels,actions);});
            String lock=NotificationPrivacy.lockMode(a);
            settingRow(alerts,R.drawable.ic_lock,0xff0ea5e9,"On the lock screen",lock.equals(NotificationPrivacy.NAME)?"Who it's from, not what they said, until you unlock.":lock.equals(NotificationPrivacy.NONE)?"Just “New message” until you unlock.":"Shows the same as when your phone is unlocked.",NotificationPrivacy.lockLabel(lock),()->{
                List<String> labels=java.util.Arrays.asList("Same as when unlocked","Name only","Nothing (just “New message”)");String[] values={NotificationPrivacy.SAME,NotificationPrivacy.NAME,NotificationPrivacy.NONE};List<Runnable> actions=new ArrayList<>();
                for(String v:values)actions.add(()->{NotificationPrivacy.setLockMode(a,v);PairedService.refreshChatNotifications(a);if(a.screen.equals("settings"))settings();});
                a.menuSheet("While your phone is locked, notifications show",labels,actions);});
            boolean heads=ChatHeads.on(a);
            settingRow(alerts,R.drawable.ic_chat,0xff14b8a6,"Floating chats",heads?"Message Center's chat heads: how strong they are at each step is below":"Android's bubbles. Chat heads can be see-through instead",heads?"Chat heads":"Android's bubbles",this::chooseFloatingStyle);
            settingRow(alerts,R.drawable.ic_notification,0xff64748b,"Hide \"Message Center is running\"","Android requires it while connected. Turn it off and messages still arrive; you're told if the connection drops.",null,()->{try{a.startActivity(PairedService.channelSettings(a,PairedService.RUNNING));}catch(Exception e){a.openAppSettings();}});
            if(heads)chatHeadSettings(content);
            LinearLayout words=settingsGroup(content,"Alerts that get through");
            String keywords=prefs.getString("alert_keywords","");
            settingRow(words,R.drawable.ic_search,0xfff59e0b,"Keyword alerts","Notify for these words, even in muted chats",keywords.isEmpty()?"None":keywords,a::editKeywords);
            String mentionNames=prefs.getString("mention_name","");
            settingRow(words,R.drawable.ic_at,0xff3b82f6,"Mention alerts","Notify when someone @mentions you",mentionNames.isEmpty()?"Off":"@"+mentionNames,a::editMentionNames);
            LinearLayout remind=settingsGroup(content,"Reminders");
            settingSwitch(remind,R.drawable.ic_bell,0xff8b5cf6,"Hourly unread pill","At the top of each hour, stays for 5 minutes. Tap for a floating unread panel; swipe or × to dismiss.",HourlyUnread.enabled(a),on->HourlyUnread.setEnabled(a,on));
            boolean notchAllowed=HourlyUnread.overlayAllowed(a);
            settingRow(remind,R.drawable.ic_chat,0xff14b8a6,"Show above other apps",notchAllowed?"The pill and unread panel can appear over your current app.":"Allow the floating pill and unread panel. Otherwise a 5-minute notification is used.",notchAllowed?"Allowed":"Allow",()->{try{a.startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+a.getPackageName())));}catch(Exception e){a.openAppSettings();}});
            settingRow(remind,R.drawable.ic_settings,0xff8b5cf6,"Pill size & position","Size, position, softer background and direct notch taps",null,this::hourlyPillSettings);
            settingRow(remind,R.drawable.ic_clock,0xff64748b,"Preview hourly pill","Uses your unread conversations; nothing appears when you're caught up.",null,()->{if(!HourlyUnread.enabled(a)){a.toast("Turn on Hourly unread pill first.");return;}HourlyUnread.preview(a);});
            int nudge=Nudges.minutes(a);
            TextView reminderLine=settingRow(remind,R.drawable.ic_clock,0xffef4444,"Unread reminders",nudge>0?"Checking…":"For pinned chats you haven't read",nudge<=0?"Off":nudge==60?"Every hour":"Every "+(nudge/60)+" hours",()->{
                List<String> labels=java.util.Arrays.asList("Every hour","Every 2 hours","Every 4 hours","Off");int[] values={60,120,240,0};List<Runnable> actions=new ArrayList<>();
                for(int v:values)actions.add(()->{a.decoder.execute(()->Nudges.setMinutes(a,v));a.ui.postDelayed(()->{if(a.screen.equals("settings"))settings();},150);});
                a.menuSheet("Remind me about unread pinned chats",labels,actions);});
            if(nudge>0){if(settingsFilter==null)a.decoder.execute(()->{Nudges.reschedule(a);String line=Nudges.summary(a);a.ui.post(()->reminderLine.setText(line+"\nUp to 3 times, not 10 PM–8 AM, not for muted or snoozed chats."));});
                settingRow(remind,R.drawable.ic_send,0xff64748b,"Send a test reminder",null,null,()->{Nudges.test(a);a.toast("Sent. Check your notifications.");});}
            break;}
        case "automation":{LinearLayout busy=settingsGroup(content,"When you're busy");
            long arUntil=PairedService.autoReplyUntil(a);boolean arOn=arUntil>System.currentTimeMillis();
            settingRow(busy,R.drawable.ic_bolt,0xff14b8a6,"Busy auto-reply",arOn?"“"+PairedService.autoReplyText(a)+"”":"Answers saved contacts once an hour while you're busy",arOn?(arUntil==Long.MAX_VALUE?"On":"Until "+a.timeOnly(arUntil)):"Off",a::autoReplyMenu);
            settingRow(busy,R.drawable.ic_add,0xff64748b,"Busy tile","Turn busy auto-reply on or off from the pull-down shade",null,a::addBusyTile);
            LinearLayout places=settingsGroup(content,"Places");
            int arrivals=Arrivals.all(a).size(),placeCount=Arrivals.places(a).size();
            settingRow(places,R.drawable.ic_arrive,0xff22c55e,"Text on arrival","Texts someone when you get to a place you pick (set it up from a chat's ⊕)",arrivals>0?arrivals+" on":placeCount>0?placeCount+(placeCount==1?" place":" places"):"Off",a::arrivalSettings);
            LinearLayout codes=settingsGroup(content,"Verification codes");
            settingSwitch(codes,R.drawable.ic_copy,0xff3b82f6,"Auto-copy verification codes","New codes go straight to the clipboard",PairedService.autoCopyCodes(a),on->prefs.edit().putBoolean("auto_copy_codes",on).apply());
            settingSwitch(codes,R.drawable.ic_key,0xfff59e0b,"Delete codes after a day","Verification texts from businesses (not your contacts or group chats) are deleted, in Google Messages too",PairedService.autoDeleteCodes(a),on->prefs.edit().putBoolean("auto_delete_codes",on).apply());
            settingRow(codes,R.drawable.ic_delete,0xffef4444,"Delete old verification codes now",null,null,a::clearOldCodes);
            break;}
        case "appearance":{LinearLayout looks=settingsGroup(content,"Look");
            String themeMode=prefs.getString("theme","system");
            settingRow(looks,R.drawable.ic_palette,0xffec4899,"Theme",themeMode.equals("black")?"True black for OLED screens: those pixels switch off":null,themeMode.equals("light")?"Light":themeMode.equals("dark")?"Dark":themeMode.equals("black")?"Black":"Match phone",
                ()->a.menuSheet("Theme",java.util.Arrays.asList("Match phone","Light","Dark","Black (saves battery on OLED)"),java.util.Arrays.<Runnable>asList(()->{a.appTheme("system");settings();},()->{a.appTheme("light");settings();},()->{a.appTheme("dark");settings();},()->{a.appTheme("black");settings();})));
            settingRow(looks,R.drawable.ic_chat,0xff3b82f6,"Chat color","For every chat. Any chat can still have its own (⋮ → Theme in that chat)",ChatTheme.of(a.chatSettings.allTheme()).label,()->a.chooseTheme(""));
            settingSwitch(looks,R.drawable.ic_done_all,0xff0ea5e9,"Unread count","How many messages are unread, next to Messages at the top",a.unreadCountOn(),on->prefs.edit().putBoolean("inbox_unread_count",on).apply());
            settingRow(looks,R.drawable.ic_text_size,0xff8b5cf6,"Text size",null,a.scaleLabel(a.textScale),()->{float[] sizes={0.9f,1f,1.15f,1.3f};List<Runnable> actions=new ArrayList<>();
                for(float f:sizes)actions.add(()->{prefs.edit().putFloat("text_scale",f).apply();settings();});
                a.menuSheet("Text size",java.util.Arrays.asList("Small","Default","Large","Larger"),actions);});
            fontSettings(content);
            break;}
        case "apps":{
            LinearLayout apps=settingsGroup(content,"Music and podcasts");
            settingRow(apps,R.drawable.ic_play,0xff22c55e,"Music app","Songs from any service open here: “Open in…” under the link",MusicApps.label(a,false),()->a.chooseMusicApp(false,a->{if(a.screen.equals("settings"))settings();}));
            settingSwitch(apps,R.drawable.ic_link,0xff14b8a6,"Universal links when there's no match","A song you send that isn't on the other person's app goes as its song.link page, which opens in any app",a.musicFallback(),on->prefs.edit().putBoolean("music_songlink",on).apply());
            settingRow(apps,R.drawable.ic_mic,0xffa855f7,"Podcast app","Shows and episodes from any app open here",MusicApps.label(a,true),()->a.chooseMusicApp(true,a->{if(a.screen.equals("settings"))settings();}));
            LinearLayout places=settingsGroup(content,"Addresses and dates");
            settingRow(places,R.drawable.ic_place,0xffef4444,"Maps app for addresses","Tap an address in a message to open it",a.mapsAppLabel(),()->a.chooseMapsApp(pkg->{if(a.screen.equals("settings"))settings();}));
            settingRow(places,R.drawable.ic_event,0xff3b82f6,"Calendar app for dates","Tap a date or time in a message to add it",a.calendarAppLabel(),()->a.chooseCalendarApp(pkg->{if(a.screen.equals("settings"))settings();}));
            break;}
        case "connection":{LinearLayout link=settingsGroup(content,"Google Messages");
            settingRow(link,R.drawable.ic_refresh,0xff22c55e,"Reconnect","Restart the connection to Google Messages. It also does this on its own when it gets stuck.",null,()->{PairedService.restart(a);new android.os.Handler().postDelayed(()->{if(a.screen.equals("settings"))settings();},400);});
            boolean restricted=a.batteryRestricted();
            settingRow(link,R.drawable.ic_battery,0xfff59e0b,"Background activity",restricted?"Battery optimization is on. Allow background activity so messages keep arriving.":"Battery optimization is off. On ColorOS, also allow auto-launch for Message Center and Google Messages.",restricted?"Fix":"OK",restricted?a::allowBackground:a::openAppSettings);
            settingRow(link,R.drawable.ic_open,0xff3b82f6,"Open Google Messages","It must stay your default texting app",null,a::openGoogle);
            settingRow(link,R.drawable.ic_link,0xff8b5cf6,"Sign in / pair again",null,null,a::signIn);
            LinearLayout stop=settingsGroup(content,"Disconnect");
            settingRow(stop,R.drawable.ic_stop,0xff64748b,"Stop background connection","Messages stop arriving here until you reconnect",null,()->{PairedService.disconnect(a,false);settings();});
            TextView forget=settingRow(stop,R.drawable.ic_delete,0xffdc2626,"Forget pairing and synced messages",null,null,()->new AlertDialog.Builder(a).setTitle("Forget this connection?").setMessage("Removes this app's pairing and synced cache from this phone. Your Google Messages chats stay in Google Messages. Remove Message Center in Google's Device pairing list to revoke it there too.").setNegativeButton("Cancel",null).setPositiveButton("Forget",(d,w)->{PairedService.disconnect(a,true);CookieManager.getInstance().removeAllCookies(null);a.inbox();}).show());
            ((TextView)((LinearLayout)forget.getParent()).getChildAt(0)).setTextColor(a.danger);
            break;}
        case "data":{LinearLayout data=settingsGroup(content,"Your data");
            settingRow(data,R.drawable.ic_backup,0xff3b82f6,"Back up app data","Starred messages, nicknames, notes, reminders and settings, to Downloads",null,a::backupNow);
            settingRow(data,R.drawable.ic_history,0xff14b8a6,"Restore from a backup",null,null,()->{try{a.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"application/json","text/plain","application/octet-stream"}),a.RESTORE_BACKUP);}catch(Exception e){a.toast("No file picker is available.");}});
            LinearLayout about=settingsGroup(content,"About");
            settingRow(about,R.drawable.ic_info,0xff64748b,"Message Center","Connects this phone directly to Google. Older history loads in pages and may be incomplete.",BuildConfig.VERSION_NAME,null);
            settingRow(about,R.drawable.ic_bug,0xffef4444,"Report a problem","Makes a file with what went wrong for you to send",null,()->reportProblem(""));
            settingRow(about,R.drawable.ic_download,0xff22c55e,"Updates on GitHub",null,null,()->a.startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/bags156/message-center/releases"))));
            break;}
        default:break;}}
    /** Asks what happened, then bundles diagnostics (no message text) into a file to send however you like. */
    void reportProblem(String what){LinearLayout content=a.vertical();content.setPadding(a.dp(20),a.dp(8),a.dp(20),0);
        EditText e=a.input("What went wrong? (optional)");e.setSingleLine(false);e.setMinLines(2);e.setText(what);content.addView(e);
        File bad=Diagnostics.lastBadFile();android.widget.CheckBox include=new android.widget.CheckBox(a);
        if(bad!=null){include.setText("Include the picture or video that wouldn't open ("+PairedProtocol.size(bad.length())+")");include.setChecked(true);include.setTextColor(a.ink);content.addView(include);}
        TextView fine=a.text("Includes the app's version, your phone model, the connection history and the app's error log. No message text. You choose where to send it next (email, Drive…).",13,a.muted,false);fine.setPadding(0,a.dp(10),0,0);content.addView(fine);
        new AlertDialog.Builder(a).setTitle("Report a problem").setView(content).setNegativeButton("Cancel",null).setPositiveButton("Create report",(d,w)->{String note=e.getText().toString().trim();boolean withFile=bad!=null&&include.isChecked();
            String details="Connection: "+PairedService.status(a)+(PairedService.ready()?" (ready)":" (not ready)")+"\n"+PairedService.backgroundSummary()+"\nPicture decoder: "+(HeifDecoder.lastProblem.isEmpty()?"no problems":HeifDecoder.lastProblem)
                +"\nNotifications allowed: "+(a.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED)+"\nBattery optimized: "+a.batteryRestricted()+"\nReminders: "+Nudges.summary(a).replace('\n',' ');
            a.decoder.execute(()->{try{File zip=Diagnostics.buildReport(a,note,details,withFile);Uri uri=MediaProvider.uri(zip,zip.getName());
                a.ui.post(()->{Intent send=new Intent(Intent.ACTION_SEND).setType("application/zip").putExtra(Intent.EXTRA_STREAM,uri).putExtra(Intent.EXTRA_SUBJECT,"Message Center problem report").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    send.setClipData(ClipData.newRawUri(zip.getName(),uri));a.startActivity(Intent.createChooser(send,"Send the report"));});}
            catch(Exception x){a.ui.post(()->a.toast("Couldn't make the report: "+x.getMessage()));}});}).show();}
    /** A group of settings on one raised, rounded card, under a small label (none when title is null). While searching, labelled with the page it's on. */
    LinearLayout settingsGroup(LinearLayout content,String title){String label=settingsFilter!=null?settingsFilterPage+(title==null?"":" · "+title):title;
        TextView h=null;if(label!=null){h=a.text(label,13,a.muted,true);h.setPadding(a.dp(16),a.dp(18),a.dp(16),a.dp(8));content.addView(h);}
        LinearLayout g=a.vertical();g.setBackground(a.shape(a.pageCard(),22));g.setClipToOutline(true);g.setElevation(a.dp(2));
        LinearLayout.LayoutParams gl=new LinearLayout.LayoutParams(-1,-2);gl.setMargins(a.dp(1),label==null?a.dp(8):0,a.dp(1),a.dp(2));content.addView(g,gl);
        if(settingsFilter!=null)settingsGroups.add(new View[]{h==null?new View(a):h,g});return g;}
    void addSettingRow(LinearLayout group,View row){if(group.getChildCount()>0){View line=new View(a);line.setBackgroundColor((a.ink&0x00ffffff)|0x14000000);LinearLayout.LayoutParams ll=new LinearLayout.LayoutParams(-1,Math.max(1,a.dp(1)/2));ll.setMarginStart(a.dp(60));group.addView(line,ll);}
        group.addView(row,new LinearLayout.LayoutParams(-1,-2));}
    /** Whether a setting is one of the search's results: every word typed is in its name, description, value or page (or words people use for it). */
    boolean settingShown(String title,String sub,String value){if(settingsFilter==null)return true;
        String hay=ContactSearch.fold(title+" "+(sub==null?"":sub)+" "+(value==null?"":value)+" "+settingsFilterPage+" "+settingKeywords(title));
        for(String w:settingsFilter.trim().split("\\s+")){String f=ContactSearch.fold(w);if(!f.isEmpty()&&!hay.contains(f))return false;}return true;}
    LinearLayout settingLine(int icon,int color,String title,String sub,TextView[] lineOut){LinearLayout r=a.row();r.setGravity(Gravity.CENTER_VERTICAL);r.setPadding(a.dp(14),a.dp(12),a.dp(14),a.dp(12));r.setMinimumHeight(a.dp(62));
        if(icon!=0)r.addView(a.menuChip(icon,color),new LinearLayout.LayoutParams(a.dp(32),a.dp(32)));
        LinearLayout texts=a.vertical();texts.setPadding(icon!=0?a.dp(14):a.dp(2),0,a.dp(4),0);texts.addView(a.text(title,16,a.ink,false));
        TextView line=a.text(sub==null?"":sub,13,a.muted,false);line.setPadding(0,a.dp(2),0,0);line.setVisibility(sub==null?View.GONE:View.VISIBLE);line.setMaxLines(4);line.setEllipsize(TextUtils.TruncateAt.END);texts.addView(line);
        r.addView(texts,new LinearLayout.LayoutParams(0,-2,1));lineOut[0]=line;return r;}
    /** A setting: a colored icon, its name, an optional line under it, and its current value with a › when tapping it changes it. Returns the line so it can update. */
    TextView settingRow(LinearLayout group,int icon,int color,String title,String sub,String value,Runnable tap){TextView[] line=new TextView[1];LinearLayout r=settingLine(icon,color,title,sub,line);
        // A long value ("Name and message") goes under the name, so the name isn't squeezed onto two lines.
        boolean below=value!=null&&value.length()>14;
        if(below){TextView v=a.text(value,14,a.ink,true);v.setPadding(0,a.dp(2),0,0);v.setSingleLine(true);v.setEllipsize(TextUtils.TruncateAt.END);((LinearLayout)line[0].getParent()).addView(v,1);}
        String shown=(value==null||below?"":value)+(tap==null?"":(value==null||value.isEmpty()||below?"":"  ")+"›");
        if(!shown.isEmpty()){TextView v=a.text(shown,14,a.muted,false);v.setPadding(a.dp(10),0,0,0);v.setMaxWidth(a.dp(160));v.setSingleLine(true);v.setEllipsize(TextUtils.TruncateAt.MIDDLE);r.addView(v);}
        if(tap!=null){a.pressable(r);r.setOnClickListener(x->tap.run());}
        r.setContentDescription(title+(value==null?"":", "+value)+(sub==null?"":". "+sub));
        if(settingShown(title,sub,value))addSettingRow(group,r);return line[0];}
    /** An on/off setting with a switch; changing it saves at once and leaves the screen where it is. */
    /** Floating chats as Android's bubbles, or as Message Center's own chat heads (which can be see-through). */
    void chooseFloatingStyle(){boolean heads=ChatHeads.on(a);
        a.menuSheet("Floating chats",java.util.Arrays.asList((heads?"":"\u2713 ")+"Android's bubbles",(heads?"\u2713 ":"")+"Message Center's chat heads (see-through)"),java.util.Arrays.<Runnable>asList(
            ()->{a.getSharedPreferences("paired",MODE_PRIVATE).edit().putString(ChatHeads.STYLE,"android").apply();PairedService.floatingStyleChanged(a);settings();},
            ()->{a.getSharedPreferences("paired",MODE_PRIVATE).edit().putString(ChatHeads.STYLE,ChatHeads.HEADS).apply();PairedService.floatingStyleChanged(a);settings();
                if(!ChatHeads.allowed(a)){a.toast("Allow Message Center to display over other apps for chat heads.");askOverlay();}}));}
    void askOverlay(){try{a.startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+a.getPackageName())));}catch(Exception e){a.toast("Open Settings → Apps → Message Center → Display over other apps.");}}
    Dialog hourlyPillSettings(){
        LinearLayout box=a.vertical();box.setPadding(a.dp(6),a.dp(4),a.dp(6),a.dp(8));Dialog[] dialog=new Dialog[1];
        box.addView(a.text("Pill size & position",20,a.ink,true));
        TextView about=a.text("Tap Preview, then adjust the sliders to see changes live. The five-minute timer keeps running.",13,a.muted,false);about.setPadding(0,a.dp(8),0,a.dp(10));box.addView(about);
        android.widget.Switch camera=new android.widget.Switch(a);camera.setText("Around camera cutout");camera.setTextColor(a.ink);camera.setTextSize(15);camera.setMinimumHeight(a.dp(48));camera.setChecked(HourlyUnread.aroundCamera(a));box.addView(camera);
        camera.setOnCheckedChangeListener((v,on)->{a.getSharedPreferences("paired",MODE_PRIVATE).edit().putBoolean("hourly_camera",on).apply();HourlyUnread.styleChanged(a);});
        TextView hint=a.text("Aligns around the camera opening. If the status bar blocks taps, use the small handle underneath, or enable direct notch taps below.",12,a.muted,false);hint.setPadding(0,a.dp(2),0,a.dp(8));box.addView(hint);
        hourlyPillSlider(box,"Background strength","hourly_opacity",70,100);
        hourlyPillSlider(box,"Width","hourly_width",140,360);
        hourlyPillSlider(box,"Height","hourly_height",28,88);
        hourlyPillSlider(box,"Horizontal position","hourly_x",-160,160);
        hourlyPillSlider(box,"Vertical position","hourly_y",-80,240);
        hourlyPillSlider(box,"Corner rounding","hourly_radius",0,44);
        box.addView(a.button(PillAccessibilityService.active()!=null?"Direct notch taps: enabled":"Enable direct notch taps",false,()->{dialog[0].dismiss();openPillAccessSettings();}));
        TextView access=a.text("Optional Android accessibility access lets the pill receive taps over the status bar. Pill controls do not read your screen, take screenshots, or control other apps.",12,a.muted,false);access.setPadding(0,0,0,a.dp(8));box.addView(access);
        TextView fit=a.text("Size stays within your screen. Larger text and camera openings can set a minimum height; close keeps an easy-to-tap area.",12,a.muted,false);fit.setPadding(0,a.dp(4),0,a.dp(8));box.addView(fit);
        box.addView(a.button("Preview with unread chats",true,()->{if(!HourlyUnread.enabled(a)){a.toast("Turn on Hourly unread pill first.");return;}if(!HourlyUnread.overlayAllowed(a)){askOverlay();return;}HourlyUnread.preview(a);}));
        box.addView(a.button("Reset size & position",false,()->{HourlyUnread.resetStyle(a);dialog[0].dismiss();hourlyPillSettings();}));
        ScrollView sc=new ScrollView(a);sc.setVerticalScrollBarEnabled(false);sc.addView(box);dialog[0]=a.sheet(sc);return dialog[0];
    }
    void hourlyPillSlider(LinearLayout box,String title,String key,int min,int max){
        String suffix=key.equals("hourly_opacity")?"%":"";
        LinearLayout line=a.row();TextView name=a.text(title,14,a.ink,false),value=a.text(HourlyUnread.style(a,key)+suffix,14,a.muted,false);line.addView(name,new LinearLayout.LayoutParams(0,-2,1));line.addView(value);box.addView(line);
        android.widget.SeekBar slider=new android.widget.SeekBar(a);slider.setMax(max-min);slider.setProgress(HourlyUnread.style(a,key)-min);slider.setContentDescription(title);slider.setTag(key);slider.setSplitTrack(false);box.addView(slider,new LinearLayout.LayoutParams(-1,a.dp(48)));
        slider.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(android.widget.SeekBar b,int progress,boolean user){int n=progress+min;value.setText(n+suffix);if(user){a.getSharedPreferences("paired",MODE_PRIVATE).edit().putInt(key,n).apply();HourlyUnread.styleChanged(a);}}
            public void onStartTrackingTouch(android.widget.SeekBar b){}public void onStopTrackingTouch(android.widget.SeekBar b){}
        });
    }
    void openPillAccessSettings(){
        try{a.startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));a.toast("Choose Message Center: pill controls to enable or disable direct notch taps.");}
        catch(Exception e){a.toast("Open Android settings → Accessibility → Message Center: pill controls.");}
    }
    /** Settings → Notifications, with chat heads on: how see-through they are, the permission, and which chats float. */
    void chatHeadSettings(LinearLayout content){LinearLayout group=settingsGroup(content,"Chat heads");
        boolean may=ChatHeads.allowed(a);
        if(!may)settingRow(group,R.drawable.ic_lock,0xffef4444,"Display over other apps","Chat heads need this to float over other apps",null,this::askOverlay);
        // Each step: how solid the heads are (a head beside each slider shows it), and how long the first two last.
        headStep(group,0,"When a message comes in","How strong a head is when a new message arrives");
        headStep(group,1,"Then, settled","After that, while the message is still fresh");
        headStep(group,2,"Then, faded","Until you touch it again (touching one starts these steps over)");
        settingRow(group,R.drawable.ic_chat,0xff14b8a6,"Which chats float","The ones Android's bubble settings let float (all, or those you picked), and any you open as a bubble",null,()->a.startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_BUBBLE_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,a.getPackageName())));
        if(!ChatHeads.heads().isEmpty())settingRow(group,R.drawable.ic_close,0xff64748b,"Close all chat heads","Or drag them onto the \u2715 at the bottom of the screen",null,()->{ChatHeads.clear(a);settings();});}
    /** One step of a chat head's fading: its strength slider, and (for the first two) how long it lasts. */
    void headStep(LinearLayout group,int step,String title,String about){
        String key=step==0?ChatHeads.NEW:step==1?ChatHeads.MID:ChatHeads.OPACITY;int now=ChatHeads.strength(a,step);
        LinearLayout box=a.vertical();box.setPadding(a.dp(16),a.dp(12),a.dp(16),a.dp(8));
        LinearLayout top=a.row();top.addView(a.text(title,16,a.ink,false),new LinearLayout.LayoutParams(0,-2,1));TextView value=a.text(now+"%",14,a.muted,false);top.addView(value);box.addView(top);
        TextView sub=a.text(about,13,a.muted,false);sub.setPadding(0,a.dp(2),0,a.dp(4));box.addView(sub);
        LinearLayout slide=a.row();ImageView sample=new ImageView(a);sample.setImageResource(R.drawable.ic_chat);sample.setImageTintList(android.content.res.ColorStateList.valueOf(Color.WHITE));
        sample.setBackground(a.oval(ChatTheme.of(a.chatSettings.allTheme()).accent(a.dark)));sample.setPadding(a.dp(9),a.dp(9),a.dp(9),a.dp(9));sample.setAlpha(now/100f);sample.setContentDescription("How a chat head looks "+title.toLowerCase(java.util.Locale.ROOT));
        android.widget.SeekBar bar=new android.widget.SeekBar(a);bar.setMax(100-ChatHeads.MIN_OPACITY);bar.setProgress(now-ChatHeads.MIN_OPACITY);bar.setContentDescription(title+": chat heads' strength");bar.setSplitTrack(false);
        slide.addView(bar,new LinearLayout.LayoutParams(0,a.dp(40),1));LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(a.dp(40),a.dp(40));sp.setMarginStart(a.dp(10));slide.addView(sample,sp);box.addView(slide);
        bar.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener(){
            @Override public void onProgressChanged(android.widget.SeekBar b,int p,boolean user){int v=p+ChatHeads.MIN_OPACITY;value.setText(v+"%");sample.setAlpha(v/100f);
                if(user){a.getSharedPreferences("paired",MODE_PRIVATE).edit().putInt(key,v).apply();ChatHeads.refresh(a);ChatHeads.preview(a,step);}}
            @Override public void onStartTrackingTouch(android.widget.SeekBar b){}
            @Override public void onStopTrackingTouch(android.widget.SeekBar b){}});
        if(step<2){int secs=ChatHeads.seconds(a,step);int[] choices=step==0?new int[]{2,5,10,30,60}:new int[]{30,60,120,300,600,1800};
            TextView lasts=a.text("For "+duration(secs)+"  \u203a",14,ChatTheme.of(a.chatSettings.allTheme()).accent(a.dark),false);lasts.setPadding(0,a.dp(2),0,a.dp(6));lasts.setContentDescription(title+": lasts "+duration(secs)+". Tap to change.");
            lasts.setOnClickListener(v->{List<String> labels=new ArrayList<>();List<Runnable> actions=new ArrayList<>();
                for(int c:choices){labels.add((c==secs?"\u2713 ":"")+duration(c));actions.add(()->{a.getSharedPreferences("paired",MODE_PRIVATE).edit().putInt(step==0?ChatHeads.NEW_SECS:ChatHeads.MID_SECS,c).apply();settings();});}
                a.menuSheet(title+": for how long",labels,actions);});
            box.addView(lasts);}
        box.setContentDescription(title);if(settingShown(title,"see-through transparent opacity strength chat heads bubbles "+about,null))addSettingRow(group,box);}
    static String duration(int secs){return secs<60?secs+(secs==1?" second":" seconds"):secs%60==0?(secs/60)+(secs==60?" minute":" minutes"):(secs/60)+" min "+(secs%60)+" s";}
    static final int PICK_FONT=89;
    /**
     * Settings → Appearance: your uploaded fonts (each in its own lettering, with where it's used; a
     * bin to delete it), and which font each part of the app uses.
     */
    void fontSettings(LinearLayout content){LinearLayout group=settingsGroup(content,"Your fonts");List<Fonts.Entry> fonts=Fonts.library(a);
        for(Fonts.Entry e:fonts){Typeface face=Fonts.sample(a,e.id);Fonts.Entry checked=Fonts.entry(a,e.id);List<String> used=Fonts.usedFor(a,e.id);
            String usage=face==null?"This file won't load as a font":used.isEmpty()?"Not used yet":used.size()==Fonts.AREAS.size()?"Used everywhere":"Used for "+joinAnd(used);
            if(face!=null&&checked!=null&&checked.moved>0)usage+=" · Demo version: no "+checked.examples+(checked.moved>3?"…":"")+" (the phone's font fills in)";
            fontRow(group,e,face,usage);}
        settingRow(group,R.drawable.ic_add,0xfff97316,"Upload a font","A .ttf or .otf file. Your fonts stay here, to use wherever you like",null,()->{
            try{a.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),PICK_FONT);}catch(Exception x){a.toast("No file picker is available.");}});
        if(fonts.isEmpty())return;
        LinearLayout where=settingsGroup(content,"Font for each part");
        int[] icons={R.drawable.ic_chat,R.drawable.ic_keyboard,R.drawable.ic_apps,R.drawable.ic_text_size,R.drawable.ic_more,R.drawable.ic_settings,R.drawable.ic_app};
        int[] colors={0xff3b82f6,0xff0ea5e9,0xff22c55e,0xff8b5cf6,0xfff59e0b,0xff64748b,0xffec4899};
        for(int i=0;i<Fonts.AREAS.size();i++){String[] a=Fonts.AREAS.get(i);
            settingRow(where,icons[i],colors[i],a[1],a[2],Fonts.nameOf(a,Fonts.fontFor(a,a[0])),()->pickFontFor(a[0],a[1]));}}
    static String joinAnd(List<String> items){if(items.size()<=1)return items.isEmpty()?"":items.get(0);return String.join(", ",items.subList(0,items.size()-1))+" and "+items.get(items.size()-1);}
    /** An uploaded font: its name in its own lettering, where it's used, a bin to delete it. Tapping it offers to use it everywhere. */
    void fontRow(LinearLayout group,Fonts.Entry e,Typeface face,String usage){TextView[] line=new TextView[1];
        LinearLayout r=settingLine(R.drawable.ic_font,0xfff97316,e.name,usage,line);
        TextView title=(TextView)((LinearLayout)line[0].getParent()).getChildAt(0);
        // The name shows the font as it is, and the line under it stays plain, whatever font this page is in.
        title.setTypeface(face!=null?face:Typeface.DEFAULT);title.setTextSize(18);Fonts.area(title,"keep");Fonts.area(line[0],"keep");
        Runnable delete=()->a.menuSheet("Delete "+e.name+"?",java.util.Collections.singletonList("Delete"),java.util.Collections.<Runnable>singletonList(()->{
            Fonts.delete(a,e.id);Fonts.apply(a,a.frame,"settings");settings();a.toast(e.name+" deleted");}));
        r.addView(a.icon(R.drawable.ic_delete,a.muted,"Delete "+e.name,delete));
        a.pressable(r);r.setOnClickListener(v->{if(face==null){delete.run();return;}
            a.menuSheet(e.name,java.util.Arrays.asList("Use everywhere","Delete"),java.util.Arrays.<Runnable>asList(()->{Fonts.useEverywhere(a,e.id);Fonts.apply(a,a.frame,"settings");settings();},delete));});
        r.setContentDescription(e.name+". "+usage);
        if(settingShown("Font",e.name,usage))addSettingRow(group,r);}
    /** Choose the font for one part of the app: the phone's own or any uploaded one, each shown in its own lettering. */
    Dialog pickFontFor(String area,String label){LinearLayout content=a.vertical();Dialog[] d=new Dialog[1];String now=Fonts.fontFor(a,area);
        TextView heading=a.text("Font for "+label,20,a.ink,true);heading.setPadding(a.dp(8),a.dp(4),a.dp(8),a.dp(10));content.addView(heading);
        List<String[]> options=new ArrayList<>();options.add(new String[]{"","Phone's font"});for(Fonts.Entry e:Fonts.library(a))if(Fonts.sample(a,e.id)!=null)options.add(new String[]{e.id,e.name});
        LinearLayout list=a.vertical();ScrollView sc=new ScrollView(a);sc.setVerticalScrollBarEnabled(false);sc.addView(list);
        for(String[] o:options){LinearLayout r=a.row();r.setPadding(a.dp(12),a.dp(12),a.dp(12),a.dp(12));r.setMinimumHeight(a.dp(56));
            TextView name=a.text(o[1],19,a.ink,false);name.setTypeface(o[0].isEmpty()?Typeface.DEFAULT:Fonts.sample(a,o[0]));Fonts.area(name,"keep");r.addView(name,new LinearLayout.LayoutParams(0,-2,1));
            if(o[0].equals(now)){ImageView mark=new ImageView(a);mark.setImageResource(R.drawable.ic_check);mark.setColorFilter(ChatTheme.of(a.chatSettings.allTheme()).accent(a.dark));r.addView(mark,new LinearLayout.LayoutParams(a.dp(24),a.dp(24)));}
            r.setContentDescription(o[1]+(o[0].equals(now)?", in use":""));a.pressable(r);
            r.setOnClickListener(v->{d[0].dismiss();Fonts.setFontFor(a,area,o[0]);Fonts.apply(a,a.frame,"settings");settings();});list.addView(r);}
        content.addView(sc,new LinearLayout.LayoutParams(-1,-2));int max=Math.round(a.getResources().getDisplayMetrics().heightPixels*0.6f);
        sc.post(()->{if(sc.getHeight()>max){ViewGroup.LayoutParams lp=sc.getLayoutParams();lp.height=max;sc.setLayoutParams(lp);}});
        d[0]=a.sheet(content);return d[0];}
    /** Takes the picked file as the app's font (checking it is one first). */
    void useFont(Uri uri){String picked="font";try(android.database.Cursor q=a.getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){if(q!=null&&q.moveToFirst()&&!q.isNull(0))picked=q.getString(0);}catch(Exception ignored){}
        String name=picked;a.decoder.execute(()->{try{Fonts.Entry done=Fonts.install(a,uri,name);boolean used=!Fonts.usedFor(a,done.id).isEmpty();
            a.ui.post(()->{Fonts.apply(a,a.frame,"settings");if(a.screen.equals("settings"))settings();a.toast(used?done.name+" is in use. Change where under Font for each part.":done.name+" added. Pick where to use it under Font for each part.");});}
            catch(Exception e){a.ui.post(()->a.toast(e.getMessage()!=null?e.getMessage():"That font couldn't be used."));}});}
    void settingSwitch(LinearLayout group,int icon,int color,String title,String sub,boolean on,java.util.function.Consumer<Boolean> change){TextView[] line=new TextView[1];LinearLayout r=settingLine(icon,color,title,sub,line);a.pressable(r);
        android.widget.Switch sw=new android.widget.Switch(a);sw.setChecked(on);sw.setContentDescription(title);
        int[][] states={{android.R.attr.state_checked},{}};
        sw.setThumbTintList(new ColorStateList(states,new int[]{a.BLUE,a.dark?0xffb8bcc6:0xfff4f5f8}));sw.setTrackTintList(new ColorStateList(states,new int[]{(a.BLUE&0x00ffffff)|0x80000000,(a.muted&0x00ffffff)|0x60000000}));
        sw.setOnCheckedChangeListener((b,checked)->change.accept(checked));r.setOnClickListener(x->sw.toggle());r.addView(sw);
        if(settingShown(title,sub,on?"on":"off"))addSettingRow(group,r);}
}
