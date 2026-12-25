# Message Center 1.5.182

Shared queue fixes, from your test report:
- Skips were being missed. YouTube Music sometimes switches to a new player session as it changes songs, and the queue quietly picked up the new session without noticing the song had changed. That change now counts like any other, so a skip plays the next queued song.
- If you press Next and YouTube Music has nothing up next yet, so the song doesn't change, the queue plays its next song.
- Fixed a song being counted as finished because of a timing mix-up. That's what made the queue jump over a song you picked.
- The queue test now waits a few seconds before skipping, like a person would. When a step fails, it shows what the queue noticed underneath it, so a screenshot is enough.
