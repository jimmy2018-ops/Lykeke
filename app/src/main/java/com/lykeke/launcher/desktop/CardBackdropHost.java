package com.lykeke.launcher.desktop;

import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.TextView;

import com.lykeke.launcher.daynight.InkOnBackdrop;
import com.lykeke.launcher.ui.AdaptiveGlassCard;
import com.lykeke.launcher.ui.CardBackdropOpacity;
import com.lykeke.launcher.ui.CardChrome;
import com.lykeke.launcher.ui.CardGlassSpecular;
import com.lykeke.launcher.ui.DayNightSurface;
import com.lykeke.launcher.ui.SoftGlassScheme;
import com.lykeke.launcher.ui.GlassArea;
import com.lykeke.launcher.ui.WallpaperBlur;

import java.util.ArrayList;
import java.util.List;

/**
 *
 * （用户原话：「为什么组件跟壁纸之间还要加一层蒙版？导致了壁纸看不清。」），
 * 壁纸于是原样透出——用户要的正是这个。但卡片底（{@code sg_main_glass_*}，
 * 白 10% / 黑 10%）<b>压不住照片 / 花壁纸</b>：实拍量到卡片内亮度 67、卡片外 75，
 * 几乎没差，文字直接压在花壁纸上读不清。
 *
 * <p><b>正确做法</b>：<b>谁需要可读性，谁自己带底</b>——
 * 卡片带卡片的底，文字带文字自己的底，壁纸原样透出。
 *
 * <p><b>本类管什么</b>：
 * <ul>
 *   <li>① 告诉壁纸底座「卡片压着哪一块」——只有本页知道卡片摆在哪儿；</li>
 *   <li>② 拿采样结果算不透明度（判定在纯函数 {@link CardBackdropOpacity} 里）；</li>
 *   <li>③ 把算好的 alpha 刷到本页所有 柔和玻璃 卡片上；</li>
 *   <li>④ 把「合成后的卡面亮度」交给卡片主文字，让 {@link InkOnBackdrop} 兜底挑黑字 / 白字。</li>
 * </ul>
 *
 * <p><b>采样时机</b>：只在「换壁纸 / 切档 / 布局完成」三个时机各算一次
 * （由 {@link WallpaperBackdropView} 那条既有链路驱动），<b>不许每帧算</b>——
 * 老车机（IMX6 / API 19）扛不住每帧读像素。
 *
 * <p><b>分层</b>：本类只读视图几何、只搬两个数字、只调 UI 层入口；
 * 不读存储、不落盘、不判系统版本、不 import {@code domain} / {@code data} / {@code net}。
 */
final class CardBackdropHost {

    /**
     * 所有要按壁纸自适应的卡片。
     *
     * <p><b>两类共用一张表</b>：走 {@link CardChrome} 的五张核心卡与
     * 自己持有底的小磁贴 / 组合卡，底的结构一样、alpha 一样，只是持有者不同。
     * 它们都实现 {@link AdaptiveGlassCard}，于是这里只认这一个接口——
     * 不按类型分两路推，也不各写一遍重建逻辑。
     */
    private final List<AdaptiveGlassCard> cards = new ArrayList<AdaptiveGlassCard>();

    /**
     *
     * <p><b>为什么单开一张表</b>：快捷方式空态格（{@code desktop/DesktopShortcutRow}
     * 的「按这里添加」那一格）要拿到与卡片同一块模糊底、同一条面亮度判定；
     * 但它的位置<b>不在卡片那一带</b>（它落在小卡行末尾、屏幕左下角）。
     * 把它并进 {@link #cardRegion} 的并集，会让「卡片压着的那片壁纸」
     * 从「两张卡的矩形」变成「两张卡 + 屏幕下沿」，卡片自己的底厚跟着漂——
     * 那等于借一次修假玻璃去动卡片的取样口径。
     *
     * <p>所以：<b>采样区域只由 {@link #cards} 决定</b>（口径与改前逐字相同），
     * 本表只负责「把同一块玻璃材质推过去」。两块表各自只干一件事。
     */
    private final List<AdaptiveGlassCard> plates = new ArrayList<AdaptiveGlassCard>();

    /** 卡片主文字——兜底按卡面亮度挑黑字 / 白字用。 */
    private final List<TextView> primaryTexts = new ArrayList<TextView>();

    /**
     * 卡片次文字（弱文字档）与其角色——**带可读性底线**。
     *
     * <p><b>为什么要单开一张表</b>：次文字的令牌（弱文字档 {@code sg_text_muted_*} = #4A4A4A）
     * 是按<b>白底</b>调的。照片壁纸上卡片底是<b>中灰</b>（实测卡面相对亮度 0.25），
     * 那一档灰字压上去只剩 <b>2.61:1</b>——低于次文字的 3.0 门槛，
     * 读不清就等于没有。给它兜底不是改配色，是<b>兜底</b>：够不着就升级到主文字那一档。
     */
    private final List<TextView> secondaryTexts = new ArrayList<TextView>();

