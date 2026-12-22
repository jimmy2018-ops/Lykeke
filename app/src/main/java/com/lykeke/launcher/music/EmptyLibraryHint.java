package com.lykeke.launcher.music;

import android.view.View;
import android.widget.Button;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.cloud.CloudPlaySource;

/**
 *
 * <p><b>为什么它是一个独立的类而不是页面里两行</b>：{@link MusicPageView} 已贴着行数上限，
 * 而这一块要同时回答两个问题——「空状态该说什么」与「说了那句『重新扫描曲库』之后，
 * 按哪个按钮才真的会重扫」。把这两句与那个按钮放在一起，页面里只剩一句
 * {@code emptyHint.sync(controller.source(), controller.songCount())}。
 *
 * 「如果文案里提到了操作路径，那个入口必须真的一按就能到」。空状态写着
 * 「按下面的『重新扫描曲库』」，那这枚按钮就必须存在、可聚焦、按下去真扫盘——
 * 不能只把字写漂亮。因此提示文字与按钮在布局里是<b>同一个容器</b>：
 * 只要提示在屏上，按钮就在屏上（见 {@code page_music_full.xml} 的
 * {@code ll_music_page_empty}）。
 *
 * <p><b>什么时候显示</b>：只有「当前来源是本地」且「曲库里一首都没有」时显示。
 * 云盘态 / 收音机态有自己的空状态，本块一律 {@code GONE}——在云盘态弹一句
 * 「插 U 盘放歌」是答非所问。
 *
 * <p><b>尺寸与配色全在 XML</b>：本类不写死任何 dp / sp / 色值，只做显隐与转发。
 */
final class EmptyLibraryHint {

    /** 重扫出口：由页面注入控制器的那一句（本类不认识控制器）。 */
    interface Rescan {
        /** 用户按了「重新扫描曲库」。 */
        void onRescanRequested();
    }

    private final View container;
    /**
     *
     * <p><b>为什么这两块的显隐必须由同一处判</b>：派单 §1.2 第 5 条明写
     * 「没有歌时整个左栏显示空态，不是只剩一行字」。
     * 于是左栏是「要么整块空态、要么整块在放」——半空半满最难看。
     * 两块各判一次就会出现「空提示与封面同时在屏上」，
     * 所以显隐只在本类这一处决定（{@link SourceLayout} 不再碰左栏）。
     */
    private final View nowPlayingBlock;
    /**
     * 按界面规范 §8.9「空态（没有歌）……右栏收起」整块收起。
     */
    private final View rightColumn;

    /**
     *
     * <p><b>为什么需要它</b>：空曲库这一态在真机上极难复现（要真的把 U 盘拔了），
     * 于是「空态长什么样」只能靠猜。取证页需要一张**真的**空态实拍图，
     * 而那张图不能靠手工改控件状态伪造——必须是页面自己那套判据跑出来的结果。
     *
     * <p><b>口径</b>：注入口只替换「曲库为空」这一条<b>输入</b>
     * （等价于「这台机器真的没歌」），其余全走生产路径：
     * 显隐仍由本类的唯一判定处决定、按钮仍是真的「重新扫描曲库」、
     * 配色仍走 {@link #setDayNightMode(int)}。
     *
     * <p><b>生产路径永远不受影响</b>：只有 debug 取证页会调它，
     * 正式包里没有任何调用点（见 {@code MusicPageView#forceEmptyLibrary(boolean)}）。
     */
    private boolean forcedEmpty;

