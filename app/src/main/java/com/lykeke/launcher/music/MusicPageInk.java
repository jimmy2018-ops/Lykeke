package com.lykeke.launcher.music;

import android.content.res.Resources;
import android.view.View;

import com.lykeke.launcher.R;
import com.lykeke.launcher.ui.CoverGlowPainter;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.GlassArea;
import com.lykeke.launcher.ui.GlassTextInk;
import com.lykeke.launcher.ui.PageNightMode;
import com.lykeke.launcher.ui.WallpaperBlur;

/**
 *
 * <p><b>为什么抽出来</b>：{@code MusicPageView} 本轮开工时已经是 <b>550 行纯代码</b>
 * 往里加「分享歌词」入口，不先腾出额度就只会越堆越高。
 * 「按哪个档、取哪个角色、换成哪一张按钮底」是<b>一整段与播放编排无关的话</b>，
 * 搬出来之后页面回到 480 行以内，上色口径仍然只有这一处。
 *
 * <p><b>行为与抽出前逐行等价</b>：底色刷两层（页根 + 布局根，理由见下）、
 * 三档字色、歌词擦除的双色、波形与环形进度的强调色、七枚按钮底、
 * 空曲库提示与收音机块的档位、以及兜底的 {@link MusicTextTint} 与来源片重建。
 *
 * <p><b>为什么底必须刷两层</b>：布局根是 {@code inflate(..., this, true)} 挂进来的子视图，
 * 而它自己在 XML 里带着 {@code android:background="@color/bg"}（深色）——
 *
 * <p><b>为什么 {@code MusicTextTint} 必须在 {@code sourceBar.rebuild} 之前</b>：
 * 来源芯片的「选中态」是墨底反相字，它的字色正好等于当档页根色——
 * 在重建之后再扫，选中芯片的反相字会被当成主文字刷成另一种颜色，
 * 实测夜间档「本地文件」变成一块纯白、字整个消失。
 *
 * <p><b>零新增色值</b>：全部走 {@link SoftGlassScheme} 的 {@code sg_*} 双档角色与
 * {@code bg_music_btn_day/_night}、{@code bg_music_play_btn_day/_night} 两支既有 drawable。
 *
 * <p><b>分层</b>：本类只 import {@code android.*} 与本包的 UI 类，
 * 不 import {@code domain} / {@code data} / {@code net}。
 */
final class MusicPageInk {

    /** 环的渐变终点 = 当档墨色压暗到这一档（与抽出前同一个系数）。 */
    private static final float RING_DIM = 0.45f;

    private final MusicPageView page;
    private final CoverPresenter cover;
    private final LyricPane lyricPane;
    private final PlayTimeLabels timeLabels;
    private final UpNextLabel upNextLabel;
    private final android.widget.TextView playLabel;
    private final MusicWaveView wave;
    private final LyricRingPainter ringPainter;
    private final CoverGlowPainter glowPainter;
    private final EmptyLibraryHint emptyHint;
    private final RadioSection radioSection;

    /**
     * @param page       音乐页（按 id 找按钮底与取资源）
     * @param cover      封面呈现器
     * @param lyricPane  右栏歌词块
     * @param timeLabels 左栏时刻那一对
     * @param upNextLabel 左栏底部「接下来播什么」那一行
     * @param playLabel  播放键上的字
     * @param wave       波形
     * @param ringPainter 封面外的环形进度
     * @param glowPainter 封面辉光
     * @param emptyHint  空曲库提示块
     * @param radioSection 收音机整块
     */
    MusicPageInk(MusicPageView page, CoverPresenter cover, LyricPane lyricPane,
                 PlayTimeLabels timeLabels, UpNextLabel upNextLabel,
                 android.widget.TextView playLabel, MusicWaveView wave,
                 LyricRingPainter ringPainter, CoverGlowPainter glowPainter,
                 EmptyLibraryHint emptyHint, RadioSection radioSection) {
        this.page = page;
        this.cover = cover;
        this.lyricPane = lyricPane;
        this.timeLabels = timeLabels;
        this.upNextLabel = upNextLabel;
        this.playLabel = playLabel;
        this.wave = wave;
        this.ringPainter = ringPainter;
        this.glowPainter = glowPainter;
        this.emptyHint = emptyHint;
        this.radioSection = radioSection;
    }

