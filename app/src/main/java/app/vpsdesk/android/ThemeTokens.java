package app.vpsdesk.android;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.Build;
import android.view.*;
import android.view.animation.DecelerateInterpolator;
import java.util.function.Consumer;

final class ThemeTokens {
  record Seed(
      String name,
      int swatch,
      int primaryLight,
      int primaryDark,
      int containerLight,
      int containerDark,
      int onContainerLight,
      int onContainerDark,
      int heroStartLight,
      int heroEndLight,
      int heroStartDark,
      int heroEndDark,
      int secLight,
      int secDark,
      int tertLight,
      int tertDark) {}

  static final Seed[] SEEDS = {
    new Seed(
        "靛蓝", 0xff3b5bdb,
        0xff364fc7, 0xffa5b4fc,
        0xffe0e7ff, 0xff1e2a5e,
        0xff101d54, 0xffe0e7ff,
        0xff364fc7, 0xff5c7cfa,
        0xff233273, 0xff3b4fa8,
        0xffedf2ff, 0xff1c2238,
        0xfff3f0ff, 0xff261e3d),
    new Seed(
        "常青", 0xff0d7a62,
        0xff0b725b, 0xff6ee7b7,
        0xffd1fae5, 0xff093e32,
        0xff022c22, 0xffd1fae5,
        0xff0b6e58, 0xff149e80,
        0xff0c4236, 0xff166654,
        0xffe6f7f1, 0xff132924,
        0xffecfdf5, 0xff192c25),
    new Seed(
        "紫罗兰", 0xff6d4aff,
        0xff6246ea, 0xffc4b5fd,
        0xffede9fe, 0xff372378,
        0xff20105c, 0xffede9fe,
        0xff5b3ee0, 0xff8b5cf6,
        0xff352275, 0xff5638ad,
        0xfff3f0ff, 0xff241d38,
        0xfffdf2f8, 0xff331c2e),
    new Seed(
        "琥珀", 0xffc26d00,
        0xffb45309, 0xfffbbf24,
        0xfffef3c7, 0xff4a2b04,
        0xff451a03, 0xfffef3c7,
        0xffb45309, 0xffe07c18,
        0xff5c3305, 0xff8c4e0a,
        0xfffff7e6, 0xff2e2214,
        0xfffef2f2, 0xff2e1c1c),
    new Seed(
        "玫瑰", 0xffbe185d,
        0xffbe185d, 0xfff9a8d4,
        0xfffce7f3, 0xff591233,
        0xff500724, 0xfffce7f3,
        0xffa81553, 0xffdb2777,
        0xff5c1434, 0xff8c2052,
        0xfffff0f6, 0xff301825,
        0xfff5f3ff, 0xff251b33)
  };

  static final String PREFS = "appearance";
  static final String KEY_MODE = "themeMode"; // 0=system, 1=light, 2=dark
  static final String KEY_AMOLED = "amoled";
  static final String KEY_DYNAMIC = "dynamic";
  static final String KEY_SEED = "seed";

  final Context ctx;
  final float density;
  final int mode;
  final boolean dark, amoled, dynamic;
  final int seedIndex;

  final int bg, surface, surfaceLow, surfaceHigh, border, fg, muted;
  final int primary, onPrimary, primaryContainer, onPrimaryContainer;
  final int heroStart, heroEnd, heroInk, heroMuted;
  final int secondaryContainer, tertiaryContainer;
  final int ok, okBg, warn, warnBg, err, errBg, info, infoBg, chartSecondary;

  static SharedPreferences prefs(Context c) {
    return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
  }

  static int loadMode(Context c) {
    SharedPreferences sp = prefs(c);
    if (sp.contains(KEY_MODE)) return sp.getInt(KEY_MODE, 0);
    if (sp.contains("dark")) return sp.getBoolean("dark", false) ? 2 : 1;
    return 0;
  }

  static void saveMode(Context c, int mode) {
    boolean dark = isDarkForMode(c, mode);
    prefs(c).edit().putInt(KEY_MODE, mode).putBoolean("dark", dark).apply();
  }

  static void saveAmoled(Context c, boolean amoled) {
    prefs(c).edit().putBoolean(KEY_AMOLED, amoled).apply();
  }

  static void saveDynamic(Context c, boolean dynamic) {
    prefs(c).edit().putBoolean(KEY_DYNAMIC, dynamic).apply();
  }

  static void saveSeed(Context c, int seed) {
    prefs(c).edit().putInt(KEY_SEED, seed).apply();
  }

