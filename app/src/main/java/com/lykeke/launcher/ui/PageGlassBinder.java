package com.lykeke.launcher.ui;

import android.view.View;

import com.lykeke.launcher.theme.IThemeApplier;
import com.lykeke.launcher.theme.ThemeApplier;
import com.lykeke.launcher.theme.ThemeColors;

/**
 *
 * HUD 扫描弹层 / 应用选择弹层 / 小部件选择弹层 / 壁纸选择页）的布局根
 * 写死了 100% 不透明底（{@code @color/bg} / {@code @color/bg_night}），
 * 玻璃出不来——它们读作「一块贴在桌面上的深色板」，而不是 §12A 那一块玻璃。
 * 修法是三件事：① 删布局根的 {@code android:background}；
 * ② 代码里给页面本体铺 {@link PageGlassSurface} 的玻璃底；
 * ③ <b>把页边距从「会被 {@code setBackground} 抹掉的那一层」挪到内容层</b>
 * （早期迭代踩过两次：{@code View.setBackground(drawable)} 会把该视图自己的
 * padding 重置成 drawable 的 padding，而本项目的玻璃底 padding 为 0）。
 *
 * <p><b>为什么三件事收在一处</b>：①②③ 是同一条链上的三步，
 * 七屏各写一遍就会走出七种写法——历史上早期迭代正是「曲库页一种、
 * 添加来源页另一种」才反复翻车。本类把「铺玻璃 + 跟日夜档」这件事收成一处，
 * 七屏只留一行 {@code bind()} 与一行 {@code unbind()}。
 *
 * <p><b>页边距不在本类里</b>：页边距写在布局的<b>内容层</b>上（XML），
 * 因为它是一次性的版面决定，不是运行时状态；本类只管运行时那一半（玻璃 + 跟档）。
 *
 * <p><b>跟日夜档</b>：页面打开时铺一次玻璃还不够——用户把时段从日间切到夜间时，
 * 这一页还开着，它必须重新铺一次夜间档的玻璃（底色与发丝边都随档变）。
 * 所以本类注册 {@link ThemeApplier} 的回调，档位一变就重铺。
 *
 * <p><b>分层</b>：只 import {@code android.view.View} 与本包 / theme 包的类，
 * 不碰 domain / data / net，不读存储。
 */
public final class PageGlassBinder implements IThemeApplier.Listener {

    /** 页面本体（铺玻璃的第一层）。 */
    private final View page;
    /**
     * 铺玻璃的第二层（通常是布局根）。
     *
     * <p><b>为什么要铺两层</b>：布局根在 XML 里原本自带 {@code @color/bg}（深色），
     * 只给页根铺玻璃，日间档会被布局根那层深底整个盖住
     * {@code android:background} 删掉了，但仍然要铺——布局根是 {@code match_parent}，
     * 它若透明，玻璃就只在页根那一层，边缘的圆角与发丝边落在玻璃底下看不见。
     */
    private final View glassRoot;
    /**
     *
     * <p><b>为什么挂在本类上</b>：卡片的底从 XML 移到了代码（{@link WindowCardGlass}），
     * 于是「切档时要重挂」必须有人做。本类已经因为整页玻璃注册了
     * {@link ThemeApplier} 的回调；再注册第二个监听，同一个档位就会有两处各刷一遍，
     * 且两处顺序不确定（卡的底若先于页底，日间档那一帧会露出夜间的发丝边）。
     * 所以卡的刷新点并入本类这一个回调：<b>一次切档、一个回调、先页后卡</b>。
     */
    private final View[] cards;
    /** 是否已经注册过主题回调（避免重复注册与重复重铺）。 */
    private boolean bound;

