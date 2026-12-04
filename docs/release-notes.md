Message Center 1.5.105.

- Newer Google Messages library. The connection code is updated to the upstream version from December 3. It brings Google's latest fixes: contacts load a page at a time (the way Google now sends them), a failed connection retries once before giving up, and media download errors are reported properly. If your phone keeps rejecting this pairing, the app now asks you to pair again instead of reconnecting forever.
- The unread pill and its panel keep private chats private. Chats you snoozed privately aren't counted or listed. A chat whose notifications hide the sender or the message hides them in the panel too.
- After Android closes the app in the background, coming back puts you where you were, not on the Unread list (when you'd opened the app from the pill).
- The pill can appear over other apps even if its notification category is turned off. That notification is only the fallback for when the screen is locked.
- Behind the scenes: settings moved into their own file, problems saving or sending that used to be ignored are now noted in diagnostics (never with message text), and a test that failed now and then is now reliable.

Update through Obtainium over the existing app. Your pairing, messages and settings are retained.