  static boolean isDarkForMode(Context c, int mode) {
    if (mode == 2) return true;
    if (mode == 1) return false;
    return (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
        == Configuration.UI_MODE_NIGHT_YES;
  }

  ThemeTokens(Context c) {
    this.ctx = c;
    this.density = c.getResources().getDisplayMetrics().density;
    SharedPreferences sp = prefs(c);
    this.mode = loadMode(c);
    this.dark = isDarkForMode(c, mode);
    this.amoled = dark && sp.getBoolean(KEY_AMOLED, false);
    this.dynamic = Build.VERSION.SDK_INT >= 31 && sp.getBoolean(KEY_DYNAMIC, false);
    int s = sp.getInt(KEY_SEED, 0);
    this.seedIndex = (s >= 0 && s < SEEDS.length) ? s : 0;
    Seed seed = SEEDS[seedIndex];

    if (dynamic && Build.VERSION.SDK_INT >= 31) {
      primary = c.getColor(dark ? android.R.color.system_accent1_200 : android.R.color.system_accent1_600);
      onPrimary = c.getColor(dark ? android.R.color.system_accent1_900 : android.R.color.system_accent1_0);
      primaryContainer = c.getColor(dark ? android.R.color.system_accent1_800 : android.R.color.system_accent1_100);
      onPrimaryContainer = c.getColor(dark ? android.R.color.system_accent1_100 : android.R.color.system_accent1_900);
      heroStart = c.getColor(dark ? android.R.color.system_accent1_800 : android.R.color.system_accent1_700);
      heroEnd = c.getColor(dark ? android.R.color.system_accent1_700 : android.R.color.system_accent1_500);
      bg = amoled ? Color.BLACK
          : c.getColor(dark ? android.R.color.system_neutral1_900 : android.R.color.system_neutral1_50);
      surface = amoled ? 0xff0d0f14
          : c.getColor(dark ? android.R.color.system_neutral2_800 : android.R.color.system_neutral1_10);
      surfaceLow = amoled ? 0xff12151d
          : c.getColor(dark ? android.R.color.system_neutral2_800 : android.R.color.system_neutral1_50);
      surfaceHigh = amoled ? 0xff191d28
          : c.getColor(dark ? android.R.color.system_neutral2_700 : android.R.color.system_neutral1_100);
      secondaryContainer = amoled ? 0xff151924
          : c.getColor(dark ? android.R.color.system_accent2_900 : android.R.color.system_accent2_50);
      tertiaryContainer = amoled ? 0xff1a1624
          : c.getColor(dark ? android.R.color.system_accent3_900 : android.R.color.system_accent3_50);
      fg = c.getColor(dark ? android.R.color.system_neutral1_50 : android.R.color.system_neutral1_900);
      muted = c.getColor(dark ? android.R.color.system_neutral1_300 : android.R.color.system_neutral1_600);
      border = dark ? 0x16ffffff : 0x120f172a;
    } else {
      primary = dark ? seed.primaryDark : seed.primaryLight;
      onPrimary = dark ? 0xff0a1024 : Color.WHITE;
      primaryContainer = dark ? seed.containerDark : seed.containerLight;
      onPrimaryContainer = dark ? seed.onContainerDark : seed.onContainerLight;
      heroStart = dark ? seed.heroStartDark : seed.heroStartLight;
      heroEnd = dark ? seed.heroEndDark : seed.heroEndLight;
      bg = amoled ? Color.BLACK : dark ? 0xff0e1015 : 0xfff4f6fb;
      surface = amoled ? 0xff0d0f14 : dark ? 0xff171a22 : Color.WHITE;
      surfaceLow = amoled ? 0xff12151e : dark ? 0xff1c202a : 0xfff8f9fd;
      surfaceHigh = amoled ? 0xff191d28 : dark ? 0xff232836 : 0xffeceff7;
      secondaryContainer = amoled ? 0xff131724 : dark ? seed.secDark : seed.secLight;
      tertiaryContainer = amoled ? 0xff181524 : dark ? seed.tertDark : seed.tertLight;
      fg = dark ? 0xffeef0f7 : 0xff141824;
      muted = dark ? 0xff949db3 : 0xff626b80;
      border = dark ? 0x14ffffff : 0x100f172a;
    }

    heroInk = Color.WHITE;
    heroMuted = 0xd4ffffff;

    ok = dark ? 0xff6ee7b7 : 0xff0c8559;
    okBg = dark ? 0x246ee7b7 : 0x180c8559;
    warn = dark ? 0xfffbbf24 : 0xffb85d00;
    warnBg = dark ? 0x24fbbf24 : 0x18b85d00;
    err = dark ? 0xfffca5a5 : 0xffd1242f;
    errBg = dark ? 0x24fca5a5 : 0x16d1242f;
    info = dark ? 0xff93c5fd : 0xff2563eb;
    infoBg = dark ? 0x2493c5fd : 0x162563eb;
    chartSecondary = dark ? 0xff34d399 : 0xff10b981;
  }

  int dp(int n) {
    return Math.round(density * n);
  }

  int alpha(int color, int a) {
    return (a << 24) | (color & 0xffffff);
  }

  GradientDrawable rounded(int fill, int radiusDp) {
    GradientDrawable d = new GradientDrawable();
    d.setColor(fill);
    d.setCornerRadius(dp(radiusDp));
    return d;
  }

  GradientDrawable gradient(int start, int end, int radiusDp) {
    GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{start, end});
    d.setCornerRadius(dp(radiusDp));
    return d;
  }

