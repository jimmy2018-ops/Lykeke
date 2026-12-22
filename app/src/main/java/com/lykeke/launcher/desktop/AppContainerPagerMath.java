package com.lykeke.launcher.desktop;

import android.view.KeyEvent;

/**
 * 「应用容器卡片」（方向 B）分页、容量、浮卡尺寸与旋钮连贯聚焦纯函数（UI 表现层）。
 *
 * <p>纯逻辑无 Android 运行时依赖，供底部横条、疏排分页浮卡与 JVM 单测共用同一份算式。
 */
public final class AppContainerPagerMath {

    /** 展开态网格固定列数：4 列。 */
    public static final int PAGE_COLUMNS = 4;

    /** 展开态网格固定行数：2 行。 */
    public static final int PAGE_ROWS = 2;

    /** 展开态每页容量：4 × 2 = 8 格。 */
    public static final int PAGE_CAPACITY = PAGE_COLUMNS * PAGE_ROWS;

    /** 闭合态最少/最多横排应用格数（避免过挤裁字或过度空旷）。 */
    public static final int COLLAPSED_MIN_SLOTS = 1;
    public static final int COLLAPSED_MAX_SLOTS = 6;

    /** 闭合态加载骨架格数。 */
    public static final int SKELETON_BAR_COUNT = 5;

    /** 展开浮卡宽度占桌面容器宽度的比例（84%）。 */
    public static final float FLOAT_WIDTH_RATIO = 0.84f;

    /** 旋钮导航落点类型：格内单元 / 收起钮 / 上一页钮 / 下一页钮 / 原地停留。 */
    public static final int MOVE_CELL = 0;
    public static final int MOVE_COLLAPSE = 1;
    public static final int MOVE_PREV_BTN = 2;
    public static final int MOVE_NEXT_BTN = 3;
    public static final int MOVE_STAY = 4;

    /**
     * 方向键移动目标：四种落点 + 目标页码 + 目标页内下标。
     *
     * <p>空态 / 错误态 / 加载态只有「主操作钮 + 收起钮」两站，不动点靠 {@link #MOVE_STAY}，
     * 因此壳层（{@link AppContainerFloatCardView}）永远不需要知道内容态里长什么样。
     */
    public static final FocusMove STAY = new FocusMove(MOVE_STAY, 0, 0);

    private AppContainerPagerMath() {
    }

    /** 一次方向键步进结果：目标类型 + 目标页码 + 目标页内下标。 */
    public static final class FocusMove {
        public final int kind;
        public final int page;
        public final int indexInPage;

        FocusMove(int kind, int page, int indexInPage) {
            this.kind = kind;
            this.page = page;
            this.indexInPage = indexInPage;
        }
    }

    /**
     * 计算闭合态横条中间可排多少个应用格（在保证每格 ≥ minSlotWidthPx 下尽量贴近 preferred）。
     */
    public static int collapsedSlotCount(int availableWidthPx, int preferredSlotWidthPx,
                                           int minSlotWidthPx, int gapPx) {
        if (availableWidthPx <= 0 || minSlotWidthPx <= 0) {
            return COLLAPSED_MIN_SLOTS;
        }
        int safeGap = Math.max(0, gapPx);
        int target = Math.max(minSlotWidthPx, preferredSlotWidthPx);
        int count = (availableWidthPx + safeGap) / (target + safeGap);
        if (count < COLLAPSED_MIN_SLOTS) {
            count = COLLAPSED_MIN_SLOTS;
        }
        while (count > COLLAPSED_MIN_SLOTS && collapsedSlotWidth(availableWidthPx, count, safeGap) < minSlotWidthPx) {
            count--;
        }
        return Math.min(count, COLLAPSED_MAX_SLOTS);
    }

    /** 屏幕放得下的格数上限：用来判定整排要不要横向滚。 */
    public static int collapsedVisibleCapacity(int availableWidthPx, int preferredSlotWidthPx,
                                               int minSlotWidthPx, int gapPx) {
        return collapsedSlotCount(availableWidthPx, preferredSlotWidthPx, minSlotWidthPx, gapPx);
    }

    /**
     * 计算闭合态每个应用格的等分实际宽度（px）：向下取整，少出来的零头不超到行外。
     */
    public static int collapsedSlotWidth(int availableWidthPx, int slotCount, int gapPx) {
        if (availableWidthPx <= 0 || slotCount <= 0) {
            return 0;
        }
        int safeGap = Math.max(0, gapPx);
        int usable = availableWidthPx - safeGap * (slotCount - 1);
        if (usable <= 0) {
            return 0;
        }
        return usable / slotCount;
    }

    /** 总页数：最少为 1 页。 */
    public static int pageCount(int totalItems) {
        if (totalItems <= 0) {
            return 1;
        }
        return (totalItems + PAGE_CAPACITY - 1) / PAGE_CAPACITY;
    }

    /** 钳制页码至 [0, pageCount - 1]。 */
    public static int clampPage(int page, int totalPages) {
        int count = Math.max(1, totalPages);
        if (page < 0) {
            return 0;
        }
        return Math.min(page, count - 1);
    }

    /** 指定页内实际包含的应用数量（最后一页可能不足 8 个）。 */
    public static int pageItemCount(int totalItems, int page) {
        if (totalItems <= 0 || page < 0) {
            return 0;
        }
        int start = page * PAGE_CAPACITY;
        if (start >= totalItems) {
            return 0;
        }
        return Math.min(PAGE_CAPACITY, totalItems - start);
    }

