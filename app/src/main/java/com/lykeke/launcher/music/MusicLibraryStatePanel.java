package com.lykeke.launcher.music;

import android.view.View;
import android.widget.TextView;

import com.lykeke.launcher.R;

/**
 *
 * <p><b>形态</b>（派单 §1.2）：一张**圆角描边大卡**——
 * 20dp 圆角 + 1dp 发丝边 + 近透明底（{@code bg_music_library_empty_card_day/_night}），
 * 卡里从上到下：一句粗标题（24sp）+ 一句人话原因（16sp 弱文字档）+ 重扫出口（仅空 / 错误态）。
 *
 * <p><b>为什么单独一个类</b>：曲库页已经守着 500 行门槛，
 * 而「这张卡长什么样、显不显示、写哪句文案」是一段与曲库分类无关的话。
 * 搬出来之后页面只剩「判状态 → 交给它」两句。
 *
 * <p><b>为什么这张卡可获焦</b>：内容区空的时候，它是**唯一**能落焦的地方——
 * 页签行按 DOWN 要有落点（派单 §2：「空态时停在空态卡上」），
 * 而它要是不可获焦，焦点就会**穿透到桌面底下的卡片上**
 * （实测：焦点跑到天气卡上，用户看到的是「曲库页按 DOWN 焦点凭空跳到桌面」）。
 *
 * <p><b>零新增色值</b>：卡的底 / 边 / 高光全是既有的 {@code sg_*} 双档令牌。
 *
 * 这三行压的是 10% 的玻璃，底是用户自选的壁纸，
 * 因此字色必须按<b>实测面亮度</b>挑，不能按档定死（详见 {@link #applyNight}）。
 *
 * <p><b>分层</b>：本类只 import {@code android.*} 与本包的 UI 类，
 * 不 import {@code domain} / {@code data} / {@code net}。
 */
final class MusicLibraryStatePanel {

    /** 状态块（那张描边大卡）。 */
    private final View card;
    /** 状态块外面那层 ScrollView（内容区太窄时能滑到看全）。 */
    private final View scroller;
    /** 卡里的标题。 */
    private final TextView title;
    /** 卡里的人话原因。 */
    private final TextView hint;
    /** 重扫出口（仅空 / 错误态出现）。 */
    private final View rescan;
    /** 重扫出口上的字（它是一枚 TextView；不是时为 null）。 */
    private final TextView rescanText;

    /**
     * @param root 布局根（用来按 id 捡视图）
     */
    MusicLibraryStatePanel(View root) {
        card = root.findViewById(R.id.ll_music_library_state_card);
        scroller = root.findViewById(R.id.sv_music_library_state);
        title = asText(root.findViewById(R.id.tv_music_library_state_title));
        hint = asText(root.findViewById(R.id.tv_music_library_state_hint));
        rescan = root.findViewById(R.id.btn_music_library_rescan);
        rescanText = asText(rescan);
    }

    /** View 取成 TextView；不是 TextView 时返回 null（不崩）。 */
    private static TextView asText(View view) {
        return view instanceof TextView ? (TextView) view : null;
    }

    /** 那张卡本身（焦点落点）。 */
    View card() {
        return card;
    }

    /** 重扫出口（宿主挂点击用）。 */
    View rescanButton() {
        return rescan;
    }

    /**
     * 显示某一态。
     *
     * @param show        显不显示这张卡
     * @param titleRes    标题；0 表示不改文案
     * @param hintRes     人话原因；0 表示不改文案
     * @param showRescan  重扫出口显不显示
     */
    void show(boolean show, int titleRes, int hintRes, boolean showRescan) {
        if (card != null) {
            card.setVisibility(show ? View.VISIBLE : View.GONE);
        }
        if (scroller != null) {
            scroller.setVisibility(show ? View.VISIBLE : View.GONE);
        }
        // **0 表示「不改文案」**，不能直接 setText(0)——
        // 那是 Resources$NotFoundException: String resource ID #0x0（API 19 实测崩）。
        if (title != null && titleRes != 0) {
            title.setText(titleRes);
        }
        if (hint != null && hintRes != 0) {
            hint.setText(hintRes);
        }
        if (rescan != null) {
            rescan.setVisibility(showRescan ? View.VISIBLE : View.GONE);
        }
    }