    /** 次文字各自的角色（{@code SoftGlassScheme.ROLE_*}）：算它那一档的本色要用。 */
    private final List<Integer> secondaryRoles = new ArrayList<Integer>();

    /**
     *
     * <p><b>为什么 Dock 也要跟卡片同一套判据</b>：Dock 是<b>整条屏宽</b>的一根，
     * 它压着壁纸的一整条。日间档下它若还是 10% 白，
     * 深色照片壁纸上整条 Dock 就是一道<b>深灰带</b>，
     * 里面的「未播放」实测只有 <b>1.37:1</b>（等于看不见）。
     * Dock 与卡片是同一套质感体系（界面规范.md §7），
     * 两处各算一套就会出现「卡片是浅的、Dock 是深的」。
     *
     * <p>为 null 表示本页没有 Dock（换算由宿主那边做）。
     */
    private DockBarView dock;

    private final View treeRoot;
    private final WallpaperBackdropView backdrop;

    /** 当前是否夜间档：卡片底那一支取白还是取黑。 */
    private boolean night;

    /** 最近一次采到的卡面亮度（合成后）：采不到时为 NaN。 */
    private double cardLuminance = Double.NaN;

    /** 最近一次采到的壁纸亮度（模糊图）：切档时按同一张壁纸重算用。 */
    private double wallpaperLuminance = Double.NaN;

    /**
     * 最近一次采到的<b>模糊图</b>灰度标准差：切档与兜底重算用。
     *
     * 「是不是花壁纸」按<b>原图</b>的方差与 σ 算（糊图会把照片判成纯色）。
     */
    private double lastBlurredGraySigma = Double.NaN;

    /** 最近一次采到的<b>原图</b>方差：切档时按同一张壁纸重算用。 */
    private double lastVariance = Double.NaN;

    /** 最近一次采到的<b>原图</b>灰度标准差：切档时按同一张壁纸重算用。 */
    private double lastGraySigma = Double.NaN;

    /** 上一次刷到卡片上的 alpha：值没变就不重刷（重建一次底要解 XML）。 */
    private int appliedAlpha = CardBackdropOpacity.ALPHA_PLAIN;

    /** 上一次刷卡片时的档：档变了必须重刷（白底与黑底是两支色）。 */
    private boolean appliedNight;

    /**
     * 次文字的可读性底线（WCAG 2.x AA 正文门槛）：4.5:1。
     *
     * <p><b>为什么不是 3.0</b>：3.0 是「大字 / UI 部件」的门槛。
     * 轮位名（「左前」「右前」）是 16sp 的正文尺寸，不是大字——按 3.0 放行等于
     * 把正文当大字算。实测照片壁纸日间档：弱文字档压在卡面上只有 <b>2.61:1</b>，
     * 连 3.0 都没有。
     */
    private static final double SECONDARY_MIN_RATIO = 4.5;

    CardBackdropHost(View treeRoot, WallpaperBackdropView backdrop) {
        this.treeRoot = treeRoot;
        this.backdrop = backdrop;
    }

    /**
     * 登记一张要按壁纸自适应的卡片。
     *
     * @param card 卡片（走 chrome 的核心卡，或自己持有底的小磁贴 / 组合卡）；null 时忽略
     */
    void registerCard(AdaptiveGlassCard card) {
        if (card != null && !cards.contains(card)) {
            cards.add(card);
        }
    }

    /**
     *
     * <p>见 {@link #plates} 的表头说明：为什么它必须与 {@link #registerCard}
     * 分开登记。两类共用同一个 {@link AdaptiveGlassCard} 接口与同一份材质，
     * 只是<b>采样区域</b>这一件事上各管各的。
     *
     * @param plate 表面（例如快捷方式空态格所在的 {@code DesktopShortcutRow}）；null 时忽略
     */
    void registerPlate(AdaptiveGlassCard plate) {
        if (plate != null && !plates.contains(plate)) {
            plates.add(plate);
        }
    }

    /**
     *
     * @param bar Dock；null 时忽略
     */
    void registerDock(DockBarView bar) {
        this.dock = bar;
    }

    /**
     * 登记一处主文字（标题 / 大数字）——它要按卡面亮度兜底挑黑字或白字。
     *
     * @param text 主文字视图；null 时忽略
     */
    void registerPrimaryText(TextView text) {
        if (text != null && !primaryTexts.contains(text)) {
            primaryTexts.add(text);
        }
    }

