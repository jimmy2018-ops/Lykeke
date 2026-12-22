package com.lykeke.launcher.ui;

import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.view.View;

import com.lykeke.launcher.R;

/**
 *
 * 看着像玻璃，但**还不是 Dock 那种玻璃**——它只是「一层半透明的白 / 黑」，
 * 背后既没有模糊，也没有 1dp 发丝边，更没有和桌面卡片同一个底厚曲线。
 *
 * <p><b>本类把「页面级玻璃」收成一处</b>，与桌面卡片走<b>同一套材质</b>：
 * <ol>
 *   <li><b>底</b>：{@code sg_main_glass_*}，不透明度走
 *       {@link CardBackdropOpacity#ALPHA_PLAIN}（10.2%）这一档，
 *       与 Dock / 卡片<b>同一支令牌</b>；</li>
 *   <li><b>模糊底</b>：从共享的那张模糊壁纸上取自己这一块
 *       （{@link WallpaperBlur#region}），花纹被压住，壁纸仍然透出；</li>
 *   <li><b>边</b>：1dp {@code sg_card_edge_*}（12.3%），与 Dock 同一个 {@code glass_edge_width}；</li>
 *   <li><b>高光</b>：{@code sg_card_sheen_*}（白 6%），与卡片同一支；</li>
 *   <li><b>圆角</b>：{@code card_radius}，全站面板只有这一档。</li>
 * </ol>
 *
 * <p><b>为什么不用 {@code CardGlassBackdrop}</b>：那一支是<b>卡片</b>的底，
 * 结构上有「焦点态 / 按下态」两套（选择器），而整页不获焦、不按压。
 * 页面要的是「一块没有焦点态的玻璃板」——同一个材质、不同的层数。
 * 两处共用 {@code CardGlassBackdrop} 里的取色与形状助手即可，不复制实现。
 *
 * <p><b>分层</b>：只 import {@code android.*} 与本包的 UI 类，
 * 不 import {@code domain} / {@code data} / {@code net}，不读存储，不判系统版本。
 */
public final class PageGlassSurface {

    /**
     * 整页玻璃底的不透明度（10.2%）。
     *
     * <p><b>为什么用这一档而不是更厚</b>：整页是<b>全屏</b>的——
     * 底再厚一点，壁纸就透不出来，页面回到「实心黑 / 白板」的老问题
     * 可读性不靠这里解决，靠的是<b>页内文字走强档</b>
     * （标题主文字、读数主文字）与 {@link CardBackdropOpacity} 的兜底。
     */
    private static final int ALPHA = CardBackdropOpacity.ALPHA_PLAIN;

    private PageGlassSurface() {
    }

    /**
     * 给一整页铺玻璃底（模糊底由本方法自己算）。
     *
     * <p><b>为什么底要铺两层</b>：页面是 {@code LinearLayout}，
     * {@code inflate(..., this, true)} 把布局根挂成了 this 的子视图，
     * 而布局根自己在 XML 里带着 {@code android:background="@color/bg"}（深色）
     * 或 {@code @color/sg_page_bg_day}（白）——
     * 只给 this 铺底，日间档会被布局根那层深底整个盖住
     * （早期迭代都踩过：白底变深底）。
     *
     * @param page        页根
     * @param contentRoot 布局根（可能是 page 自己，也可能是它的第一个子视图）
     * @param night       true 表示夜间档
     * @return true 表示玻璃底真的铺上去了
     */
    public static boolean apply(View page, View contentRoot, boolean night) {
        return apply(page, contentRoot, night, blurredBaseFor(page));
    }

