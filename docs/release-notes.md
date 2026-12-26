# Message Center 1.5.193

Battery:
- New: Settings → Connection → **Rest while the screen's off** (off until you turn it on). Five minutes after the screen goes off, Message Center closes its connection to Google, which otherwise keeps waking the phone. A Google Messages notification for a new text wakes it, so a text can show here several seconds later than before.
- It needs notification access for Message Center, and Google Messages' own notifications on (Silent is fine). It doesn't rest until it has seen one of those notifications, and it stays connected again if a text ever comes without one. While resting it also checks once an hour.
- It stays connected in the car, while anything is being sent, and while the shared queue or busy auto-reply is on. Scheduled and arrival texts wake it. Typing indicators don't show while it rests.
- Arrival texts that wait for you to leave or come back first now check your location every 30 minutes instead of every 10 while the phone sits still.

How much battery this saves hasn't been measured on a phone yet. Problem reports say how often it rested and why it woke.

Also, from 1.5.192:

Shared queue: /mine now says about when each of your songs will play, like "2. Mr. Brightside (in about 6 min)". It adds up what's left of the song playing and the length of each song ahead (3½ minutes for any it doesn't know yet). /help says "/mine: when your songs will play".

It also says why a time can grow: "Times can shift: songs go one per person, so someone who hasn't had a turn yet can slot in before yours."