    /**
     * 登记一处次文字（弱文字档）——它的本色可能压在中灰卡面上读不清，
     * 由 {@link #applyInkFallback(double)} 按可读性底线兜底。
     *
     * @param text 次文字视图；null 时忽略
     * @param role 该字原本的角色（{@code SoftGlassScheme.ROLE_*}）：算它那一档的本色要用
     */
    void registerSecondaryText(TextView text, int role) {
        if (text == null || secondaryTexts.contains(text)) {
            return;
        }
        secondaryTexts.add(text);
        secondaryRoles.add(role);
    }

    /**
     * 接上采样：测「卡片压着的那一块」，把方差与亮度拿回来。
     *
     * <p><b>测哪一块</b>：本类把所有登记卡片的外框<b>并成一块</b>——
     * 卡片铺在哪一片壁纸上是页面自己定的，别的类不知道。
     */
    void bind() {
        if (backdrop == null) {
            return;
        }
        backdrop.bindBackdropStats(new WallpaperBackdropView.InkRegionProvider() {
            @Override
            public int[] inkRegion(int viewWidth, int viewHeight) {
                return cardRegion(viewWidth, viewHeight);
            }
        }, new WallpaperBackdropView.BackdropStatsSampler() {
            @Override
            public void onBackdropStats(double meanLuminance, double graySigma,
                                        double sourceVariance, double sourceGraySigma) {
                applySample(meanLuminance, graySigma, sourceVariance, sourceGraySigma);
            }
        });
    }

    /**
     * 请底座重算一次采样。
     *
     * <p><b>什么时候调</b>：布局跑完（卡片才知道自己摆在哪）与换壁纸、切档。
     * <b>不是每帧</b>——每帧读像素在 IMX6 上会直接拖垮首屏。
     */
    void resample() {
        if (backdrop != null) {
            backdrop.requestInkResample();
        }
    }

    /**
     * 卡片<b>刚被重新刷过一遍字色</b>：兜底要再走一次。
     *
     * <p><b>为什么需要这一条</b>：卡片的 柔和玻璃 三档字色是在
     * {@code WallpaperModeView#setSoftGlassLook} 里刷的，而那一手会把
     * 兜底挑出来的黑字 / 白字<b>覆盖回按档的那一支</b>。
     * 顺序错了，兜底就等于没做（实拍：纯色壁纸日间档，胎压卡的标题回到黑字，
     * 压在深色卡面上只有 2.05:1）。
     * <p>因此：<b>卡片刷完字色 → 兜底再走一次</b>，兜底永远是最后一道。
     */
    void reapplyInkFallback() {
        applyInkFallback(cardLuminance);
    }

    /**
     * 日夜档变了：卡片底那一支（白 / 黑）要跟着换，alpha 本身按同一张壁纸重算一次。
     *
     * @param mode 日夜档（未判定按日间）
     */
    void setDayNightMode(int mode) {
        this.night = SoftGlassScheme.night(mode);
        // 档变了 → 卡面亮度变了 → alpha 与文字色都要重算。
        // 壁纸没换，明暗分布也没换，因此沿用上一次的采样值。
        applySample(wallpaperLuminance, lastBlurredGraySigma, lastVariance, lastGraySigma);
    }

    /**
     * 采到结果：算 alpha → 刷所有卡片 → 刷主文字兜底色。
     *
     * 均值与灰度 σ 来自<b>模糊位图</b>（卡片实际压着的那块）；
     * 方差与原图灰度 σ 来自<b>原壁纸</b>（判「是不是花壁纸」不能看糊图，糊图会把照片判成纯色）。
     *
     * @param meanLuminance    卡片那块<b>模糊</b>壁纸的平均相对亮度；采不到时为 NaN
     * @param blurredGraySigma 卡片那块<b>模糊</b>壁纸的 sRGB 灰度标准差；采不到时为 NaN
     * @param sourceVariance   卡片那块<b>原</b>壁纸的相对亮度方差；采不到时为 NaN
     * @param sourceGraySigma  卡片那块<b>原</b>壁纸的 sRGB 灰度标准差；采不到时为 NaN
     */
    private void applySample(double meanLuminance, double blurredGraySigma,
                             double sourceVariance, double sourceGraySigma) {
        this.wallpaperLuminance = meanLuminance;
        this.lastVariance = sourceVariance;
        this.lastGraySigma = sourceGraySigma;
        int alpha = alphaFor(meanLuminance, blurredGraySigma, sourceVariance, sourceGraySigma);
        //
        // MAIN 区改后按实测面亮度取值（`ui/GlassFillBand`，区间 10.2%~25.1%），
        // 钳位必须跟着走**同一个区间**——
        // 否则「算字色用的那张面」与「真画出来的那张面」不是同一张，
        int drawn = CardGlassSpecular.clampFillForArea(alpha, GlassArea.MAIN);
        // 卡片压在花壁纸上时卡面逐块不同，按平均挑就等于在最暗那块挑错。
        double worst = worstCaseLuminance(meanLuminance, blurredGraySigma, drawn);
        this.cardLuminance = worst;
        if (alpha != appliedAlpha || night != appliedNight) {
            appliedAlpha = alpha;
            appliedNight = night;
        }
        // 壁纸换了、共享的那张模糊位图换了，哪怕 alpha 还停在同一档，
        // 每张卡压着的那块底也必须跟着换（否则新壁纸的模糊底贴不上）。
        applyBackdropToCards();
        applyAlphaToDock(appliedAlpha);
        applyInkFallback(worst);
    }

