package com.lykeke.launcher.desktop;

import android.view.KeyEvent;
import android.view.View;

import com.lykeke.launcher.designer.IDesignerController;

/**
 *
 * <p><b>为什么抽出来</b>：覆盖层加了 Dock 编辑层之后顶到 572 行、越过 500 行门槛。
 * 而「这一下按键该归谁」本来就是一段独立且完整的判定——Dock 层、搬移段、磁贴段三段
 * 互斥的语义各占一套方向键，判定顺序错了就会出现「搬移时按左键把卡片换走了」这类鬼影。
 * 抽出来之后优先级只在这一个地方写一次。
 *
 * <p><b>优先级</b>（从上到下，先命中先返回）：
 * <ol>
 *   <li><b>Dock 层</b>：它开着时方向键 / 确认 / 返回全归它，磁贴段一律不响应；</li>
 *   <li><b>搬移段</b>：拿起一块磁贴在选落点，期间其它键一律吞掉；</li>
 *   <li><b>磁贴选择段</b>：上下选磁贴、左右移一格或换位、确认切显隐、菜单键存盘、返回放弃；</li>
 * </ol>
 *
 * <p><b>翻页为什么排在最后</b>：它是唯一「不在编辑某个具体磁贴」的语义，与前三段不冲突，
 * 因此只在前面全部落空时才轮到它——这样 Dock 编辑态下翻页键仍归 Dock 层
 * （用户按了不该跳页），搬移段与样式段里也不会莫名换页（一次操作只允许一种语义）。
 *
 * <p><b>长按为什么也在这里判</b>：{@code onKeyLongPress} 与 {@code onKeyDown} 用的是同一套
 * 「哪个键归谁」的知识（长按菜单键拿起磁贴、长按确认键换格数）。放在两个类里各写一遍，
 * 迟早会出现「短按归磁贴段、长按归 Dock 层」的错配。
 *
 * <p>本类不持有状态，全部行为都通过 {@link Target} 落到覆盖层上；
 * 它只做分流，不做任何数据改动。
 */
final class DesignerKeyRoute {

    /**
     * 覆盖层提供给按键路由的出口。
     *
     * <p>抽成接口是为了让分流规则可被独立阅读与替换：路由只关心「能不能做」，
     * 「怎么做」全在覆盖层。
     */
    interface Target {

        /** Dock 编辑层是否开着。 */
        boolean isDockEditing();

        /**
         *
         * <p>开着时方向键归清单自己的焦点链、返回键收清单，磁贴段一律不响应。
         */
        boolean isPickerOpen();

        /** 收起「添加小部件」清单（返回键的出口）。 */
        void closePicker();

        /**
         * 把键交给 Dock 编辑层。
         *
         * @return true 表示 Dock 层已处理
         */
        boolean handleDockKey(int keyCode);

        /** 是否在搬移段（拿起了一块磁贴、正在选落点）。 */
        boolean isCarrying();

        /** 搬移段方向键：推进落点光标。 */
        boolean moveCursor(com.lykeke.launcher.designer.TileRowCursor.Move move);

        /** 搬移段落下。 */
        void dropCarry();

        /** 搬移段取消。 */
        void cancelCarry();

        /** 上下键换选中磁贴。 */
        boolean stepSelection(int direction);

        /** 左右键：车辆模式移一格，壁纸模式换位。 */
        boolean nudgeSelection(int direction);

        /** 确认键切显隐。 */
        boolean toggleSelected();

        /** 长按确认键循环格数。 */
        boolean cycleSize();

        boolean isStyling();

        /** 长按上键进入样式段。 */
        boolean beginStyling();

        /**
         * 样式段：上下换「正在调哪一项」，左右改这一项的档位。
         *
         * @param direction 上下为 {@code ±1} 换项，左右为 {@code ±1} 改档
         * @param vertical  true 表示上下键（换项），false 表示左右键（改档）
         */
        boolean styleStep(int direction, boolean vertical);

        /** 退出样式段（确认键 / 返回键）。 */
        void exitStyling();