    /**
     * 给一整页铺玻璃底（模糊底由调用方给）。
     *
     *
     * <p><b>为什么这条等待必须在本类里</b>：模糊底是按<b>页根宽高</b>取的
     * （{@link #blurredBaseFor}），而调用方几乎都在<b>构造期</b>铺底——那一刻页根还没量过
     * 尺寸，宽高为 0，模糊底恒为 {@code null}，玻璃就退化成「只有 10% 半透明」那一档：
     * 底下的桌面卡片文字<b>清晰</b>地透出来，页面读作「一块没有模糊的塑料板」。
     *
     * <p>原先这条义务写在类注释里——「布局完成后由调用方再刷一次」——但全工程
     * 九个调用点里只有走 {@link PageGlassBinder} 的那七个兑现了它；
     * 音乐页（{@code music/MusicPageInk}）与二级页弹层（{@link PageOverlay}）都没兑现，
     * 把义务留给调用方 = 每加一个调用点就多一次踩坑的机会，本类改成自己兑现。
     *
     * <p><b>只等一次</b>：布局回来后再铺一次，此时页根已有尺寸；若那时模糊底<b>仍然</b>
     * 为 null（视频 / 动态壁纸，或壁纸位图还没解码完），说明这台机器本来就没有模糊底，
     * 就此停手——不在每次布局变化时反复重铺。
     *
     * @param page        页根
     * @param contentRoot 布局根（可能是 page 自己，也可能是它的第一个子视图）
     * @param night       true 表示夜间档
     * @param blurredBase 这一页压着的那块<b>模糊壁纸</b>；null 时没有模糊底
     * @return true 表示玻璃底真的铺上去了（取不到资源时为 false，页面保留原底）
     */
    public static boolean apply(View page, View contentRoot, boolean night, Drawable blurredBase) {
        Drawable glass = build(page, night, blurredBase);
        if (glass == null) {
            return false;
        }
        setBackgroundKeepingPadding(page, glass);
        // `ui/PageOverlay#applyGlass` 铺玻璃前要问一句「页面自己有没有玻璃底」——
        // 弹层若再铺一遍（那一刻页面还没量过尺寸 → 那一层没有模糊底），
        // 正好把这一层带模糊底的玻璃整个盖掉（实测：存储清理页玻璃底下是清晰的车身）。
        // 判据落在「谁铺的底」上，与 `tag_owns_background` 同一口径。
        page.setTag(R.id.tag_owns_glass, Boolean.TRUE);
        if (contentRoot != null && contentRoot != page) {
            setBackgroundKeepingPadding(contentRoot, glass);
            contentRoot.setTag(R.id.tag_owns_glass, Boolean.TRUE);
        }
        if (blurredBase == null && !hasSize(page)) {
            awaitLayout(page, contentRoot);
        } else if (blurredBase != null) {
            BlurGlassPanel.applyFrostedInk(page, night);
        }
        return true;
    }

    /**
     * 换底，但<b>保住这一层自己的内边距</b>。
     *
     * {@link View#setBackground(Drawable)} 会把该视图自己的 padding
     * 重置成 drawable 的 padding——而玻璃底各层的 padding 都是 0。
     * 于是**页边距写在会被铺底的那一层上时，铺完就没了**：
     * 内容重新贴到屏边，整页看着「无边距」。
     *
     * <p>早期迭代在曲库页与「重扫」出口上各踩过一次，
     * 当时的修法是「把页边距挪到内容层」——那是对的，但只治了<b>那两处</b>：
     * 每加一个铺底的调用点就多一次踩坑的机会。
     * 本方法把它收成一处：<b>凡是走本类铺底的视图，内边距一律保住</b>，
     * 调用方不必再为「铺底会抹掉 padding」操心。
     *
     * <p><b>为什么不改 {@code setBackground} 本身</b>：它是平台方法，改不了；
     * 也不该在每个调用点各写一遍「存 padding → 换底 → 写回 padding」——
     * 三处各写一遍就是三处会走样的地方（早期迭代的教训）。
     *
     * @param view  要换底的视图；为 null 时什么都不做
     * @param glass 新的底
     */
    private static void setBackgroundKeepingPadding(View view, Drawable glass) {
        int left = view.getPaddingLeft();
        int top = view.getPaddingTop();
        int right = view.getPaddingRight();
        int bottom = view.getPaddingBottom();
        view.setBackground(glass);
        if (left != 0 || top != 0 || right != 0 || bottom != 0) {
            view.setPadding(left, top, right, bottom);
        }
    }

    /**
     * 页根量出尺寸了没有。
     *
     * @param page 页根
     * @return true 表示已有非零宽高（模糊底可以按它取）
     */
    private static boolean hasSize(View page) {
        return page != null && page.getWidth() > 0 && page.getHeight() > 0;
    }