    /**
     *
     * Dock 上「未播放」等黑字的对比度只有 <b>4.41:1</b>，低于 4.5:1 的正文门槛
     * 原因是 Dock 与卡片压的是壁纸的<b>两处不同地方</b>：Dock 那条带压在偏暗的底部，
     * 同样的 alpha 在 Dock 上就不够亮。
     *
     * <p><b>所以改成「统一算法、各用各的采样」</b>（这才是派单 §12.3 的原意：
     * 「要统一的是算法不是数字」）：Dock 也走
     * {@link CardBackdropOpacity#adaptiveAlphaFor} 这一条曲线，
     * 但喂给它的是<b>Dock 自己那块区域</b>的采样，再与卡片值取大兜底，
     * 保证 Dock 永远不会比卡片更薄（视觉上仍是同一种玻璃），同时自己的可读性也守得住。
     *
     * @param alpha 已经算好的卡片底不透明度（0~255）
     */
    private void applyAlphaToDock(int alpha) {
        if (dock == null) {
            return;
        }
        dock.applySmartBarNight(night);
        dock.applySmartBarBackdrop(dockBackdrop());
        dock.applyBackdropAlpha(alpha);
    }

    /**
     *
     * <p><b>为什么按 Dock 自己的矩形取</b>：Dock 是整条屏宽的一根，
     * 它压着的壁纸与任何一张卡片都不是同一块——拿卡片那块去折射，
     *
     * 原来这里直接调 {@link #boundsInBackdrop(View)}——那一支是<b>沿 parent 累加到
     * {@code treeRoot}</b> 的：Dock 是 {@code fl_launcher_root} 的<b>兄弟</b>节点
     * （见 {@code layout/activity_launcher.xml}），<b>不在</b> {@code treeRoot} 的子树里，
     * 于是 {@link #locationInRoot(View)} 走不到根、返回 null，
     * {@code boundsInBackdrop} 于是**恒为 null**——
     * Dock <b>从来就没有拿到过模糊底</b>（探针实测：{@code dockBackdrop box=NULL}，
     * 布局完成后仍然是 NULL，见 {@code 内部实拍留档）。
     * 于是 Dock 一直走「没有采样源」那一支：既没有模糊底，也没有折射层，
     * 只剩填充 + 渐变模拟。
     *
     * <p><b>修法</b>：Dock 用<b>屏幕坐标</b>换算（{@link #boundsOnScreen(View)}），
     * 再按壁纸底座自己的屏幕位置换算成壁纸坐标。
     * 卡片那条链仍然用 {@link #boundsInBackdrop(View)}——卡片是 {@code treeRoot} 的后代，
     * 两者各走各的参照系，<b>不互相干扰</b>。
     *
     * @return 那块模糊底；没有 Dock、没布局完、或没有模糊位图时返回 null
     */
    private Drawable dockBackdrop() {
        if (backdrop == null || dock == null) {
            return null;
        }
        int[] box = boundsOnScreen(dock);
        if (box == null) {
            return null;
        }
        return WallpaperBlur.region(backdrop.getWidth(), backdrop.getHeight(),
                box[0], box[1], box[2], box[3]);
    }

