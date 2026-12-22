package com.lykeke.launcher.floatball;

import android.content.Context;

import com.lykeke.launcher.domain.ISettingsStore;
import com.lykeke.launcher.domain.SettingsStores;

/**
 * 悬浮球落点与复位策略（数据编排层，不碰窗口、不碰触摸）。
 *
 * <p><b>为什么要有本类</b>：{@code FloatBallService} 已经背着窗口、菜单、无障碍三件事，
 * 再塞进「读落盘 / 夹边界 / 写落盘」会让它越过 500 行红线；而这三件事本身是纯配置读写，
 * 与 Service 生命周期无关，抽出来后能单独测（{@code FloatBallAnchorTest}）。</p>
 *
 * <p><b>落盘只走既有出口</b>：{@link ISettingsStore} + {@link SettingsStores}（domain 层），
 * 不自己开 {@code SharedPreferences}（架构 §1.2 红线），写入实现内部是 {@code commit()}，
 * 车机熄火即断电也不会丢位置。</p>
 *
 * <p><b>存的是「归一化千分比」而不是像素</b>：车机可能在 1024×600 与 1280×720 之间换屏，
 * 也可能被分辨率变更改成别的尺寸。存像素的话换屏后球要么偏一半屏幕、要么直接跑出屏；
 * 存比例后换屏只需按新尺寸重算，落点仍停在同一相对位置。千分比是 {@link ISettingsStore}
 * 只提供整型 / 字符串原语下的取舍：0..1000 落在 1024 宽屏上误差不到 1 像素，够用，
 * 且不必为浮点数去改 domain 契约。</p>
 *
 * <p><b>一次写入一个键</b>：两个轴拼成一个字符串，{@code commit()} 只跑一次——
 * 车机熄火断电时不会出现「x 写进去了、y 还是旧值」的半截落点。</p>
 *
 * 不会发现球突然换了地方。</p>
 */
final class FloatBallAnchor {

    /** 落盘键：格式 {@code "x千分比,y千分比"}，两段都在 0..1000。 */
    static final String KEY_ANCHOR = "float_ball_anchor";
    /** 千分比上限：比例 1.0。 */
    private static final int SCALE = 1000;
    /** 千分比分隔符。 */
    private static final char SEPARATOR = ',';

    private final ISettingsStore store;
    private final FloatBallGeometry bounds;

    /**
     * @param context 任意 Context；用于取进程级设置存取口
     * @param bounds  当前屏幕的可落点区间（已含状态栏 / 导航栏内缩）
     */
    FloatBallAnchor(Context context, FloatBallGeometry bounds) {
        this.store = context == null ? null : SettingsStores.get(context);
        this.bounds = bounds;
    }

    /**
     * 读出上次落点，换算成当前屏幕的像素坐标。
     *
     * @param edge 从未拖过时的默认边距（像素），用于右上角落点
     * @return 落点；从未拖过或落盘内容不可解析时返回右上角
     */
    FloatBallAnchor.Position load(int edge) {
        int[] ratio = parse(store == null ? null : store.getString(KEY_ANCHOR, null));
        if (ratio == null) {
            return resetPosition(edge);
        }
        return place(ratio[0], ratio[1]);
    }

    /**
     * 右上角落点：菜单里的「复位」与首次启动都用它。
     *
     * <p><b>为什么不是 {@code (maxX, minY)}</b>：那两个是「气泡紧贴屏幕右上角」，
     * 而本类之前（第 26~30 轮）气泡一直停在距右上角 {@code edge} 的位置。
     * 复位如果贴死边角，用户会觉得球被挪到了从没去过的地方。所以默认落点保留
     * 原来那点边距，与旧行为逐像素一致。</p>
     *
     * @param edge 默认边距（像素）：距右边缘与距顶边各留这么多
     * @return 右上角落点（已夹进可落点区间）
     */
    FloatBallAnchor.Position resetPosition(int edge) {
        int gap = Math.max(edge, 0);
        return new FloatBallAnchor.Position(
                bounds.clampX(bounds.maxX() - gap), bounds.clampY(bounds.minY() + gap));
    }

    /**
     * 把一次拖动的像素落点落盘（立即 {@code commit()}）。
     *
     * @param x 窗口左上角 x（未经夹取，内部会先夹）
     * @param y 窗口左上角 y（未经夹取）
     */
    void save(int x, int y) {
        if (store == null) {
            return;
        }
        int perMilleX = perMille(bounds.clampX(x), bounds.minX(), bounds.maxX());
        int perMilleY = perMille(bounds.clampY(y), bounds.minY(), bounds.maxY());
        store.putString(KEY_ANCHOR, perMilleX + String.valueOf(SEPARATOR) + perMilleY);
    }

    /** 清掉落点，下次读到就走右上角。 */
    void clear() {
        if (store != null) {
            store.remove(KEY_ANCHOR);
        }
    }

    /** 千分比 → 当前屏幕像素；比例本身也夹进 0..1，坏值不会把球送到屏外。 */
    private FloatBallAnchor.Position place(int perMilleX, int perMilleY) {
        return new FloatBallAnchor.Position(
                bounds.clampX(toPixels(perMilleX, bounds.minX(), bounds.maxX())),
                bounds.clampY(toPixels(perMilleY, bounds.minY(), bounds.maxY())));
    }

    /** 像素 → 0..1000；区间长度为 0（极小屏）时退回 0，不产生「除零」落盘。 */
    private static int perMille(int value, int min, int max) {
        int span = max - min;
        if (span <= 0) {
            return 0;
        }
        return Math.round(clamp(value - min) * (float) SCALE / span);
    }

    private static int clamp(int value) {
        return Math.min(Math.max(value, 0), SCALE);
    }

    /**
     * 解析 {@code "x,y"}；任何一段缺失、非数字或越界都返回 null（整条作废），
     * 不做「x 用得上就先用 x」的部分采用——半截落点比默认右上角更让人困惑。
     *
     * <p>包内可见是为了单测直接打这条解析：落盘内容被写坏时能否干净退化，
     * 是「球会不会消失」的唯一防线，不能只在模拟器上碰运气。</p>
     *
     * @param raw 落盘内容；允许 null
     * @return {@code {x千分比, y千分比}}；不可解析时 null
     */
    static int[] parse(String raw) {
        if (raw == null) {
            return null;
        }
        int comma = raw.indexOf(SEPARATOR);
        if (comma <= 0 || comma >= raw.length() - 1) {
            return null;
        }
        Integer x = toPerMille(raw.substring(0, comma));
        Integer y = toPerMille(raw.substring(comma + 1));
        if (x == null || y == null) {
            return null;
        }
        return new int[]{x, y};
    }

    /**
     * 千分比 → 当前屏幕像素（与 {@link #load()} 同一套换算，包内可见供单测）。
     *
     * @param ratio 0..1000
     * @param min   可落点下限
     * @param max   可落点上限
     * @return 像素坐标
     */
    static int toPixels(int ratio, int min, int max) {
        int span = max - min;
        if (span <= 0) {
            return min;
        }
        return min + Math.round(clamp(ratio) * (float) span / SCALE);
    }

    /** 单个千分比；越界或非数字返回 null。 */
    private static Integer toPerMille(String text) {
        try {
            int value = Integer.parseInt(text.trim());
            if (value < 0 || value > SCALE) {
                return null;
            }
            return value;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** 一个落点（窗口左上角像素坐标）。 */
    static final class Position {

        private final int x;
        private final int y;

        Position(int x, int y) {
            this.x = x;
            this.y = y;
        }

        int x() {
            return x;
        }

        int y() {
            return y;
        }
    }
}