    /** 页内下标换算为全量清单下标。 */
    public static int globalIndex(int page, int indexInPage) {
        return Math.max(0, page) * PAGE_CAPACITY + Math.max(0, indexInPage);
    }

    /** 计算展开态浮卡宽度（容器宽的 84%）。 */
    public static int floatPanelWidth(int containerWidthPx) {
        if (containerWidthPx <= 0) {
            return 0;
        }
        return Math.round(containerWidthPx * FLOAT_WIDTH_RATIO);
    }

    /** 计算展开态浮卡高度：取期望高，并在矮屏上自动压限以绝不遮挡顶部时钟区。 */
    public static int floatPanelHeight(int containerHeightPx, int topSafePx,
                                       int bottomMarginPx, int preferredHeightPx) {
        if (containerHeightPx <= 0) {
            return preferredHeightPx;
        }
        int maxAllowed = containerHeightPx - Math.max(0, topSafePx) - Math.max(0, bottomMarginPx);
        if (maxAllowed <= 0) {
            return preferredHeightPx;
        }
        return Math.min(preferredHeightPx, maxAllowed);
    }

    /**
     * 展开浮卡首帧宽度：视图还没量到容器宽时先用屏宽铺出 84%，
     * 免得露出「先铺满、再跳到 84%」的一帧。
     */
    public static int floatPanelWidthFor(int containerWidthPx, int fallbackWidthPx) {
        int base = containerWidthPx > 0 ? containerWidthPx : fallbackWidthPx;
        return floatPanelWidth(base);
    }

    /**
     * 空态 / 错误态 / 加载态的方向键规则：只有「主操作钮」与「收起」钮两站，
     * 四个方向都在两站之间折返，绝不让焦点逃出浮卡落到壁纸模式底层。
     *
     * @return {@link #MOVE_COLLAPSE}（当前在主动作）或 {@link #MOVE_CELL}（当前在收起，回主动作）
     */
    public static FocusMove nextInStatus(int keyCode, boolean onPrimaryAction) {
        if (!isDpad(keyCode)) {
            return STAY;
        }
        return onPrimaryAction
                ? new FocusMove(MOVE_COLLAPSE, 0, 0)
                : new FocusMove(MOVE_CELL, 0, 0);
    }

    /** 是否为四个方向键之一。 */
    public static boolean isDpad(int keyCode) {
        return keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
                || keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN;
    }

    /**
     * 旋钮 / 方向键步进规则：
     * <ul>
     *   <li>{@code RIGHT}：同页逐格向后，页末自动翻到下一页第 0 格；</li>
     *   <li>{@code LEFT}：同页逐格向前，页首自动翻回上一页末格；</li>
     *   <li>{@code UP}：第一行上跳至「收起」按钮，第二行上移回第一行同列；</li>
     *   <li>{@code DOWN}：第一行下移至第二行同列（若缺项则贴末格或翻页按钮），第二行下移至翻页按钮。</li>
     * </ul>
     */
    public static FocusMove nextInGrid(int keyCode, int page, int indexInPage,
                                       int totalPages, int itemsOnPage) {
        if (itemsOnPage <= 0) {
            return new FocusMove(MOVE_COLLAPSE, clampPage(page, totalPages), 0);
        }
        int safePage = clampPage(page, totalPages);
        int safeIdx = Math.max(0, Math.min(indexInPage, itemsOnPage - 1));
        if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
            return moveRight(safePage, safeIdx, totalPages, itemsOnPage);
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            return moveLeft(safePage, safeIdx);
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            return moveUp(safePage, safeIdx);
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            return moveDown(safePage, safeIdx, totalPages, itemsOnPage);
        }
        return new FocusMove(MOVE_STAY, safePage, safeIdx);
    }

    private static FocusMove moveRight(int page, int idx, int totalPages, int itemsOnPage) {
        if (idx + 1 < itemsOnPage) {
            return new FocusMove(MOVE_CELL, page, idx + 1);
        }
        if (page + 1 < totalPages) {
            return new FocusMove(MOVE_CELL, page + 1, 0);
        }
        return new FocusMove(MOVE_STAY, page, idx);
    }

    private static FocusMove moveLeft(int page, int idx) {
        if (idx > 0) {
            return new FocusMove(MOVE_CELL, page, idx - 1);
        }
        if (page > 0) {
            return new FocusMove(MOVE_CELL, page - 1, PAGE_CAPACITY - 1);
        }
        return new FocusMove(MOVE_STAY, page, idx);
    }

    private static FocusMove moveUp(int page, int idx) {
        if (idx >= PAGE_COLUMNS) {
            return new FocusMove(MOVE_CELL, page, idx - PAGE_COLUMNS);
        }
        return new FocusMove(MOVE_COLLAPSE, page, idx);
    }

    private static FocusMove moveDown(int page, int idx, int totalPages, int itemsOnPage) {
        if (idx < PAGE_COLUMNS && itemsOnPage > PAGE_COLUMNS) {
            int below = Math.min(idx + PAGE_COLUMNS, itemsOnPage - 1);
            return new FocusMove(MOVE_CELL, page, below);
        }
        if (totalPages > 1) {
            int col = idx % PAGE_COLUMNS;
            int btn = col < PAGE_COLUMNS / 2 ? MOVE_PREV_BTN : MOVE_NEXT_BTN;
            return new FocusMove(btn, page, idx);
        }
        return new FocusMove(MOVE_STAY, page, idx);
    }
}