    /**
     * 某个视图在<b>壁纸底座坐标系</b>里的矩形（<b>按屏幕坐标</b>换算）。
     *
     * <p><b>与 {@link #boundsInBackdrop(View)} 的区别</b>：那一支沿 parent 累加，
     * 只对 {@code treeRoot} 的<b>后代</b>有效；本支用
     * {@link View#getLocationOnScreen(int[])}，对<b>任何</b>视图都成立
     * （前提是它已经挂到窗口上）。
     *
     * <p><b>为什么 Dock 要走这一支</b>：Dock 与壁纸底座是<b>兄弟</b>，
     * 不是父子——见 {@link #dockBackdrop()} 的说明。
     *
     * @param view 视图；未测量或不在窗口上时返回 null
     * @return {@code {left, top, right, bottom}}（壁纸底座坐标）；取不到时返回 null
     */
    private int[] boundsOnScreen(View view) {
        if (view == null || view.getWidth() <= 0 || view.getHeight() <= 0) {
            return null;
        }
        if (view.getWindowToken() == null || backdrop == null
                || backdrop.getWindowToken() == null) {
            return null;
        }
        int[] mine = new int[2];
        int[] base = new int[2];
        view.getLocationOnScreen(mine);
        backdrop.getLocationOnScreen(base);
        int left = mine[0] - base[0];
        int top = mine[1] - base[1];
        int width = backdrop.getWidth();
        int height = backdrop.getHeight();
        if (left < 0 || top < 0 || left + view.getWidth() > width
                || top + view.getHeight() > height) {
            // 整个块不在壁纸底座范围内：这一块本来就没有壁纸可糊
            return null;
        }
        return new int[]{left, top, left + view.getWidth(), top + view.getHeight()};
    }
    /**
     *
     * 可 51% 那一档是在<b>夜间观感</b>上调出来的——照片壁纸（夜景城市 + 橙色车）
     * 的卡片区实测相对亮度只有 <b>0.28</b>，整屏读作「深灰底白字」，
     * 与用户口径「白天模式就是白」直接冲突（派单 §1 P0-1）。
     *
     * <p><b>现在的口径</b>：<b>档先定方向，壁纸只定厚度</b>——
     * <ol>
     *   <li><b>日间档</b> → 卡面有效亮度必须 ≥ {@link DayNightSurface#DAY_MIN_SURFACE_LUMINANCE}（0.6）；
     *   <li><b>夜间档</b> → 卡面有效亮度必须 ≤ {@link DayNightSurface#NIGHT_MAX_SURFACE_LUMINANCE}（0.10）；
     *       壁纸本来就够暗时 10% 就够。</li>
     * </ol>
     *
     * 早先那版是「纯色壁纸一律 10%，花壁纸才按档算」。
     * 于是<b>浅色纯色壁纸 + 夜间档</b>整屏是<b>亮底</b>——
     * 实拍那张浅色壁纸夜间档的卡片区有效亮度是 <b>0.63</b>，
     * 而夜间档的门槛是 ≤ 0.10，差了一个数量级：
     * 那不是「夜间观感」，那是<b>日间观感</b>漏到了夜里。
     * <b>「是不是花壁纸」管的是「壁纸本身有没有明暗起伏」，
     * 「这一档要多亮多黑」管的是「界面长什么样」——两件事不能互相短路。</b>
     *
     * （用户原话：「为什么组件跟壁纸之间还要加一层蒙版？导致了壁纸看不清。」）。
     * 整屏蒙版把壁纸压掉三成；卡片自己带一块够亮的底只影响卡片覆盖的那一块，
     * <b>壁纸其余部分原样透出</b>。
     *
     * @param meanLuminance    卡片那块<b>模糊</b>壁纸的平均相对亮度；采不到时为 NaN
     * @param blurredGraySigma 卡片那块<b>模糊</b>壁纸的灰度标准差；采不到时为 NaN
     * @param sourceVariance   卡片那块<b>原</b>壁纸的相对亮度方差；采不到时为 NaN
     * @param sourceGraySigma  卡片那块<b>原</b>壁纸的灰度标准差；采不到时为 NaN
     * @return 卡片底不透明度（0~255）
     */
    private int alphaFor(double meanLuminance, double blurredGraySigma,
                         double sourceVariance, double sourceGraySigma) {
        // 两条判据各管一件事，判定与取值都在纯函数 {@link CardBackdropOpacity} 里。
        return CardBackdropOpacity.adaptiveAlphaFor(
                meanLuminance, blurredGraySigma, sourceVariance, sourceGraySigma,
                night, isUserPhoto());
    }

    /**
     * 当前是不是<b>用户自选</b>的图（{@code WallpaperKind.CUSTOM}）。
     *
     * <p><b>为什么卡片侧要知道这一句</b>：用户选的图默认就是照片。壁纸位图还没
     * 解码完时采样拿不到方差，此时若落回 10%，等位图到位前那几帧花纹已经透出来了；
     * 照片下限因此对「自选图 + 采不到」也按照片档兜底（见
     * {@link CardBackdropOpacity#photoFloor}）。
     */
    private boolean isUserPhoto() {
        return backdrop != null && backdrop.isUserPhoto();
    }

