package com.lykeke.launcher.desktop;

import android.content.Context;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;

import java.text.SimpleDateFormat;
import java.util.Locale;

/**
 * Dock 时间槽（ui 层）：上行 {@code HH:mm}，下行短日期（如 {@code 3月7日 周六}）。
 *
 * <p><b>这不是动画</b>：每整分钟一次 {@code TextView.setText}，无插值、无渐变、不进 motion 包、不持有任何动画对象。
 * {@code docs/动效层架构.md} 的「常驻循环动画」红线针对逐帧重绘的动效，本类是一分钟改一次文字，不是一回事。
 *
 * <p>定时器对齐整分钟起、之后每 60 秒一次；摘窗与 {@link #close()} 都清掉全部回调。不读配置、不联网；
 * 分层上只靠 {@code R} 与 {@code android.*}，不 import {@code domain}/{@code data}/{@code net} 任何类。
 */
public class DockClockSlot extends LinearLayout {

    /** 刷新间隔与对齐粒度：一分钟。 */
    private static final long MINUTE_MS = ClockFormat.MINUTE_MS;

    /** 时间行与日期行：格式串与 {@link WallpaperModeView} 的桌面大字时间同一份，保证两处到分钟一致。 */
    private final SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm", Locale.CHINA);
    private final SimpleDateFormat dateFormat = new SimpleDateFormat("M月d日 E", Locale.CHINA);

    private final TextView timeView;
    private final TextView dateView;

    /** 只承载本视图自己的刷新回调，摘窗 / {@link #close()} 时整表清空。 */
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            render();
            handler.postDelayed(this, MINUTE_MS);
        }
    };

    public DockClockSlot(Context context) {
        this(context, null);
    }

    public DockClockSlot(Context context, AttributeSet attrs) {
        super(context, attrs);
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER);
        // 透明：Dock 胶囊底已承担背景。Color.TRANSPARENT 是平台常量，不另立色板令牌
        setBackgroundColor(android.graphics.Color.TRANSPARENT);
        // 重排模式要能用方向键选中时间槽，因此可获焦；它没有可执行动作，不响应确认键
        setFocusable(true);
        setFocusableInTouchMode(true);
        timeView = newText(R.dimen.text_number_main, true);
        dateView = newText(R.dimen.text_card_body, false);
        addView(timeView);
        addView(dateView);
        // 与 dock_show_labels 同口径关掉（时间行保留——它只有「13:35」五个窄字符，
        // 30dp 里放得下，而且底栏没有时间就完全读不出现在几点）。
        dateView.setVisibility(
                getResources().getBoolean(R.bool.dock_show_labels) ? VISIBLE : GONE);
        setDayNightMode(true);
        render();
    }

    /** 日夜档切换：时间行始终最亮，日期行夜间压一档（两档都是既有色板里的浅字）。 */
    public void setDayNightMode(boolean day) {
        timeView.setTextColor(getResources().getColor(R.color.fg_night));
        dateView.setTextColor(getResources().getColor(
                day ? R.color.fg_secondary_night : R.color.muted_fg_night));
    }

    /**
     *
     * @param primary  主文字色
     * @param muted    次文字色
     * @param mode     日夜档（未判定按日间）
     */
    public void setSoftGlassLook(int primary, int muted, int mode) {
        timeView.setTextColor(primary);
        dateView.setTextColor(muted);
    }

    /** 停掉定时器并清空回调。可重复调用；槽位被移除前必须调。 */
    public void close() {
        handler.removeCallbacksAndMessages(null);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        render();       // 挂窗先画一次：不该显示上一次留下的时间
        close();
        handler.postDelayed(tick, delayToNextMinute());
    }

    @Override
    protected void onDetachedFromWindow() {
        close();        // 摘窗即停表：离开桌面后空转的定时器在老车机上最费电
        super.onDetachedFromWindow();
    }

    /** 到下一个整分钟还剩多少毫秒；对齐整分钟才不会出现「刷新后仍停在上一分钟」。 */
    private static long delayToNextMinute() {
        return ClockFormat.delayToNextMinute();
    }

    /**
     * 唯一的时间写法：两行文案都由这里落，别处不再各写一半。
     *
     * {@link SimpleDateFormat} 构造时会缓存一份默认时区，用户改了系统时区之后它不会自己跟上，
     * 于是底栏时间会一直停在旧时区（实测改 +8 时区后底栏与 `date` 差 8 小时）。
     */
    private void render() {
        long nowMs = System.currentTimeMillis();
        timeView.setText(ClockFormat.format(timeFormat, nowMs));
        dateView.setText(ClockFormat.format(dateFormat, nowMs));
        applyFit();
    }

    /**
     * 整行放得下才显示：一格只有 48dp，日期行「11月4日 周三」在这个宽度里必然被截成
     * 「11月4…」。截断本身就是「被切碎的文字」，所以按实测宽度决定整行显示与否——
     * 时间行（{@code 15:36}）窄，通常放得下；日期行放不下就整行不显示。
     *
     * <p>用 {@link TextView#getPaint()} 实测，不按字数估算：中英文混排、字形宽窄都不同。
     */
    private void applyFit() {
        if (!getResources().getBoolean(R.bool.dock_show_labels)) {
            dateView.setVisibility(GONE);
            return;
        }
        int available = getWidth() - getPaddingLeft() - getPaddingRight()
                - Math.round(getResources().getDimension(R.dimen.dock_cell_label_margin)) * 2;
        if (available <= 0) {
            return;         // 还没量出尺寸：等 onSizeChanged 再判
        }
        dateView.setVisibility(fits(dateView, available) ? VISIBLE : GONE);
    }

    /** 该文本行整条是否放得下。 */
    private static boolean fits(TextView view, int available) {
        CharSequence text = view.getText();
        if (text == null || text.length() == 0) {
            return false;
        }
        return view.getPaint().measureText(text.toString()) <= available;
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        applyFit();         // 尺寸定了才知道这一格放不放得下整行
    }

    /** 建文本行：字号取既有 dimens 档位，颜色统一交给 {@link #setDayNightMode(boolean)}。 */
    private TextView newText(int textSizeDimen, boolean bold) {
        TextView view = new TextView(getContext());
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, getResources().getDimension(textSizeDimen));
        view.setSingleLine(true);
        view.setGravity(Gravity.CENTER);
        if (bold) {
            view.setTypeface(view.getTypeface(), Typeface.BOLD);
        }
        return view;
    }
}