    /**
     *
     * <p>块里的三处字色（标题 / 说明 / 按钮）原来在 XML 里写死深色档，
     * 日间档整页变白之后它们会是「深字压深字」——这一步把它们按档换成
     * {@code sg_text_primary} / {@code sg_text_secondary} / {@code sg_text_muted}。
     *
     * 「按档定色」等于假设「日间档的底一定是浅的」——
     * 而这一块坐的是<b>整页玻璃</b>（10% 不透明度），
     * 字真正压着的是<b>用户自选的壁纸</b>。
     * 于是日档那一行就是「深灰压深底」：
     * 实测日档「曲库是空的」只有 <b>2.72:1</b>、说明行只有 <b>1.42:1</b>
     * （判据 ≥4.5）。现在与曲库页空态卡、分类片<b>同一条链</b>
     * （{@code ui/GlassTextInk}）：按实测面亮度在纯黑 / 纯白里挑，
     * 本色够不着 4.5:1 就升级到主文字那一档。
     *
     * 改前那张卡走 {@code ui/PagePanelStyle#applyOpaqueGlassPanel}——
     * <b>不透明规范底</b>（日档 {@code sg_page_bg_day} 是纯白）——
     * 而墨色仍按「壁纸 + 两层玻璃」去采，采到的是<b>夜景壁纸</b>那张暗面，
     * 于是挑出<b>白字</b>。底与字各说各话：<b>纯白底 + 白字</b>——
     * 屏上读作「一块大白带」，主文字几乎看不见
     * 标题那一行 25024 个像素里<b>一个深色像素都没有</b>）。
     *
     * <p><b>修法</b>：底与字一起交给<b>同一条链</b>——
     * 底走 {@code ui/EmptyStateInk#applyGlassSurface}（玻璃面 + 模糊壁纸底 +
     * 1dp 发丝边 + 顶高光，<b>与曲库页空态卡同一套</b>；界面规范 §8.9 写的就是这一支），
     * 字走 {@code ui/EmptyStateInk#applyInk}（按<b>合成后的那张面</b>挑）。
     * 一句话记法（§12B.3.0）：<b>底是玻璃 → 按实测亮度挑字</b>——
     * 这一支的底是玻璃，不是规范底，于是「白字压白底」不可能再出现。
     *
     * @param mode 日夜档（0 日 / 1 夜）
     */
    void setDayNightMode(int mode) {
        if (container == null) {
            return;
        }
        boolean night = mode == 1;
        android.content.res.Resources res = container.getResources();
        //
        // 改前那三行直接摊在栏里、**自己<b>没有底</b>**（XML 里没有 background），
        // 底下只有整页那层 MAIN 玻璃（10% 不透明度）——于是那两行说明字
        // 取样均值 rgb (57,78,100)）。曲库页那一处空态是**有底有边**的描边大卡
        // （§8.11.4），同一套空态两套做法——本轮按曲库页那一档补齐：
        // 底 = `ui/EmptyStateInk.applyGlassSurface`（同一块玻璃面 + 模糊壁纸底 +
        // 1dp 发丝边 + 顶高光），字色按**合成后的面**重挑（多了一层玻璃，
        // 面比原来亮/暗一点，采样必须跟着改，否则挑反）。
        //
        // **带底的是「卡」那一层**（ll_music_page_empty_card），不是外层容器：
        // 外层占满整条左栏，玻璃挂在它身上读作「一整块玻璃板」，
        // 挂在卡上才读作「一个居中的提示块」。
        //
        //
        // （**不透明规范底** + 玻璃），而墨色仍旧按「壁纸 + 两层玻璃」去采——
        // 两笔各说各话：底是**纯白规范底**（日档 `sg_page_bg_day` = #FFFFFFFF），
        // 字却是照着**夜景壁纸**那张暗面挑出来的**白字**。
        // 于是日档屏上是一块**纯白带**，主文字几乎看不见
        //
        // **为什么不能「底保持规范底、字改按档取」**：那要判据落在「这一屏是不是
        // 设置页」而不是「底是什么」，且与 §8.9 写明的落点
        // （`ui/EmptyStateInk.applyGlassSurface`，与曲库页空态卡同一套）不一致。
        // 界面规范 §12B.3.0 那一句记法就是判据：
        // **底是玻璃 → 按实测亮度挑字；底是规范底 → 按档取字。**
        // 这一支既然按 §8.9 走玻璃面，字就必须**跟着那张合成后的面**重挑。
        //
        // **所以底与字交给同一条链**：底走 `applyGlassSurface`，字走 `applyInk`
        // （与 `music/MusicLibraryStatePanel` 曲库页空态卡**完全同一套**）。
        // 一次调用里两件事一起落定，中间不存在「底换了字还没换」的那一帧。
        applyCardSurface(night);
        // 重扫按钮<b>自己带一层底</b>：布局走 Button.Small 的 {@code @drawable/input}，
        // 那是实心 {@code @color/muted}——不透明，壁纸穿不过来。
        // 它**不跟卡片那两行一起判**：两个面上的实测亮度不同，混在一个判定里会挑错一边
        // （与 `music/MusicLibraryStatePanel#applyRescanInk` 同一口径）。
        apply(container, R.id.btn_music_page_rescan, true, night, solidLayer(res));
    }

