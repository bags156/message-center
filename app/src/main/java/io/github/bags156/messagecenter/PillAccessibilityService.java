package io.github.bags156.messagecenter;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.view.accessibility.AccessibilityEvent;

/** Optional, user-enabled overlay layer for taps over the status bar. No screen/event access. */
public final class PillAccessibilityService extends AccessibilityService {
    private static volatile PillAccessibilityService active;
    static PillAccessibilityService active() { return active; }
    @Override protected void onServiceConnected() {
        active=this;
        HourlyUnread.accessLayerChanged(getApplicationContext());
    }
    private void disconnected() {
        if(active==this){active=null;HourlyUnread.accessLayerChanged(getApplicationContext());}
    }
    @Override public boolean onUnbind(Intent intent) { disconnected();return super.onUnbind(intent); }
    @Override public void onDestroy() { disconnected();super.onDestroy(); }
    @Override public void onAccessibilityEvent(AccessibilityEvent event) { /* No event types requested. */ }
    @Override public void onInterrupt() {}
}
