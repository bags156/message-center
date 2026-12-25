# Message Center 1.5.184

- Fix: sending a GIF (or any attachment) right after a photo showed the photo's preview while it sent. Attachments on their way are each saved as a file called "original" in their own folder, and saved pictures were remembered by file name alone. They're now remembered by their full location.

Shared queue, from the latest test report:
- Pressing Next in YouTube Music did nothing on a song the queue started, because YouTube Music had nothing after it. The queue now starts each song with its radio after it, so Next moves on. The queue sees that as a skip and plays its own next song.
- When you play a song yourself, YouTube Music briefly stops the one playing. The queue took that stop as the song ending and jumped in. Now only a pause at the very end counts as an end.
- Only one copy of the queue's player runs at a time, so a restarted Message Center can't have two reacting to the same song.