    /**
     *
     * <p><b>为什么需要这一支</b>：{@code applyOpaqueGlassPanel} 铺的是「不透明规范底 +
     * 玻璃三层」，这一叠是<b>按档</b>取的（日间纯白 / 夜间纯黑）。而它在各页里
     * 只在<b>装配期</b>调一次，切档时没人重铺——于是底停在装配那一刻的档上，
     * 字却跟着新档走了。
     *
     * 字是日间的深灰 → {@code 2.77:1}；切夜档则相反，白底 + 浅字 → {@code 1.84:1}。
     * 两档都是<b>反的那一档</b>，正是「底没跟档」。
     *
     * <b>一次切档、一个回调</b>，顺序固定为「页底 → 卡片 → 段 → 这些块」。
     */
    private View[] opaquePanels = new View[0];
    private Runnable afterApply;
    private boolean frosted;
    private boolean frostedSquare = true;
    private boolean appliedFrosted;
    private boolean lastNight;
    private int lastWidth;
    private int lastHeight;
    private int lastBlurIdentity;
    private boolean lastWindowAttached;

    /**
     * @param page        页面本体
     * @param glassRootId 铺玻璃那一层的视图 id（一般就是布局根的 id）
     */
    public PageGlassBinder(View page, int glassRootId) {
        this(page, glassRootId, (View[]) null);
    }

    /**
     * @param page        页面本体
     * @param glassRootId 铺玻璃那一层的视图 id（一般就是布局根的 id）
     * @param cards       页内要一起跟档的卡片；null 与其中的 null 项都允许
     */
    public PageGlassBinder(View page, int glassRootId, View... cards) {
        this.page = page;
        this.glassRoot = page == null ? null : page.findViewById(glassRootId);
        this.cards = cards == null ? new View[0] : cards;
    }

    /**
     * 登记页内那些自己铺 {@code applyOpaqueGlassPanel} 的块，让它们跟着同一次切档重铺。
     *
     * <p>返回 {@code this}，便于在构造处一路接下去（{@code new PageGlassBinder(...)
     * .withOpaquePanels(R.id.x).bind()}）。
     *
     * @param ids 面板 id；空或 null 时等于没登记
     * @return 本实例
     */
    public PageGlassBinder withOpaquePanels(int... ids) {
        if (page == null || ids == null || ids.length == 0) {
            return this;
        }
        View[] found = new View[ids.length];
        for (int i = 0; i < ids.length; i++) {
            found[i] = page.findViewById(ids[i]);
        }
        this.opaquePanels = found;
        return this;
    }

    /**
     * 登记玻璃与分段重刷后的扩展回调（例如页内自适应磨砂段随档重刷）。
     *
     * @param action 回调；null 表示无
     * @return 本实例
     */
    public PageGlassBinder withAfterApply(Runnable action) {
        this.afterApply = action;
        return this;
    }

    /**
     * 改用局部亮度自适应磨砂玻璃（{@link LocalTextBackdrop#applyFrostedGlass}），
     * 保留壁纸透出与发丝边，并保证页内直接压在玻璃上的提示/状态文字在日夜两档稳定 ≥4.5:1。
     *
     * @return 本实例
     */
    public PageGlassBinder withFrostedGlass() {
        return withFrostedGlass(true);
    }

    /**
     * 同上，可指定是否方角（满屏页传 {@code true}，居中圆角弹窗传 {@code false}）。
     *
     * @param square true 表示满屏方角，false 表示圆角弹层
     * @return 本实例
     */
    public PageGlassBinder withFrostedGlass(boolean square) {
        this.frosted = true;
        this.frostedSquare = square;
        return this;
    }

