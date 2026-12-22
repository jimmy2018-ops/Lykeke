package com.lykeke.launcher.desktop;

/**
 * 桌面 BACK 策略（ui 层）：从内到外逐层收起，全部收起后<b>什么都不做</b>。
 *
 * <p>车机桌面必须吞掉返回键——按 BACK 就退回系统原始桌面，用户会以为应用崩了。
 * 正确行为是「从内到外逐层收起」：重排模式 → Dock 设计器 → 快捷菜单 → 应用抽屉 →
 * 全屏页 → 主机内嵌 → 全屏歌词舞台，绝不调 {@code super.onBackPressed()}。
 *
 * 按返回就该回到桌面。这一层是「嵌进去出不来」的唯一防线，
 * 与壳里那个「返回桌面」按钮、底栏「主页」、HOME 键落到的是同一份
 *
 * 底部手势区左滑、右上角悬浮返回钮、{@code INavBarController.goBack()} 全都经
 * {@link LauncherActivity#handleBack()} 落到本类。谁也没有自己的第二套顺序——
 * 否则用户会看到「按键退得出去、手势退不出去」这种只在一处复现的问题。
 *
 * <p><b>为什么两层函数而不是几个接口</b>：各层语义完全一样（「是否开着」+「关掉它」），
 * 各写一个单方法接口再加匿名类实现，会在宿主那边膨胀三十行。这里按顺序收「判定 + 关闭」两组即可，
 * 加一层只是加一对参数（{@link #Layer}）。
 *
 * <p><b>为什么层清单由本类自己组装</b>：宿主 {@link LauncherActivity} 已贴 500 行上限，
 * 而这段每加一个叠加层就要改一次，是明确的增长点。层清单搬进来之后，
 * 宿主只剩「把视图引用递进来」一行，新增一层不必再改 Activity 的行数预算。
 *
 * <p><b>职责边界</b>：只读各叠加层的显隐状态、只调它们的关闭方法；不落盘、
 * 不读配置、不判系统版本、不碰按键事件对象。
 */
final class LauncherBackRouter {

    /** 一层叠加层：问「开着吗」，要「关掉它」。 */
    static final class Layer {

        /** 是否正在显示。 */
        final Condition open;

        /** 收起动作。 */
        final Action close;

        Layer(Condition open, Action close) {
            this.open = open;
            this.close = close;
        }
    }

    /** 一个布尔判定。 */
    interface Condition {
        boolean test();
    }

    /** 一个无参动作。 */
    interface Action {
        void run();
    }

    /**
     * 宿主能提供的全部叠加层状态。
     *
     * <p>只收「怎么问 / 怎么关」，不收视图对象本身：本类因此不需要认识
     * {@code QuickMenuView} / {@code AppDrawerView} / {@code LauncherPages} 的类型，
     * 换实现（例如把抽屉换成 SideSheet）时本类一行都不用改。
     */
    static final class Layers {

        /**
         *
         * <p><b>为什么它排第一</b>：§4A.8.2 返回路径第 2 条写死——「焦点在『查看』→ 按 BACK
         * → <b>带先收起</b>（焦点回 Dock 最后一站，不掉到桌面）→ 再按 BACK 才走既有路由。
         * BACK 一次只做一件事：先收带，再退屏」。
         *
         * <p><b>为什么不会与其它层抢</b>：其余九层任意一层打开时，带都被抑制（§4A.6 六场景）
         * 而<b>不在屏上</b>。所以「它排在第一位」与「用户看到的层次」不矛盾——
         * 带在屏上时，它就是唯一开着的那一层。
         */
        final Condition alertBandOpen;
        final Action retractAlertBand;

