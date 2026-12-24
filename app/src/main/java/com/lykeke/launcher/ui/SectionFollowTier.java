package com.lykeke.launcher.ui;

import android.view.View;
import android.view.ViewGroup;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 *
 * <p><b>本类修的是什么</b>：页<b>开着</b>切档时，<b>整页玻璃</b>跟上了档
 * （{@link PageGlassBinder} 注册了 {@link com.lykeke.launcher.theme.IThemeApplier.Listener}），
 * 而<b>页内分段面板</b>的档是<b>构造期算死</b>的——{@code applySection} 只在装配期调一次，
 * 全文<b>没有</b>分段级的换档回调。
 *
 * <ul>
 *   <li>段间缝（只有整页玻璃）<b>9.3 → 150.3</b> —— 跟上了；</li>
 *   <li>段底（{@code applySection} 的底）<b>28.0 → 37.7</b> —— 没跟上，
 *       而<b>新开</b>日档页同位置是 <b>229.0</b>。</li>
 * </ul>
 *
 * <p><b>为什么用弱引用</b>：页面关掉之后清单里那一项必须能自己消失——
 * 否则 {@code ThemeApplier}（进程单例）会一直钉着已释放的视图，
 * 用户改一次时段就把所有早就关掉的页面翻一遍配色。
 *
 * <p><b>为什么按「是不是这一页的子孙」认归属</b>，而不是「登记时记住页根」：
 * 段与页的装配顺序<b>不固定</b>——有的页先铺段（{@code WallpaperPickerView} 的视频段）、
 * 有的页先铺页边距（其余各页）。若登记时必须先知道页根，
 * 顺序不对的那一段就登记不上——于是漏刷。
 * 反过来「刷新时按子孙关系认」与顺序<b>无关</b>：段在视图树里的位置是确定的。
 *
 * <p><b>为什么单独成类</b>：{@code PagePanelStyle} 已经贴着单文件行数上限，
 * 而这份账本与「铺段底」是<b>两件事</b>——一个管怎么画，一个管谁要重画。
 *
 * <p><b>分层</b>：只 import {@code android.view.*}，不碰 {@code domain} / {@code data} / {@code net}，
 * 不读存储，不判系统版本。
 */
final class SectionFollowTier {

    /** 一段：段容器 + 它是不是首页那一段 + 它当前该用的档。 */
    private static final class Entry {

        final WeakReference<View> view;
        /** 是不是它那一页的第一段（决定段间距）。 */
        final boolean first;
        /** 当前该用的档；切档重刷时更新。 */
        boolean night;
        /**
         * true = 这一段走 {@code applyPanel}（只换底，字色由调用方补一次）。
         *
         * <p><b>为什么要有这个分支</b>：全工程有一处段走的是 {@code applyPanel}
         * 而不是 {@code applySection}——{@code ui/DayNightSettingsPage} 的「显示效果」段，
         * 它的底由<b>背景模糊开关</b>决定（改走 {@code applySection} 会把开关语义一起改掉）。
         * 那一条支 {@code applySection} 不管字色，于是切档时没人补——段停在装配那一刻的档上。
         */
        final boolean panelSection;
        /** 走 {@code applyPanel} 的那一支：底是否走模糊底图（由开关决定）。 */
        final boolean blur;

        Entry(View view, boolean first, boolean night) {
            this(view, first, night, false, false);
        }

        Entry(View view, boolean first, boolean night, boolean panelSection, boolean blur) {
            this.view = new WeakReference<View>(view);
            this.first = first;
            this.night = night;
            this.panelSection = panelSection;
            this.blur = blur;
        }
    }

    /** 全工程一份：所有已登记的段。键是弱引用，段一死这一项就被摘掉。 */
    private static final List<Entry> SECTIONS = new ArrayList<Entry>();

    private SectionFollowTier() {
    }

