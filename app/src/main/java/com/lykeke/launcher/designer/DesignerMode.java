package com.lykeke.launcher.designer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 设计器编辑态状态机（domain 层，纯状态、不落盘、不碰 View）。
 *
 * <p>只管三件事：
 * <ol>
 *   <li><b>在不在编辑态</b>——决定 {@link DesignerController} 是立即落盘还是攒到退出时统一落盘；</li>
 *   <li><b>当前选中哪块磁贴</b>——方向键上下选择的落点，边界由本类钳制，越界不改选中态；</li>
 *   <li><b>回滚快照</b>——进入编辑态时复制一份清单，取消编辑时原样还回去。</li>
 * </ol>
 *
 * <p><b>按模式分快照</b>：进入编辑态时一并记下当时编辑的是哪个模式（{@link #mode()}），
 * 退出时由控制器拿这份模式号把快照还回同一个清单。控制器据此拒绝编辑中途切模式，
 * 回滚点不会串到另一个模式的清单上。
 *
 * <p>为什么把这三件事从 {@link DesignerController} 里分出来：控制器负责「清单 + 存储」，
 * 状态机负责「编辑态 + 选中 + 回滚」，两块各自可以单测，也避免控制器里混一堆模式判断。
 * 快照存的是不可变的 {@link TileConfig}，浅拷贝即可，不会出现改一处带歪两处的情况。
 */
public final class DesignerMode {

    /** 空清单的回滚点 / 无选中时的占位，复用同一份不可变空表。 */
    private static final List<TileConfig> NONE = Collections.emptyList();

    private boolean editing;

    /** 当前选中下标；-1 表示没有选中（非编辑态或清单为空）。 */
    private int selectedIndex = -1;

    /** 进入编辑态时的清单快照；非编辑态恒为空表。 */
    private List<TileConfig> snapshot = NONE;

    /** 进入编辑态时编辑的模式；非编辑态无意义，退出后归 {@link IDesignerController#MODE_WALLPAPER}。 */
    private int mode = IDesignerController.MODE_WALLPAPER;

    /**
     *
     * <p><b>为什么快照必须带页号</b>：三页各是一份独立清单，回滚时若只记模式不记页，
     * 用户在第 2 页取消编辑会把第 0 页的清单还回去——两页内容当场互换。
     * 因此页号与模式一样属于「这次编辑的对象」，跟着快照一起记。
     */
    private int page = DesignerPages.PAGE_FIRST;

    /** 当前是否处于编辑态。 */
    public boolean isEditing() {
        return editing;
    }

    /** 进入编辑态时编辑的模式；非编辑态返回上次编辑的模式。 */
    public int mode() {
        return mode;
    }

    /** 进入编辑态时编辑的页号；非编辑态返回上次编辑的页（差距表 #116）。 */
    public int page() {
        return DesignerPages.normalizePage(page);
    }

    /**
     * 进入编辑态并记下回滚快照（模式 + 页号一起记）。
     *
     * <p>已在编辑态时不覆盖回滚点（重复进入必须回滚到最初那份），返回 false。
     *
     * 浅拷贝整份清单就把它们一起记住了，取消编辑时原样还回去。
     *
     * @param current  当前清单，可为 null（视为空清单）
     * @param editMode 本次编辑的模式，取值见 {@link IDesignerController#MODE_WALLPAPER} 等
     * @param editPage 本次编辑的页号，取值见 {@link DesignerPages}
     * @return true 表示本次真的进入了编辑态
     */
    public boolean enter(List<TileConfig> current, int editMode, int editPage) {
        if (editing) {
            return false;
        }
        snapshot = current == null ? NONE : new ArrayList<TileConfig>(current);
        mode = editMode;
        page = DesignerPages.normalizePage(editPage);
        editing = true;
        selectedIndex = snapshot.isEmpty() ? -1 : 0;
        return true;
    }

    /**
     * 进入编辑态并记下回滚快照（页号按第 0 页记，等价于
     * {@link #enter(List, int, int)} 传 {@link DesignerPages#PAGE_FIRST}）。
     *
     * @param current  当前清单，可为 null（视为空清单）
     * @param editMode 本次编辑的模式
     * @return true 表示本次真的进入了编辑态
     */
    public boolean enter(List<TileConfig> current, int editMode) {
        return enter(current, editMode, DesignerPages.PAGE_FIRST);
    }

    /**
     * 进入编辑态并记下回滚快照（模式按壁纸模式记，等价于
     * {@link #enter(List, int)} 传 {@link IDesignerController#MODE_WALLPAPER}）。
     *
     * @param current 当前清单，可为 null（视为空清单）
     * @return true 表示本次真的进入了编辑态
     */
    public boolean enter(List<TileConfig> current) {
        return enter(current, IDesignerController.MODE_WALLPAPER);
    }

    /**
     * 退出编辑态。
     *
     * @param save true 表示保留本次编辑；false 表示放弃
     * @return save 为 false 且确实退出了编辑态时返回回滚快照（调用方用它覆盖清单）；
     *         其余情况返回 null
     */
    public List<TileConfig> leave(boolean save) {
        if (!editing) {
            return null;
        }
        editing = false;
        selectedIndex = -1;
        List<TileConfig> rollback = save ? null : snapshot;
        snapshot = NONE;
        return rollback;
    }

    /** 当前选中下标；没有选中返回 -1。 */
    public int selectedIndex() {
        return selectedIndex;
    }

    /**
     * 选中指定下标的磁贴。
     *
     * @param index 目标下标，0 起
     * @param count 清单长度
     * @return true 表示选中态确实变了；非编辑态或下标越界返回 false
     */
    public boolean select(int index, int count) {
        if (!editing || index < 0 || index >= count || index == selectedIndex) {
            return false;
        }
        selectedIndex = index;
        return true;
    }

    /**
     * 按方向步进选中项（方向键上下选磁贴）。
     *
     * @param direction 正数向后、负数向前
     * @param count     清单长度
     * @return 步进后的选中下标；已在边界时原地不动，返回原下标
     */
    public int step(int direction, int count) {
        // select 自带边界钳制：越界时选中态不变，直接返回原下标
        select(selectedIndex + direction, count);
        return selectedIndex;
    }
}
