package app.vpsdesk.android;

import android.app.Activity;
import android.content.Context;
import android.os.Build;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.FrameLayout;

enum DeskTheme {
    LIGHT(R.style.AppTheme, 0xffedf3f9, 0xffffffff, 0xff162c44, 0xff50657c,
            0xffd5e0ed, 0xff2258c7, 0xffffffff, 0xffdce8fb, 0xffa12723, 0xff8095af, 0x302258c7),
    DARK(R.style.AppThemeDark, 0xff141517, 0xff1e2022, 0xfff3efe8, 0xffb8b3aa,
            0xff3e4043, 0xffffbe72, 0xff26180a, 0xff37291b, 0xffffb4aa, 0xff777878, 0x30b7773a);

    private static final String PREFERENCES = "appearance";
    private static final String DARK_MODE = "dark";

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
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                .getBoolean(DARK_MODE, false) ? DARK : LIGHT;
    }

    void save(Context context) {
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
                .edit().putBoolean(DARK_MODE, this == DARK).apply();
    }

    static void installContent(Activity activity, View content) {
        if (Build.VERSION.SDK_INT < 35) {
            activity.setContentView(content);
            return;
        }
        FrameLayout frame = new FrameLayout(activity);
        frame.setBackgroundColor(DARK.background);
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
        activity.getWindow().setStatusBarColor(background);
        boolean edgeToEdge = Build.VERSION.SDK_INT >= 35;
        activity.getWindow().setNavigationBarColor(edgeToEdge ? DARK.background : background);
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController bars = activity.getWindow().getInsetsController();
            if (bars != null) {
                int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                int lightAppearance = edgeToEdge ? WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS : mask;
                bars.setSystemBarsAppearance(this == LIGHT ? lightAppearance : 0, mask);
            }
        } else {
            View decor = activity.getWindow().getDecorView();
            int mask = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            int flags = decor.getSystemUiVisibility();
            decor.setSystemUiVisibility(this == LIGHT ? flags | mask : flags & ~mask);
        }
    }
}