  GradientDrawable outlined(int fill, int strokeColor, int radiusDp) {
    GradientDrawable d = rounded(fill, radiusDp);
    d.setStroke(Math.max(1, dp(1)), strokeColor);
    return d;
  }

  GradientDrawable cardBg(int radiusDp) {
    return outlined(surface, border, radiusDp);
  }

  Drawable ripple(Drawable content, int radiusDp) {
    GradientDrawable mask = rounded(Color.WHITE, radiusDp);
    return new RippleDrawable(ColorStateList.valueOf(alpha(primary, dark ? 0x33 : 0x1f)), content, mask);
  }

  Drawable rippleCard(int radiusDp) {
    return ripple(cardBg(radiusDp), radiusDp);
  }

  Drawable rippleTonal(int fill, int radiusDp) {
    return ripple(rounded(fill, radiusDp), radiusDp);
  }

  static final class M3Switch extends View {
    private final ThemeTokens t;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean checked;
    private float progress;
    private ValueAnimator anim;
    private final Consumer<Boolean> listener;

    M3Switch(Context c, ThemeTokens t, boolean initial, Consumer<Boolean> onChanged) {
      super(c);
      this.t = t;
      this.checked = initial;
      this.progress = initial ? 1f : 0f;
      this.listener = onChanged;
      setClickable(true);
      setFocusable(true);
      setOnClickListener(v -> toggle());
    }

    private void toggle() {
      checked = !checked;
      if (anim != null) anim.cancel();
      anim = ValueAnimator.ofFloat(progress, checked ? 1f : 0f);
      anim.setDuration(170);
      anim.setInterpolator(new DecelerateInterpolator());
      anim.addUpdateListener(a -> {
        progress = (float) a.getAnimatedValue();
        invalidate();
      });
      anim.start();
      if (listener != null) listener.accept(checked);
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
      setMeasuredDimension(t.dp(48), t.dp(28));
    }

    @Override
    protected void onDraw(Canvas canvas) {
      float w = getWidth(), h = getHeight(), r = h / 2f;
      float stroke = t.density * 1.5f;
      paint.setStyle(Paint.Style.FILL);
      paint.setColor(blend(t.surfaceHigh, t.primary, progress));
      canvas.drawRoundRect(stroke / 2f, stroke / 2f, w - stroke / 2f, h - stroke / 2f, r, r, paint);
      if (progress < 0.99f) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(stroke);
        paint.setColor(blend(t.muted, t.primary, progress));
        canvas.drawRoundRect(stroke / 2f, stroke / 2f, w - stroke / 2f, h - stroke / 2f, r, r, paint);
      }
      float thumbR = t.dp(6) + (t.dp(10) - t.dp(6)) * progress;
      float cx = r + (w - 2 * r) * progress;
      paint.setStyle(Paint.Style.FILL);
      paint.setColor(blend(t.muted, t.onPrimary, progress));
      canvas.drawCircle(cx, r, thumbR, paint);
    }

    private static int blend(int c1, int c2, float ratio) {
      float inv = 1f - ratio;
      return Color.argb(
          Math.round(Color.alpha(c1) * inv + Color.alpha(c2) * ratio),
          Math.round(Color.red(c1) * inv + Color.red(c2) * ratio),
          Math.round(Color.green(c1) * inv + Color.green(c2) * ratio),
          Math.round(Color.blue(c1) * inv + Color.blue(c2) * ratio));
    }
  }
}
