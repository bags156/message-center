package io.github.bags156.messagecenter;

import android.annotation.SuppressLint;
import android.content.Context;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.widget.FrameLayout;

/**
 * Pinch with two fingers anywhere over the conversation to make its text bigger or smaller. A second
 * finger landing takes the touch from the list underneath (so it doesn't scroll, long-press or slide
 * out the times); one finger works as before.
 */
final class PinchFrame extends FrameLayout {
    interface Listener { void begin(float focusY); void scale(float factor); void end(); }

    private final ScaleGestureDetector detector;
    private boolean pinching;

    PinchFrame(Context context, Listener listener) {
        super(context);
        detector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScaleBegin(ScaleGestureDetector d) { pinching = true; listener.begin(d.getFocusY()); return true; }
            @Override public boolean onScale(ScaleGestureDetector d) { listener.scale(d.getScaleFactor()); return true; }
            @Override public void onScaleEnd(ScaleGestureDetector d) { pinching = false; listener.end(); }
        });
        detector.setQuickScaleEnabled(false);
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent e) {
        detector.onTouchEvent(e);
        return pinching || e.getActionMasked() == MotionEvent.ACTION_POINTER_DOWN;
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent e) {
        detector.onTouchEvent(e);
        return true;
    }
}
