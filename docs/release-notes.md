# Message Center 1.5.179

Shared queue fix: songs marked played seconds after they started.
- Right after the queue switched songs, YouTube Music could still report where the last song was (near its end), so the new song looked finished and the queue moved on. The queue now only trusts a song's position once it belongs to that song, and gives a song a moment to settle after it starts.
- A stop while YouTube Music changes songs no longer counts as the end of a song.
- Problem reports say how long a queued song played before the queue moved on, without song names.