    /**
     *
     * <p><b>为什么必须等布局</b>：采样（{@code ui/BackdropLuminance}）要两样东西——
     * 视图<b>有宽高</b>（取自己压着的那块壁纸的矩形）、<b>在窗口上</b>（有 window token）。
     * 空态块在构造期是 {@code GONE}（{@code container.setVisibility(GONE)}），
     * <b>GONE 的视图不参与测量</b>——宽高恒为 0 → 采不到底 → 墨色只能按档兜底，
     * 「修复前后两帧逐字节相同」的原因：不是没改，是改了但没采到。
     *
     * <p><b>为什么这一支还要再等一次「壁纸位图就绪」</b>：那是页面那一层管的
     * （{@code music/MusicAdaptiveInkRefresher} 把「视图有尺寸 + 壁纸模糊位图已就绪」
     * 一起等齐后重刷整页）。两件事的先后<b>不保证</b>：
     * 空态块亮起来在壁纸解码之前、或者壁纸先解码而空态块还没亮，
     * 两种顺序都真实存在——所以两处各管一半，谁最后到谁把底与字一起落定。
     *
     * <p><b>为什么补刷时底与字仍然一起刷</b>：补刷不是「只补字」——
     * 玻璃面里那层模糊壁纸底也要重铺，否则字挑对了、底下却是一块没有模糊底的板。
     *
     * <p><b>只等一次</b>：布局回来后再刷一次，此时卡已有尺寸。
     * 若那时仍采不到（视频 / 动态壁纸、位图还没解码完），说明这台机器本来就没有模糊底，
     * 就此停手——不在每次布局变化时反复重刷。
     */
    void ensureGlassSurface() {
        applyCardSurface(com.lykeke.launcher.ui.PageNightMode.mode() == 1);
    }