    /**
     *
     * <p><b>为什么与 {@link CardBackdropOpacity#worstCaseCardLuminance} 分开</b>：
     * 用来给文字兜底挑字色；本轮 alpha 是<b>按档算出来的</b>，
     * 同一支公式里的 {@code ALPHA_PHOTO} 常量已经不适用。
     * 因此这里按<b>当前实际 alpha</b> 重算一遍——两条链各算各的，
     * 不共用一个写死 51% 的常量。
     *
     * <p><b>口径与算 alpha 时同一套</b>（在灰度空间加减 2σ）：
     * 一处估「最不利那一块」，一处用同一个「最不利那一块」算底厚，
     * 两边若用不同口径，底厚算出来的那块就不是最不利那块。
     *
     * @param meanLuminance 卡片那块壁纸的平均相对亮度
     * @param graySigma      该区域的 sRGB 灰度标准差
     * @param alpha          当前卡片底的不透明度
     * @return 最坏那一块的卡面相对亮度（0~1）
     */
    private double worstCaseLuminance(double meanLuminance, double graySigma, int alpha) {
        double mean = DayNightSurface.surfaceLuminance(meanLuminance, alpha, night);
        if (Double.isNaN(mean) || Double.isNaN(graySigma) || Double.isInfinite(graySigma)) {
            return mean;
        }
        double worst = DayNightSurface.surfaceLuminance(
                CardBackdropOpacity.worstWallpaperLuminance(meanLuminance, graySigma, night),
                alpha, night);
        if (!night) {
            // 日间档压白底：最坏的是「最暗那块被压住」（压完仍不够亮）。
            return Math.min(mean, worst);
        }
        // 夜间档压黑底：最坏的是「最亮那块被压住」（压完仍不够黑）。
        return Math.max(mean, worst);
    }

    /**
     *
     * <p><b>为什么走 {@link AdaptiveGlassCard} 接口</b>：走 chrome 的卡片
     * （胎压 / 天气 / 音乐 / 车辆 / 导航）由 chrome 持有底、自己重建；
     * 自己持有底的小磁贴与组合卡直接换一份新底——两者结构一致，
     * 但持有者不同，各走各的那条路，<b>这里不写第二份重建逻辑</b>。
     *
     * <p><b>模糊底怎么来</b>：从全工程唯一的那张模糊位图
     * （{@link com.lykeke.launcher.ui.WallpaperBlur}）上，按每张卡
     * {@link AdaptiveGlassCard#glassSurface()} 在壁纸坐标系里的矩形取自己那块。
     * 没有模糊位图（视频 / 动态壁纸、还没解码完）时传 null，卡片保留不模糊的玻璃底。
     */
    private void applyBackdropToCards() {
        for (AdaptiveGlassCard card : cards) {
            if (card.isSoftGlassLook()) {
                pushBackdrop(card);
            }
        }
        // 它的 alpha 在实现方按规范上限再钳一次（见 DesktopShortcutRow#applyGlassPlate）。
        for (AdaptiveGlassCard plate : plates) {
            if (plate.isSoftGlassLook()) {
                pushBackdrop(plate);
            }
        }
    }

    /**
     * 把「这一块的模糊壁纸 + 底厚」推到一个表面上去。
     *
     * <p>取哪块模糊底按 <b>该表面自己的矩形</b>算——卡片取卡片那块，
     * 空态格取空态格那块，同一个算法、各用各的几何。
     *
     *
     * <p><b>实测到的事实</b>（探针日志 {@code 内部实拍留档）：
     * 冷启动那一段时间里，{@code pushBackdrop} 被调用了 <b>89 次</b>，
     * 其中 <b>63 次</b>是「{@code box=NULL} 或「{@code base=NULL}」——
     * 那些次推给卡片的是<b>没有模糊底</b>的玻璃。
     * 原因有两个，都在这一段代码里：
     * <ul>
     *   <li>{@code box == null}：卡片<b>还没量出尺寸</b>（{@code glassSurface()} 宽高为 0）
     *       或它还不在 {@code treeRoot} 的子树里；</li>
     *   <li>{@code base == null}：壁纸的<b>模糊位图还没 prepare 好</b>
     *       （{@code WallpaperBlur.current() == null}，日志里 {@code blur prepared}
     *       出现在这些 push 之后）。</li>
     * </ul>
     *
     * <p><b>为什么这在最后会被「自愈」、但中间那一段仍是错的</b>：
     * 位图就绪与布局完成都会再触发一次采样，于是卡片最终能拿到模糊底。
     * 但「等多久」取决于解码与布局的时机——实测有 <b>9 次</b> push 发生在
     * 模糊位图就绪（19:45:54.211）<b>之前</b>，
     * 那一段里卡片是「只有填充、没有模糊底」的一档。
     *
     * <p><b>修法</b>：取不到时<b>等一次布局回调</b>再推
     * 并且在<b>模糊位图还没准备好</b>时也等——
     * 位图到位由 {@code WallpaperBackdropView} 的
     * {@code onBackdropBitmapReady} 那条链驱动，那条链会再触发一次采样。
     *
     */
    private void pushBackdrop(AdaptiveGlassCard surface) {
        View view = surface.glassSurface();
        int[] box = boundsInBackdrop(view);
        Drawable base = (box == null || backdrop == null) ? null
                : WallpaperBlur.region(backdrop.getWidth(), backdrop.getHeight(),
                        box[0], box[1], box[2], box[3]);
        if (base == null) {
            // 取不到就<b>等一次</b>：等布局回来（卡片量出尺寸），
            // 也等模糊位图就绪（壁纸解码完成）。两条都会再触发一次采样，
            // 那时底就齐了。
            awaitBackdrop(view, surface);
            return;
        }
        surface.setBackdrop(appliedAlpha, base);
    }

