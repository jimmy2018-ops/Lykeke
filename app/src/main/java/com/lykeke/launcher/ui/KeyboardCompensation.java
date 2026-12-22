package com.lykeke.launcher.ui;

import android.graphics.Rect;
import android.view.View;

/**
 *
 * <p><b>这一处是全工程唯一的补偿点</b>：本工程带 {@code EditText} 的页面
 * （音乐服务器表单 / 编辑标签 / 云盘设置 / 时钟设置 / 胎压设置 / 应用改名 /
 * 接口侦察过滤框 / 音乐搜索框 / 任务 URL）<b>全部</b>由
 * {@code ui/PageOverlay} 承载，没有第二个出口。
 * 补偿写在<b>弹层这一层</b>，而不是每个表单页各写一遍——
 * 每页各写一遍的话，键盘弹起时十页有十种行为，且新加页面的人不会记得补。
 *
 * <p><b>这一类怎么测出来的</b>：改前在 API 19 模拟器（{@code hw.keyboard=no} 的
 * {@code R286_SoftKb} AVD）上点「名称」输入框：
 * <ul>
 *   <li>{@code dumpsys input_method}：{@code mInputShown=true mWindowCreated=true
 *       mWindowVisible=true}，{@code contentTopInsets=270}；</li>
 *   <li>弹层窗口的可见区实测 {@code [0,25][1280,345]}——<b>键盘上沿 345</b>；</li>
 *   <li>而「名称」输入框实测落在 {@code [24,310]-[1256,358]}，
 *       <b>框的下沿比键盘上沿低 13px</b>——框被压掉了一截，
 *       框里那一行提示字也跟着贴着键盘边；</li>
 *   <li>「地址 / 端口 / 用户名 / 密码」四栏与「保存 / 刷新 / 测试连接」三枚按钮
 *       <b>全部在键盘底下</b>。</li>
 * </ul>
 *
 * <p><b>为什么不用 {@code SOFT_INPUT_ADJUST_RESIZE}（实测它在本工程不生效）</b>：
 * <ul>
 *   <li>{@code adjustResize} 的语义正是「把窗口缩到键盘上沿」，本该就是答案。
 *       但本弹层窗口是<b>沉浸式</b>的（{@code desktop/DockBarWindowApplier} 给它贴了
 *       {@code SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN} 与
 *       {@code SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION}）。</li>
 *   <li>AOSP 的 {@code ViewRootImpl#adjustLayoutParamsForCompatibility} 里有这一段：
 *       带 {@code SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION} 时
 *       {@code types &= ~Type.systemBars()}；
 *       而紧跟着那个 {@code (types & Type.systemBars()) == Type.systemBars()} 条件
 *       <b>因此不成立</b>，那一句 {@code types |= Type.ime()} 就<b>永远走不到</b>——
 *       键盘那条 inset 压根不会发给视图树。</li>
 *   <li>实测：把 {@code softInputMode} 从 {@code #20}（adjustPan）改成
 *       {@code #11}（adjustResize）之后，{@code sim} 确实变了，
 *       但「名称」输入框的位置<b>逐像素不变</b>——
 *       改前改后都在 {@code [24,310]-[1256,358]}。</li>
 * </ul>
 *
 * <ul>
 *   <li><b>缩窗口</b>（{@code Window#setLayout}）：一改窗口尺寸，平台就重新
 *       布局这个窗口，<b>输入法被连带收掉</b>——实测改完键盘直接没了，
 *       页面反而更难看。</li>
 *   <li><b>缩页面</b>（在弹层外壳上垫下内边距）：弹层窗口的底是<b>透明</b>的
 *       （{@code PageOverlay#show} 把它清成了透明，好让玻璃透出来），
 *       而弹层里的<b>玻璃页是近透明的</b>。页面只占窗口上半截的话，
 *       <b>下半截那块透明底会把底下那一页直接透上来</b>——
 *       实拍那一栏读作「曲库是空的」，用户以为表单被换掉了。</li>
 *   <li><b>挪整页</b>（把页面上移）：会把页面上半截推出屏幕，
 *       用户看不到自己填到哪一栏了。</li>
 * </ul>
 *
 * <p><b>这一类怎么补的</b>：<b>只滚动，不改尺寸</b>。
 * <ol>
 *   <li>用 {@link View#getWindowVisibleDisplayFrame} 取「窗口当前真正可见的那一块」。
 *       键盘弹起后，这一块的<b>下沿就是键盘上沿</b>——
 *       平台把它算出来了，我们只读不猜
 *       （实测 API 19 键盘弹起时弹层窗口的可见区是 {@code [0,25][1280,345]}，
 *       键盘上沿 345；API 28 上是 {@code [0,25][1280,390]}）。</li>
 *   <li>把获得焦点的那一栏<b>滚到恰好贴着键盘上沿</b>：
 *       请求平台把「框的下沿在键盘上沿那一行」这一块滚进屏幕，
 *       平台于是把最近的滚动容器（音乐服务器页的表单区 {@code ScrollView}）
 *       往上滚刚好那么多。</li>
 *   <li>键盘不在时<b>什么都不做</b>——页面本来就是完整的。</li>
 * </ol>
 *
 * <p><b>为什么滚动是这一类最合适的做法</b>：
 * <ul>
 *   <li><b>不改尺寸</b>：页面还是满屏那么大，玻璃还是满屏那么大，
 *       底下那一页<b>不会透上来</b>（这是「缩页面」那条路最大的坑）。</li>
 *   <li><b>不挪整页</b>：页面顶部的标题、类型三选一那些还在原处，
 *       用户看得见自己填到哪一栏。</li>
 *   <li><b>滚的是本来就该滚的那一层</b>：表单区本来就有 {@code ScrollView}，
 *       键盘一来只是把它滚到该在的位置，不是新加一套滚动逻辑。</li>
 * </ul>
 *
 * <p><b>为什么自己量、不订阅输入法事件</b>：
 * 可见区下沿这条信息，平台已经算好了并且随时能读
 * （{@code getWindowVisibleDisplayFrame}）；自己再订阅一遍输入法事件，
 * 等于把平台的同一件事做两遍，两遍还会打架
 * （一个说「上沿 270」、一个说「上沿 345」，输入框在屏上跳）。
 * <b>只读平台这一条</b>。
 *
 * <p><b>怎么知道「键盘有没有弹起」</b>：不靠输入法事件，靠
 * <b>可见区下沿离屏幕下沿差了多少</b>：差得够多就是键盘（见
 * {@link #MIN_IME_INSET_PX}）。<b>不需要新权限、不需要输入法服务</b>。
 *
 * <p><b>为什么用 {@code addOnLayoutChangeListener} 而不是
 * {@code OnApplyWindowInsetsListener}</b>：后者是 <b>API 20</b> 才有的
 * （{@code View.OnApplyWindowInsetsListener}），而本工程 minSdk 是 <b>19</b>
 * （老车机档）——直接引用会在 API 19 上抛 {@code NoClassDefFoundError}
 * com.lykeke.launcher.ui.KeyboardCompensation$2}）。
 * {@code addOnLayoutChangeListener} 是 <b>API 11</b> 起就有的，全档可用。
 *
 * <p><b>为什么 {@code post()} 一次</b>：键盘弹起时，平台先把窗口的可见区改小，
 * <b>再</b>走一遍布局。布局回调里量到的可见区<b>已经是键盘上沿</b>了；
 * 但那一轮布局跑完之后，滚动容器才按新的位置量过，
 * 所以要把「滚到键盘上沿」这件事<b>推到下一帧</b>（{@code post}）——
 * 这一帧里滚动位置才是对的。
 *
 * <p><b>分层</b>：本类只 import {@code android.view.*} 与 {@code android.graphics.Rect}，
 * 不 import {@code domain} / {@code data} / {@code net}。
 */
