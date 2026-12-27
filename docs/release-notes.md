# Message Center 1.5.202

Shared queue:
- **Back to your playlist.** When the queue's first song plays over what you were listening to, it keeps your playlist's next songs (up to 50, from your music app's Up Next). When no queued song is waiting, it plays those, so with nothing coming in, the music goes back to your playlist. A new song sent in still plays next, then it's back to the playlist. Playing a song of your own over the playlist means you took over, so it stops going back. /queue says when it's back to the playlist.
- **Fewer pings.** Every reaction notifies the whole group, so songs no longer get a 👍 when they're added. Each song gets one 🎶 when it starts.
- **❌ for a link it can't find.** A link with no song to be found now gets a ❌. The first time, it also replies saying why. If the lookup itself failed (no internet), it still says to try again instead.
- **The recap lists every song that played:** queued songs, your playlist, and anything your music app played in between, in order, with who sent the queued ones.
- **The queue test checks more of your music app:** whether it takes "add to queue" from other apps and whether its Up Next has song IDs. That shows whether the queue can add songs to the app's own queue instead of switching at the end of a song.
