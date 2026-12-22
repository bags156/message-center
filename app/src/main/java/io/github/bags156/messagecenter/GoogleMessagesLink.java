package io.github.bags156.messagecenter;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Opening a chat in Google Messages itself, for what a linked device can't do (adding or removing
 * people in a group). Google Messages opens the conversation with exactly the people in an smsto: link.
 */
final class GoogleMessagesLink {
    private GoogleMessagesLink() {}

    /** An smsto: link to everyone in the chat but you, or null if none of them has a phone number. */
    static String smsto(List<String> numbers) {
        Set<String> clean = new LinkedHashSet<>();
        for (String n : numbers) {
            if (n == null) continue;
            StringBuilder b = new StringBuilder();
            for (char ch : n.toCharArray()) if ((ch >= '0' && ch <= '9') || (ch == '+' && b.length() == 0)) b.append(ch);
            if (b.length() >= 3) clean.add(b.toString());
        }
        return clean.isEmpty() ? null : "smsto:" + String.join(",", clean);
    }
}
