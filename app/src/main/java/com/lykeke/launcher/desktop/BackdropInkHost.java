package com.lykeke.launcher.desktop;

import android.view.View;
import android.widget.TextView;

/**
 * 壁纸字色的取样接线：把「时钟 / 日期占哪块矩形」交给壁纸底座，把测出的底亮度交回时钟。
 *
 * <p><b>为什么单独成类</b>：{@link WallpaperModeView} 已经贴着 500 行红线，而这块逻辑自带
 * 两件事——算文字区域（要知道视图树坐标，只有宿主知道）与转发结果（要知道谁在画字）。
 * 抽出来既不跨层也不新增状态，宿主只留一行 {@code inkHost = new BackdropInkHost(...)}。
 *
 * <p><b>为什么不整图平均</b>：壁纸是风景、树、水这类有大面积明暗差的照片。整图平均会把
 * 「左上角一片深树林」和「右下角一片高光水面」掺成一个中间值，于是压在深树林上的浅字
 * 被判成「底挺亮、该用深字」——那等于没修。这里只框住两行字实际覆盖的那块矩形。
 *
 * <p><b>分层</b>：本类只读视图的几何位置、只搬一个亮度数字，不判色（判据在
 * {@code daynight/InkOnBackdrop}）、不采样（采样在 {@code wallpaper/WallpaperView}）、
 * 不持有任何色值。
 */
final class BackdropInkHost {

    private final View treeRoot;
    private final WallpaperBackdropView backdrop;
    private final WallpaperClock clock;
    private final TextView clockView;
    private final TextView dateView;

    /** 最近一次收到的日夜档：只在采不到底亮度时作兜底口径，与全站其余上色点同源。 */
    private int dayNightMode;

    BackdropInkHost(View treeRoot, WallpaperBackdropView backdrop, WallpaperClock clock,
                    TextView clockView, TextView dateView, int dayNightMode) {
        this.treeRoot = treeRoot;
        this.backdrop = backdrop;
        this.clock = clock;
        this.clockView = clockView;
        this.dateView = dateView;
        this.dayNightMode = dayNightMode;
    }

    /**
     * 把区域提供者与结果接收者接到壁纸底座。只有本类知道字摆在哪儿，因此接线也在这里。
     */
    void bind() {
        if (backdrop == null || clock == null) {
            return;
        }
        backdrop.bindInkSampling(new WallpaperBackdropView.InkRegionProvider() {
            @Override
            public int[] inkRegion(int viewWidth, int viewHeight) {
                return textRegion(viewWidth, viewHeight);
            }
        }, new WallpaperBackdropView.InkSampler() {
            @Override
            public void onBackdropLuminance(double luminance) {
                clock.setBackdropLuminance(luminance, dayNightMode);
            }
        });
    }

    /**
     * 日夜档变了：兜底路径按档选色，档变了兜底色也得跟着变。
     *
     * @param mode {@code DayNightHelper} 的 0 日 / 1 夜 / -1 未判定
     */
    void setDayNightMode(int mode) {
        this.dayNightMode = mode;
    }

    /**
     * 请底座重算一次。布局跑完才知道该测哪块矩形，宿主在 {@code onLayout} 后调它。
     */
    void resample() {
        if (backdrop != null) {
            backdrop.requestInkResample();
        }
    }

    /**
     * 时钟与日期两行字在壁纸底座坐标系里的包围盒。
     *
     * <p>两行纵向相连、横向同一起点，取两者的并集就正好是「压在壁纸上的那撮字」：
     * 既覆盖两行的笔画，又不会把大卡行、Dock、大片天空一起算进平均。
     *
     * <p>布局还没测量完（宽或高为 0，或有视图没挂上）时返回 null，
     * 底座据此走兜底色，<b>不拿编出来的区域去采样</b>。
     *
     * @return {@code {left, top, right, bottom}}；取不到有效区域返回 null
     */
    private int[] textRegion(int viewWidth, int viewHeight) {
        int[] clockRect = boundsInBackdrop(clockView);
        int[] dateRect = boundsInBackdrop(dateView);
        if (clockRect == null || dateRect == null) {
            return null;
        }
        int left = Math.min(clockRect[0], dateRect[0]);
        int right = Math.max(clockRect[2], dateRect[2]);
        int top = Math.min(clockRect[1], dateRect[1]);
        int bottom = Math.max(clockRect[3], dateRect[3]);
        if (right <= left || bottom <= top) {
            return null;
        }
        return new int[]{
                Math.max(0, left), Math.max(0, top),
                Math.min(viewWidth, right), Math.min(viewHeight, bottom)};
    }

    /**
     * 某个子视图在壁纸底座坐标系里的左上 / 右下。
     *
     * <p>两者是同一棵树的分支：各自把左上角累加到共同根，再相减即得相对偏移。
     *
     * @return {@code {left, top, right, bottom}}；视图未测量或不在同一棵树下时返回 null
     */
    private int[] boundsInBackdrop(View view) {
        if (view == null || view.getWidth() <= 0 || view.getHeight() <= 0) {
            return null;
        }
        int[] mine = locationInRoot(view);
        int[] base = locationInRoot(backdrop);
        if (mine == null || base == null) {
            return null;
        }
        int left = mine[0] - base[0];
        int top = mine[1] - base[1];
        return new int[]{left, top, left + view.getWidth(), top + view.getHeight()};
    }

    /** 视图左上角在共同根里的坐标：沿 parent 一路累加，到顶（或到根）为止。 */
    private int[] locationInRoot(View view) {
        int x = 0;
        int y = 0;
        View node = view;
        while (node != null && node != treeRoot) {
            x += node.getLeft();
            y += node.getTop();
            node = node.getParent() instanceof View ? (View) node.getParent() : null;
        }
        return node == treeRoot ? new int[]{x, y} : null;
    }
}