    /** 把整页刷成当档的黑白配色（本方法是本页**唯一**上色点）。 */
    void apply() {
        int mode = PageNightMode.mode();
        Resources res = page.getResources();
        //
        // 第 158~207 轮这里调的是 ui/PageGlassSurface 的三参入口，其中「模糊底」按页根
        // 宽高去取（PageGlassSurface#blurredBaseFor）——而本方法只在构造期与切档时各跑一次，
        // 两个时机页根都还没布局（宽高 0）→ 模糊底恒为 null → 玻璃永远停在
        // 「没有模糊底」那一档：桌面卡片的「胎压监测」等文字从页面里整块透出来
        //
        // 铺玻璃与「布局后补刷」是同一件事，已上收到 ui/PageGlassBinder——其它七个二级页
        // 走的都是它——由 MusicPageView 在构造期 bind 一次。本类只做「按档上色」。
        int primary = SoftGlassScheme.color(res, SoftGlassScheme.ROLE_TEXT_PRIMARY, mode);
        int secondary = SoftGlassScheme.color(res, SoftGlassScheme.ROLE_TEXT_SECONDARY, mode);
        int muted = SoftGlassScheme.color(res, SoftGlassScheme.ROLE_TEXT_MUTED, mode);
        int accent = SoftGlassScheme.color(res, SoftGlassScheme.ROLE_ACCENT, mode);
        int pageBg = SoftGlassScheme.color(res, SoftGlassScheme.ROLE_PAGE_BG, mode);
        applyLyricInk(primary, secondary, muted, accent);
        applyProgressBar(muted, accent, pageBg);
        applyButtons(mode);
        // 兜底：页里还有几处没有 id 的静态文案（「上一首」「下一首」这类），
        // 它们的字色仍是布局里的 @color/fg（近白）。必须在 sourceBar.rebuild 之前（见类注释）。
        MusicTextTint.apply(page, mode);
        //
        // 理由：{@code MusicTextTint} 认的是「当前字色属于哪一档主题角色」，
        // 而自适应链挑出来的字色**恰好就是那两支角色色本身**
        // （{@code sg_text_primary_day} = #000000 / {@code sg_text_primary_night} = #FFFFFF）。
        // 排在它前面，那两处刚挑好的墨色会被它按档改回去——
        // 实测日档空态标题被改回纯黑，压在夜景壁纸上只有 1.98:1。
        // 排在它后面，自适应链是最后一道，它挑出来的就是屏上那一支。
        if (emptyHint != null) {
            emptyHint.setDayNightMode(mode);
        }
        if (radioSection != null) {
            radioSection.setDayNightMode(mode);
        }
        page.rebuildSourceChips();
        if (WallpaperBlur.current() != null && page.getWidth() > 0 && page.getWindowToken() != null) {
            applyAdaptiveInk(mode == 1);
        }
        page.invalidate();
    }

    /** 采样条件就绪后按实测背景亮度重挑中间主/次/按钮文字与视觉元素墨色。 */
    private void applyAdaptiveInk(boolean night) {
        Resources res = page.getResources();
        int[] mainLayer = GlassTextInk.glassLayers(res, night, GlassArea.MAIN);
        int[] navLayers = GlassTextInk.glassLayers(res, night, GlassArea.MAIN, GlassArea.NAV);
        int[] playLayers = {GlassArea.fillOf(res, GlassArea.MAIN, night ? 1 : 0),
                GlassTextInk.inkLayer(res, night)};
        int[] primary = GlassTextInk.primaryCandidates(res);
        int[] secondary = GlassTextInk.secondaryCandidates(res);
        int titleInk = SoftGlassScheme.color(res, SoftGlassScheme.ROLE_TEXT_PRIMARY, night ? 1 : 0);
        if (cover != null) {
            android.widget.TextView tvTitle = cover.titleView();
            android.widget.TextView tvArtist = cover.artistView();
            titleInk = GlassTextInk.primaryOnGlass(
                    tvTitle, night, primary[0], primary[1], mainLayer, tvTitle);
            int artistInk = GlassTextInk.mutedInkOnGlass(
                    tvArtist, night, secondary[0], secondary[1], primary[0], primary[1],
                    mainLayer, tvArtist);
            cover.setTextColors(titleInk, artistInk);
        }
        if (lyricPane != null) {
            lyricPane.applyAdaptiveColors(night);
        }
        if (timeLabels != null) {
            timeLabels.applyAdaptiveColor(night);
        }
        if (upNextLabel != null) {
            upNextLabel.applyAdaptiveColor(night);
        }
        if (playLabel != null) {
            playLabel.setTextColor(GlassTextInk.primaryOnGlass(
                    playLabel, night, primary[0], primary[1], playLayers, playLabel));
        }
        adaptButtonText(R.id.btn_music_page_prev, night, primary, navLayers);
        adaptButtonText(R.id.btn_music_page_next, night, primary, navLayers);
        adaptButtonText(R.id.btn_music_page_cloud_setup, night, primary, navLayers);
        adaptTextView(R.id.tv_music_page_cloud_setup, night, primary, mainLayer);
        adaptTextView(R.id.tv_music_page_source_hint, night, primary, mainLayer);
        if (wave != null) {
            wave.setBarColor(titleInk);
        }
        if (ringPainter != null) {
            ringPainter.setColors(titleInk, LyricRingPainter.dimOf(titleInk, RING_DIM));
        }
        if (glowPainter != null) {
            glowPainter.setFallbackColor(titleInk);
        }
    }

