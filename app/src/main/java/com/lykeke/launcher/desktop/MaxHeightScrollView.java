package com.lykeke.launcher.desktop;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.ScrollView;

/**
 * 有最大高度上限的 ScrollView（ui 层，纯布局约束）。
 *
 * <p><b>为什么需要它</b>：快捷菜单有 14 行入口，内容高度约 940dp，而目标车机竖屏逻辑高度
 * 只有 384dp（1280×768@320dpi）或 600dp（1080×600@160dpi）。不限高时面板会把后几行
 * 内容约 480dp，384dp 那档会把座椅档位与说明裁到屏外。
 *
 * <p><b>为什么不用 {@code android:maxHeight}</b>：ScrollView 与 LinearLayout 一样，
 * <b>不认</b> {@code android:maxHeight} 这个属性——它是 TextView / ImageView 才有的。
 * {@link #onMeasure} 把高度夹住。
 *
 * {@code WindowManager} 悬浮窗（窗口高 {@code WRAP_CONTENT}）时，父容器给的是
 * <b>UNSPECIFIED</b>，子内容按自己想要的 480dp 量出来，夹高逻辑根本没轮上。
 *
 * {@code super.onMeasure} 就返回，理由写的是「页面整体高度已定，尊重它」。但快捷菜单面板
 * 写的正是 {@code match_parent}：父容器给 EXACTLY(384dp)，于是 346dp 的上限<b>从没生效过</b>，
 * 现在 EXACTLY 也照夹，口径统一收到 {@link MaxHeightMeasure}，不再各写一套。
 */
public class MaxHeightScrollView extends ScrollView {

    /** 高度上限（像素）。0 表示不限制。 */
    private int maxHeightPx;

    public MaxHeightScrollView(Context context) {
        super(context);
    }

    public MaxHeightScrollView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public MaxHeightScrollView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    /**
     * 设高度上限。
     *
     * @param maxHeightPx 上限像素；≤0 表示不限制
     */
    public void setMaxHeight(int maxHeightPx) {
        if (this.maxHeightPx == maxHeightPx) {
            return;
        }
        this.maxHeightPx = maxHeightPx;
        requestLayout();
    }

    /** 当前高度上限（像素）；0 表示不限制。装机核对用。 */
    public int maxHeight() {
        return maxHeightPx;
    }

    /**
     * 先按「最多这么高」量一次，量出来超过上限就压到上限、多出来的靠滚动。
     *
     * <p>夹高口径见 {@link MaxHeightMeasure#capOf}：AT_MOST / UNSPECIFIED 取上限，
     * EXACTLY 只有<b>超过上限</b>时才夹——两者都比上限小的时候本来就该按父容器的来。
     */
    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int cap = MaxHeightMeasure.capOf(maxHeightPx, heightMeasureSpec);
        if (cap == MaxHeightMeasure.NO_CAP) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
            return;
        }
        super.onMeasure(widthMeasureSpec, MaxHeightMeasure.heightSpecFor(cap, heightMeasureSpec));
        // 内容比上限矮就保持内容高度；比上限高就压到上限，多出来的靠滚动
        if (MaxHeightMeasure.overflows(getMeasuredHeight(), cap)) {
            setMeasuredDimension(getMeasuredWidth(), cap);
        }
    }
}
