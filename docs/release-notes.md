# Message Center 1.5.174

Shared queue fix: a song that started could drop out of the queue while it kept playing. YouTube Music sometimes swaps a music video for the song's audio as it starts, and the queue took that as you skipping it. It now knows it's the same song.
- When nothing's playing or waiting, the queue's bar says what happened to the last song (played, skipped, couldn't play…).

Shared queue: /queue
- Anyone in the chat can text /queue (or /q, /next) to get what's playing and the next 10 songs, with who sent each. Your songs show as "from me", since the reply comes from you. "what's next" and "queue" still work too.
- The text that says the queue's open now ends with "Text /queue to see what's up." (if you haven't changed the wording).
- The list replies once a minute at most, and only when the queue is posting in the chat.
