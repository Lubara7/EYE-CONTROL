package com.eyecontrol;

import android.app.Activity;
import android.content.Context;
import android.os.Bundle;
import android.view.MotionEvent;
import android.widget.TextView;

/** The standalone test APK has its own process and uses only Android framework classes. */
public final class SwipeReceiverActivity extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(new TouchLabel(this));
    }

    private static final class TouchLabel extends TextView {
        private float startX, startY;

        TouchLabel(Context context) {
            super(context);
            setText("Waiting for touch");
        }

        @Override public boolean onTouchEvent(MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    startX = event.getX();
                    startY = event.getY();
                    break;
                case MotionEvent.ACTION_UP:
                    float dx = event.getX() - startX;
                    float dy = event.getY() - startY;
                    if (Math.abs(dx) > getWidth() * .3f) setText(dx > 0 ? "Swipe right" : "Swipe left");
                    else if (Math.abs(dy) > getHeight() * .3f) setText(dy < 0 ? "Swipe up" : "Swipe down");
                    else setText("Tap");
                    performClick();
                    break;
            }
            return true;
        }

        @Override public boolean performClick() {
            super.performClick();
            return true;
        }
    }
}
