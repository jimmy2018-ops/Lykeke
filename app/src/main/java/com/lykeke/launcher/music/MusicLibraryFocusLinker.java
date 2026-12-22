package com.lykeke.launcher.music;

import android.view.View;
import android.view.ViewGroup;

/**
 *
 * <p><b>为什么单独一个类</b>：曲库页守着 500 行门槛，而「哪一处按什么键到哪一处」
 * 是一整套与曲库内容无关的话。写进页面里就是页面再涨一百行，
 * 且焦点接线与内容渲染混在同一批方法里，谁也说不清哪段管哪边。
 *
 * <p><b>接的段落**（派单 §2 的那张表，逐条对应）：
 * <pre>
 *   左侧导航「曲库」
 *      │ UP / DOWN（导航项之间）
 *      │ RIGHT ───────→ 页签行「歌曲」／列表首行／空态卡
 *      ↑ LEFT
 *   页签行「歌曲」 ←─────────────────────────────┘
 *      │ DOWN
 *      ↓
 *   列表首行 ── DOWN ──→ 列表第二行 ── … ──→ 最后一行
 *      ↑ UP
 *      └──────────── 页签行当前片
 * </pre>
 *
 * <p><b>「全部播放」行为什么不在这条竖链上</b>（派单 §2 明写
 * 「页签行某片 | DOWN | 列表首行 / 空态卡」）：
 * 它要是插在页签行与列表之间，那一行规格就不成立了。
 * 所以它**横向挂在页签行最右一片的右边**：
 * <ul>
 *   <li>页签行最右那片（「文件夹」）按 <b>RIGHT</b> → 全部播放行；</li>
 *   <li>全部播放行按 <b>UP</b> → 页签行当前片；</li>
 *   <li>全部播放行按 <b>DOWN</b> → 列表首行 / 空态卡。</li>
 * </ul>
 * 这样**派单 §2 的每一行都逐字成立**，同时「全部播放」这个动作
 * 仍然可以用方向键走到（界面规范 §10「触摸与方向键两条路都能走完全部功能」——
 * 只留触摸能按的按钮是本工程明令禁止的坑）。
 *
 * <p><b>为什么必须显式接</b>：列表在 {@code ScrollView} 里，ScrollView 是
 * {@code focusable=false} 的大矩形，几何焦点搜索会先命中它——
 * 从第一行按 DOWN 要么丢焦点、要么跳过整片列表落到几何最远处。
 *
 * <p><b>分层</b>：本类只 import {@code android.*} 与本包的 UI 类。
 */
final class MusicLibraryFocusLinker {

    /** 行容器（曲库自己那些行）。 */
    private final ViewGroup rowHost;
    /** 壳（导航 / 页签行 / 全部播放行）。 */
    private final MusicLibraryShell shell;
    /** 空态那张描边大卡。 */
    private final View stateCard;
    /** 嵌入页的承载（收藏 / 歌单 / 最近 / 详情）。 */
    private final MusicCollectionTabs collectionTabs;

    private View searchEntry;

    /**
     */
    private View sourcesEntry;

    /**
     * @param rowHost        行容器
     * @param shell          壳
     * @param stateCard      空态卡（空态时它是内容区里唯一能落焦的地方）
     * @param collectionTabs 嵌入页的承载；null 时只问曲库自己那块
     */
    MusicLibraryFocusLinker(ViewGroup rowHost, MusicLibraryShell shell, View stateCard,
                             MusicCollectionTabs collectionTabs) {
        this.rowHost = rowHost;
        this.shell = shell;
        this.stateCard = stateCard;
        this.collectionTabs = collectionTabs;
    }

    /**
     *
     * <p>入口在页面构造的后半段才造出来（它要接一个回调），
     * 所以用装填而不是构造参数——链接线每刷一次都会读这一份，
     * 装填前后各 `link()` 一次都不会出错。
     *
     * @param entry 搜索入口；null 表示这一版没有入口
     */
    void setSearchEntry(View entry) {
        this.searchEntry = entry;
    }

    /**
     *
     * <p>与 {@link #setSearchEntry} 同一口径：入口在页面构造的后半段才造出来，
     * 所以用装填而不是构造参数。
     *
     * @param entry 入口；null 表示这一版没有入口
     */
    void setSourcesEntry(View entry) {
        this.sourcesEntry = entry;
    }

    /** 把各段接起来（每次重画内容后都要重接一次——行是新的）。 */
    void link() {
        linkRows();
        linkSearchToTabs();
        linkTopToContent();
        linkTopToNav();
        linkTabsToSources();
        linkPlayAll();
        linkNavToContent();
    }

