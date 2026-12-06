package com.quotexpro.signal;

import android.content.Context;
import android.graphics.Color;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.webkit.WebView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Transparent top-layer WebView that renders the App Header, Signal HUD,
 * Scheduled Auto-Trader (2x MTG) Panel, and Modals while passing all other
 * touches directly down to the native Quotex WebView underneath.
 */
public class OverlayWebView extends WebView {

    private final List<RectF> interactiveRects = new ArrayList<>();
    private final Object lock = new Object();
    private boolean handlingCurrentGesture = false;
    private float touchPaddingDp = 4f;

    public OverlayWebView(Context context) {
        super(context);
        init();
    }

    public OverlayWebView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        setBackgroundColor(Color.TRANSPARENT);
        setOverScrollMode(OVER_SCROLL_NEVER);
        setVerticalScrollBarEnabled(false);
        setHorizontalScrollBarEnabled(false);
    }

    public void updateInteractiveRects(String rectsJson) {
        List<RectF> parsed = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(rectsJson);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                float left = (float) o.optDouble("left", 0);
                float top = (float) o.optDouble("top", 0);
                float right = (float) o.optDouble("right", 0);
                float bottom = (float) o.optDouble("bottom", 0);
                if (right > left && bottom > top) {
                    parsed.add(new RectF(left, top, right, bottom));
                }
            }
        } catch (Exception ignored) {
        }
        synchronized (lock) {
            interactiveRects.clear();
            interactiveRects.addAll(parsed);
        }
    }

    private boolean isHitInteractive(float rawX, float rawY) {
        float density = getResources().getDisplayMetrics().density;
        if (density <= 0f) density = 1f;
        float cssX = rawX / density;
        float cssY = rawY / density;

        synchronized (lock) {
            // Failsafe: if JS hasn't reported rects yet, allow top 110dp header touches
            if (interactiveRects.isEmpty()) {
                return cssY <= 110f;
            }
            for (int i = 0; i < interactiveRects.size(); i++) {
                RectF r = interactiveRects.get(i);
                if (cssX >= (r.left - touchPaddingDp)
                        && cssX <= (r.right + touchPaddingDp)
                        && cssY >= (r.top - touchPaddingDp)
                        && cssY <= (r.bottom + touchPaddingDp)) {
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (ev == null) return false;
        int action = ev.getActionMasked();

        if (action == MotionEvent.ACTION_DOWN) {
            handlingCurrentGesture = isHitInteractive(ev.getX(), ev.getY());
            if (!handlingCurrentGesture) {
                clearFocus();
                return false;
            }
        }

        if (!handlingCurrentGesture) {
            return false;
        }

        boolean handled = super.dispatchTouchEvent(ev);

        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            handlingCurrentGesture = false;
        }
        return handled;
    }
}