        /** 重排模式：它自己吞方向键；取消成功才算收掉一层。 */
        final Condition reorderOpen;
        final Action cancelReorder;
        /**
         *
         * <p><b>为什么必须登记</b>：它盖满整块屏、自己持有焦点，而上一轮只有
         * Dock 设计器（{@link #dockDesignOpen}）在这张清单里——编辑布局开着时，
         * 悬浮返回钮读到「没有层开着」就不显示，用户实报「编辑布局页面没开无障碍
         * 就返回不了」。实体 BACK 能退只是因为它由覆盖层自己吞掉，返回钮与边缘滑动
         * 这两条路都断了。
         *
         * <p><b>为什么排在 Dock 设计器之前</b>：两者互斥（{@code DesignerHost} 里
         * {@code beginDockEdit} 见到磁贴编辑态就拒绝），顺序不影响行为；
         * 排前面只是让「同一张画布上先收磁贴层、再收 Dock 层」与它们在覆盖层里的
         * 绘制顺序一致。
         *
         * <p>关闭动作是 {@code cancelAndExit}（放弃并回滚），与覆盖层自己的返回键分支
         * {@code DesignerKeyRoute#handleAction} 完全同一个出口——按键路径与手势路径
         * 不能给出两种结果。
         */
        final Condition designerOpen;
        final Action cancelDesigner;
        final Condition dockDesignOpen;
        final Action cancelDockDesign;
        /** 全屏歌词舞台：在磁贴之上、快捷菜单之下，先收舞台。 */
        final Condition lyricStageOpen;
        final Action hideLyricStage;
        final Condition contextMenuOpen;
        final Action hideContextMenu;
        /** 桌面快捷菜单。 */
        final Condition quickMenuOpen;
        final Action hideQuickMenu;
        /**
         *
         * <p>排在快捷菜单<b>之后</b>：它是从菜单里点开的，菜单在它弹出时已经被收掉了；
         * 真同时开着（用户在弹窗还开着时又按 MENU）先收菜单，与用户看到的层次一致。
         */
        final Condition volumeOpen;
        final Action closeVolume;
        /**
         *
         * <p>为什么不在最前面：说明页是从快捷菜单点进去的，而点进去之前菜单已经被
         * {@code dismissThen} 收掉了；真同时开着时先收菜单、再收说明，与用户看到的层次一致。
         * 它比抽屉与全屏页更靠内——它是盖在桌面之上的说明层，不是页面。
         * 同一层里还含首启那条轻提示（不是默认桌面时才弹一次），BACK 同样先收它。
         */
        final Condition guideOpen;
        final Action closeGuide;
        /** 应用抽屉。 */
        final Condition drawerOpen;
        final Action closeDrawer;
        /** 全屏页（音乐 / 天气详情 / 最近任务）。 */
        final Condition pageOpen;
        final Action closeTopPage;
        /**
         *
         * <p>排在全屏页之后：内嵌态下那几个全屏页本来就不可能开着（它们是桌面内部的
         * 视图叠加，而内嵌壳盖在它们之上并且吞触摸）。排在最后也意味着
         * 「所有桌面内部的层都收干净了，才轮到退出内嵌」——与用户看到的层次一致。
         */
        Condition appContainerOpen;
        Action collapseAppContainer;

        final Condition hostEmbedded;
        final Action hideHostEmbed;

        Layers(Condition alertBandOpen, Action retractAlertBand,
               Condition reorderOpen, Action cancelReorder,
               Condition designerOpen, Action cancelDesigner,
               Condition dockDesignOpen, Action cancelDockDesign,
               Condition lyricStageOpen, Action hideLyricStage,
               Condition contextMenuOpen, Action hideContextMenu,
               Condition quickMenuOpen, Action hideQuickMenu,
               Condition volumeOpen, Action closeVolume,
               Condition guideOpen, Action closeGuide,
               Condition drawerOpen, Action closeDrawer,
               Condition pageOpen, Action closeTopPage,
               Condition hostEmbedded, Action hideHostEmbed) {
            this.alertBandOpen = alertBandOpen;
            this.retractAlertBand = retractAlertBand;
            this.reorderOpen = reorderOpen;
            this.cancelReorder = cancelReorder;
            this.designerOpen = designerOpen;
            this.cancelDesigner = cancelDesigner;
            this.dockDesignOpen = dockDesignOpen;
            this.cancelDockDesign = cancelDockDesign;
            this.lyricStageOpen = lyricStageOpen;
            this.hideLyricStage = hideLyricStage;
            this.contextMenuOpen = contextMenuOpen;
            this.hideContextMenu = hideContextMenu;
            this.quickMenuOpen = quickMenuOpen;
            this.hideQuickMenu = hideQuickMenu;
            this.volumeOpen = volumeOpen;
            this.closeVolume = closeVolume;
            this.guideOpen = guideOpen;
            this.closeGuide = closeGuide;
            this.drawerOpen = drawerOpen;
            this.closeDrawer = closeDrawer;
            this.pageOpen = pageOpen;
            this.closeTopPage = closeTopPage;
            this.hostEmbedded = hostEmbedded;
            this.hideHostEmbed = hideHostEmbed;
        }