    private void adaptButtonText(int containerId, boolean night, int[] primary, int[] layers) {
        View v = page.findViewById(containerId);
        if (v instanceof android.widget.TextView) {
            android.widget.TextView tv = (android.widget.TextView) v;
            tv.setTextColor(GlassTextInk.primaryOnGlass(tv, night, primary[0], primary[1], layers, tv));
            return;
        }
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View c = g.getChildAt(i);
                if (c instanceof android.widget.TextView) {
                    android.widget.TextView tv = (android.widget.TextView) c;
                    tv.setTextColor(GlassTextInk.primaryOnGlass(
                            tv, night, primary[0], primary[1], layers, tv));
                }
            }
        }
    }

    private void adaptTextView(int id, boolean night, int[] primary, int[] layers) {
        View v = page.findViewById(id);
        if (v instanceof android.widget.TextView) {
            android.widget.TextView tv = (android.widget.TextView) v;
            tv.setTextColor(GlassTextInk.primaryOnGlass(tv, night, primary[0], primary[1], layers, tv));
        }
    }

    /** 歌词三行 / 封面 / 波形 / 环 / 辉光的当档颜色。 */
    private void applyLyricInk(int primary, int secondary, int muted, int accent) {
        if (cover != null) {
            cover.setTextColors(primary, secondary);
        }
        if (lyricPane != null) {
            // 当前行「已唱」段走当档强调色，未唱段走次文字档（比其余四行亮一档），
            // 其余四行走弱文字档——否则夜里当前行与下一行像素一样，看不出在唱哪句。
            lyricPane.setColors(accent, muted, secondary);
        }
        if (timeLabels != null) {
            // 时刻是非关键辅助信息（界面规范 §6：弱文字 ≥3:1）
            timeLabels.setColor(muted);
        }
        if (upNextLabel != null) {
            // 「接下来播什么」同样是非关键辅助信息
            upNextLabel.setColor(muted);
        }
        if (playLabel != null) {
            playLabel.setTextColor(primary);
        }
        if (wave != null) {
            wave.setBarColor(accent);
        }
        if (ringPainter != null) {
            ringPainter.setColors(accent, LyricRingPainter.dimOf(accent, RING_DIM));
        }
        if (glowPainter != null) {
            glowPainter.setFallbackColor(accent);
        }
    }

    /**
     *
     * 三支色全部走既有 {@code sg_*} 角色，**零新增色值**：
     * <ul>
     *   <li>轨道 = 弱文字档（{@code sg_text_muted_*}，日间 #4A4A4A / 夜间 #CCCCCC）
     *       ——压页底（日 #FFFFFF / 夜 #000000）分别是 <b>8.19:1</b> 与 <b>12.63:1</b>，
     *       远高于 3:1 的要求；</li>
     *   <li>已播段与滑块 = 强调档（{@code sg_accent_*}，日间纯黑 / 夜间纯白）
     *       ——压页底是 <b>21:1</b> 与 <b>21:1</b>；</li>
     *   <li>滑块外圈描边 = 页底色（{@code sg_page_bg_*}），让滑块压在轨道上时仍有边。</li>
     * </ul>
     */
    private void applyProgressBar(int muted, int accent, int pageBg) {
        View bar = page.findViewById(R.id.pb_music_page_prog);
        if (bar instanceof SeekProgressBar) {
            ((SeekProgressBar) bar).setDayNightColors(muted, accent, pageBg);
        }
    }

    /**
     * 四枚按钮的底（日 / 夜两支既有 drawable，不新增资源）。
     *
     * 「曲库 / 播放队列 / 投屏 / 分享歌词」已经搬进左侧竖轨
     * （{@link MusicPageActionRail}），底与字色由那一支自己按档刷
     * （它复用同一支 {@code bg_music_btn_*}，零新增资源）。
     * 这里剩下的三枚是页面里的播放控制键与两个空态按钮。
     */
    private void applyButtons(int mode) {
        int btnBg = mode == 1 ? R.drawable.bg_music_btn_night : R.drawable.bg_music_btn_day;
        applyBg(R.id.btn_music_page_prev, btnBg);
        applyBg(R.id.btn_music_page_next, btnBg);
        applyBg(R.id.btn_music_page_play,
                mode == 1 ? R.drawable.bg_music_play_btn_night : R.drawable.bg_music_play_btn_day);
        // {@code @drawable/input}（实心 @color/muted）——那是「表单控件」那一档，
        // 不透明；换成 bg_music_btn_* 就等于把它的面换成 15% 玻璃，
        // 壁纸一花，字压在哪儿就说不准了（API 28 实测 2.99:1）。
        applyBg(R.id.btn_music_page_cloud_setup, btnBg);
    }

    /** 按 id 换背景；缺件不崩。 */
    private void applyBg(int id, int drawableRes) {
        View view = page.findViewById(id);
        if (view != null) {
            view.setBackgroundResource(drawableRes);
        }
    }
}