final class KeyboardCompensation {

    /**
     * 判定「键盘弹起」的最小遮挡高度（px）。
     *
     * <p>软键盘至少有两三百像素高；系统导航栏只有几十像素。
     * 取 100：比任何真键盘小得多，比导航栏大得多，两种情况都判得开。
     */
    private static final int MIN_IME_INSET_PX = 100;

    /**
     * 给弹层装上键盘补偿。
     *
     * @param shell 弹层的外壳（可见区从这里量）
     * @param page  页面本体（焦点输入框从这里找）
     */
    static void bind(final View shell, final View page) {
        if (shell == null || page == null) {
            return;
        }
        shell.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                apply(shell, page);
            }
        });
        // 开局先量一次：弹层刚 show 出来时布局还没跑完，
        // 这一次量到的是「还没有键盘」的可见区——键盘不在时本来就不做任何事。
        apply(shell, page);
    }

    /**
     * 量一次键盘占了多少，并让焦点那一栏滚到键盘上沿。
     *
     * @param shell 弹层外壳
     * @param page  页面本体
     */
    private static void apply(final View shell, final View page) {
        Rect visible = new Rect();
        shell.getWindowVisibleDisplayFrame(visible);
        int visibleBottom = visible.bottom;
        int screenBottom = shell.getResources().getDisplayMetrics().heightPixels;
        if (screenBottom - visibleBottom < MIN_IME_INSET_PX) {
            // 键盘没弹起：页面本来就是完整的，不动它。
            return;
        }
        scrollFocusedAboveKeyboard(page, visibleBottom);
    }

    /**
     * 把获得焦点的那一栏滚到「下沿正好在键盘上沿」的位置。
     *
     * @param page         页面本体
     * @param keyboardTop  键盘上沿（屏幕坐标）
     */
    private static void scrollFocusedAboveKeyboard(final View page, final int keyboardTop) {
        // 推到下一帧：这一帧里滚动容器才刚按新的可见区量过，
        // 焦点那一栏的当前位置这时才是对的。
        page.post(new Runnable() {
            @Override
            public void run() {
                View focused = page.findFocus();
                if (!(focused instanceof android.widget.EditText)) {
                    return;
                }
                int[] location = new int[2];
                focused.getLocationInWindow(location);
                int bottom = location[1] + focused.getHeight();
                if (bottom <= keyboardTop) {
                    // 本来就完整看得见，不动。
                    return;
                }
                // 请求把「这个框自己」滚进屏幕：平台于是把最近的滚动容器
                // 往上滚，滚到**框的下沿落在键盘上沿那一行**为止。
                // 传框自己的矩形（不是另算一块）——平台认的是「这一块要露出来」。
                focused.requestRectangleOnScreen(new Rect(
                        0, 0, focused.getWidth(), focused.getHeight()));
            }
        });
    }
}