        Layers withAppContainer(Condition open, Action close) {
            this.appContainerOpen = open;
            this.collapseAppContainer = close;
            return this;
        }
    }

    /**
     * 从内到外的层，顺序即优先级。
     *
     * <p>顺序不能改：重排模式最内层（它自己吞键），全屏页最外层。
     */
    private final Layer[] layers;

    /**
     * 按固定优先级把各层接起来；{@code source} 里为 null 的项自动跳过。
     *
     * @param source 各层的判定与关闭动作；为 null 时本路由什么都不做
     */
    LauncherBackRouter(Layers source) {
        this.layers = layersOf(source);
    }

    /**
     * 直接按序给层（单测与将来自定义顺序用）。
     *
     * <p>与 {@link #LauncherBackRouter(Layers)} 并存：后者是生产路径（顺序由本类定，
     * 宿主不需要知道哪一层先收），前者让「顺序」这件事本身可以被验算。
     *
     * @param layers 从内到外；数组本身与其中的 null 元素都会被跳过
     */
    LauncherBackRouter(Layer... layers) {
        this.layers = layers == null ? new Layer[0] : layers;
    }

    /** 把 {@link Layers} 的入口按固定顺序摊成层数组。 */
    private static Layer[] layersOf(Layers source) {
        if (source == null) {
            return new Layer[0];
        }
        return new Layer[]{
                // 先收带（焦点回 Dock 最后一站），再按第二下才轮到下面这些层。
                new Layer(source.alertBandOpen, source.retractAlertBand),
                new Layer(source.reorderOpen, source.cancelReorder),
                // 否则悬浮返回钮读不到「有层开着」而不显示，无障碍没开时用户就出不来。
                new Layer(source.designerOpen, source.cancelDesigner),
                new Layer(source.dockDesignOpen, source.cancelDockDesign),
                new Layer(source.lyricStageOpen, source.hideLyricStage),
                // 它开着时 BACK 先收浮卡，不把焦点漏给被浮卡遮住的底层。
                new Layer(source.appContainerOpen, source.collapseAppContainer),
                new Layer(source.contextMenuOpen, source.hideContextMenu),
                new Layer(source.quickMenuOpen, source.hideQuickMenu),
                new Layer(source.volumeOpen, source.closeVolume),
                new Layer(source.guideOpen, source.closeGuide),
                new Layer(source.drawerOpen, source.closeDrawer),
                new Layer(source.pageOpen, source.closeTopPage),
                new Layer(source.hostEmbedded, source.hideHostEmbed),
        };
    }

    /**
     * 处理一次 BACK。
     *
     * @return true 表示已被某一层消费（调用方应吞掉按键）；false 表示没有任何层在开着
     */
    boolean handle() {
        for (Layer layer : layers) {
            if (layer == null || layer.open == null || !layer.open.test()) {
                continue;
            }
            if (layer.close != null) {
                layer.close.run();
            }
            return true;
        }
        return false;
    }

    /**
     * 此刻是否还有任何一层开着（只看，不动）。
     *
     * <p>返回钮的显隐判据走这一句：它必须与 {@link #handle()} 用<b>同一份层清单</b>，
     * 否则会出现「按钮亮着但按了没反应」或者「明明有浮层却找不到返回」。
     * 与 {@link #handle()} 的区别只有一条：本方法不调 {@code close}。
     *
     * @return true 表示至少有一层开着
     */
    boolean hasOpenLayer() {
        for (Layer layer : layers) {
            if (layer != null && layer.open != null && layer.open.test()) {
                return true;
            }
        }
        return false;
    }
}