        /**
         *
         * <p><b>为什么排在优先级链最后</b>：见类注释——它不在编辑任何具体磁贴，
         * 与前三段（Dock / 搬移 / 选择 / 样式）不冲突，只有前面全部落空才轮到它。
         *
         * @param direction 正数向后、负数向前；到底回绕
         * @return true 表示确实换了一页
         */
        boolean stepPage(int direction);

        /** 长按菜单键拿起磁贴。 */
        boolean beginCarry();

        /** 确认并保存退出。 */
        void saveAndExit();

        /** 放弃并回滚退出。 */
        void cancelAndExit();

        /** 重绘。 */
        void redraw();
    }

    /**
     * 无状态：分流只需要 {@link Target} 报出的三段状态，因此不持控制器、不持视图。
     *
     * <p>这也是它能被单测的原因——给一个假 {@code Target} 就能验「哪个键归谁」。
     */
    DesignerKeyRoute() {
    }

    /**
     * 按键按下。
     *
     * @return true 表示本层已消费；false 表示交回系统
     */
    boolean onKeyDown(int keyCode, KeyEvent event, Target target) {
        // 排在 Dock 层之前：清单是本轮新加的最内层，开着时它在屏幕最上面。
        if (target.isPickerOpen()) {
            return handlePicker(keyCode, target);
        }
        if (target.isDockEditing()) {
            return handleDock(keyCode, target);
        }
        if (target.isCarrying()) {
            return handleCarry(keyCode, target);
        }
        if (target.isStyling()) {
            return handleStyle(keyCode, event, target);
        }
        boolean consumed = handleTileSegment(keyCode, event, target);
        return consumed || handlePage(keyCode, target);
    }

