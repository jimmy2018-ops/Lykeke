package com.lykeke.launcher.music;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;

/**
 * 全屏歌词页底部「播放来源」横排的标签块（UI 表现层）。
 *
 * <p>抽出来只为一件事：{@link MusicPageView} 本轮要加环进度与辉光，行数预算
 * 只给到 400 行，而这套「造一个 TextView + 选中态换底换字色」的样板本来就不属于
 * 「页面编排」的职责。搬出来之后页面只负责「什么时候重铺、点了调哪个控制器方法」。
 *
 * <p>零资源改动：底与字色全部复用既有 {@code bg_chip_selected} / {@code bg_chip_normal}
 * 与 {@code chip_text_selected} / {@code fg}，不新增 drawable / color。
 */
final class SourceChip {

    /** 标签高度（dp）。 */
    private static final int HEIGHT_DP = 40;
    /** 相邻标签间距（dp）。 */
    private static final int MARGIN_DP = 8;
    /** 标签左右内边距（dp）。 */
    private static final int PADDING_DP = 14;
    /** 标签字号（sp）。 */
    private static final float TEXT_SP = 14f;

    /**
     * 造一个来源标签。
     *
     * @param host     布局宿主（取 Context 与 Resources）
     * @param label    标签文字
     * @param selected 是否当前来源（换了底与字色）
     * @param first    是否是本排第一个（第一个不加左边距）
     * @param action   点按回调
     * @return 已配好的标签视图，调用方负责 {@code addView}
     */
    static TextView create(LinearLayout host, String label, boolean selected, boolean first,
                           View.OnClickListener action) {
        Context context = host.getContext();
        TextView chip = new TextView(context);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(context, HEIGHT_DP));
        lp.leftMargin = first ? 0 : dp(context, MARGIN_DP);
        chip.setLayoutParams(lp);
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(dp(context, PADDING_DP), 0, dp(context, PADDING_DP), 0);
        chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, TEXT_SP);
        chip.setText(label);
        // 字取反向色（白 / 黑）；未选中 chip 用近透明玻璃底 + 当档主文字色。
        // 原来走 bg_chip_selected / bg_chip_normal 与 chip_text_selected：那三个是
        // 深色主题的固定件，日间档下整页变白、chip 仍是深底深字，等于看不见。
        // 底用代码造（drawable 没法随档变色，本工程也不写 UiMode）。
        int mode = com.lykeke.launcher.ui.PageNightMode.mode();
        android.content.res.Resources res = context.getResources();
        int pageBg = com.lykeke.launcher.ui.SoftGlassScheme.color(res,
                com.lykeke.launcher.ui.SoftGlassScheme.ROLE_PAGE_BG, mode);
        if (selected) {
            chip.setTextColor(pageBg);          // 墨底反相字（日间：黑底白字）
        } else {
            chip.setTextColor(glassInk(chip, res, mode == 1));
            chip.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                @Override
                public void onFocusChange(View v, boolean hasFocus) {
                    TextView tv = (TextView) v;
                    tv.setTextColor(glassInk(tv, tv.getResources(),
                            com.lykeke.launcher.ui.PageNightMode.isNight()));
                }
            });
        }
        chip.setBackground(chipBackground(context, res, mode, selected));
        chip.setClickable(true);
        chip.setFocusable(true);
        chip.setOnClickListener(action);
        return chip;
    }

    /** 造来源片的多态底（常态玻璃 / 旋钮聚焦 2dp 墨环 / 按下态；零新增色值）。 */
    private static StateListDrawable chipBackground(Context context,
                                                    android.content.res.Resources res,
                                                    int mode, boolean selected) {
        int radius = dp(context, 10);
        int edgePx = Math.max(1, dp(context, 1));
        int focusPx = Math.max(2, dp(context, 2));
        int accent = com.lykeke.launcher.ui.SoftGlassScheme.color(res,
                com.lykeke.launcher.ui.SoftGlassScheme.ROLE_ACCENT, mode);
        int pageBg = com.lykeke.launcher.ui.SoftGlassScheme.color(res,
                com.lykeke.launcher.ui.SoftGlassScheme.ROLE_PAGE_BG, mode);
        StateListDrawable states = new StateListDrawable();
        if (selected) {
            states.addState(new int[]{android.R.attr.state_focused},
                    roundRect(radius, accent, focusPx, pageBg));
            states.addState(new int[0], roundRect(radius, accent, edgePx, accent));
            return states;
        }
        int edge = com.lykeke.launcher.ui.GlassArea.edgeColor(res,
                com.lykeke.launcher.ui.GlassArea.MAIN, mode);
        int glass = com.lykeke.launcher.ui.GlassArea.fillOf(res,
                com.lykeke.launcher.ui.GlassArea.MAIN, mode);
        int focusRing = com.lykeke.launcher.ui.SoftGlassScheme.color(res,
                com.lykeke.launcher.ui.SoftGlassScheme.ROLE_FOCUS_RING, mode);
        int focusHalo = com.lykeke.launcher.ui.SoftGlassScheme.color(res,
                com.lykeke.launcher.ui.SoftGlassScheme.ROLE_FOCUS_HALO, mode);
        int accentSoft = com.lykeke.launcher.ui.SoftGlassScheme.color(res,
                com.lykeke.launcher.ui.SoftGlassScheme.ROLE_ACCENT_SOFT, mode);
        states.addState(new int[]{android.R.attr.state_pressed},
                roundRect(radius, accentSoft, edgePx, accent));
        states.addState(new int[]{android.R.attr.state_focused},
                roundRect(radius, focusHalo, focusPx, focusRing));
        states.addState(new int[0], roundRect(radius, glass, edgePx, edge));
        return states;
    }

    private static GradientDrawable roundRect(int radius, int fill, int strokePx, int strokeColor) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setCornerRadius(radius);
        d.setColor(fill);
        d.setStroke(strokePx, strokeColor);
        return d;
    }

    /**
     * 未选中片的字色：压在<b>近透明玻璃</b>上的字，<b>按实测面亮度</b>在纯黑 / 纯白里挑。
     *
     * （{@code GlassArea.MAIN} 那一档），字真正压着的是<b>用户自选的壁纸</b>，
     * 明暗不可控。按档取主文字等于假设「日档壁纸一定是浅的」——
     * 实测日档配夜景壁纸时是<b>黑字压深底</b>：云盘 2.43:1、收音机 2.42:1；
     * 夜档同理会反（1.39:1 / 1.45:1）。这与 {@code MusicLibraryTabChips}、
     * {@code MusicLibraryNavRail}、{@code EmptyLibraryHint} 是同一条链
     * （界面规范 §8.9.2.1：压在玻璃上的字按实测面亮度挑墨色）。
     *
     * <p><b>层序为什么是「整页 MAIN → 片自己那层 MAIN」</b>：片压在音乐页整页那层
     * 玻璃之上（{@code PageGlassBinder} 铺的就是 MAIN），片自己的底又是一层 MAIN——
     *
     * <p><b>采样矩形只取字形那一带</b>：由 {@code GlassTextInk#textRectOf} 按
     * gravity 与 ascent..descent 收窄，不按整片或整行平均。
     *
     * @param chip 片（未选中态）
     * @param res  资源表
     * @param night 当前是否夜间档
     * @return 该用的字色
     */
    private static int glassInk(TextView chip, android.content.res.Resources res, boolean night) {
        int[] primary = com.lykeke.launcher.ui.GlassTextInk.primaryCandidates(res);
        int[] layers = chip.isFocused()
                ? new int[]{
                        com.lykeke.launcher.ui.GlassArea.fillOf(res,
                                com.lykeke.launcher.ui.GlassArea.MAIN, night ? 1 : 0),
                        com.lykeke.launcher.ui.SoftGlassScheme.color(res,
                                com.lykeke.launcher.ui.SoftGlassScheme.ROLE_FOCUS_HALO, night ? 1 : 0)}
                : com.lykeke.launcher.ui.GlassTextInk.glassLayers(res, night,
                        com.lykeke.launcher.ui.GlassArea.MAIN, com.lykeke.launcher.ui.GlassArea.MAIN);
        return com.lykeke.launcher.ui.GlassTextInk.primaryOnGlass(
                chip, night, primary[0], primary[1], layers, chip);
    }

    /**
     * 布局回来之后按实测面亮度<b>重挑</b>未选中片的墨色。
     *
     * 切档重建）那一次跑，那时视图<b>还没有宽高</b>、也不在窗口上 → 采样恒为
     * {@code NaN} → 退回按档兜底（日档黑 / 夜档白）。实测日档夜景壁纸下仍是黑字
     * 压深底（云盘 2.43:1、收音机 2.42:1）。等布局跑完、视图有了尺寸，
     * 采到的才是「这几个字压着什么」。
     *
     * <p>只重挑<b>未选中</b>片：选中片是墨底反相字，字色与底成对（当档页底色），
     * 不参与壁纸采样。判据用「字色 == 当档页底色」——与造片时同一支令牌。
     *
     * @param bar 来源横排容器（{@code ll_music_page_sources}）；null 或空时零动作
     */
    static void refreshInk(LinearLayout bar) {
        if (bar == null) {
            return;
        }
        android.content.res.Resources res = bar.getResources();
        boolean night = com.lykeke.launcher.ui.PageNightMode.isNight();
        int mode = night ? 1 : 0;
        int pageBg = com.lykeke.launcher.ui.SoftGlassScheme.color(
                res, com.lykeke.launcher.ui.SoftGlassScheme.ROLE_PAGE_BG, mode);
        for (int i = 0; i < bar.getChildCount(); i++) {
            if (!(bar.getChildAt(i) instanceof TextView)) {
                continue;
            }
            TextView chip = (TextView) bar.getChildAt(i);
            if (chip.getCurrentTextColor() == pageBg) {
                continue;                       // 选中片：墨底上的反相字，不参与壁纸采样
            }
            chip.setTextColor(glassInk(chip, res, night));
        }
    }

    /** dp → px（四舍五入，避免老车机上小 dp 值被截成 0）。 */
    private static int dp(Context context, int value) {
        float density = context.getResources().getDisplayMetrics().density;
        return (int) (value * density + 0.5f);
    }

    /** 工具类不实例化。 */
    private SourceChip() {
    }
}