    /**
     *
     * <p><b>为什么只等一次</b>：布局与模糊位图到位这两件事，
     * 各自都会把整条采样链重新触发一遍（{@code WallpaperModeView#onLayout} 与
     * {@code WallpaperBackdropView#onBackdropBitmapReady}），
     * 所以本方法只负责补上「那两次之间」的缺口——
     * 无限等下去就成了每帧重算，老车机扛不住。
     *
     * <p><b>为什么挂在 view 上</b>：视图没量出尺寸时，
     * 没有别的东西知道它什么时候会有尺寸。
     * 监听器挂上去、触发一次就摘掉，不留常驻回调。
     *
     * @param view    底所在的视图（等它布局）
     * @param surface 接收方
     */
    private void awaitBackdrop(final View view, final AdaptiveGlassCard surface) {
        if (view == null) {
            return;
        }
        view.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View changed, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                view.removeOnLayoutChangeListener(this);
                pushBackdrop(surface);
            }
        });
    }

    /**
     * 主文字兜底：按<b>卡面亮度</b>在黑字 / 白字里挑对比度高的那个。
     *
     * <p><b>为什么按卡面而不是按壁纸</b>：卡片底已经叠在壁纸上了，
     * 字真正压着的是「卡面」。用壁纸亮度去判，底提到 51% 之后就会判反。
     *
     * <p>改前那一支是 {@code if (Double.isNaN(composed)) return;}——
     * 采不到就<b>原样保留上一档刷的字色</b>，于是日间档 = 深字（纯黑），
     * 三张卡的卡面亮度中位只有 24~35，而字是深色）。
     * <p>根因与 {@code daynight/WallpaperInk} 那条链<b>同源</b>：
     * <b>采不到</b>的那一态恰恰是<b>视频壁纸</b>（没有静态位图），
     * 那一态的卡面要么是解出来的画面、要么是深色兜底，<b>两种都不是亮底</b>。
     * <p>改法：采不到时按<b>纯黑面</b>（相对亮度 0）算，无论哪一档都取<b>浅字</b>——
     * 白字压纯黑底是 <b>21:1</b>，黑字压纯黑底是 <b>1:1</b>，
     * 「两种错法里选错得少的那一种」。判据与壁纸那条链<b>同源</b>。
     */
    private void applyInkFallback(double composed) {
        Resources res = resourcesOf();
        if (res == null) {
            return;
        }
        int dark = SoftGlassScheme.color(res, SoftGlassScheme.ROLE_TEXT_PRIMARY, 0);
        int light = SoftGlassScheme.color(res, SoftGlassScheme.ROLE_TEXT_PRIMARY, 1);
        // 采不到卡面：按纯黑面（0.0）算——那一态的底不是亮底（见上面的说明）
        double surface = Double.isNaN(composed) ? 0.0 : composed;
        int ink = InkOnBackdrop.inkFor(surface, dark, light);
        int chosen = ink == InkOnBackdrop.DARK ? dark : light;
        for (TextView text : primaryTexts) {
            text.setTextColor(chosen);
        }
        applySecondaryFallback(res, surface, dark, light);
    }

    /**
     * 次文字兜底：它那一档的本色在卡面上够不着门槛时，<b>升级到主文字那一档</b>。
     *
     * <p><b>为什么是「升级」而不是「换色」</b>：次文字的弱文字档（#4A4A4A）是按白底调的；
     * 照片壁纸上卡片底是中灰，那一档压上去只有 2.61:1（实测），低于 3.0 门槛。
     * 换成「另一支灰」也救不回来——弱文字档本来就只有一支。
     * 能救的只有一条：<b>要么够黑、要么够白</b>（纯黑 / 纯白是 WCAG 里对比度最高的两支）。
     *
     * @param res   资源表
     * @param composed 卡面相对亮度
     * @param dark  主文字档的日间色（纯黑）
     * @param light 主文字档的夜间色（纯白）
     */
    private void applySecondaryFallback(Resources res, double composed, int dark, int light) {
        for (int i = 0; i < secondaryTexts.size(); i++) {
            TextView text = secondaryTexts.get(i);
            int role = secondaryRoles.get(i);
            int ownDark = SoftGlassScheme.color(res, role, 0);
            int ownLight = SoftGlassScheme.color(res, role, 1);
            double ownRatio = InkOnBackdrop.contrastRatio(
                    InkOnBackdrop.relativeLuminance(
                            InkOnBackdrop.inkFor(composed, ownDark, ownLight) == InkOnBackdrop.DARK
                                    ? ownDark : ownLight),
                    composed);
            if (ownRatio >= SECONDARY_MIN_RATIO) {
                text.setTextColor(
                        InkOnBackdrop.inkFor(composed, ownDark, ownLight) == InkOnBackdrop.DARK
                                ? ownDark : ownLight);
                continue;
            }
            // 本色够不着门槛：升级到主文字那一档（纯黑 / 纯白里更清楚的那个）
            text.setTextColor(InkOnBackdrop.inkFor(composed, dark, light) == InkOnBackdrop.DARK
                    ? dark : light);
        }
    }

    /** 取一份可用的资源表（登记的主文字为空时用壁纸底座的）。 */
    private Resources resourcesOf() {
        for (TextView text : primaryTexts) {
            if (text != null) {
                return text.getResources();
            }
        }
        return backdrop == null ? null : backdrop.getResources();
    }

    /**
     * 所有登记卡片的<b>并集</b>矩形（壁纸底座坐标系）。
     *
     * <p><b>为什么要并集而不是单张卡</b>：一张一张判，同一张壁纸在大卡区与小卡区
     * 可能得出两个结论（例：时钟区正好落在纯色天空上、下方卡片压在城市剪影上），
     * 卡片之间就会一个厚一个薄，看起来像两张卡不是一套。取并集就是
     * 「这一片壁纸整体花不花」。
     *
     * @return {@code {left, top, right, bottom}}；取不到有效区域时返回 null
     */
    private int[] cardRegion(int viewWidth, int viewHeight) {
        int left = Integer.MAX_VALUE;
        int top = Integer.MAX_VALUE;
        int right = Integer.MIN_VALUE;
        int bottom = Integer.MIN_VALUE;
        for (AdaptiveGlassCard card : cards) {
            int[] box = boundsInBackdrop(card.glassSurface());
            if (box == null) {
                continue;
            }
            left = Math.min(left, box[0]);
            top = Math.min(top, box[1]);
            right = Math.max(right, box[2]);
            bottom = Math.max(bottom, box[3]);
        }
        if (right <= left || bottom <= top) {
            return null;
        }
        return new int[]{
                Math.max(0, left), Math.max(0, top),
                Math.min(viewWidth, right), Math.min(viewHeight, bottom)};
    }

    /**
     * 某个子视图在壁纸底座坐标系里的左上 / 右下。
     *
     * <p>与 {@link BackdropInkHost} 同一口径——两者都是「沿 parent 累加到共同根」，
     * 不各写一份坐标换算。
     */
    private int[] boundsInBackdrop(View view) {
        if (view == null || view.getWidth() <= 0 || view.getHeight() <= 0) {
            return null;
        }
        int[] mine = locationInRoot(view);
        int[] base = locationInRoot(backdrop);
        if (mine == null || base == null) {
            return null;
        }
        int left = mine[0] - base[0];
        int top = mine[1] - base[1];
        return new int[]{left, top, left + view.getWidth(), top + view.getHeight()};
    }

    /** 视图左上角在共同根里的坐标：沿 parent 一路累加，到顶（或到根）为止。 */
    private int[] locationInRoot(View view) {
        int x = 0;
        int y = 0;
        View node = view;
        while (node != null && node != treeRoot) {
            x += node.getLeft();
            y += node.getTop();
            node = node.getParent() instanceof View ? (View) node.getParent() : null;
        }
        return node == treeRoot ? new int[]{x, y} : null;
    }

    /** 当前采到的卡面亮度（合成后）；采不到时为 NaN。供单测与调试取用。 */
    double cardLuminance() {
        return cardLuminance;
    }

    /** 最近一次刷到卡片上的 alpha。 */
    int appliedAlpha() {
        return appliedAlpha;
    }
}