    /**
     * 等页根下一次布局，回来再铺一遍（只铺这一次）。
     *
     * <p>监听器铺完就自己摘掉：本类不在视图上留常驻回调——
     * 页面关掉之后没人再摘它，就成了「进程里所有旧页面被反复重铺」的老问题。
     *
     * <p><b>补刷按<b>布局回来那一刻</b>的档位铺</b>，不按挂监听器那一刻的：
     * 构造到首次布局之间用户可能切档，用旧档补刷会把刚换好的那一档盖回去。
     *
     * @param page        页根
     * @param contentRoot 布局根
     */
    private static void awaitLayout(final View page, final View contentRoot) {
        page.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View view, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                page.removeOnLayoutChangeListener(this);
                apply(page, contentRoot, PageNightMode.isNight());
            }
        });
    }

    /**
     * 这一页压着的那块<b>模糊壁纸</b>（<b>只适用于铺满全屏的整页</b>）。
     *
     * <p><b>为什么按「整页就是整屏」取</b>：整页浮层铺满全屏，
     * 它压着的就是<b>整个壁纸</b>——取整块即可，不必按控件逐块取。
     * 视图还没量出尺寸时（刚 inflate 完）取不到，返回 null；
     * {@link #apply(View, View, boolean, Drawable)} 会在布局跑完之后自己补刷一次。
     *
     * <p><b>浮层卡片不能用这一个</b>：卡片宽 = 屏宽 × 0.62、高 WRAP_CONTENT，
     * 把它的宽高当「壁纸视图尺寸」去 centerCrop，取出来的是<b>另一块</b>
     * （实测缩放 1.61 倍、横向拉满）。那种载体走 {@link #floatingBaseFor}。
     *
     * @param page 铺满全屏的页根
     * @return 模糊底；取不到时为 null
     */
    public static Drawable blurredBaseFor(View page) {
        if (page == null) {
            return null;
        }
        int w = page.getWidth();
        int h = page.getHeight();
        if (w <= 0 || h <= 0) {
            return null;
        }
        Drawable floating = page.getWindowToken() != null ? floatingBaseFor(page) : null;
        return floating != null ? floating : WallpaperBlur.region(w, h, 0, 0, w, h);
    }

    /**
     *
     * <p><b>与 {@link #blurredBaseFor} 的区别就在「视口」</b>：模糊位图是按
     * <b>整屏</b> centerCrop 绘制的（{@link WallpaperBlur#region} 的头两个参数是视口尺寸）。
     * 整页的宽高恰好等于屏幕，所以那两个参数传页根宽高是对的；
     * 但浮层卡片只有屏宽的一部分，必须传<b>屏幕</b>尺寸 + 卡片<b>在屏幕上的矩形</b>。
     *
     * 被摆在<b>状态栏下方</b>（实测屏幕 y=25），于是 {@code getLocationInWindow} 比
     * {@code getLocationOnScreen} 整体少 25px——用它取块会把模糊底<b>上移 25px</b>，
     * 采到卡片上方那块壁纸。这里必须用 {@link View#getLocationOnScreen}。
     *
     * centerCrop 铺出来的，所以视口只能用<b>壁纸视图的尺寸</b>——即
     * {@link WallpaperBlur#viewportWidth()} / {@link WallpaperBlur#viewportHeight()}，
     * 由 {@code WallpaperBlur.prepare} 在铺图那一刻记下。
     *
     * <p><b>为什么不能用 {@code DisplayMetrics}</b>：内容区高不等于壁纸画布高。
     * 实测屏 1280×768、壁纸画布也是 1280×768，而**应用内容区只有 720 高**
     * （状态栏 25 + 导航栏 48 被占掉）。拿内容区高当视口去换算，浮层那块底会
     * 峰值位移都是 +24px，且 `(768−720)/2 = 24` 与实测逐位吻合。
     *
     * <p><b>也不能用卡片宽高</b>：卡片只有屏宽的一部分，拿它当视口会取到
     * 「缩放 1.61 倍、横向拉满」的另一块。
     *
     * @param card 浮层卡片
     * @return 模糊底；卡片还没布局或取不到位图时为 null
     */
    public static Drawable floatingBaseFor(View card) {
        if (card == null) {
            return null;
        }
        int w = card.getWidth();
        int h = card.getHeight();
        if (w <= 0 || h <= 0) {
            return null;
        }
        int[] origin = new int[2];
        card.getLocationOnScreen(origin);
        // 取块的几处（卡片 / Dock / 浮层 / 亮度采样）若各自判断「该用屏幕还是内容区」，
        int[] viewport = BackdropLuminance.viewportOf(card.getResources());
        return WallpaperBlur.region(viewport[0], viewport[1],
                origin[0], origin[1], origin[0] + w, origin[1] + h);
    }

    /**
     * 给<b>浮层卡片</b>铺玻璃底（视口按屏幕、区域按卡片自己的屏幕矩形）。
     *
     * <p>与 {@link #apply(View, View, boolean)} 同一套补刷：卡片在 {@code dialog.show()} 之前
     * 宽高为 0，模糊底取不到；布局回来补刷时这里走的仍是 {@link #floatingBaseFor}。
     *
     * @param card  浮层卡片
     * @param night true 表示夜间档
     * @return true 表示玻璃底真的铺上去了
     */
    public static boolean applyFloating(View card, boolean night) {
        if (card == null) {
            return false;
        }
        Drawable base = floatingBaseFor(card);
        Drawable glass = build(card, night, base);
        if (glass == null) {
            return false;
        }
        card.setBackground(glass);
        // 只有「卡片还没布局」才值得等下一次布局；若卡片已经有尺寸、只是壁纸位图
        // 还没解码好（或本就是视频壁纸），布局不会再来了——那时挂监听器等于挂一段
        // 永不触发、永不摘除的回调。与整页版 apply 同一口径（`!hasSize`）。
        if (base == null && !hasSize(card)) {
            awaitLayoutFloating(card);
        }
        return true;
    }

    /**
     * 等浮层卡片下一次布局，回来按<b>浮层的取块口径</b>再铺一遍（只铺这一次）。
     *
     * @param card 浮层卡片
     */
    private static void awaitLayoutFloating(final View card) {
        card.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View view, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                card.removeOnLayoutChangeListener(this);
                applyFloating(card, PageNightMode.isNight());
            }
        });
    }

    /**
     * 建一份页面级玻璃底（模糊底 + 底 + <b>液态玻璃三层</b> + 顶高光 + 发丝边）。
     *
     * 多插一层 {@link GlassSpecularDrawable}（边缘折射 + 高光 + 厚度），
     * 于是二级窗口与桌面卡片、与 Dock 是<b>同一块玻璃</b>，不是「一块半透明的板」。
     *
     * 层序是「模糊底 → 折射 → 底 → 高光厚度 → 顶高光」——<b>模糊底留在最下面</b>，
     * 折射层叠在它上面。保留模糊底的理由是降级：折射不可用时（视频壁纸 / 内存不够 /
     * 运行时降级）折射层会改画「未弯折的壁纸」，底下必须有东西接着，
     * 否则那一帧就是白块。实测降级后边缘带与渐变版逐位相同（0.00），观感无缝落回。
     *
     * @param page        页根（只为取资源表）；为 null 时返回 null
     * @param night       true 表示夜间档
     * @param blurredBase 这一页压着的那块模糊壁纸；null 时没有模糊底
     * @return 可直接 {@code setBackground} 的 drawable；取不到资源时返回 null
     */
    public static Drawable build(View page, boolean night, Drawable blurredBase) {
        if (page == null) {
            return null;
        }
        Resources res = page.getResources();
        int glass = CardGlassBackdrop.withAlpha(
                GlassArea.fillOf(res, GlassArea.MAIN, night ? 1 : 0), ALPHA);
        int edge = CardGlassBackdrop.adaptiveEdgeColor(
                res, night, GlassArea.MAIN, blurredBase);
        int sheen = GlassArea.sheenColor(res, night ? 1 : 0);
        float radius = res.getDimension(R.dimen.card_radius);
        int edgeWidth = Math.max(1, Math.round(res.getDimension(R.dimen.glass_edge_width)));
        Drawable edgeD = CardGlassBackdrop.directionalEdge(
                edge, radius, edgeWidth, GlassArea.MAIN);
        Drawable specular = CardGlassBackdrop.specular(radius, edge, sheen, edgeWidth);
        Drawable refraction = CardGlassBackdrop.refraction(radius, blurredBase);
        if (blurredBase == null) {
            return new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{
                    solid(glass, radius, edgeWidth, android.graphics.Color.TRANSPARENT),
                    edgeD, specular, sheen(sheen, radius)});
        }
        if (refraction == null) {
            return new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{
                    blurredBase,
                    solid(glass, radius, edgeWidth, android.graphics.Color.TRANSPARENT),
                    edgeD, specular, sheen(sheen, radius)});
        }
        return new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{
                blurredBase,
                refraction,
                solid(glass, radius, edgeWidth, android.graphics.Color.TRANSPARENT),
                edgeD,
                specular,
                sheen(sheen, radius)});
    }

    /** 一层纯色圆角矩形（描边宽为 0 时不描边）。 */
    private static Drawable solid(int color, float radius, int strokeWidth, int strokeColor) {
        android.graphics.drawable.GradientDrawable shape =
                new android.graphics.drawable.GradientDrawable();
        shape.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        shape.setColor(color);
        shape.setCornerRadius(radius);
        if (strokeWidth > 0) {
            shape.setStroke(strokeWidth, strokeColor);
        }
        return shape;
    }

    /** 顶高光：顶部一条极弱渐变（与卡片同一支 sheen 色）。 */
    private static Drawable sheen(int sheenColor, float radius) {
        android.graphics.drawable.GradientDrawable shape =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[]{sheenColor, 0x00000000, 0x00000000});
        shape.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        shape.setCornerRadius(radius);
        return shape;
    }
}
