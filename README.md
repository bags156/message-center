# Message Center

An experimental Android client for Google Messages, with the paired connection running **on the phone**. No additional server, Matrix account, or Beeper account is required. Google Messages remains the default SMS/RCS app and must stay installed and online.

**Current release: 1.5.100. The paired-client architecture began in 0.2.0.** It replaces the notification-based approach in 0.1.x. Compiling and offline device tests do not verify Google sign-in, live RCS delivery, complete history, or ColorOS background reliability. Those require testing on a paired phone.

## Install and connect

1. Install the signed `message-center.apk` from the latest release. It updates the previous app using the same package and signing key; no uninstall is needed.
2. Open Message Center and tap **Connect Google Messages**.
3. Sign in to the account selected under **Google Messages → Device pairing**. Sign-in is displayed on Google's own pages inside Android WebView, using its real user agent. If Google blocks that browser, this build cannot complete pairing and does not bypass the block.
4. Approve the matching emoji in Google Messages, then return to Message Center.
5. Allow Message Center notifications. In ColorOS, allow background activity / auto-launch for both apps and check their battery settings.
6. Load conversations with **Refresh**, then open a chat. **Older messages** loads another history page; **Load older conversations** pages the inbox. Archived chats have a separate folder toggle.
7. Test an incoming text with Google Messages notifications disabled. This client has its own connection and notification channel. (The optional **Settings → Connection → Rest while the screen's off** saves battery by closing that connection; it needs notification access and Google Messages notifications on, Silent is fine.) Keep Google Messages installed, default, and allowed to run in the background.

For Obtainium, use `https://github.com/bags156/message-center`. Regular releases do not need **Include prereleases**. Public releases do not require a GitHub token. Use signed release assets, not unsigned CI artifacts.

## Implemented in the test build

- Direct on-device pairing and protocol connection through `mautrix-gmessages/pkg/libgm`.
- Native conversation and text composer screens, including a new one-to-one conversation by full phone number.
- Paged conversations/history, cached using Google's actual conversation/message IDs.
- Reactions attached to their actual message IDs. Tap a badge to see participants reported by Google; long-press a message to reply or react. The + after the quick reactions opens an emoji picker with your recent emoji, every category, and a search by name or keyword ("fire", "lol", "thumbs up"); press and hold an emoji for skin tones.
- Pinned chats (Google's pins plus local pin/unpin), per-chat color themes, and per-chat read receipts.
- Contact photos, unread state, time separators, and delivery ticks in a Material-style inbox and chat.
- An independent foreground connection and incoming-message notifications, including a boot receiver for an enabled saved connection.
- Google-reported send/delivery/read status. Request acceptance is labeled separately from delivery.
- Authenticated encryption of the paired session with Android Keystore, private app storage for synced messages, and disabled cloud backup.
- Photos and videos are made a sensible size before sending: videos are re-encoded to H.264 at up to 1080p and 30 frames a second for RCS (HDR is converted so colours stay right), or squeezed under 1 MB for MMS. Video quality is its own Fast / Standard / Full choice.
- Attachments and their accompanying text are separate messages, to avoid the paired protocol's mixed media/text stall. The text goes once your phone has sent the photo, so it arrives after it, and a reply is attached to the first attachment only. If only the text fails, it can be retried without resending the photo; uncertain outcomes wait for you to check Google Messages.
- Details → Shared: the chat's photos & videos, links and files, each in its own tab, newest first under month headings. Hold any item to jump to it in the chat, copy or share it.
- Message effects: when an iPhone sends Balloons, Confetti, Slam, Invisible Ink and the rest, RCS only delivers a "(sent with …)" note. The chat plays the effect and hides the note (tap "Replay" to see it again); "Happy birthday", "Congratulations" and "Happy New Year" play theirs too. RCS can't carry an effect, so none are sent.

## Notes

Each person (and each group) has private notes for gift ideas, birthdays, and things to follow up on. Open them from a chat's ⋮ › Notes or from Details. Each note is dated, can have several tags of your own (tags you've used before are suggested), can be pinned, and can hold photos, videos or files. Pinned notes stay on top; the rest are newest first. Search a person's notes by words or #tag, or tap a tag to filter by it. Inbox search looks through all your notes too.

Hold a message, photo or file in a chat to start a new note with it or add it to one you have. In a group, it goes to the notes about whoever sent it. A note made from a message says whose message it was and when.

Notes save as you go, stay on this phone, and are never sent. A person's notes go with their number, so they're the same in your chat with them and from any group they're in (Group details › tap a member › Notes about…). Message Center backups include the notes' words and tags, not their attached files. Once you've written notes about someone, their chat shows a notes button up top.

## Side panel

A slim handle sits on the screen, over any app. Swipe in from it, or tap it, to open a panel of your conversations: pinned ones first, then the rest newest first (up to 50 besides the pinned), with unread ones in bold and marked with a dot. Rows show contact photos (a group's photo or its members'), and when you read messages in another language, previews in another language are shown translated (marked with a small translate icon), translated in the background while the panel is open and saved with the chat's other translations; a message you sent translated shows what you wrote. Pinned and other chats sit under their own headings, each row shows when its newest message came, and the panel uses your own fonts if you've chosen them (the chat list's font for rows, the titles' font for its heading). Tap one to answer in the floating reply window, or tap **Open unread inbox** (or **Open Message Center** when nothing is unread). Touching outside the panel closes it. A number on the handle counts unread conversations; muted and snoozed ones aren't counted, and conversations snoozed privately aren't shown. Each row follows that conversation's notification privacy, so a chat whose notifications hide the sender or the message hides them here too.

The feature is **off by default**. Turn it on in Settings → Notifications → **Side panel**; **Show above other apps** appears there if Android's display-over-other-apps permission is still needed. **Show unread count** turns the number on the handle on or off (off, the handle still brightens when something is unread).

**Missed.** The handle turns green while something from the past week counts as missed: a chat that's still unread (not muted or snoozed), a question someone asked you that you haven't answered for three hours, or a reminder you set. Swipe in and the panel opens on its **Missed** tab (next to **All chats**) when there's something new there; each row has a dismiss button, and **Dismiss all** clears the tab. A dismissed chat stays off it until a newer message comes. Hold any chat in the panel to keep it under Missed until you reply, or to bring it back in an hour or this evening (a bell marks it). Turn this off with **Missed messages**. If the connection was down for a while, texts from more than half an hour ago aren't alerted one by one, but one notification says how many came in and from whom, and they're under Missed too. **Peek at new texts** (off by default) slides out the name and first words of a new text for a few seconds, translated where needed, with Reply and Later; never while locked or when notifications hide the message. Settings → Notifications → **Floating chats** → **Off** leaves the side panel as the only floating view.

Drag the handle anywhere (or hold it, then drag). Let go near the left or right edge and it sits flush with that edge; anywhere else, it stays where you dropped it. **Side panel position** puts it on the right or left edge, or back where it started. On an edge, the stretch it covers is kept from Android's Back gesture, so a swipe there opens the panel rather than going back. The handle comes down when the app's connection stops, and returns when it starts again.

## Arrival texts

Text on arrival (⊕ › Text on arrival) texts someone when you get to a place you pick: where you are now, an address search, or a saved place. It uses Android's own proximity alerts (no Google Play services), needs location "all the time" only for that, and sends through the normal outbox. Just once lasts a day; every time waits for you to leave before it can send again. If you're already there, it waits until you next arrive.

It can text when you leave a place instead (if you're not there yet, it waits until you've arrived and then left). A one-time arrival can also be a check-in: pick a time, and if you haven't arrived by then a second text goes ("Not home yet, running late."). Arriving cancels it. If your phone's last location fix shows you're already there, the late text isn't sent.

## Sending and follow-ups

Photos prepare locally while you type. Select Fast, Standard or Full quality next to the attachment strip; the prepared size appears before sending. Full keeps supported originals, while MMS limits and format conversions still apply.

Videos have their own quality setting (next to the strip when a video is attached, or Settings → Photos & media → Video quality): Fast is up to 720p (about 20 MB a minute), Standard up to 1080p (about 40 MB a minute), and Full sends the original whenever it's under 100 MB and otherwise sharp 1080p at up to twice Standard's bitrate. Picture messages (MMS) always squeeze videos under 1 MB.

Attachments are saved outside cache in a private, persistent outbox. The foreground service processes them independently of the app window and resumes queued work when connected. An upload interrupted before submission starts again on its own; an interrupted submission (it may have been sent) waits for review to prevent duplicates. Text accompanying attachments is a separate message sent after your phone has sent the last attachment (so it can't arrive first), and only the first attachment carries a reply. Retrying only the text never resubmits its photo. Settings → Photos & media → Saved attachments opens waiting work. The chat shows actual preparation, upload and phone/delivery stages.

Downloaded photos and videos are kept full size in the app's own storage (not the cache, which Android may clear) for 30 days after they download. After that, a small preview stays in the chat and the full file is let go of; tap it to download it again, as long as Google or your phone still has it. If downloads take more than 2 GB before then, the oldest are let go of first. Small files such as stickers stay. Settings → Photos & media shows how much room downloads take.

Needs a reply uses the latest meaningful incoming or successfully sent outgoing message in each synced conversation. Reading alone does not remove a follow-up. A sent answer, marking handled, or snoozing it changes the list locally; a newer incoming message can bring it back.

Picture text search uses Tesseract (open source) with its English model, packed in the app; it runs on the phone and sends nothing anywhere. It indexes new downloaded pictures, with a lightweight backfill on launch and a manual scan of older downloaded pictures in Settings. Inbox and in-chat search merge text and picture matches. Long-press a photo message to read/copy its recognized text. Indexing does not download remote pictures, and deleting messages removes them from search. It reads printed text in screenshots and documents best, and can miss text in photos of signs, handwriting or busy scenes.

Opening a chat draws its newest 30 messages (and every unread one) first, so it appears at once; older saved messages are added as you scroll up toward them. Going back to the inbox reuses the rows that haven't changed, and contact photos are decoded once at the size they're shown.

Bubbles step aside for the chat you're in: opening a chat in the full app (or its Details) puts that chat's bubble away, and it comes back, collapsed and without a dot, a moment after you leave. Other people's bubbles still pop up as usual. A chat that had no bubble doesn't get one when you leave it, and new messages in the chat you're looking at don't notify, since they're already on screen.

Group chats use a stable collage of participant photos or initials, a group marker and an additional-member count. The group design appears in the inbox and in Android bubble/shortcut icons, with every face inside the adaptive icon’s visible area. Your own and hidden participants are excluded.

Group details (RCS groups) has Rename group…, which renames it for everyone. Group photo on this phone… sets a picture for the group that only you see; it replaces the collage here and isn't sent to anyone. Adding or removing people, leaving a group, and changing the group's photo for everyone aren't available: Google's linked-device connection doesn't offer them.

## Current limits

This is an unofficial integration using an undocumented Google protocol. Sign-in can be rejected and protocol changes can require an update or re-pairing. Pairing and sustained background operation have not yet been verified on the user's OnePlus 15 / ColorOS 17.

History paging follows the responses Google supplies; reaching the end is **not proof of a complete phone archive**. SMS fallback reaction text can still be present when Google exposes it as a regular SMS instead of structured reaction metadata. Structured reactions use exact IDs and do not guess matches from quoted text.

Media viewing/sending, voice messages, new groups, scheduled text sending, and a durable offline text outbox are implemented. Long-press a message → Pin to top of chat keeps it under the chat's name (tap to jump, copy button, up to 5, on this phone only). A chat with a number you haven't saved shows the name Google has for them and the group chats you share, with Save contact; Details lists groups in common for any one-to-one chat. ⊕ → Contact lists your phone's contacts in the app (each person once, each number once, searchable; it asks to read contacts, with Android's own picker as the fallback) and puts "Name: number" (and their email, if you choose) into the message box, as plain text every phone can read. Undo send holds a text for the number of seconds you enter (Settings → Messages → Undo send: 5 by default, up to 300, 0 for off) so you can tap it to take it back; it still sends if you close the app. An unread launcher number remains outside the agreed scope. Ambiguous message-send outcomes are not automatically retried.

Reply navigation uses provider message IDs and exact identity aliases, with saved references retained across read/delivery updates. Tap an unlinked reply to refresh its source page. Native Google Messages may have a quote that its paired connection does not expose; when no usable reference is supplied, you can choose the actual earlier message and save that link locally. The app does not infer the original from nearby messages or similar text.

Read receipts are off per chat unless enabled. Enable Google's own **RCS chats → Send read receipts** setting too. Viewed-message read requests are persisted and retried; chat details show queued, failed/retrying, setting-blocked, and Google-accepted status. An accepted request does not prove the other phone displayed a receipt. SMS/MMS has no sender read receipts.

Under Settings → Pause read receipts here, choose saved places where Message Center skips new read requests and pauses queued retries (checking again after 30 seconds, then less often the longer you stay, up to every 15 minutes). A location from the last two minutes counts, and an answer is reused for a minute, so reading doesn't start a location fix per message. A request already waiting to go isn't cancelled by seeing the message again at a saved place. When it can’t confirm you’re away, it holds queued requests and skips new ones, and says so (in the chat, once as a notice, and in Settings). A later read request marks the conversation read through that newer message, so it can also mark earlier messages read. Opening a chat directly in Google Messages follows Google’s own setting.

## Privacy

The app communicates directly with Google using the signed-in account and paired session. It adds no message-processing server. The Google session is powerful account data: it is never written to logs or sent to this repository, and the saved paired session is encrypted with a non-exportable Android Keystore key. WebView sign-in cookies are removed locally after connection is established. Never paste Google cookies or passwords into chat or an issue.

Synced message content is in private app storage protected by Android's device encryption; it is not separately encrypted with the session key. **Forget pairing and synced messages** clears the paired cache. Remove Message Center from Google's **Device pairing** list to revoke it there. Old 0.1.x notification captures remain in a separate unused database when updating; clearing Android app storage removes those too.

## Build and verify

Requires Java 17, Gradle 8.11.1, Android SDK 35, NDK 28.2.13676358, and Go 1.27.3. Dependencies and actions are pinned.

```sh
cd bridge
go test -race ./...
go install golang.org/x/mobile/cmd/gomobile golang.org/x/mobile/cmd/gobind
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/28.2.13676358"
mkdir -p ../app/libs
gomobile bind -target android/arm64,android/amd64 -androidapi 33 -javapkg io.github.bags156.gm -o ../app/libs/messagebridge.aar .
cd ..
gradle :app:testDebugUnitTest :app:lintDebug :app:assembleRelease
```

CI also installs the app on an Android emulator and checks JNI loading, Keystore storage, history/live-update conflict handling, ID deduplication, and activity startup. These are offline checks with synthetic data, not real Google-account tests. See [releasing](docs/RELEASING.md) and [phone testing](docs/PHONE-TEST.md).

## License

AGPL-3.0-or-later. See LICENSE and NOTICES. Release dependency-source archives contain the pinned third-party sources and license notices needed to inspect or rebuild the connection library.

## Translation inside the chat

App Settings → Translation controls incoming translation for every chat: turn on Translate incoming messages and choose Read messages in. The source language is detected automatically. Each chat keeps its own outgoing choice in Chat ⋮ → Sending language (also in Details), with As written to leave typed messages unchanged. Both start off. Existing per-chat reading choices migrate once to the most-used reading language app-wide; sending choices stay per chat. Incoming text in another detected language is shown translated inside its bubble, with Show original to switch back. A message in another language is also translated in the background as soon as it arrives (behind anything you are waiting on), so the chat, its notification and the side panel already show it translated; messages from more than two days ago (catching up after time offline) are left for the chat. Otherwise only messages actually on screen are processed; short or ambiguous text can be translated manually by choosing its source language.

Hold any text message (including one you sent) → Translate to choose a target language. Select text → Translate selected text translates just the selection. Outgoing translation uses the language in that chat's Details → Sending language: type normally, then tap Send once to translate and send automatically. There is no persistent translation control. Turn on Check before sending in that chat's Details to see the translation first (Send, Edit, or Send as written). Each sent translation keeps what you wrote on this phone: tap Show what you wrote under it. As written sends exactly what you type. Translation preserves the source draft until the translated text is accepted by the normal outbox, and keeps it if translation fails. Editing the draft, reply, attachment set or sending language invalidates a pending result. Details → I write in declares the outgoing source language (the phone language by default), so slang and contact names cannot misidentify an English draft as another language. Detect automatically remains an explicit per-chat option. Symbols, numbers and links alone send unchanged. Replies, captions, undo-send and scheduling use the ordinary outbox with the translated text.

Settings → Translation → Translation quality offers a stronger, entirely on-device TranslateGemma 4B Q8 model. Download it explicitly over Wi-Fi (4.1 GB, with at least 4.7 GB free storage); Android handles background download and retries. SHA-256 verification completes before it can be used, then stronger translation turns on. Google’s model terms, the derivative notice and the runtime license are available in that screen. Compact translation stays available, and the larger model can be removed there. The stronger engine translates directly between the chosen languages, validates links, emails, long codes, times and emoji before accepting an output, splits longer paragraphs without losing line breaks, and unloads after idle/background use. It needs more RAM and time per message. An offline Android check uses the actual pinned weights, not a mocked answer. See [translation comparisons and limits](docs/translation-quality.md).

Compact translation uses the source-built Bergamot/translate-kit engine and CLD2 detector with Mozilla language packs (about 20–40 MB per direction). Both engines run independently of ColorOS’s translation service. No message text is uploaded, no translation app or API key is needed, and original received messages remain available. The existing language picker is retained. Chat language preferences are included in settings backups; models and translated text are not. Ambiguous phrases can still be wrong with either engine.

To build from source, install Android NDK 28.2.13676358 and CMake 3.22.1, run `bash tools/build_translation_engine.sh` and `bash tools/build_quality_engine.sh` before Gradle (along with the existing Go bridge build). The engine and its submodules are pinned in `tools/fetch_translation_engine.sh`; notices are under `translation-native/`. `python3 tools/fetch_translation_fixtures.py` adds Spanish/English models only to the test APK for the offline device checks, never to the release APK. The stronger-model device job streams its separately hash-checked fixture into the emulator; no 4.1 GB weights are bundled in any APK. The stronger runtime is pinned in `tools/fetch_quality_engine.sh`; notices and terms are in `quality-native/`.
