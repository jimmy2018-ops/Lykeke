package com.lykeke.launcher.desktop;

import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.daynight.DayNightText;
import com.lykeke.launcher.weather.Weather;

import java.text.SimpleDateFormat;
import java.util.Locale;

/**
 *
 * <p>为什么单独成类：{@code WallpaperModeView} 已经到 500 行红线，而时钟这块自带三件事
 * ——格式化、按日夜档上色、日期行拼天气后缀——全都只服务这一处，抽出来既不跨层也不新增
 * 状态，宿主只留一行 {@code clock.refresh()}。
 *
 * 日间档 + 深色壁纸实测只有 2.54:1。现在底亮度由 {@link WallpaperBackdropView} 采样后
 * 经 {@code setBackdropLuminance} 送进来，选色判据在 {@link com.lykeke.launcher.daynight.InkOnBackdrop}。
 * 采不到底（视频 / 动态壁纸）时才退回按日夜档选，与全站其余上色点同源。
 *
 * 曾经分成主 / 次两档——大字时钟日间 {@code text_primary_light}、日期行
 * {@code text_secondary_light}。真机实测浅色壁纸上日期只有 1.16:1（时钟 9.40:1），
 * 日期那行几乎看不见。现在两行走 {@link DayNightText#applyTo}，
 * <b>一个判定、一个取值</b>，层级交给字号（52sp vs 16sp）表达。
 *
 * <p>分层：只碰 TextView 与资源表，不落盘、不管布局、不管显隐。
 */
final class WallpaperClock {

    /** 一分钟毫秒数：时钟 tick 对齐到整分钟，与 {@code DockClockSlot} 同一口径。 */
    static final long MINUTE_MS = ClockFormat.MINUTE_MS;

    private final TextView clockView;
    private final TextView dateView;
    private final ClockTileView clockTile;
    private final SimpleDateFormat clockFormat = new SimpleDateFormat("HH:mm", Locale.CHINA);
    private final SimpleDateFormat dateFormat = new SimpleDateFormat("M月d日 E", Locale.CHINA);
    /** 最近一次收到的天气：日期行后缀用，未收到时只显示日期、不编数据。 */
    private Weather weather;

    /**
     * 最近一次实测的底亮度：{@link Double#NaN} 表示采不到（视频 / 动态壁纸 / 首帧未解码）。
     * 初值就是 NaN——首帧先按日夜档兜底，等采样完再改，绝不先闪一帧错色。
     */
    private double backdropLuminance = Double.NaN;

    /**
     *
     * <p>柔和玻璃 外观的壁纸上压着同档蒙层，整屏已是白场 / 黑场，文字<b>跟档走</b>；
     * 既有外观下壁纸直接透出来，文字仍<b>按实测底亮度</b>选。
     */
    private boolean softGlassLook;

    WallpaperClock(TextView clockView, TextView dateView, ClockTileView clockTile) {
        this.clockView = clockView;
        this.dateView = dateView;
        this.clockTile = clockTile;
    }

    /**
     * 刷一次大字时间、日期行与小磁贴。
     *
     * {@link SimpleDateFormat} 在构造时把 {@link java.util.TimeZone#getDefault()} 抄了一份进
     * 自己的 {@code Calendar}——系统改时区之后它仍按旧时区算，不是「刷新慢」而是「永远差几小时」。
     * 统一走 {@link ClockFormat#format} 就带着这一步，三处时钟同一份口径。
     *
     * @param dayNightMode {@link DayNightHelper} 的 0 日 / 1 夜 / -1 未判定
     */
    void refresh(int dayNightMode) {
        long nowMs = System.currentTimeMillis();
        String time = ClockFormat.format(clockFormat, nowMs);
        String date = ClockFormat.format(dateFormat, nowMs);
        clockView.setText(time);
        dateView.setText(date + weatherSuffix());
        // 两行压在同一张壁纸上：一个判定、一个取值，不各走一档
        DayNightText.applyTo(
                DayNightHelper.isNightMode(dayNightMode) ? DayNightHelper.MODE_NIGHT
                        : DayNightHelper.MODE_DAY,
                backdropLuminance,
                softGlassLook,
                clockView, dateView);
        if (clockTile != null) {
            clockTile.setClock(time, date);
        }
    }

    /**
     *
     * <p>装配期由宿主调一次；之后每次切档都随 {@link #refresh(int)} 重刷。
     *
     * @param look 是否 柔和玻璃 外观
     */
    void setSoftGlassLook(boolean look) {
        if (this.softGlassLook == look) {
            return;
        }
        this.softGlassLook = look;
    }

    /** 当前是不是 柔和玻璃 外观（单测与宿主排查用）。 */
    boolean softGlassLook() {
        return softGlassLook;
    }

    /**
     * 底亮度变了（壁纸换了 / 位图解码完 / 尺寸变了 / 日夜档变了）：记下来立刻重刷一次字色。
     *
     * <p>与 {@link #refresh} 分开是为了不重复格式化时间：这里只想换色，不想让秒级无关的事
     * 也跟着走一遍。真值没变时调用方已挡过，本方法不再判重。
     *
     * @param luminance 0~1 的实测相对亮度，{@link Double#NaN} 表示采不到
     */
    void setBackdropLuminance(double luminance, int dayNightMode) {
        this.backdropLuminance = luminance;
        refresh(dayNightMode);
    }

    /** 最近一次实测的底亮度（{@link Double#NaN} = 采不到）；单测与宿主排查用。 */
    double backdropLuminance() {
        return backdropLuminance;
    }

    /**
     * 最近一次格式化出来的时间串（如 {@code 08:24}）。
     *
     * <b>同一份格式</b>。让组合卡自己再写一份 {@code SimpleDateFormat} 就会出现
     * 「大字是 08:24、卡上是 8:24」这种只有截图能看出来的错。给一个读口比复制一份格式化逻辑便宜。
     *
     * @return 时间串；还没刷过时为 {@code 00:00}（与 XML 里的占位一致）
     */
    String clockText() {
        CharSequence text = clockView.getText();
        return text == null ? "" : text.toString();
    }

    /**
     * 天气变了就重刷日期行后缀。
     *
     * @param weather 最新天气；为 null 时日期行只留日期
     * @param dayNightMode 同 {@link #refresh}
     */
    void updateWeather(Weather weather, int dayNightMode) {
        this.weather = weather;
        refresh(dayNightMode);
    }

    /**
     * 到下一整分钟的等待毫秒数：ticker 据此对齐整分钟，不空转。
     *
     * 与 {@code DockClockSlot} 共用同一份（原先两处各有一份拷贝）。
     *
     * @return 1~60000 之间的毫秒数
     */
    static long delayToNextMinute() {
        return ClockFormat.delayToNextMinute();
    }

    /** 日期行后缀：有天气就补「城市 天气 温度」，没有就只留日期，不编数据。 */
    private String weatherSuffix() {
        if (weather == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        if (weather.city != null && !weather.city.isEmpty()) {
            sb.append(weather.city);
        }
        if (weather.sky != null && !weather.sky.isEmpty()) {
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append(weather.sky);
        }
        if (weather.tempC != null) {
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append(Math.round(weather.tempC.doubleValue())).append('°');
        }
        return sb.length() == 0 ? "" : " · " + sb;
    }
}