    /**
     *
     * <p><b>为什么监听挂在卡自己身上</b>：空态块在构造期是 {@code GONE}，
     * 而 <b>GONE 的视图不参与测量</b>——宽高恒为 0，采样链取不到底、
     * 玻璃面也取不到那块模糊壁纸底。它什么时候亮起来（{@link #sync} 判本地曲库为空）
     * 由本类自己知道，所以这一道监听挂在<b>本类自己的卡</b>上，不必去动页面。
     *
     * <p><b>为什么只挂一次</b>：挂上之后监听器自己摘掉（{@code removeOnLayoutChangeListener}），
     * 不在每次布局变化时反复重刷——那会把整页刷成一件体力活。
     *
     * <p><b>为什么「亮了」要重新挂</b>：卡被收起来（{@code GONE}）又亮起来时，
     * 它可能被重新测量过——此时**再挂一次**才接得住那一次新的布局。
     * 于是这里挂一次、{@link #sync} 里在「从 GONE 变可见」那一刻再挂一次。
     */
    private void watchCardAfterLayout() {
        View card = cardView();
        if (card == null) {
            return;
        }
        card.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View view, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                view.removeOnLayoutChangeListener(this);
                ensureGlassSurface();
            }
        });
    }

    /**
     *
     * @param night true 表示夜间档
     */
    private void applyCardSurface(boolean night) {
        View card = cardView();
        if (card == null) {
            return;
        }
        com.lykeke.launcher.ui.EmptyStateInk.applyGlassSurface(card, night);
        com.lykeke.launcher.ui.EmptyStateInk.applyInk(card, night,
                textOf(R.id.tv_music_empty_title), textOf(R.id.tv_music_empty_desc),
                underAreas());
    }

    /**
     * 卡里那两行字<b>底下更下头</b>已经压着的玻璃区（<b>自下而上</b>）。
     *
     * <p><b>为什么是 MAIN 一层</b>：这张卡压在<b>音乐页整页那层玻璃</b>上
     * （{@code sg_main_glass_*}，由 {@code ui/PageGlassBinder} 铺）。
     * <b>日间档每加一层白玻璃，合成面就抬亮一点</b>——
     * 只算卡自己那一层等于把这张面算暗，挑出来的墨色于是<b>偏亮</b>
     *
     * <p><b>为什么只有一层</b>：整页那层就是页根底，再往下就是壁纸——
     * 壁纸本身不进合成（它是「底」而不是「一层玻璃」）。
     *
     * @return 自下而上的玻璃区列表
     */
    private static int[] underAreas() {
        return new int[]{com.lykeke.launcher.ui.GlassArea.MAIN};
    }

    /**
     * 按 id 取一个 TextView；取不到或类型不对时返回 null（不崩）。
     *
     * @param id 控件 id
     * @return 那一行字；null 表示布局里没有这一件
     */
    private TextView textOf(int id) {
        View view = container == null ? null : container.findViewById(id);
        return view instanceof TextView ? (TextView) view : null;
    }

    /**
     * 空态卡那一层视图（带底的那一块）。
     *
     * @return 卡；布局缺件时返回 null（老布局没有这一层时退化成「无底」那一档）
     */
    private View cardView() {
        return container == null ? null : container.findViewById(R.id.ll_music_page_empty_card);
    }

    /**
     * 重扫按钮自己那一层底（{@code @drawable/input} 的实心 {@code @color/muted}）。
     *
     * {@code style="@style/Button.Small"} → {@code android:background="@drawable/input"}，
     * 那是一块<b>实心</b>表单底；它在屏幕上就是那个颜色，与壁纸无关。
     * 按玻璃建模会把「壁纸亮度」混进来——API 28 的亮橙壁纸让面算成亮面，
     * 于是挑了黑字，压在实心底上只有 2.99:1。
     *
     * @param res 资源表
     * @return 该层底色的 ARGB（不透明）
     */
    private static int solidLayer(android.content.res.Resources res) {
        return res.getColor(R.color.muted);
    }

    /**
     * 给一个 TextView 上色：<b>按实测面亮度自适应</b>。
     *
     * 卡片里的标题与说明行改走 {@code ui/EmptyStateInk#applyInk}
     * （底与字同一笔刷，见 {@link #applyCardSurface}）。
     *
     * {@code style="@style/Button.Small"} → {@code android:background="@drawable/input"}，
     * 那是一块<b>实心</b>表单底；它<b>不透明</b>，壁纸不参与合成。
     * 按玻璃建模会把「壁纸亮度」混进来——API 28 的亮橙壁纸让面算成亮面，
     * 于是挑了黑字，压在实心底上只有 2.99:1。
     *
     * <p><b>为什么主文字档那条也走同一条链</b>：主文字档是「纯黑 / 纯白里挑对比度高的那个」，
     * 次文字档是「本色够不着 4.5:1 就升级到主文字那一档」——
     * 两条挑出来的都是既有令牌里的那一支，不新增任何色值。
     *
     * @param root  查找的根
     * @param id    控件 id
     * @param primary true 取主文字档；false 取次文字档（不够就升级）
     * @param night 当前是否夜间档
     * @param ownLayer 这一段文字<b>自己</b>那一层底（ARGB，自带 alpha）；0 表示没有
     */
    private static void apply(View root, int id, boolean primary, boolean night, int ownLayer) {
        View v = root.findViewById(id);
        if (!(v instanceof TextView)) {
            return;
        }
        TextView text = (TextView) v;
        android.content.res.Resources res = text.getResources();
        int[] primaryInk = com.lykeke.launcher.ui.GlassTextInk.primaryCandidates(res);
        int[] secondaryInk = com.lykeke.launcher.ui.GlassTextInk.secondaryCandidates(res);
        // 层序（自下而上）：整页那层 MAIN 玻璃在最底，上面是这一段自己那一层。
        int[] layers = ownLayer == 0
                ? new int[]{com.lykeke.launcher.ui.GlassArea.fillOf(res,
                        com.lykeke.launcher.ui.GlassArea.MAIN, night ? 1 : 0)}
                : new int[]{
                        com.lykeke.launcher.ui.GlassArea.fillOf(res,
                                com.lykeke.launcher.ui.GlassArea.MAIN, night ? 1 : 0),
                        ownLayer};
        int color;
        if (primary) {
            color = com.lykeke.launcher.ui.GlassTextInk.primaryOnGlass(
                    text, night, primaryInk[0], primaryInk[1], layers, text);
        } else {
            color = com.lykeke.launcher.ui.GlassTextInk.mutedInkOnGlass(
                    text, night, secondaryInk[0], secondaryInk[1],
                    primaryInk[0], primaryInk[1], layers, text);
        }
        text.setTextColor(color);
    }

    /**
     * @param pageRoot 页面根视图（用来找那块容器）
     * @param rescan   重扫出口，可为 null（按钮仍显示，按下去不做事）
     */
    EmptyLibraryHint(View pageRoot, final Rescan rescan) {
        container = pageRoot == null ? null : pageRoot.findViewById(R.id.ll_music_page_empty);
        nowPlayingBlock = pageRoot == null ? null
                : pageRoot.findViewById(R.id.ll_music_page_now_playing);
        rightColumn = pageRoot == null ? null : pageRoot.findViewById(R.id.ll_music_page_right);
        if (container == null) {
            return;
        }
        container.setVisibility(View.GONE);
        watchCardAfterLayout();
        Button button = (Button) container.findViewById(R.id.btn_music_page_rescan);
        if (button != null) {
            button.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (rescan != null) {
                        rescan.onRescanRequested();
                    }
                }
            });
        }
    }

    /**
     * 按来源与曲目数决定显隐。
     *
     * 本地来源且曲库空 → 空态块亮、「正在播放」块收；
     * 其余情况 → 「正在播放」块亮、空态块收。
     *
     * <p><b>为什么云盘 / 收音机态也亮「正在播放」块</b>：那一档的
     * 「正在播放」内容由 {@link SourceLayout} 收起来（云盘是目录列表、收音机是读数面板），
     * 但左栏那一块的容器本身不该由本类管——本类只管「本地曲库空不空」这一件事。
     * 所以云盘 / 收音机态本类一律把「正在播放」块收掉，空态块也收掉：
     * 那一档的左栏内容由各自的块接管。
     *
     * @param source    当前来源
     * @param songCount 本地曲库里的曲目数
     */
    void sync(CloudPlaySource source, int songCount) {
        boolean local = source == CloudPlaySource.LOCAL;
        boolean show = local && (forcedEmpty || songCount <= 0);
        if (container != null) {
            boolean wasHidden = container.getVisibility() != View.VISIBLE;
            container.setVisibility(show ? View.VISIBLE : View.GONE);
            // GONE 的视图不参与测量，宽高恒为 0；它亮起来之后量出尺寸，
            // 那一次布局才接得住「按合成面重挑字」这一笔。
            if (show && wasHidden) {
                watchCardAfterLayout();
            }
        }
        if (nowPlayingBlock != null) {
            // 本地且有歌 → 左栏摆「正在播放」；其余（空曲库 / 云盘 / 收音机）→ 左栏不摆这一块
            nowPlayingBlock.setVisibility(local && !show ? View.VISIBLE : View.GONE);
        }
        // 没有这一首，右栏那五行歌词全是空的，屏上只剩一块白板。
        if (rightColumn != null) {
            rightColumn.setVisibility(show ? View.GONE : View.VISIBLE);
        }
    }

    /**
     *
     * <p><b>不是伪造渲染</b>：显隐的判定仍在 {@link #sync} 这唯一一处，
     * 空态块的文案与那枚「重新扫描曲库」按钮都是真的、都能按。
     *
     * @param empty true 表示强制空态；false 表示回到内容驱动
     */
    void forceEmpty(boolean empty) {
        this.forcedEmpty = empty;
    }
}
