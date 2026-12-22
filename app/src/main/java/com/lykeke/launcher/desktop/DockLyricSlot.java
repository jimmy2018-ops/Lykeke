package com.lykeke.launcher.desktop;

import android.content.Context;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.music.DesktopLyricController;
import com.lykeke.launcher.ui.SoftGlassCardLook;
import com.lykeke.launcher.ui.SoftGlassScheme;

/**
 * Dock 歌词槽（ui 层）：单行显示当前一句歌词，没有歌词时显示占位文案。
 *
 * <p><b>本类不自己取词</b>：跟随与取词交给 {@link DesktopLyricController}——它已经在音乐磁贴上
 * 跑着同一套「音频边车 → 本地缓存 → 在线」三级取词，并在缓存目录里留了磁盘缓存，
 * 因此同一个歌名在音乐磁贴与这里各取一次时第二次命中缓存，不重复走网络。
 * 这就是允许存在第二个实例的理由：重复的只有一次取词对象，不是一次网络请求。
 *
 * <p><b>为什么不 close()</b>：{@link #release()} 只 {@code setActive(false)} + {@code clear()}，
 * 不销毁控制器——槽位类型被切走再切回来时还要接着用，重建实例只会多一次取词。
 * 真正占着内存的是那行歌词文本，不是控制器里的一次性字段。
 *
 * <p><b>这不是动画</b>：只做 {@code TextView.setText}，无插值、无渐变、不持任何动画对象。
 * 与 {@code docs/动效层架构.md} 的红线无关，写在这里免得误判。
 *
 * <p>本类不 import domain / data / net 任何类（music 包属 ui 可用的展示来源，与 {@link DockMediaInfo}
 * 同一口径），不新增颜色 / 位图 / 依赖。
 */
public class DockLyricSlot extends LinearLayout {

    private final TextView lineView;

    /**
     * SmartBar 档的字色（柔和玻璃 主 / 弱两档）。
     *
     * <p><b>为什么留两套色档</b>：既有 Dock 色档（{@code dock_icon_primary} 等）是给
     * 「深色胶囊底」配的；柔和玻璃 SmartBar 的底是磨砂玻璃（深底但更透），
     * 两套色的亮度档不同，走错一套就有一档读不出来。
     */
    private int flyPrimary;
    private int flyMuted;

    /** 是否已切到 SmartBar 外观；false 时走既有 Dock 色档。 */
    private boolean flyLook;

    /** 懒建一次，之后复用；{@link #release()} 不销毁它。 */
    private DesktopLyricController controller;

    public DockLyricSlot(Context context) {
        this(context, null);
    }

