package io.github.bags156.messagecenter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.json.JSONObject;
import org.junit.Test;

public class SharedQueueTest {
    @Test public void readsYouTubeVideoLinks() {
        assertEquals("dQw4w9WgXcQ", SharedQueue.youtubeId("https://music.youtube.com/watch?v=dQw4w9WgXcQ&si=abc"));
        assertEquals("dQw4w9WgXcQ", SharedQueue.youtubeId("https://www.youtube.com/watch?feature=share&v=dQw4w9WgXcQ"));
        assertEquals("dQw4w9WgXcQ", SharedQueue.youtubeId("https://youtu.be/dQw4w9WgXcQ?t=42"));
        assertEquals("dQw4w9WgXcQ", SharedQueue.youtubeId("https://youtube.com/shorts/dQw4w9WgXcQ"));
        assertEquals("", SharedQueue.youtubeId("https://www.youtube.com/@SomeChannel"));
        assertEquals("", SharedQueue.youtubeId("https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC"));
    }

    @Test public void findsSongLinksInAMessage() {
        List<String> links = SharedQueue.songLinks("add this one https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC and https://youtu.be/dQw4w9WgXcQ, not https://example.com/song");
        assertEquals(Arrays.asList("https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC", "https://youtu.be/dQw4w9WgXcQ"), links);
        assertTrue(SharedQueue.songLinks("an album https://open.spotify.com/album/1A2GTWGtFfWp7KSQTwWOyo").isEmpty());
        assertTrue(SharedQueue.songLinks("no links here").isEmpty());
    }

    @Test public void tellsAnEndFromASkip() {
        long now = 1_000_000;
        // 3:30 song, last told 3:10 in, 15 s ago, playing: it ended.
        assertTrue(SharedQueue.endedNaturally(190_000, now - 15_000, 1f, true, 210_000, now));
        // Last told 1:00 in, a second ago: skipped.
        assertFalse(SharedQueue.endedNaturally(60_000, now - 1_000, 1f, true, 210_000, now));
        // Paused at 3:20: near enough the end.
        assertTrue(SharedQueue.endedNaturally(200_000, now - 60_000, 1f, false, 210_000, now));
        // Unknown length: never counted as an end.
        assertFalse(SharedQueue.endedNaturally(500_000, now, 1f, true, 0, now));
    }

    @Test public void aSongStartsNowOnlyWhenNothingFromFriendsIsAhead() throws Exception {
        JSONObject song = new JSONObject().put("key", "new").put("state", SharedQueue.WAITING).put("turn", 1);
        // Nothing else: it starts now (no 👍).
        assertTrue(SharedQueue.startsNow(Arrays.asList(song), "new"));
        // Your own playlist's song playing doesn't count: it still starts now.
        JSONObject home = new JSONObject().put("key", "home:1").put("state", SharedQueue.PLAYING).put("home", true).put("turn", 1000);
        assertTrue(SharedQueue.startsNow(Arrays.asList(home, song), "new"));
        // A friend's song playing: it waits (gets the 👍).
        JSONObject playing = new JSONObject().put("key", "p").put("state", SharedQueue.PLAYING).put("turn", 0);
        assertFalse(SharedQueue.startsNow(Arrays.asList(playing, song), "new"));
        // Another song ahead of it in line: it waits.
        JSONObject ahead = new JSONObject().put("key", "a").put("state", SharedQueue.WAITING).put("turn", 0);
        assertFalse(SharedQueue.startsNow(Arrays.asList(ahead, song), "new"));
    }

    @Test public void nextIsTheFirstWaiting() throws Exception {
        JSONObject played = new JSONObject().put("key", "a").put("state", SharedQueue.PLAYED);
        JSONObject finding = new JSONObject().put("key", "b").put("state", SharedQueue.FINDING);
        JSONObject first = new JSONObject().put("key", "c").put("state", SharedQueue.WAITING);
        JSONObject second = new JSONObject().put("key", "d").put("state", SharedQueue.WAITING);
        assertEquals("c", SharedQueue.nextOf(Arrays.asList(played, finding, first, second)).optString("key"));
        assertNull(SharedQueue.nextOf(Arrays.asList(played, finding)));
    }