    /**
     * 铺玻璃并挂上日夜档回调（页面构造完调一次）。
     *
     * <p>重复调用是安全的：第二次起只重铺一次玻璃，不会重复注册回调。
     */
    public void bind() {
        if (page == null) {
            return;
        }
        applyGlass();
        if (bound) {
            return;
        }
        bound = true;
        // 第一次调用时页面还没布局完，尺寸为 0 —— 取不到模糊底（{@code blurredBaseFor}
        // 量不到宽高就返回 null），玻璃会退化成「没有模糊底的那一档」。
        // 布局跑完再铺一次，模糊底才补上（与 PageGlassSurface 的类注释同一条口径）。
        page.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View view, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                applyGlass();
            }
        });
        ThemeApplier applier = ThemeApplier.getInstance();
        if (applier != null) {
            applier.addListener(this);
        }
    }

    /**
     * 摘掉日夜档回调（页面销毁时调）。
     *
     * <p>不摘的话，回调会一直指向已释放的页面——用户在设置里改一次时段，
     * 进程里所有早就关掉的页面都被翻一遍配色。
     */
    public void unbind() {
        if (!bound) {
            return;
        }
        bound = false;
        ThemeApplier applier = ThemeApplier.getInstance();
        if (applier != null) {
            applier.removeListener(this);
        }
    }

    /** 日夜档变了：重铺一次玻璃。 */
    @Override
    public void onThemeChanged(ThemeColors colors) {
        applyGlass();
    }

    /**
     * 铺当前档的玻璃底（页面本体 + 布局根两层），再按实测面亮度挑页内文字的墨色。
     *
     * 玻璃底是<b>近透明</b>的（MAIN 区 10.2%，§7 硬上限），字真正压着的是<b>壁纸</b>——
     * 用户自选图，明暗不可控。按档定色（夜间一律白字）等于假设「底一定是暗的」，
     * 远低于 §10.1 第 3 条的 4.5:1 红线。
     *
     * <p>所以「底要薄（玻璃要真）」与「字要读得清」必须各归各的判据：
     * 底按规范走，墨色按<b>实测面亮度</b>挑（{@link PageGlassInk}）。
     *
     * <p><b>为什么挑墨色排在铺玻璃之后</b>：采样要的是「字压着的那张面」，
     * 那张面是「壁纸 + 玻璃底」合成的——玻璃底先铺上，采样才量得到合成面。
     * 顺序反了量到的是裸壁纸，挑出来的墨色会偏。
     *
     * 改前只有整页玻璃跟档，段面板的底与字停在<b>装配那一刻</b>的档上——
     * 实测段底 28.0 → 37.7（停住不动），而新开日档页同位置是 229.0。
     * <b>顺序：先页后段</b>——段底压在页底之上，页底换完再换段底，
     * 中间不会露出上一档的发丝边。
     */
    private void applyGlass() {
        boolean night = PageNightMode.isNight();
        if (frosted) {
            applyFrostedGlass(night);
            return;
        }
        PageGlassSurface.apply(page, glassRoot, night);
        PageGlassInk.apply(page, night);
        for (View card : cards) {
            WindowCardGlass.apply(card, night);
        }
        PagePanelStyle.refreshSections(page, night);
        // 也要跟档——它们的底是按档取的，停在装配那一刻就会「黑底压深字」。
        for (View panel : opaquePanels) {
            if (panel != null) {
                PagePanelStyle.applyOpaqueGlassPanel(panel, night);
            }
        }
        if (afterApply != null) {
            afterApply.run();
        }
    }

    private void applyFrostedGlass(boolean night) {
        int w = page.getWidth();
        int h = page.getHeight();
        int blurId = System.identityHashCode(WallpaperBlur.current());
        boolean attached = page.getWindowToken() != null;
        if (appliedFrosted && lastNight == night && lastWidth == w && lastHeight == h
                && lastBlurIdentity == blurId && lastWindowAttached == attached) {
            return;
        }
        appliedFrosted = true;
        lastNight = night;
        lastWidth = w;
        lastHeight = h;
        lastBlurIdentity = blurId;
        lastWindowAttached = attached;
        if (glassRoot != null && glassRoot != page && glassRoot.getBackground() != null) {
            int pl = glassRoot.getPaddingLeft();
            int pt = glassRoot.getPaddingTop();
            int pr = glassRoot.getPaddingRight();
            int pb = glassRoot.getPaddingBottom();
            glassRoot.setBackground(null);
            if (pl != 0 || pt != 0 || pr != 0 || pb != 0) {
                glassRoot.setPadding(pl, pt, pr, pb);
            }
        }
        for (View card : cards) {
            WindowCardGlass.apply(card, night);
        }
        PagePanelStyle.refreshSections(page, night);
        for (View panel : opaquePanels) {
            if (panel != null) {
                PagePanelStyle.applyOpaqueGlassPanel(panel, night);
            }
        }
        LocalTextBackdrop.applyFrostedGlass(page, night, frostedSquare, afterApply);
    }
}
