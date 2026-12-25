# Message Center 1.5.178

Shared queue fixes:
- Songs no longer get missed when a message reaches Message Center in a roundabout way (say, the background connection was paused while your phone was locked, and opening the chat loaded the message first). Every song link in the chat now joins, once.
- Tapping the queue's bar always opens the queue now, with a "Finish setting up" row at the top when a setting is still missing.
- Problem reports say why a link was left out (sent before the queue started, snoozed, over the limit), without song names.
- A song only counts as played once your music app has actually started it. One that never started (say, Message Center was closed mid-switch) goes back to waiting, first in line. To hear a song again, tap it in the queue and choose Play now.