    /**
     *
     * <p>方向键交给系统焦点链（清单的每一行都 {@code focusable}，上下键遍历由平台处理），
     * 这里只吞掉它们、不让按键漏到磁贴段去把「选中的是第几张卡」也一起改了。
     * 返回键收清单，其余键一律吞掉——一次操作只允许一种语义。
     */
    private boolean handlePicker(int keyCode, Target target) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            target.closePicker();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN
                || keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                || keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
            return false;                   // 交回系统：清单行自己吃焦点与点击
        }
        return true;
    }

    /** 磁贴选择段（方向键 / 确认 / 菜单 / 返回 / HOME）。 */
    private boolean handleTileSegment(int keyCode, KeyEvent event, Target target) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_DOWN:
                return target.stepSelection(1);
            case KeyEvent.KEYCODE_DPAD_LEFT:
                return target.nudgeSelection(-1);
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                return target.nudgeSelection(1);
            default:
                return handleAction(keyCode, event, target);
        }
    }

    /**
     *
     * <p><b>为什么选这两个键</b>：派单推荐，且老车机旋钮常把「前后翻」映射成
     * {@code PAGE_UP} / {@code PAGE_DOWN}；本工程曾用它们的引导页翻页
     * 四个方向键与确认 / 菜单 / 返回也都已被前三段占满，翻页不能再去抢。
     *
     * PAGE 键」是错的——{@code music/} 包对 {@code KEYCODE_PAGE_*} 零命中，
     * {@code RadioPanel} 只是类名里带 Page 的文字巧合。全仓 main 的 PAGE 键码只有
     * 引导页（已删）与本文件，按上面这段判。
     *
     * <p><b>为什么不收进 {@link #handleAction}</b>：那个方法是「选择段其余键」，
     * 而翻页排在<b>整条优先级链最后</b>——样式段与搬移段里按翻页键不该换页
     * （一次操作只允许一种语义）。所以它单独一步，只在四段全部落空后才问。
     *
     * @return true 表示确实换了一页；false 表示这个键不归翻页段
     */
    private boolean handlePage(int keyCode, Target target) {
        if (keyCode == KeyEvent.KEYCODE_PAGE_DOWN) {
            return target.stepPage(1);
        }
        if (keyCode == KeyEvent.KEYCODE_PAGE_UP) {
            return target.stepPage(-1);
        }
        return false;
    }

    /**
     * 按键抬起：菜单键<b>短按</b>在这里才确认并保存。
     *
     * 编辑态当场结束，随后系统即便判出长按也再没有覆盖层去接 {@code onKeyLongPress}——
     * 挪到抬起之后：按住满 500ms 由长按分支进搬移段，抬手时已在搬移段，本条直接跳过；
     * 轻点一下则在抬起时照旧「确认并保存」。
     *
     * @return true 表示本层已消费
     */
    boolean onKeyUp(int keyCode, KeyEvent event, Target target) {
        if (target.isDockEditing() || target.isCarrying() || target.isStyling()
                || event.isCanceled()) {
            return false;
        }
        if (keyCode != KeyEvent.KEYCODE_MENU) {
            return false;
        }
        if (event.getEventTime() - event.getDownTime()
                < ViewConfigurationCompat.longPressTimeout()) {
            target.saveAndExit();
            return true;
        }
        return false;
    }

    /**
     * 长按：菜单键拿起磁贴、确认键循环格数。
     *
     * <p>编辑态四个方向键<b>短按</b>已全部占用（上下选磁贴、左右移一格 / 换位），
     * 短按确认键是切显隐，长按是唯一不加新键位的入口，故两件事各占一个长按。
     * Dock 层开着时不吃长按：它只有「上下换类型 / 左右换位 / 确认保存」三种语义，
     * 长按在那一层没有定义，交回系统比编一个出来清楚。
     *
     * @return true 表示本层已消费
     */
    boolean onKeyLongPress(int keyCode, Target target) {
        if (target.isDockEditing()) {
            return false;
        }
        if (target.isStyling()) {
            return false;                    // 样式段里长按没有额外语义，别叠加第二种含义
        }
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            return target.beginCarry();
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            // 那两个位置已经各有一个语义（换格数 / 拿起），再加一个就会「长按看结果，
            // 结果取决于按住多久」，那是没法用也无法测的交互。
            return target.beginStyling();
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
            return target.cycleSize();
        }
        return false;
    }

    /** Dock 层：全部方向键、确认键、返回键都交给它。 */
    private boolean handleDock(int keyCode, Target target) {
        return target.handleDockKey(keyCode);
    }

    /**
     * 搬移段按键：方向键选落点、确认键放下、返回键取消拿起。
     *
     * <p>搬移期间其它键一律吞掉——一次操作只允许一种语义，
     * 否则「已经拿起又去存盘」会留下一个悬空的光标。
     */
    private boolean handleCarry(int keyCode, Target target) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP:
                return target.moveCursor(com.lykeke.launcher.designer.TileRowCursor.Move.UP);
            case KeyEvent.KEYCODE_DPAD_DOWN:
                return target.moveCursor(com.lykeke.launcher.designer.TileRowCursor.Move.DOWN);
            case KeyEvent.KEYCODE_DPAD_LEFT:
                return target.moveCursor(com.lykeke.launcher.designer.TileRowCursor.Move.LEFT);
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                return target.moveCursor(com.lykeke.launcher.designer.TileRowCursor.Move.RIGHT);
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                target.dropCarry();
                target.redraw();
                return true;
            case KeyEvent.KEYCODE_BACK:
                target.cancelCarry();
                target.redraw();
                return true;
            default:
                return true;                 // 搬移期间其它键一律不生效，只吞掉
        }
    }

    /** 选择段其余键：确认切显隐、菜单键存盘、返回放弃、HOME 静默。 */
    private boolean handleAction(int keyCode, KeyEvent event, Target target) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP:
                // 否则 onKeyLongPress 永不触发；短按仍然走 stepSelection(-1)。
                event.startTracking();
                return target.stepSelection(-1);
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                // 确认键没有重复事件，不 startTracking 长按永不触发
                event.startTracking();
                return target.toggleSelected();
            case KeyEvent.KEYCODE_MENU:
                // 必须 startTracking，否则 onKeyLongPress 永不触发（长按拿起磁贴靠它）。
                // 保存动作<b>不能在这里做</b>：按下那一刻就走，长按永远轮不到——见 onKeyUp。
                event.startTracking();
                return true;
            case KeyEvent.KEYCODE_BACK:
                target.cancelAndExit();
                return true;
            case KeyEvent.KEYCODE_HOME:
                // 编辑中途不切模式：先确认或返回，干别的等退出之后
                return true;
            default:
                return false;
        }
    }

    /**
     *
     * <p><b>为什么单开一段</b>：编辑态里四个方向键与确认键短按已经全部占用
     * （上下选磁贴、左右移格、确认切显隐），再往「选择段」里塞字号 / 偏移 / 内边距
     * 就只能靠组合键，而组合键在没有修饰键的车机方控上等于不存在。单开一段之后这三项
     * 各有一个干净的方向键语义，用户长按上键进来、改完按确认键出去。
     *
     * <p><b>段内语义</b>：上下换「正在调哪一项」（字号 → 垂直偏移 → 内边距），
     * 左右改当前项的档位。左是「小 / 上 / 紧凑」，右是「大 / 下 / 标准」——
     * 与数值增减的方向直觉一致。
     */
    private boolean handleStyle(int keyCode, KeyEvent event, Target target) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_UP:
                return target.styleStep(-1, true);
            case KeyEvent.KEYCODE_DPAD_DOWN:
                return target.styleStep(1, true);
            case KeyEvent.KEYCODE_DPAD_LEFT:
                return target.styleStep(-1, false);
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                return target.styleStep(1, false);
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_BACK:
                target.exitStyling();
                return true;
            default:
                return true;                 // 样式段里其它键一律吞掉，不留半截语义
        }
    }

    /**
     *
     * <p><b>为什么要补这一下</b>：拖动期间模式视图会重建卡片带（换位 / 定格号都是改清单），
     * 焦点原本铺在卡片上，卡片一被移出窗口焦点就丢了。丢焦点的后果在老车机上很直接：
     * 「拖完一松手，旋钮 / 方向键就没反应了」——用户以为编辑态卡死。
     *
     * <p><b>只在真的丢了时才抢</b>：{@code findFocus() != null} 说明焦点还在覆盖层或它的
     * 某个子视图（工具条 / 添加清单）上，这时再 {@code requestFocus()} 会把焦从按钮上
     * 拽回画布，方向键当场从「按钮之间移动」变成「不响应」。所以这一条必须让位。
     *
     * @param overlay 覆盖层；为 null 或没在编辑态时零动作
     */
    static void restoreFocus(View overlay) {
        if (overlay == null || overlay.findFocus() != null) {
            return;
        }
        overlay.requestFocus();
    }

    /**
     * 长按判定的阈值（毫秒）。
     *
     * <p><b>为什么走平台常量</b>：车机 ROM 可能改过 {@code longPressTimeout}，自己写死 500
     * 会在个别机型上与系统自己的长按判定错开半拍，表现为「有时算长按有时不算」。
     *
     * <p><b>为什么要钳下限</b>：{@code ViewConfiguration.getLongPressTimeout()} 在 JVM 单测的
     * {@code android.jar} 空壳里返回 0，那样「抬起时间 - 按下时间 &lt; 0」恒为假，
     * 菜单键短按永远判成长按、保存动作永远不触发（本条单测第一版就是这么红的）。
     * 平台真机返回 500，钳下限对真机零影响；对单测则把它拉回一个有意义的值。
     */
    private static final class ViewConfigurationCompat {

        /** 平台缺省长按阈值，仅作下限兜底。 */
        private static final int FALLBACK_LONG_PRESS_MS = 500;

        static int longPressTimeout() {
            int platform = android.view.ViewConfiguration.getLongPressTimeout();
            return platform > 0 ? platform : FALLBACK_LONG_PRESS_MS;
        }

        private ViewConfigurationCompat() {
        }
    }
}