    @Test public void readsSpotifyTracks() {
        assertEquals("4uLU6hMCjMI75M1A2tKUQC", SharedQueue.spotifyTrack("https://open.spotify.com/track/4uLU6hMCjMI75M1A2tKUQC?si=x"));
        assertEquals("4uLU6hMCjMI75M1A2tKUQC", SharedQueue.spotifyTrack("https://open.spotify.com/intl-de/track/4uLU6hMCjMI75M1A2tKUQC"));
        assertEquals("4uLU6hMCjMI75M1A2tKUQC", SharedQueue.spotifyTrack("spotify:track:4uLU6hMCjMI75M1A2tKUQC"));
        assertEquals("", SharedQueue.spotifyTrack("https://open.spotify.com/album/1A2GTWGtFfWp7KSQTwWOyo"));
        assertEquals("", SharedQueue.spotifyTrack(""));
    }

    @Test public void halfTheChatSkipsASong() {
        assertEquals(1, SharedQueue.votesNeeded(2));  // one-on-one: the other person
        assertEquals(1, SharedQueue.votesNeeded(3));  // you and two friends: one of the other two
        assertEquals(2, SharedQueue.votesNeeded(4));
        assertEquals(3, SharedQueue.votesNeeded(6));
        assertEquals(1, SharedQueue.votesNeeded(1));
    }

    @Test public void knowsWhenSomeoneAsksForTheQueue() {
        for (String t : new String[]{"/queue", "/Queue", " /q ", "/next", "queue", "Queue?", "what's next", "What\u2019s next?", "whats playing", "up next!", "The queue"}) assertTrue(t, SharedQueue.isCommand(t));
        for (String t : new String[]{"the queue is great", "next week?", "", "what is next for us", "/queues", "check /queue"}) assertFalse(t, SharedQueue.isCommand(t));
    }

    @Test public void listsWhatsPlayingAndNext() throws Exception {
        JSONObject now = new JSONObject().put("state", SharedQueue.PLAYING).put("title", "Song A").put("artist", "Band").put("by", "Rowan");
        JSONObject next = new JSONObject().put("state", SharedQueue.WAITING).put("title", "Song B").put("by", "You").put("mine", true);
        JSONObject done = new JSONObject().put("state", SharedQueue.PLAYED).put("title", "Old");
        assertEquals("Now playing: Song A \u00b7 Band (from Rowan)\nUp next:\n1. Song B (from me)", SharedQueue.listText(Arrays.asList(done, now, next)));
        assertEquals("Now playing: Song A \u00b7 Band (from Rowan)\nNothing up next yet. Send a song link to add one.", SharedQueue.listText(Arrays.asList(done, now)));
        List<JSONObject> many = new java.util.ArrayList<>();
        for (int i = 1; i <= 12; i++) many.add(new JSONObject().put("state", SharedQueue.WAITING).put("title", "S" + i).put("by", "Dana").put("turn", i));
        String list = SharedQueue.listText(many);
        assertTrue(list, list.contains("10. S10 (from Dana)") && list.endsWith("…and 2 more") && !list.contains("S11"));
        assertEquals("Nothing's in the queue yet. Send a song link to add one.", SharedQueue.listText(Arrays.asList(done)));
    }

    @Test public void countsEachPersonsWaitingSongs() throws Exception {
        List<JSONObject> items = Arrays.asList(
            new JSONObject().put("pid", "g1").put("state", SharedQueue.WAITING),
            new JSONObject().put("pid", "g1").put("state", SharedQueue.FINDING),
            new JSONObject().put("pid", "g1").put("state", SharedQueue.PLAYED),
            new JSONObject().put("pid", "g2").put("state", SharedQueue.WAITING));
        assertEquals(2, SharedQueue.waitingFrom(items, "g1"));
        assertEquals(0, SharedQueue.waitingFrom(items, "g3"));
    }

    private static JSONObject song(String pid, String state, List<JSONObject> items) throws Exception {
        JSONObject o = new JSONObject().put("pid", pid).put("mine", pid.equals("me")).put("state", state).put("title", pid + items.size());
        o.put("turn", SharedQueue.turnFor(items, SharedQueue.who(o)));
        return o;
    }