    /**
     * 登记一段。
     *
     * <p><b>为什么 {@code first} 记的是调用方给的那一支</b>，不是自己算：
     * {@code applySection} 的第三个参数就是「这是不是首页那一段」，
     * 各页都<b>显式</b>传对了；自己按位置重算反而会与调用方的意图不一致
     * （且装配期视图还没量过，{@code getTop()} 全是 0，根本分不出先后）。
     *
     * @param section 段容器；为 null 时什么都不做
     * @param night   该段当前用的档
     * @param first   该段是不是它那一页的第一段
     */
    static void register(View section, boolean night, boolean first) {
        if (section == null) {
            return;
        }
        synchronized (SECTIONS) {
            for (Iterator<Entry> it = SECTIONS.iterator(); it.hasNext(); ) {
                View tracked = it.next().view.get();
                if (tracked == null || tracked == section) {
                    it.remove();
                }
            }
            SECTIONS.add(new Entry(section, first, night));
        }
    }

    /**
     * 登记一段走 {@code applyPanel} 的段（{@link PagePanelStyle#registerPanelSection} 的落点）。
     *
     * @param section 段容器；为 null 时什么都不做
     * @param night   该段当前用的档
     * @param blur    该段的底是否走模糊底图（由开关决定）
     * @param first   该段是不是它那一页的第一段
     */
    static void registerPanelSection(View section, boolean night, boolean blur, boolean first) {
        if (section == null) {
            return;
        }
        synchronized (SECTIONS) {
            for (Iterator<Entry> it = SECTIONS.iterator(); it.hasNext(); ) {
                View tracked = it.next().view.get();
                if (tracked == null || tracked == section) {
                    it.remove();
                }
            }
            SECTIONS.add(new Entry(section, first, night, true, blur));
        }
    }

    /**
     * 把某页名下的全部分段按新档重刷一遍。
     *
     * <p><b>重刷走的是 {@code PagePanelStyle.applySection}</b>（同一支），
     * 于是「铺段底 + 段内字色按档 + 段间距」三件事在装配期与切档期<b>逐字一致</b>——
     * 两处各写一遍，迟早有一处漂开。
     *
     * 底由开关决定，不能换成 {@code applySection} 的固定那一支；
     * 但<b>字色仍要按档补一次</b>——否则段停在装配那一刻的档上
     * （实测：显示效果段两档 1.05~1.93:1）。
     *
     * @param page  页面根；为 null 时什么都不做
     * @param night 新的一档
     * @return 实际重刷的段数
     */
    static int refresh(View page, boolean night) {
        if (page == null) {
            return 0;
        }
        List<Entry> snapshot;
        synchronized (SECTIONS) {
            snapshot = new ArrayList<Entry>(SECTIONS);
        }
        int painted = 0;
        for (Iterator<Entry> it = snapshot.iterator(); it.hasNext(); ) {
            Entry entry = it.next();
            View section = entry.view.get();
            if (section == null) {
                continue;
            }
            if (!isUnder(section, page)) {
                continue;       // 不是这一页的段：别的页自己管
            }
            entry.night = night;
            if (entry.panelSection) {
                PagePanelStyle.applyPanel(section, night, entry.blur);
                PageTextPalette.apply(section, night);
                PagePanelStyle.applySectionGap(section, entry.first);
            } else {
                PagePanelStyle.applySection(section, night, entry.first);
            }
            painted++;
        }
        // 摘掉已回收的段：清单不许越用越长
        synchronized (SECTIONS) {
            for (Iterator<Entry> it = SECTIONS.iterator(); it.hasNext(); ) {
                if (it.next().view.get() == null) {
                    it.remove();
                }
            }
        }
        return painted;
    }

    /**
     * 某段是不是在某一页的子树里。
     *
     * <p>沿 parent 一路往上找：找到 {@code page} 就是它这一页的段。
     * 走到顶都没找到就不是——不猜。
     */
    private static boolean isUnder(View section, View page) {
        View node = section;
        while (node != null) {
            if (node == page) {
                return true;
            }
            node = node.getParent() instanceof View ? (View) node.getParent() : null;
        }
        return false;
    }
}
