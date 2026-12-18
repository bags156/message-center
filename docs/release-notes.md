Message Center 1.5.152.

Fixes for Pause read receipts here:
- Less battery while you're at a saved place. Receipts still waiting to go were rechecked every 30 seconds with a new location fix each time. Now the wait grows the longer you stay, up to every 15 minutes, and changing your places retries right away.
- Reading no longer starts a location fix for every message. A location from the last two minutes counts, and an answer is reused for a minute.
- A receipt waiting to go (from a message you read elsewhere while offline) is no longer cancelled when you see that message again at a saved place. It waits until you leave.
- Skipped receipts say why: "skipped at a saved place" or "couldn't confirm your location". If location is off or not allowed all the time, a one-time notice says receipts are being skipped, and Settings says "Paused everywhere".
- Settings lists only places that still exist. Setup also stays on the right list if your screen reloads during a permission prompt.

Update through Obtainium over the existing app. Your pairing, messages and settings are retained.
