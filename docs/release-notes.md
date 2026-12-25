# Message Center 1.5.186

Shared queue: skips, found at last.
- YouTube Music can keep the same ID from one song to the next, and the queue only watched that ID. So when you pressed Next, YouTube Music moved on but the queue (and the test) didn't notice. The queue now tells songs apart by their ID and their name together, so a skip is seen and the next queued song comes on.
- To tell a skip from a song you pick, the queue now checks the next few songs in YouTube Music's own list, not just the very next one.