    public DockLyricSlot(Context context, AttributeSet attrs) {
        super(context, attrs);
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER);
        // 透明：Dock 胶囊底已承担背景。Color.TRANSPARENT 就是平台常量（全零 ARGB），
        // 不必为它单立一个色板令牌——它没有「调色」这一说
        setBackgroundColor(android.graphics.Color.TRANSPARENT);
        // 重排模式要能用方向键选中歌词槽，因此可获焦；它没有可执行动作，不响应确认键
        setFocusable(true);
        setFocusableInTouchMode(true);
        lineView = new TextView(context);
        lineView.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                getResources().getDimension(R.dimen.text_card_body));
        lineView.setSingleLine(true);
        lineView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        lineView.setGravity(Gravity.CENTER);
        lineView.setTextColor(getResources().getColor(R.color.dock_icon_primary));
        addView(lineView);
        // 截断后与旁边的时钟 / 应用混在一起完全读不出是歌词。
        // 与 dock_show_labels 同口径换成音符占位：音符是「这一格是歌词」的固定记号，
        // 完整歌词仍在音乐卡与全屏页可看（内容没丢，只是窄档不在这里挤）。
        if (!getResources().getBoolean(R.bool.dock_show_labels)) {
            lineView.setVisibility(GONE);
            TextView glyph = new TextView(context);
            glyph.setText("\u266A");          // ♪ 音符，平台字体自带，不引图片资源
            glyph.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                    getResources().getDimension(R.dimen.text_number_main));
            glyph.setGravity(Gravity.CENTER);
            glyph.setTextColor(getResources().getColor(R.color.dock_icon_primary));
            addView(glyph);
        }
        setLine(null, false);
    }

    /**
     *
     * @param primary  主文字色
     * @param muted    弱文字色
     * @param mode     日夜档（未判定按日间）
     */
    public void setSoftGlassLook(int primary, int muted, int mode) {
        this.flyPrimary = primary;
        this.flyMuted = muted;
        this.flyLook = true;
        lineView.setTextColor(primary);
    }

    /** 角色常量：主文字。 */
    private static final int PRIMARY_ROLE = 0;
    /** 角色常量：弱文字。 */
    private static final int MUTED_ROLE = 1;

    /**
     * 取某一角色档的字色：柔和玻璃 档走 柔和玻璃 三档，其余走既有 Dock 色档。
     *
     * <p><b>为什么要留两套</b>：既有 Dock 色档（{@code dock_icon_primary} 等）是给
     * 「深色胶囊底」配的；柔和玻璃 SmartBar 的底是磨砂玻璃（深底但更透），
     * 两套色的亮度档不同，走错一套就有一档读不出来。
     *
     * @param role {@link #PRIMARY_ROLE} / {@link #MUTED_ROLE}
     */
    private int colorOf(int role) {
        if (flyLook) {
            return role == PRIMARY_ROLE ? flyPrimary : flyMuted;
        }
        return getResources().getColor(
                role == PRIMARY_ROLE ? R.color.dock_icon_primary : R.color.dock_text_tertiary);
    }

    /** 展示一行歌词；{@code hasLyric=false} 时显示占位文案（不显示空块）。 */
    public void setLine(String text, boolean hasLyric) {
        // 窄档只有音符占位：lineView 已经 GONE，这里再 setText 不会上屏，
        // 但会把内容留在视图里（切到宽档时才需要），所以照旧写、只是不参与布局
        if (!hasLyric || text == null || text.trim().length() == 0) {
            lineView.setText(R.string.dock_lyric_placeholder);
            lineView.setTextColor(colorOf(MUTED_ROLE));
            applyFit();
            return;
        }
        lineView.setText(text);
        lineView.setTextColor(colorOf(PRIMARY_ROLE));
        applyFit();
    }

    /**
     * 整行放得下才显示歌词，放不下就不显示（不截成半句）。
     *
     * <p>一格只有 48dp，任何完整歌词在这个宽度里都放不下；硬画只会得到「她」这种
     * 半截字。整行连两个字都放不下时，这一格就只留背景与可读名——读屏仍能读到
     * {@code contentDescription}，而完整歌词在音乐卡与全屏页都能看。
     */
    private void applyFit() {
        if (!getResources().getBoolean(R.bool.dock_show_labels)) {
            return;         // 窄档本来就用音符占位，不参与这条判定
        }
        CharSequence text = lineView.getText();
        if (text == null || text.length() == 0) {
            return;
        }
        int available = getWidth() - getPaddingLeft() - getPaddingRight()
                - Math.round(getResources().getDimension(R.dimen.dock_cell_label_margin)) * 2;
        if (available <= 0) {
            return;         // 还没量出尺寸：等 onSizeChanged 再判
        }
        boolean fits = lineView.getPaint().measureText(text.toString()) <= available;
        lineView.setVisibility(fits ? VISIBLE : INVISIBLE);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        applyFit();
    }

    /** 绑定曲目并开始跟随；内部持有一个 {@link DesktopLyricController}。 */
    public void bindTrack(String title, String artist, boolean playing) {
        ensureController();
        controller.setActive(true);
        controller.track(title, artist, playing);
    }

    /** 槽位不可见 / 类型被改掉时调用：停止跟随并停表。 */
    public void release() {
        if (controller != null) {
            controller.setActive(false);
            controller.clear();
        }
        setLine(null, false);
    }

    /** 懒建控制器并挂上回调：只在第一次绑定曲目时创建，之后复用。 */
    private void ensureController() {
        if (controller != null) {
            return;
        }
        controller = new DesktopLyricController(getContext());
        controller.setListener(new DesktopLyricController.Listener() {
            @Override
            public void onLyricLine(String text, float progress, boolean hasLyric) {
                setLine(text, hasLyric);
            }
        });
    }
}