    /**
     * 按曲库的状态摆出对应那一态（判五态的口径只有这一处）。
     *
     * <p><b>四态</b>：
     * <ul>
     *   <li><b>加载</b>：正在扫盘 → 「正在扫描曲库…」；</li>
     *   <li><b>空</b>：扫完了但一首都没有 → 「曲库是空的」+ 重扫出口；</li>
     *   <li><b>错误</b>：扫描失败 → 「读不到曲库」+ 重扫出口；</li>
     *   <li><b>正常</b>：有歌 → 不显示这张卡（列表那一块自己显示）。</li>
     * </ul>
     *
     * @param empty    曲库为空
     * @param failed   扫描失败
     * @param scanning 正在扫描
     */
    void applyLibraryState(boolean empty, boolean failed, boolean scanning) {
        if (!empty && !failed) {
            show(false, 0, 0, false);
            return;
        }
        if (failed) {
            show(true, R.string.music_library_error_title,
                    R.string.music_library_error_hint, true);
            return;
        }
        if (scanning) {
            show(true, R.string.music_library_loading_title,
                    R.string.music_library_loading_hint, false);
            return;
        }
        show(true, R.string.music_library_empty_title,
                R.string.music_library_empty_hint, true);
    }

    /**
     * 判五态并摆显隐（曲库那一块）。
     *
     * <p><b>为什么判据在这一处</b>：「加载」与「空」的区分**全靠**「扫完了没有」，
     * 而扫盘收尾那一下从「内容与上一批相同」推断（见 {@link MusicLibraryScanState}）。
     * 判据散在两处就迟早有一处忘了清标志位——那正是上一版的老毛病。
     *
     * @param listBox  曲库自己的列表（空 / 错误 / 加载态下要藏起来）
     * @param empty    曲库为空
     * @param failed   扫描失败
     * @param scanning 正在扫描
     */
    void applyLibraryView(View listBox, boolean empty, boolean failed, boolean scanning) {
        boolean showState = failed || empty;
        if (listBox != null) {
            listBox.setVisibility(showState ? View.GONE : View.VISIBLE);
        }
        applyLibraryState(empty, failed, scanning);
    }

    /** 整块藏起来（切到收藏 / 歌单 / 最近三项时）。 */
    void hide() {
        show(false, 0, 0, false);
    }

    /**
     * 按日夜档换那张卡的<b>玻璃面</b>（模糊底 + 底 + 液态玻璃三层 + 顶高光 + 发丝边），
     * 并把卡里的字接到<b>自适应墨色</b>那条链上。
     *
     * 标题与重扫出口走 {@code sg_text_primary_*}（日间纯黑 / 夜间纯白），
     * 副行走 {@code sg_text_muted_*}（日间 {@code #4A4A4A}）。
     * 而那张卡的底是 10% 的玻璃，压在夜景照片上——<b>日档的「深字压深底」</b>
     * 实测副行只有 1.43:1、标题 2.78:1，低于界面规范 §10.1 第 3 条的 4.5:1。
     *
     * <p><b>为什么字色改成「按实测面亮度挑」</b>（{@link com.lykeke.launcher.ui.EmptyStateInk}）：
     * 与桌面卡片主文字、桌面时钟、Dock 胶囊同一条链（{@code daynight/InkOnBackdrop}）。
     * 采不到底时按档兜底，与全站其余上色点同一口径。
     *
     * <p><b>为什么底要换成玻璃面</b>：原来那张 XML 选择器只有「底 + 发丝边 + 顶高光」，
     * <b>没有那层模糊壁纸底</b>——字压着的是<b>锐利的夜景</b>，
     * 而同屏的桌面卡片压的是<b>糊过的那块</b>。同样叫「玻璃」，两者的底却不是同一种材质。
     * 换成同一种之后，字真正压着的是「糊过的壁纸 + 10% 玻璃」。
     *
     * <p><b>为什么底厚一个字没动</b>：仍是 {@code sg_main_glass_*} 的 {@code 0x1A}
     * 可读性归墨色，底厚归规范。
     */
    void applyNight(boolean night) {
        if (card != null) {
            // 玻璃面 + 模糊底要在**卡量出尺寸之后**才拿得到
            // （{@code BackdropLuminance#blurredBaseOf} 要卡有宽高），
            // 所以这里先铺一次，等布局回来再补一次（见 ensureGlassSurface）。
            com.lykeke.launcher.ui.EmptyStateInk.applyGlassSurface(card, night);
            com.lykeke.launcher.ui.EmptyStateInk.applyInk(card, night, title, hint,
                    underAreas());
        }
        // 重扫出口那一枚按钮压在**自己那层玻璃**上（不是卡上那层），
        // 所以它单独按自己的面取色——采样区是它自己那一枚，不是整张卡。
        applyRescanInk(night);
    }