    @Test public void peopleTakeTurns() throws Exception {
        List<JSONObject> items = new java.util.ArrayList<>();
        // Ana sends three songs; the first plays. Ben sends one: it goes before Ana's second.
        items.add(song("ana", SharedQueue.PLAYING, items));
        items.add(song("ana", SharedQueue.WAITING, items));
        items.add(song("ana", SharedQueue.WAITING, items));
        items.add(song("ben", SharedQueue.WAITING, items));
        assertEquals("ben3", SharedQueue.nextOf(items).optString("title"));
        // While Ben's plays, Cal (hasn't had one yet) goes before Ana's second and third.
        items.get(0).put("state", SharedQueue.PLAYED); items.get(3).put("state", SharedQueue.PLAYING);
        items.add(song("cal", SharedQueue.WAITING, items));
        StringBuilder order = new StringBuilder();
        for (JSONObject o : SharedQueue.upNext(items, false)) order.append(o.optString("title")).append(' ');
        assertEquals("cal4 ana1 ana2", order.toString().trim());
        // Once Ana's second plays, someone new waits behind nobody from an earlier round.
        items.get(3).put("state", SharedQueue.PLAYED); items.get(4).put("state", SharedQueue.PLAYED); items.get(1).put("state", SharedQueue.PLAYING);
        items.add(song("dee", SharedQueue.WAITING, items));
        items.add(song("ben", SharedQueue.WAITING, items));
        order.setLength(0);
        for (JSONObject o : SharedQueue.upNext(items, false)) order.append(o.optString("title")).append(' ');
        assertEquals("dee5 ben6 ana2", order.toString().trim());
    }

    @Test public void knowsTheSameSong() throws Exception {
        JSONObject a = new JSONObject().put("title", "Dreams (2004 Remaster)").put("artist", "Fleetwood Mac");
        assertTrue(SharedQueue.sameSong(a, new JSONObject().put("title", "Dreams - 2004 Remaster").put("artist", "Fleetwood Mac - Topic")));
        assertTrue(SharedQueue.sameSong(a, new JSONObject().put("title", "dreams").put("artist", "Fleetwood Mac, Someone Else")));
        assertFalse(SharedQueue.sameSong(a, new JSONObject().put("title", "Dreams").put("artist", "The Cranberries")));
        assertFalse(SharedQueue.sameSong(a, new JSONObject().put("title", "Dreamer").put("artist", "Fleetwood Mac")));
        assertTrue(SharedQueue.sameSong(new JSONObject().put("video", "abc"), new JSONObject().put("video", "abc").put("title", "Other name")));
        assertFalse(SharedQueue.sameSong(new JSONObject().put("video", ""), new JSONObject().put("video", "")));
    }

    @Test public void stopsBackToBackRepeats() throws Exception {
        long now = 10_000_000L;
        JSONObject played = new JSONObject().put("key", "1").put("video", "x").put("state", SharedQueue.PLAYED).put("started", now - 5 * 60_000);
        JSONObject again = new JSONObject().put("key", "2").put("video", "x").put("state", SharedQueue.WAITING);
        List<JSONObject> items = new java.util.ArrayList<>(Arrays.asList(played, again));
        assertEquals(SharedQueue.JUST, SharedQueue.repeatOf(items, again, now));
        assertEquals("", SharedQueue.repeatOf(items, again, now + SharedQueue.JUST_MS)); // long enough ago
        JSONObject other = new JSONObject().put("key", "3").put("video", "y").put("state", SharedQueue.PLAYING);
        items.add(1, other);
        assertEquals("", SharedQueue.repeatOf(items, again, now)); // another song plays in between
        JSONObject third = new JSONObject().put("key", "4").put("video", "y").put("state", SharedQueue.WAITING);
        assertEquals(SharedQueue.PLAYING, SharedQueue.repeatOf(items, third, now));
        items.add(third);
        JSONObject fourth = new JSONObject().put("key", "5").put("video", "x").put("state", SharedQueue.WAITING);
        assertEquals(SharedQueue.QUEUED, SharedQueue.repeatOf(items, fourth, now));
    }

