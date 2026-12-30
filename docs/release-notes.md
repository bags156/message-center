# Message Center 1.5.229

- Search no longer stalls while you type. Searching your messages ran in the background but held a lock the conversation list also needed, so each letter could freeze the screen until the search finished. Now the list waits for a short pause in typing before redrawing, an older search stops as soon as you type more, and the last results stay up until the new ones are ready instead of the list jumping.
