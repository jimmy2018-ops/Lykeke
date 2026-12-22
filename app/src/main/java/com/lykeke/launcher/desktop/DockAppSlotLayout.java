package com.lykeke.launcher.desktop;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 *
 * <hr>
 * <p><b>补的是什么</b>：用户裁决「Dock 上没装的应用<b>整格隐藏</b>，剩下的紧挨着排」。
 * 于是「哪一格上屏」不再等于「清单里有几格」，而多了一层判定。这层判定一旦散到
 * {@link DockAppSlotRow} 的 rebind、{@link DockBarView} 的宽度计算、拖拽换位的下标映射
 * 三处各写一遍，就会出现「隐藏了但宽度没还回去」「拖拽换错格」这类只有用户能发现的分叉。
 * 因此规则本体收在这里，只有一份。
 *
 * <p><b>两种「取不到图标」必须分开</b>（派单 §2.1）：
 * <table>
 *   <tr><td>应用未安装（{@code NameNotFoundException}）</td><td>{@link AppIcons.Slot#installed()} 为 false</td><td><b>隐藏</b></td></tr>
 *   <tr><td>已安装但取不到图标</td><td>installed 为 true、icon 为 null</td><td><b>不隐藏</b>，回落通用轮廓</td></tr>
 *   <tr><td>未配置的格</td><td>item 为 null</td><td>不建格（保持既有 GONE）</td></tr>
 * </table>
 * 第二行是关键：装了应用却看不见比看见一个灰轮廓更糟，所以只有「确实没装」才隐藏。
 *
 * <p><b>宽度的唯一算法</b>：一格宽 × 可见格数。可见格数为 0 时宽度也是 0，
 * Dock 的媒体宽格自动把这段空间接走（{@link DockRowLayout} 的「一格吃剩余」），
 * 因此不会留下一条空白带。
 */
final class DockAppSlotLayout {

    private DockAppSlotLayout() {
    }

    /**
     * 这一格要不要整格隐藏。
     *
     * @param item 配置项，可为 null（未配置）
     * @param slot 该配置项的解析结果，可为 null（视为不可用）
     * @return true 表示整格不上屏
     */
    static boolean isHidden(AppItem item, AppIcons.Slot slot) {
        if (item == null || isBlank(item.getPackageName())) {
            return true;
        }
        // 只有「明确未安装」才隐藏；已安装但没图标要继续显示（继续画通用轮廓）
        return slot == null || !slot.installed();
    }

    /**
     * 按清单算出「该上屏的那几格」在清单里的下标（按原顺序，最多 {@code maxCells} 个）。
     *
     * <p>隐藏的格不占位，所以返回的下标会跳号；跳号正是「自动收拢」的数据形态，
     * 视图层只按这个数组建格，中间不会留空洞。
     *
     * @param items        完整配置清单（含未安装项），可为 null
     * @param maxCells     本段最多几格
     * @param uninstalled  未安装项的包名集合，可为 null（表示都已安装）
     * @return 上屏项在清单里的下标；没有时为空数组
     */
    static int[] visibleIndices(List<AppItem> items, int maxCells, Collection<String> uninstalled) {
        if (items == null || items.isEmpty() || maxCells <= 0) {
            return new int[0];
        }
        int[] picked = new int[Math.min(maxCells, items.size())];
        int size = 0;
        for (int i = 0; i < items.size() && size < picked.length; i++) {
            AppItem item = items.get(i);
            if (item == null || isBlank(item.getPackageName())) {
                continue;
            }
            if (uninstalled != null && uninstalled.contains(item.getPackageName())) {
                continue;
            }
            picked[size++] = i;
        }
        if (size == picked.length) {
            return picked;
        }
        int[] trimmed = new int[size];
        System.arraycopy(picked, 0, trimmed, 0, size);
        return trimmed;
    }

    /**
     * 可见格数夹到本段上限。
     *
     * @param visibleCount 实际要显示的格数
     * @param maxCells     本段最多几格
     */
    static int cellsOf(int visibleCount, int maxCells) {
        return Math.max(0, Math.min(visibleCount, Math.max(0, maxCells)));
    }

    /**
     * 拖拽换位后的完整清单：{@code order} 里的下标按新顺序排在前，其余项按原顺序接在后面。
     *
     * <p><b>为什么不能直接存「可见项」</b>：隐藏的是显示、不是配置（派单 §2.4）。
     * 若抬手时把可见项当成新清单整份落盘，未安装的应用与排在 2 格之后的第 3、4 项
     * 就被当成「用户删了这一格」冲掉了——重装回来也回不来。这里保证配置项只换位、不丢项。
     *
     * @param items 完整清单，可为 null
     * @param order 上屏项的下标（按新顺序），可为 null
     * @return 重排后的完整清单（长度与入参一致）
     */
    static List<AppItem> reorder(List<AppItem> items, int[] order) {
        List<AppItem> out = new ArrayList<AppItem>();
        if (items == null) {
            return out;
        }
        List<Integer> placed = new ArrayList<Integer>();
        if (order != null) {
            for (int index : order) {
                if (index >= 0 && index < items.size() && !placed.contains(index)) {
                    out.add(items.get(index));
                    placed.add(index);
                }
            }
        }
        for (int i = 0; i < items.size(); i++) {
            if (!placed.contains(i)) {
                out.add(items.get(i));
            }
        }
        return out;
    }

    /**
     * 应用段该占多宽：一格宽 × 可见格数。
     *
     * <p>全部未安装时返回 0——那一段不占宽，省下的宽度按 {@link DockRowLayout} 的规则
     * 回到媒体宽格，不会空成一条白带。
     *
     * @param cellWidth 一格宽（px）
     * @param cells     可见格数
     * @param maxCells  本段最多几格
     */
    static int rowWidthPx(int cellWidth, int cells, int maxCells) {
        return Math.max(0, cellWidth) * cellsOf(cells, maxCells);
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
