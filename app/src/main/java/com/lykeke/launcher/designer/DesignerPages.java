package com.lykeke.launcher.designer;

import java.util.ArrayList;
import java.util.List;

/**
 * 设计器的分页模型（纯逻辑，零 Android import，差距表 #116）。
 *
 * <hr>
 * <p><b>补的是什么</b>：设计器原来只能编辑<b>一份</b>磁贴清单——壁纸模式一份、车辆模式一份，
 * {@code DesignerHost} 明确写着「地图模式不支持设计器」。本类补的是<b>分页</b>：
 * 桌面可以有多页，每页各有自己的一套卡片，用户在页间切换着摆。
 *
 * <p><b>本轮的分页口径（为什么这么定）</b>：
 * <ol>
 *   <li><b>页是「同一模式内的版面组」</b>，不是新的桌面模式。桌面三模式（壁纸 / 车辆 / 地图）
 *       表达「这一屏显示什么内容」，页表达「这套内容摆成几版」。两者正交：壁纸模式可以有
 *       三页版式、车辆模式也可以有三页，各算各的；</li>
 *   <li><b>页数固定为 {@link #MAX_PAGES}（3）</b>：车机屏幕一页一张卡带，再多的页
 *       用户得连按方向键才能翻到，收益不如成本。页数必须是一个有限的固定档；</li>
 *   <li><b>第 0 页就是原来的清单</b>：不新建落盘键、不迁移数据——老用户的 {@code designer_tiles_0}
 *       照旧是第 0 页，新增的页各占一个键 {@code designer_tiles_0_p1} 等。
 *       这样降级回老版本时，用户至少保住第 0 页的版式。</li>
 * </ol>
 *
 * <p><b>本类只算「第几页、键叫什么、翻页怎么走」</b>，读写仍由 {@link DesignerStore} 做。
 * 这样「分了页之后老配置还读得回来吗」这类问题可以在 JVM 单测里逐条断言。
 */
public final class DesignerPages {

    public static final int PAGE_FIRST = 0;

    /**
     * 页数上限。
     *
     * <p><b>为什么是 3</b>：车机底栏与方向键的翻页成本摆在那里——从第 1 页到第 3 页要按两次
     * 右键，再往后连按三次以上，用户就会以为是按坏了。三页是「够摆开」与「翻得动」的交点。
     */
    public static final int MAX_PAGES = 3;

    /** 落盘键的页后缀前缀：第 0 页没有后缀，第 N 页是 {@code _pN}。 */
    private static final String PAGE_SUFFIX = "_p";

    private DesignerPages() {
    }

    /**
     * 页号是否合法。
     *
     * @param page 页号，0 起
     * @return true 表示在 {@code [PAGE_FIRST, MAX_PAGES)} 之内
     */
    public static boolean isValidPage(int page) {
        return page >= PAGE_FIRST && page < MAX_PAGES;
    }

    /**
     * 把任意页号收敛到合法值（脏值兜底到第 0 页，不抛异常）。
     *
     * @param page 页号
     * @return 合法页号
     */
    public static int normalizePage(int page) {
        return isValidPage(page) ? page : PAGE_FIRST;
    }

    /**
     * 翻页：到底回绕。
     *
     * <p><b>为什么回绕而不是停在边界</b>：与槽位对话框同一口径——设计器里没有「翻不动就卡住」
     * 的理由，用户会以为按键坏了。回绕还能让「三页之间来回看」变成一件不用记方向的事。
     *
     * @param page      当前页
     * @param direction 正数向后、负数向前
     * @return 目标页；direction 为 0 时返回当前页
     */
    public static int step(int page, int direction) {
        int current = normalizePage(page);
        if (direction == 0) {
            return current;
        }
        int step = Integer.signum(direction);
        return Math.floorMod(current + step, MAX_PAGES);
    }

    /**
     * 某一页的落盘键。
     *
     * <p><b>第 0 页返回原键</b>（{@code DesignerController.keyOf(mode)}），
     * 所以老配置一个字节都不用迁移；第 1、2 页在键尾加 {@code _p1} / {@code _p2}。
     *
     * @param baseKey 模式的原落盘键，例如 {@code designer_tiles_0}
     * @param page    页号
     * @return 该页的键；baseKey 为 null 时返回 null（该模式不支持设计器）
     */
    public static String keyFor(String baseKey, int page) {
        if (baseKey == null) {
            return null;
        }
        int safe = normalizePage(page);
        return safe == PAGE_FIRST ? baseKey : baseKey + PAGE_SUFFIX + safe;
    }

    /**
     * 反解：一个落盘键属于哪一页。
     *
     * <p>给「扫描闪存里有哪些页有内容」这类诊断用；认不出后缀的键按第 0 页处理
     * （宁可多显示一页，也不要因为一个陌生键把用户的版式藏起来）。
     *
     * @param baseKey 模式的原落盘键
     * @param key     待判定的键
     * @return 页号，落在 {@code [0, MAX_PAGES)}
     */
    public static int pageOf(String baseKey, String key) {
        if (baseKey == null || key == null || !key.startsWith(baseKey)) {
            return PAGE_FIRST;
        }
        String tail = key.substring(baseKey.length());
        if (tail.isEmpty() || !tail.startsWith(PAGE_SUFFIX)) {
            return PAGE_FIRST;
        }
        try {
            return normalizePage(Integer.parseInt(tail.substring(PAGE_SUFFIX.length())));
        } catch (NumberFormatException e) {
            return PAGE_FIRST;
        }
    }

    /**
     * 全部页号（{@code [0, 1, 2]}），供界面遍历与单测断言。
     *
     * @return 新数组，长度为 {@link #MAX_PAGES}
     */
    public static int[] allPages() {
        int[] pages = new int[MAX_PAGES];
        for (int i = 0; i < MAX_PAGES; i++) {
            pages[i] = i;
        }
        return pages;
    }

    /**
     * 全部页的落盘键（第 0 页是原键，其余带后缀）。
     *
     * @param baseKey 模式的原落盘键
     * @return 与 {@link #allPages()} 等长的键数组；baseKey 为 null 时返回空表
     */
    public static List<String> keysFor(String baseKey) {
        List<String> keys = new ArrayList<String>(MAX_PAGES);
        if (baseKey == null) {
            return keys;
        }
        for (int page : allPages()) {
            keys.add(keyFor(baseKey, page));
        }
        return keys;
    }

    /**
     * 页的界面读数（如「第 2 / 3 页」）。
     *
     * @param page 页号
     * @return 一句读数；越界页号先收敛再读数
     */
    public static String describe(int page) {
        return "第 " + (normalizePage(page) + 1) + " / " + MAX_PAGES + " 页";
    }
}