    @Test public void startsTheNextSongJustBeforeTheEnd() {
        // 3:00 song, 2:50 in as of 1s ago, playing: 9s left, so 8.9s from now.
        assertEquals(8_900, SharedQueue.earlyDelay(170_000, 1_000, 1f, true, 180_000, 2_000, 100));
        assertEquals(-1, SharedQueue.earlyDelay(170_000, 1_000, 1f, false, 180_000, 2_000, 100)); // paused
        assertEquals(-1, SharedQueue.earlyDelay(179_950, 1_000, 1f, true, 180_000, 1_000, 100)); // already past
        assertEquals(-1, SharedQueue.earlyDelay(10_000, 1_000, 1f, true, 0, 1_000, 100)); // no length
        assertEquals(4_950, SharedQueue.earlyDelay(170_000, 1_000, 2f, true, 180_000, 1_000, 100)); // double speed
    }

    @Test public void matchesAYouTubeVideosNameToTheSong() {
        assertTrue(SharedQueue.namesMatch("Never Gonna Give You Up", "Rick Astley - Never Gonna Give You Up (Official Music Video)"));
        assertTrue(SharedQueue.namesMatch("Rick Astley - Never Gonna Give You Up (Official Video) (4K Remaster)", "Never Gonna Give You Up"));
        assertTrue(SharedQueue.namesMatch("Mr. Brightside", "Mr. Brightside"));
        assertTrue(SharedQueue.namesMatch("PSY - GANGNAM STYLE(\uac15\ub0a8\uc2a4\ud0c0\uc77c) M/V", "Gangnam Style"));
        assertFalse(SharedQueue.namesMatch("Blinding Lights (Remix)", "Blinding Lights"));
        assertFalse(SharedQueue.namesMatch("Mr. Brightside", "Blinding Lights"));
        assertFalse(SharedQueue.namesMatch("Up", "Up All Night"));
        assertFalse(SharedQueue.namesMatch("", "Up"));
    }

    @Test public void readsEachCommand() {
        assertEquals("queue", SharedQueue.command("/queue"));
        assertEquals("queue", SharedQueue.command("What's next?"));
        assertEquals("now", SharedQueue.command("/now"));
        assertEquals("now", SharedQueue.command("whats playing"));
        assertEquals("mine", SharedQueue.command("/Mine"));
        assertEquals("skip", SharedQueue.command(" /skip! "));
        assertEquals("remove", SharedQueue.command("/undo"));
        assertEquals("pause", SharedQueue.command("/pause"));
        assertEquals("play", SharedQueue.command("/resume"));
        assertEquals("help", SharedQueue.command("/help"));
        assertEquals("", SharedQueue.command("skip this one please"));
        assertEquals("", SharedQueue.command("/skipping"));
        assertEquals("", SharedQueue.command("https://youtu.be/dQw4w9WgXcQ"));
    }

    private static void now_a(long now, List<JSONObject> items) throws Exception {
        items.get(0).put("started", now - 60_000).put("ms", 240_000);
        items.get(1).put("ms", 180_000);
    }

    @Test public void answersNowAndMine() throws Exception {
        JSONObject now = new JSONObject().put("state", SharedQueue.PLAYING).put("title", "Song A").put("by", "Rowan").put("pid", "g1");
        JSONObject a = new JSONObject().put("state", SharedQueue.WAITING).put("title", "Song B").put("by", "Dana").put("pid", "g2").put("turn", 1);
        JSONObject b = new JSONObject().put("state", SharedQueue.WAITING).put("title", "Song C").put("by", "Rowan").put("pid", "g1").put("turn", 2);
        JSONObject m = new JSONObject().put("state", SharedQueue.WAITING).put("title", "Song D").put("mine", true).put("turn", 3);
        List<JSONObject> items = Arrays.asList(now, a, b, m);
        assertEquals("Now playing: Song A (from Rowan)", SharedQueue.nowText(items));
        // Song A started 1 min ago and is 4 min long (3 left); B is 3 min, C unknown (3.5).
        long t = 10_000_000L;
        now_a(t, items);
        String shift = "\nTimes can shift: songs go one per person, so someone who hasn't had a turn yet can slot in before yours.";
        assertEquals("Yours is playing now: Song A\nYour songs up next:\n2. Song C (in about 6 min)" + shift, SharedQueue.mineText(items, false, "g1", t));
        assertEquals("Your songs up next:\n3. Song D (in about 10 min)" + shift, SharedQueue.mineText(items, true, "", t));
        assertEquals("You don't have any songs waiting. Send a song link to add one.", SharedQueue.mineText(items, false, "g9", t));
        assertEquals("Your songs up next:\n1. Song B (next, in about 3 min)" + shift, SharedQueue.mineText(items, false, "g2", t));
        assertEquals("Nothing from the queue is playing right now.", SharedQueue.nowText(Arrays.asList(a)));
        assertTrue(SharedQueue.HELP.contains("/skip") && SharedQueue.HELP.contains("/remove") && !SharedQueue.HELP.contains("/pause"));
    }

