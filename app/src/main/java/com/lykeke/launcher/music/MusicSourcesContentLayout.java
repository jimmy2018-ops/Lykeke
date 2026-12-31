package com.lykeke.launcher.music;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.LinearLayout;

import com.lykeke.launcher.ui.PagePanelStyle;

/**
 * 音乐服务器页内容层容器，承接页边距与底部可用区补偿。
 *
 * <p>沉浸窗口容器测量高取物理屏高（如 768px），而可用窗口高为
 * {@code DisplayMetrics.heightPixels}（如 720px）。两者相差的高度会让权重
 * ScrollView 多分走这部分空间，把下方第三方音源输入框推到可用区底边之外。
 *
 * <p>测量前把这段差值折进本容器底部内边距：权重区分到可用窗口口径下的高度，
 * 第三方音源输入框完整落在可用区内；外层玻璃底与页边距基础值保持原样。
 */
public class MusicSourcesContentLayout extends LinearLayout {

    /** XML 基础底内边距（px）；首次测量时缓存，避免重复累加补偿。 */
    private int baseBottomPadding = -1;

    public MusicSourcesContentLayout(Context context) {
        super(context);
    }

    public MusicSourcesContentLayout(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public MusicSourcesContentLayout(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        if (baseBottomPadding < 0) {
            baseBottomPadding = getPaddingBottom();
        }
        PagePanelStyle.applyUsableBottomPadding(this, baseBottomPadding, heightMeasureSpec);
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }
}