    /**
     * 卡里那几行字<b>底下更下头</b>已经压着的玻璃区（<b>自下而上</b>）。
     *
     * <b>曲库页整页那层玻璃</b>（{@code sg_main_glass_*}）上面。
     * <b>日间档每加一层白玻璃，合成面就抬亮一点</b>——
     * 只算卡自己那一层（MAIN）等于把这张面算暗了，
     * 挑出来的墨色于是<b>偏亮</b>：实测那一行副行只有 4.25:1，
     *
     * <p><b>为什么只有一层</b>：曲库页整页那层就是页根底（{@code PageGlassBinder} 铺的），
     * 再往下就是壁纸——壁纸本身不进合成（它是「底」而不是「一层玻璃」）。
     *
     * @return 自下而上的玻璃区列表
     */
    private int[] underAreas() {
        return new int[]{com.lykeke.launcher.ui.GlassArea.MAIN};
    }

    /**
     * 布局跑完之后补刷一次玻璃面与字色。
     *
     * <p><b>为什么必须等布局</b>：{@code BackdropLuminance} 的采样要两样东西——
     * 视图<b>有宽高</b>（取自己那块壁纸的矩形）、<b>在窗口上</b>（有 window token）。
     * 构造期两者都不满足 → 采样恒为 {@link Double#NaN} → 墨色只能按档兜底，
     * 就是这么来的——不是没改，是改了但没采到）。
     *
     * <p><b>为什么只等一次</b>：布局回来后再刷一次，此时卡已有尺寸。
     * 若那时仍采不到（视频 / 动态壁纸、位图还没解码完），说明这台机器本来就没有模糊底，
     * 就此停手——不在每次布局变化时反复重刷。
     */
    void ensureGlassSurface() {
        if (card == null) {
            return;
        }
        boolean night = com.lykeke.launcher.ui.PageNightMode.isNight();
        com.lykeke.launcher.ui.EmptyStateInk.applyGlassSurface(card, night);
        com.lykeke.launcher.ui.EmptyStateInk.applyInk(card, night, title, hint, underAreas());
        applyRescanInk(night);
    }

    /**
     * 重扫出口那枚按钮的墨色：按<b>它自己那一块</b>的实测面亮度挑。
     *
     * <p><b>为什么它不跟标题 / 副行一起判</b>：那几行压的是<b>卡</b>的玻璃面，
     * 而这枚按钮压的是<b>按钮自己</b>的玻璃面（{@code bg_music_library_row_*}，
     * NAV 区底厚，比卡厚一档）。两个面上的实测亮度不同，
     * 混在一个判定里就会挑错一边。
     *
     * <p><b>为什么它原来看着还行</b>：日档它的字是纯黑，落在按钮那层 NAV 玻璃上，
     * 恰好压住了那一块较亮的底（实测 6.73:1）。但那是<b>碰巧</b>——
     * 换一张壁纸，NAV 玻璃变成深底，纯黑就压不住了。
     * 因此它也接同一条链：**按实测挑，不靠碰巧**。
     */
    private void applyRescanInk(boolean night) {
        if (rescanText == null) {
            return;
        }
        android.content.res.Resources res = rescanText.getResources();
        int dark = res.getColor(R.color.sg_text_primary_day);
        int light = res.getColor(R.color.sg_text_primary_night);
        // 这枚按钮压在**两层**玻璃上：它自己那一层（NAV 区）+ 底下那张卡那一层（MAIN 区）。
        // 两层的 alpha 不同，合成后的面亮度也不同，所以要按顺序各合成一次
        // （见 {@code ui/EmptyStateInk#surfaceOf}）。
        rescanText.setTextColor(
                com.lykeke.launcher.ui.EmptyStateInk.primaryOnGlass(
                        rescanText, night, dark, light,
                        com.lykeke.launcher.ui.GlassArea.NAV, rescanText,
                        com.lykeke.launcher.ui.GlassArea.MAIN));
    }
}