    private static final String MAKE = "\n\nMake it a playlist in your music app (Spotify, Apple Music, YouTube Music and more):\n";

    /** The songs inside a playlist page link, read back the way the page does (inflate after "#z"). */
    private static JSONObject songsIn(String link) throws Exception {
        assertTrue(link.startsWith(SharedQueue.PLAYLIST_PAGE + "z"));
        byte[] z = java.util.Base64.getUrlDecoder().decode(link.substring(SharedQueue.PLAYLIST_PAGE.length() + 1));
        java.util.zip.Inflater in = new java.util.zip.Inflater(true); in.setInput(z);
        byte[] out = new byte[65536]; int n = in.inflate(out); in.end();
        return new JSONObject(new String(out, 0, n, java.nio.charset.StandardCharsets.UTF_8));
    }

    @Test public void recapsWhatPlayedInOrder() throws Exception {
        JSONObject a = new JSONObject().put("state", SharedQueue.PLAYED).put("heard", true).put("started", 2).put("title", "Second").put("by", "Dana");
        JSONObject b = new JSONObject().put("state", SharedQueue.PLAYED).put("heard", true).put("started", 1).put("title", "First").put("artist", "Band").put("mine", true);
        JSONObject skipped = new JSONObject().put("state", SharedQueue.SKIPPED).put("heard", true).put("started", 3).put("title", "Nope");
        JSONObject waiting = new JSONObject().put("state", SharedQueue.WAITING).put("title", "Later");
        String recap = SharedQueue.recapText(Arrays.asList(a, b, skipped, waiting));
        assertTrue(recap.startsWith("This session's music, 2 songs:\n1. First \u00b7 Band (me)\n2. Second (Dana)" + MAKE));
        JSONObject inside = songsIn(recap.substring(recap.indexOf(MAKE) + MAKE.length()));
        assertEquals("[[\"First\",\"Band\",\"me\",\"\"],[\"Second\",\"\",\"Dana\",\"\"]]", inside.getJSONArray("s").toString());
        assertEquals("", SharedQueue.recapText(Arrays.asList(waiting)));
    }

    @Test public void recapListsEverySongThatPlayedFromTheLog() throws Exception {
        JSONObject queued = new JSONObject().put("state", SharedQueue.PLAYED).put("heard", true).put("title", "Queued one").put("by", "Dana");
        java.util.List<JSONObject> log = Arrays.asList(
            new JSONObject().put("title", "My playlist song").put("artist", "Band").put("video", "9bZkp7q19f0").put("by", ""),
            new JSONObject().put("title", "Queued one").put("by", "Dana").put("video", "dQw4w9WgXcQ"),
            new JSONObject().put("title", "Radio song \u00e9 \u266b").put("by", ""));
        String recap = SharedQueue.recapText(Arrays.asList(queued), log);
        assertTrue(recap.startsWith("This session's music, 3 songs:\n1. My playlist song \u00b7 Band\n2. Queued one (Dana)\n3. Radio song \u00e9 \u266b" + MAKE));
        JSONObject inside = songsIn(recap.substring(recap.indexOf(MAKE) + MAKE.length()));
        assertEquals("This session's music", inside.getString("t"));
        assertEquals(3, inside.getJSONArray("s").length());
        assertEquals("Radio song \u00e9 \u266b", inside.getJSONArray("s").getJSONArray(2).getString(0)); // any language survives the trip
        assertEquals("dQw4w9WgXcQ", inside.getJSONArray("s").getJSONArray(1).getString(3));
        // No log yet: the queued songs, as before.
        assertTrue(SharedQueue.recapText(Arrays.asList(queued), new java.util.ArrayList<>()).startsWith("This session's music, 1 song:\n1. Queued one (Dana)" + MAKE));
    }

