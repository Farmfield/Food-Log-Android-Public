package se.farmfield.foodlog;

import android.content.Context;
import android.text.Layout;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.ViewParent;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;

/**
 * Multi-line EditText that scrolls its own text on vertical drag even when it
 * sits inside a page ScrollView. The page ScrollView normally intercepts drags
 * after touch slop, so a wrapping EditText never receives them. While the text
 * overflows, this view claims the gesture, scrolls its internal layout and
 * places the caret on a tap without starting a drag-selection.
 */
final class ScrollableEditText extends EditText {
    private final int touchSlop;
    private float downY;
    private float lastY;
    private boolean dragging;
    private boolean handlingGesture;

    ScrollableEditText(Context context) {
        this(context, null);
    }

    ScrollableEditText(Context context, AttributeSet attrs) {
        super(context, attrs);
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
    }

    private int maxScrollY() {
        Layout layout = getLayout();
        if (layout == null) return 0;
        return Math.max(0, layout.getHeight() + getCompoundPaddingTop()
                + getCompoundPaddingBottom() - getHeight());
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            downY = lastY = event.getY();
            dragging = false;
            handlingGesture = maxScrollY() > 0;
            if (!handlingGesture) return super.onTouchEvent(event);
            ViewParent parent = getParent();
            if (parent != null) parent.requestDisallowInterceptTouchEvent(true);
            return true;
        }
        if (!handlingGesture) return super.onTouchEvent(event);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_MOVE: {
                float y = event.getY();
                if (!dragging && Math.abs(y - downY) > touchSlop) {
                    dragging = true;
                    // Consume only the movement beyond touch slop so the text does not jump.
                    lastY = downY + Math.signum(y - downY) * touchSlop;
                }
                if (dragging) {
                    int delta = Math.round(lastY - y);
                    lastY = y;
                    if (delta != 0) {
                        int target = Math.max(0, Math.min(maxScrollY(), getScrollY() + delta));
                        if (target != getScrollY()) scrollTo(getScrollX(), target);
                    }
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
                handlingGesture = false;
                if (!dragging) {
                    int offset = getOffsetForPosition(event.getX(), event.getY());
                    if (!isFocused()) requestFocus();
                    setSelection(Math.max(0, Math.min(length(), offset)));
                    bringPointIntoView(getSelectionStart());
                    InputMethodManager imm = (InputMethodManager) getContext()
                            .getSystemService(Context.INPUT_METHOD_SERVICE);
                    if (imm != null) imm.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT);
                }
                dragging = false;
                return true;
            case MotionEvent.ACTION_CANCEL:
                handlingGesture = false;
                dragging = false;
                return true;
            default:
                return true;
        }
    }
}
