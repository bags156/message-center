# Message Center 1.5.181

Shared queue fix, found by the queue test: songs sent as YouTube links.
- A YouTube video's name ("Rick Astley - Never Gonna Give You Up (Official Music Video)") didn't match the name YouTube Music shows for the song ("Never Gonna Give You Up"), so the queue thought the song hadn't started. It kept retrying, which also got in the way of the next steps (skipping, a song you pick, the locked check). Now those names match. A different version (live, remix) still doesn't.