    @Test public void theRecapSendsItsLinkAsItsOwnMessage() throws Exception {
        JSONObject queued = new JSONObject().put("state", SharedQueue.PLAYED).put("heard", true).put("title", "Queued one").put("by", "Dana");
        String recap = SharedQueue.recapText(Arrays.asList(queued), Arrays.asList(new JSONObject().put("title", "Queued one").put("by", "Dana")));
        String[] parts = SharedQueue.recapMessages(recap);
        assertEquals(2, parts.length);
        assertTrue(parts[0].startsWith("This session's music, 1 song:\n1. Queued one (Dana)"));
        assertTrue(parts[0].endsWith("(Spotify, Apple Music, YouTube Music and more):"));
        assertTrue(parts[1].startsWith(SharedQueue.PLAYLIST_PAGE) && !parts[1].contains("\n"));
        // No link in it: sent as it is.
        assertEquals(1, SharedQueue.recapMessages("Just words").length);
    }

    /** A long night: the text lists 60 songs, and the playlist link carries the first 300. */
    @Test public void longNightPlaylistHoldsThreeHundredSongs() throws Exception {
        java.util.List<JSONObject> log = new java.util.ArrayList<>();
        for (int i = 1; i <= 320; i++) log.add(new JSONObject().put("title", "Song number " + i).put("artist", "Artist " + (i % 17)).put("by", i % 3 == 0 ? "Riley" : ""));
        String recap = SharedQueue.recapText(new java.util.ArrayList<>(), log);
        assertTrue(recap.contains("\n60. Song number 60"));
        assertTrue(recap.contains("\u2026and 260 more"));
        JSONObject inside = songsIn(recap.substring(recap.indexOf(MAKE) + MAKE.length()));
        assertEquals(SharedQueue.LINK_SONGS, inside.getJSONArray("s").length());
        assertEquals("Song number 300", inside.getJSONArray("s").getJSONArray(299).getString(0));
    }

    @Test public void yourPlaylistWaitsBehindQueuedSongsAndIsNobodysTurn() throws Exception {
        JSONObject home1 = new JSONObject().put("key", "h1").put("home", true).put("mine", true).put("state", SharedQueue.WAITING).put("turn", SharedQueue.HOME_TURN).put("title", "Playlist A");
        JSONObject home2 = new JSONObject().put("key", "h2").put("home", true).put("mine", true).put("state", SharedQueue.WAITING).put("turn", SharedQueue.HOME_TURN + 1).put("title", "Playlist B");
        JSONObject played = new JSONObject().put("key", "p").put("home", true).put("mine", true).put("state", SharedQueue.PLAYED).put("turn", SharedQueue.HOME_TURN + 5).put("title", "Played one");
        JSONObject guest = new JSONObject().put("key", "g").put("pid", "g1").put("by", "Dana").put("state", SharedQueue.WAITING).put("turn", 2).put("title", "Guest song");
        java.util.List<JSONObject> items = new java.util.ArrayList<>(Arrays.asList(home1, home2, played, guest));
        assertEquals("g", SharedQueue.nextOf(items).optString("key")); // queued songs first
        assertEquals(0, SharedQueue.turnFor(items, "g2")); // a newcomer isn't pushed behind your playlist
        assertEquals(0, SharedQueue.waitingFrom(items, ""));
        assertEquals("Up next:\n1. Guest song (from Dana)", SharedQueue.listText(items));
        assertEquals("You don't have any songs waiting. Send a song link to add one.", SharedQueue.mineText(items, true, "", 0));
        assertEquals(0, SharedQueue.lastBusy(Arrays.asList(home1, home2), 0, 99)); // your playlist waiting isn't the queue being busy
        JSONObject homePlaying = new JSONObject().put("home", true).put("state", SharedQueue.PLAYING).put("started", 1_000).put("ms", 200_000);
        assertEquals(301_000, SharedQueue.lastBusy(Arrays.asList(home1, homePlaying), 0, 99)); // but one playing is (at least 5 minutes from its start)
        items.remove(guest);
        assertEquals("h1", SharedQueue.nextOf(items).optString("key")); // then back to the playlist, in order
        assertEquals("Nothing up next from the queue, so it's back to the playlist. Send a song link to add one.", SharedQueue.listText(items));
        home1.put("state", SharedQueue.PLAYING);
        assertEquals("Now playing: Playlist A (back to the playlist)", SharedQueue.nowText(items));
        assertTrue(SharedQueue.hasHome(items));
        assertEquals("", SharedQueue.repeatOf(Arrays.asList(home2), new JSONObject().put("key", "x").put("title", "Playlist B"), 0));
    }

