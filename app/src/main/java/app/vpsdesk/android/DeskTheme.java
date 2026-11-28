package app.vpsdesk.android;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.os.Build;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.FrameLayout;

enum DeskTheme {
    LIGHT(R.style.AppTheme, 0xfff4f6fb, 0xffffffff, 0xff141824, 0xff626b80,
            0x180f172a, 0xff364fc7, 0xffffffff, 0xffe0e7ff, 0xffd1242f, 0xff8095af, 0x26364fc7),
    DARK(R.style.AppThemeDark, 0xff0e1015, 0xff171a22, 0xffeef0f7, 0xff949db3,
            0x18ffffff, 0xffa5b4fc, 0xff0a1024, 0xff1e2a5e, 0xfffca5a5, 0xff777878, 0x33a5b4fc);

    final int style, background, surface, ink, muted, line, accent, onAccent, tint, danger, fieldOutline, ripple;

    DeskTheme(int style, int background, int surface, int ink, int muted, int line,
              int accent, int onAccent, int tint, int danger, int fieldOutline, int ripple) {
        this.style = style;
        this.background = background;
        this.surface = surface;
        this.ink = ink;
        this.muted = muted;
        this.line = line;
        this.accent = accent;
        this.onAccent = onAccent;
        this.tint = tint;
        this.danger = danger;
        this.fieldOutline = fieldOutline;
        this.ripple = ripple;
    }

    static DeskTheme load(Context context) {
        return ThemeTokens.isDarkForMode(context, ThemeTokens.loadMode(context)) ? DARK : LIGHT;
    }

    void save(Context context) {
        ThemeTokens.saveMode(context, this == DARK ? 2 : 1);
    }

    static void installContent(Activity activity, View content) {
        if (Build.VERSION.SDK_INT < 30) {
            activity.setContentView(content);
            return;
        }
        DeskTheme current = load(activity);
        FrameLayout frame = new FrameLayout(activity);
        frame.setBackgroundColor(current.background);
        FrameLayout.LayoutParams layout = new FrameLayout.LayoutParams(-1, -1);
        frame.addView(content, layout);
        frame.setOnApplyWindowInsetsListener((view, insets) -> {
            android.graphics.Insets safe = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            layout.setMargins(safe.left, 0, safe.right, safe.bottom);
            content.setLayoutParams(layout);
            content.setPadding(0, safe.top, 0, 0);
            return WindowInsets.CONSUMED;
        });
        activity.setContentView(frame);
    }

    @SuppressWarnings("deprecation")
    void colorSystemBars(Activity activity) {
        if (Build.VERSION.SDK_INT >= 30) {
            activity.getWindow().setDecorFitsSystemWindows(false);
            activity.getWindow().setStatusBarColor(Color.TRANSPARENT);
            activity.getWindow().setNavigationBarColor(Color.TRANSPARENT);
            if (Build.VERSION.SDK_INT >= 29) {
                activity.getWindow().setNavigationBarContrastEnforced(false);
            }
            WindowInsetsController bars = activity.getWindow().getInsetsController();
            if (bars != null) {
                int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                bars.setSystemBarsAppearance(this == LIGHT ? mask : 0, mask);
            }
        } else {
            activity.getWindow().setStatusBarColor(background);
            activity.getWindow().setNavigationBarColor(background);
            View decor = activity.getWindow().getDecorView();
            int mask = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            int flags = decor.getSystemUiVisibility();
            decor.setSystemUiVisibility(this == LIGHT ? flags | mask : flags & ~mask);
        }
    }
}
