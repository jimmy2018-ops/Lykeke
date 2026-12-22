package com.lykeke.launcher.wallpaper;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;

import com.lykeke.launcher.R;

/**
 * 夜间壁纸遮罩（UI 表现层）：一块半透明纯色视图，压在视频画面上把亮度压下来。
 *
 * <p>只做两件事：显隐与不透明度。不读存储、不碰播放器、不认识日夜档——
 * 判定全在宿主 {@code WallpaperBackdropView} 里做一处。
 *
 * <p>老车机防护：
 * <ul>
 *   <li>隐藏用 {@code GONE} 而不是 {@code alpha=0}：不参与绘制也不占测量，少一次全屏合成；</li>
 *   <li>不可获焦、不可点击：绝不进焦点树，否则无触摸屏车机的方向键会被它吃掉；</li>
 *   <li>只切可见性、不加动画：解码 1080p 时再叠一层属性动画掉帧概率明显上升。</li>
 * </ul>
 */
public class WallpaperDimOverlay extends View {

    /**
     * 自身记录的显隐与不透明度。
     *
     * <p>不只依赖 {@link #getVisibility()} / {@link #getAlpha()} 读回：JVM 单测里
     * android 框架类是桩实现，字段不落值，状态断言必须读本类自己的字段。
     */
    private boolean dimmed;
    private float alphaFraction = 0.4f;

    public WallpaperDimOverlay(Context context) {
        this(context, null);
    }

    public WallpaperDimOverlay(Context context, AttributeSet attrs) {
        super(context, attrs);
        // 压暗纯色走 colors.xml 的 wallpaper_dim：黑色叠在视频上只会变暗、不会偏色。
        // context 为 null 是 JVM 单测的桩路径（不挂窗口，只验显隐与不透明度），
        // 此时没有资源表可查，底色留空——绘制路径不存在，不影响任何断言。
        if (context != null) {
            setBackgroundColor(context.getResources().getColor(R.color.wallpaper_dim));
        }
        setFocusable(false);
        setFocusableInTouchMode(false);
        setClickable(false);
        setVisibility(GONE);
    }

    /** 切换压暗：true 显示遮罩，false 直接摘出绘制与测量。 */
    public void setDim(boolean dim) {
        if (dimmed == dim) {
            return;
        }
        dimmed = dim;
        setVisibility(dim ? VISIBLE : GONE);
    }

    /** 设置不透明度，越界钳制到 0~1（防脏配置把画面压成纯黑或完全失效）。 */
    public void setAlphaFraction(float fraction) {
        float clamped = fraction < 0f ? 0f : (fraction > 1f ? 1f : fraction);
        alphaFraction = clamped;
        setAlpha(clamped);
    }

    /** 当前是否处于压暗态。 */
    public boolean isDimmed() {
        return dimmed;
    }

    /** 当前不透明度（0~1）。 */
    public float alphaFraction() {
        return alphaFraction;
    }
}
