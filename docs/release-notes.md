# Message Center 1.5.183

Shared queue: tracking down the skip.
- If something goes wrong while the queue handles a song change, it's now noted (where in the code, no song names) instead of possibly closing Message Center. A restart in the middle would explain the queue losing track of a song.
- The early switch no longer quietly overwrites what the queue last saw playing, which could hide a song change.
- While the queue test runs, problem reports get a detailed play-by-play of what YouTube Music reported and how the queue read each change (states and numbers only). The test also says whether YouTube Music changed songs at all when it pressed Next.