    /**
     *
     * <p><b>为什么搜索入口独占一条横线</b>：它在标题下、页签上，是「在整块曲库里找」，
     * 比「按什么分类看」更靠前一层。焦点链因此是：
     * 搜索入口 LEFT → 左侧导航；RIGHT 自指（右边没有别的站）；
     * DOWN → 页签行当前片；页签行当前片 UP → 搜索入口；
     * 页签行最左片 LEFT → 左侧导航（搜索入口不在那一行上，不能抢这条边）。
     *
     * <p>入口不存在（老布局 / 未造出来）时整段零动作。
     */
    private void linkSearchToTabs() {
        View entry = searchEntry;
        if (entry == null) {
            return;
        }
        View nav = shell == null ? null : shell.navItemView();
        View tabs = shell == null ? null : shell.topAnchorView();
        int entryId = MusicLibraryTabChips.idOf(entry);
        if (nav != null) {
            entry.setNextFocusLeftId(MusicLibraryTabChips.idOf(nav));
        } else {
            entry.setNextFocusLeftId(entryId);
        }
        entry.setNextFocusRightId(entryId);          // 右边没有别的站：自指，不出屏
        entry.setNextFocusUpId(entryId);             // 顶上一行：自指
        if (tabs != null) {
            entry.setNextFocusDownId(MusicLibraryTabChips.idOf(tabs));
            if (shell != null && shell.isLibrary()) {
                tabs.setNextFocusUpId(entryId);
            }
        } else {
            entry.setNextFocusDownId(entryId);
        }
    }

    /** 曲库自己那些行纵向串起来（行 → 行）。 */
    private void linkRows() {
        MusicLibraryFocusChain.link(rowHost);
    }

    /**
     * 顶部锚点 ⇄ 内容区顶那一站。
     *
     * <p>顶部锚点在「曲库」项下是页签行当前那一片，
     * 在「收藏 / 歌单 / 最近」三项下是左侧导航的当前项
     * （页签行不显示，锚点得换一处，否则内容区里按 UP 没有落点）。
     *
     * <p><b>为什么「收藏 / 歌单 / 最近」那三项不碰锚点的 DOWN</b>：
     * 派单 §2 写的是「左侧导航某项 | UP / DOWN | 相邻导航项」——
     * 导航项的 DOWN 属于**导航轨自己那条竖链**（曲库→收藏→歌单→最近），
     * 要是把它改指向内容区，导航轨就断了。
     * （实测踩过：按第一下 DOWN 到「收藏」，第二下 DOWN 不动——
     * 收藏页的行在嵌入页里，曲库自己的行容器是空的，
     * 于是「内容区顶那一站」算出来是 null，代码就把锚点的 DOWN 钉在它自己身上。）
     * 导航项进内容区走 **RIGHT**（派单 §2 那一行就是这么写的）。
     */
    private void linkTopToContent() {
        View anchor = shell == null ? null : shell.topAnchorView();
        if (anchor == null) {
            return;
        }
        boolean navAnchor = !shell.isLibrary();
        View top = firstStationInContent();
        if (top == null) {
            if (!navAnchor) {
                // 内容区一处可聚焦的地方都没有时，锚点的 DOWN 钉在自己身上
                // （按 DOWN 不动），焦点不会跑到桌面上去。
                anchor.setNextFocusDownId(MusicLibraryTabChips.idOf(anchor));
            }
            return;
        }
        top.setNextFocusUpId(MusicLibraryTabChips.idOf(anchor));
        if (!navAnchor) {
            // 「曲库」项下锚点是页签行当前片：页签行按 DOWN 进内容区（派单 §2 明写）。
            anchor.setNextFocusDownId(MusicLibraryTabChips.idOf(top));
        }
    }

    /** 页签行最左那片按 LEFT 回左侧导航。 */
    private void linkTopToNav() {
        if (shell == null) {
            return;
        }
        View leftmost = shell.leftmostTabView();
        View nav = shell.navItemView();
        if (leftmost == null || nav == null) {
            return;
        }
        leftmost.setNextFocusLeftId(MusicLibraryTabChips.idOf(nav));
    }

    /**
     *
     * <p><b>为什么它排在「全部播放」之前</b>：入口在**标题与页签之间**——
     * 「内容从哪来」比「这一块里按什么分类看」更靠前一层（§8.14.2）。
     * 焦点横向走：页签行最右那片 RIGHT → 服务器入口；
     * 服务器入口 LEFT → 页签行最右那片；服务器入口 DOWN → 页签行当前片。
     */
    private void linkTabsToSources() {
        if (shell == null) {
            return;
        }
        View rightmost = shell.rightmostTabView();
        View entry = sourcesEntry;
        if (rightmost == null || entry == null || !isVisible(entry)) {
            return;
        }
        rightmost.setNextFocusRightId(MusicLibraryTabChips.idOf(entry));
        entry.setNextFocusLeftId(MusicLibraryTabChips.idOf(rightmost));
        entry.setNextFocusRightId(MusicLibraryTabChips.idOf(entry));
        View tabs = shell.topAnchorView();
        if (tabs != null) {
            entry.setNextFocusDownId(MusicLibraryTabChips.idOf(tabs));
        }
    }

