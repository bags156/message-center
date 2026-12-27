# Message Center 1.5.203

Shared queue fixes:
- The queue test now shows what YouTube Music's controls accept, including whether it takes "add to queue" from other apps. Before, that line only showed for other music apps.
- Going back to your playlist: if one of its songs won't start, the queue moves on to the next one instead of giving up on the whole playlist. It stops only after two in a row fail.
- The queue no longer turns itself off in the middle of your playlist. A playlist song playing counts as the queue being in use, so the 2-hour auto-close starts counting once the music stops.
- The queue test is steadier: if your music app was paused (another app took over the sound), it plays on before checking that the next song starts, and says so if it stays paused. The "song you pick" check waits until your music app shares its Up Next, so it doesn't count as a skip.