    @Test public void findsTheGroupMemberBehindAPrivateText() throws Exception {
        org.json.JSONArray ps = new org.json.JSONArray()
            .put(new JSONObject().put("isMe", true).put("ID", new JSONObject().put("participantID", "me").put("number", "+15550100000")))
            .put(new JSONObject().put("ID", new JSONObject().put("participantID", "g1").put("number", "+15550101111")))
            .put(new JSONObject().put("ID", new JSONObject().put("participantID", "g2").put("number", "+1 (555) 010-2222")));
        JSONObject group = new JSONObject().put("participants", ps);
        assertEquals("g1", PairedProtocol.participantID(SharedQueue.sameNumberIn(group, "+15550101111")));
        assertEquals("g2", PairedProtocol.participantID(SharedQueue.sameNumberIn(group, "5550102222"))); // formatting and country code don't matter
        assertEquals(null, SharedQueue.sameNumberIn(group, "+15550109999")); // not in the group
        assertEquals(null, SharedQueue.sameNumberIn(group, "+15550100000")); // you
        assertEquals(null, SharedQueue.sameNumberIn(group, "123")); // too short to be sure
    }

    @Test public void knowsWhenTheQueueWentQuiet() throws Exception {
        long now = 10 * 3_600_000L;
        JSONObject played = new JSONObject().put("state", SharedQueue.PLAYED).put("at", now - 4 * 3_600_000L).put("started", now - 3 * 3_600_000L).put("ms", 200_000);
        assertEquals(now - 3 * 3_600_000L + 300_000, SharedQueue.lastBusy(Arrays.asList(played), now - 5 * 3_600_000L, now)); // a short song counts as 5 min
        JSONObject waiting = new JSONObject().put("state", SharedQueue.WAITING).put("at", now - 9 * 3_600_000L);
        assertEquals(now, SharedQueue.lastBusy(Arrays.asList(played, waiting), 0, now));
        assertEquals(now - 60_000, SharedQueue.lastBusy(new java.util.ArrayList<>(), now - 60_000, now));
    }

    @Test public void roundsGoOnePerPerson() throws Exception {
        // A sends 1-3, then B sends 4-6, then C sends 7-9, before anything plays.
        List<JSONObject> items = new java.util.ArrayList<>();
        String[][] sends = {{"A", "1"}, {"A", "2"}, {"A", "3"}, {"B", "4"}, {"B", "5"}, {"B", "6"}, {"C", "7"}, {"C", "8"}, {"C", "9"}};
        for (String[] x : sends) {
            JSONObject o = new JSONObject().put("pid", x[0]).put("state", SharedQueue.WAITING).put("title", x[1]);
            o.put("turn", SharedQueue.turnFor(items, SharedQueue.who(o)));
            items.add(o);
        }
        StringBuilder order = new StringBuilder();
        for (JSONObject o : SharedQueue.upNext(items, false)) order.append(o.optString("title"));
        assertEquals("147258369", order.toString());
        assertEquals(0, SharedQueue.DEFAULT_LIMIT);
    }
}