    /** 全部播放行：UP → 页签行当前片；DOWN → 列表首行 / 空态卡。 */
    private void linkPlayAll() {
        if (shell == null) {
            return;
        }
        View playAll = shell.playAllView();
        if (!isVisible(playAll)) {
            return;
        }
        View anchor = shell.topAnchorView();
        if (anchor != null) {
            playAll.setNextFocusUpId(MusicLibraryTabChips.idOf(anchor));
        }
        View top = firstStationInContent();
        if (top != null) {
            playAll.setNextFocusDownId(MusicLibraryTabChips.idOf(top));
        } else {
            playAll.setNextFocusDownId(MusicLibraryTabChips.idOf(playAll));
        }
    }

    /**
     * 左侧导航按 RIGHT 进内容区（页签行「歌曲」片；无页签时进列表首行；
     * 空态时停在空态卡上）。
     */
    private void linkNavToContent() {
        if (shell == null) {
            return;
        }
        View nav = shell.navItemView();
        if (nav == null) {
            return;
        }
        View target = stationRightOfNav();
        if (target == null) {
            // 内容区一处可聚焦的地方都没有时，导航的 RIGHT 钉在自己身上
            // （按 RIGHT 不动），焦点不会跑到桌面上去。
            nav.setNextFocusRightId(MusicLibraryTabChips.idOf(nav));
            return;
        }
        nav.setNextFocusRightId(MusicLibraryTabChips.idOf(target));
        target.setNextFocusLeftId(MusicLibraryTabChips.idOf(nav));
    }

    /**
     * 导航右边那一站（派单 §2：「右侧内容区第一个可聚焦处」）。
     *
     * <p>口径：
     * <ul>
     *   <li><b>有页签</b>（曲库项下）→ 页签行最左那片「歌曲」；</li>
     *   <li><b>无页签</b>（收藏 / 歌单 / 最近三项下）→ 内容区顶那一站
     *       （列表首行；空态时是那张描边卡）。</li>
     * </ul>
     *
     * @return 焦点站；一处都没有时返回 null
     */
    private View stationRightOfNav() {
        if (shell == null) {
            return null;
        }
        if (shell.isLibrary()) {
            View leftmost = shell.leftmostTabView();
            if (leftmost != null) {
                return leftmost;
            }
        }
        return firstStationInContent();
    }

    /**
     * 内容区里最靠上那个可获焦的地方。
     *
     * <p>口径（派单 §2）：**空态时是那张描边卡**；否则是列表首行。
     * （派单 §2 那一行写的是「无页签时进列表首行；空态时停在空态卡上」，
     * 所以空态优先于列表——列表在空态下本来就是空的。）
     *
     * <p><b>曲库自己的行</b>在 {@code rowHost} 里；
     * <b>收藏 / 歌单 / 最近三页的行</b>在各自那一页里（{@code collectionTabs} 管的），
     * 那是另一棵子树——所以这一站要问两个地方（见 {@link #embeddedTopStation()}）。
     *
     * @return 焦点站；一处都没有时返回 null
     */
    private View firstStationInContent() {
        if (shell == null) {
            return null;
        }
        if (isVisible(stateCard)) {
            return stateCard;
        }
        View first = firstVisibleRow();
        if (first != null) {
            return first;
        }
        View embedded = embeddedTopStation();
        if (embedded != null) {
            return embedded;
        }
        View playAll = shell.playAllView();
        if (isVisible(playAll)) {
            return playAll;
        }
        return null;
    }

    /**
     * 嵌入页（收藏 / 歌单 / 最近 / 详情）里最靠上那个焦点站。
     *
     * <p>那一页的行**不在**曲库自己的 {@code rowHost} 里——
     * 它是嵌在内容区里的另一棵子树，问错地方就问不到。
     *
     * @return 焦点站；那一页没有可聚焦的东西时返回 null
     */
    private View embeddedTopStation() {
        return collectionTabs == null ? null : collectionTabs.topStationOfShownPage();
    }

    /** 视图画着没有（null 视作没画）。 */
    private static boolean isVisible(View view) {
        return view != null && view.getVisibility() == View.VISIBLE;
    }

    /**
     * 曲库自己那一块内容的第一行。
     *
     * <p><b>必须判显隐**：切到「收藏 / 歌单 / 最近」三项时，曲库自己的行容器
     * 被藏起来了（GONE），但它的子视图还在（视图只是不画，焦点树里仍算数）。
     * 不判的话，顶部锚点按 DOWN 会落到一个**看不见的**行上——
     * 实测：焦点落在那儿，UP 键回不来（几何搜索找到一个可见的邻片），
     * 用户看到的是「按 DOWN 焦点凭空消失」。
     *
     * @return 第一行的正文站；当前没有行时返回 null
     */
    private View firstVisibleRow() {
        if (rowHost == null || rowHost.getChildCount() == 0) {
            return null;
        }
        if (rowHost.getVisibility() != View.VISIBLE) {
            return null;
        }
        View row = rowHost.getChildAt(0);
        if (row.getVisibility() != View.VISIBLE) {
            return null;
        }
        return MusicLibraryFocusChain.bodyOf(row);
    }
}
