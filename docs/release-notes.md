# Message Center 1.5.175

Shared queue: switching songs, made dependable.
- The queue now asks for "Display over other apps". Android needs it to let Message Center open the next song in YouTube Music while you're in another app or the screen's off. Until both settings are on, the queue's bar says "Tap to finish setting up".
- If the music app doesn't switch by itself (say, the phone's locked), you get an "Up next" notification: tap it to play the song. The queue tries again on its own when you unlock. It waits on that song instead of stopping.
- It's better at telling when a song ended, including when YouTube Music announces the next song before its name, or pauses at the end.
- Problem reports now say how each switch went (which ways it tried, whether the phone was locked), without song names.
