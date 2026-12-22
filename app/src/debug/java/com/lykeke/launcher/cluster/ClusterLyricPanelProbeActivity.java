package com.lykeke.launcher.cluster;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.daynight.DayNightHelper;
import com.lykeke.launcher.desktop.ImmersiveActivity;
import com.lykeke.launcher.theme.ThemeApplier;
import com.lykeke.launcher.ui.WallpaperBlur;

/**
 * 仪表歌词面板（{@link ClusterLyricPanel}）的**取证页**（<b>仅 debug 源集</b>，不进 release）。
 *
 * <p><b>为什么需要这张页</b>：面板在生产路径上只挂在仪表盘副屏上，而副屏的判定
 * （{@link ClusterDisplayFinder#eligible}）在
 * 模拟器「模拟次要显示屏」造出来的 `Overlay #1` 正是 overlay 类型
 * 见 `ClusterDisplayFinder` 类注释）。本页仍然保留：它能在主屏上单独验面板的底 / 字 / 日夜档，
 * 不必依赖那块副屏是否存在。
 *
 * <p><b>怎么做到「不伪造」</b>：
 * <ul>
 *   <li>建的是<b>真的 {@link ClusterLyricPanel}</b>（生产同一个类、同一个构造器）；</li>
 *   <li>铺的底是<b>真的壁纸</b>（{@code R.drawable.wallpaper_preset_0}），且走生产同一条
 *       {@link WallpaperBlur#prepare} 预模糊链路——玻璃那三层底下真的压着图，不是纯色；</li>
 *   <li>歌词由面板自己的 {@link ClusterLyricPanel#render(String, float)} 写入，
 *       **与 {@code ClusterLyricOverlay#applyLine} 同一句**，不伪造内部状态；</li>
 *   <li>日夜档走 {@link ThemeApplier#onDayNightChanged}——全站切档的唯一入口。</li>
 * </ul>
 *
 * <p><b>尺寸与位置取副屏口径</b>：面板按 720×480（与模拟器 `Overlay #1` 副屏同宽高）
 * 横排居中、贴顶摆放，与 {@code ClusterLyricOverlay#layoutParams} 的
 * 「MATCH_PARENT 宽 + WRAP_CONTENT 高 + TOP」同一形态。
 *
 * <p><b>启动</b>（mode 取 day / night；lyric 取 line / none）：
 * <pre>
 * adb shell am start -n com.lykeke.launcher/.cluster.ClusterLyricPanelProbeActivity \
 *     --es mode day --es lyric line
 * </pre>
 */
public class ClusterLyricPanelProbeActivity extends ImmersiveActivity {

    /** 档位参数键：{@code day} / {@code night}。 */
    private static final String EXTRA_MODE = "mode";

    /** 歌词参数键：{@code line} 表示有歌词，{@code none} 表示无歌词。 */
    private static final String EXTRA_LYRIC = "lyric";

    /** 有歌词那一态用的歌词行（长句，能看出左右留白与擦除高亮）。 */
    private static final String SAMPLE_LINE = "穿过人山人海去看那未知的远方";

    /** 面板摆放宽度：与模拟器副屏 {@code Overlay #1} 的 720 一致。 */
    private static final int PANEL_WIDTH_PX = 720;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        boolean night = "night".equals(getStringExtra(EXTRA_MODE, "day"));
        boolean withLyric = !"none".equals(getStringExtra(EXTRA_LYRIC, "line"));

        FrameLayout root = backdropRoot();
        setContentView(root);
        applyMode(night);

        final ClusterLyricPanel panel = new ClusterLyricPanel(this);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                PANEL_WIDTH_PX, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        root.addView(panel, params);
        // 与 `ClusterLyricOverlay#applyLine` 同一个入口：有歌词给一句真文本 + 半程进度，
        // 无歌词给空串（那正是 `ClusterLyricSource` 取不到词时上报的值）。
        panel.render(withLyric ? SAMPLE_LINE : "", withLyric ? 0.62f : 0f);

        // 布局回来之后把面板的真实屏幕矩形打进日志：量像素的脚本必须用这个，
        // 不许自己按 dp 推算。
        root.post(new Runnable() {
            @Override
            public void run() {
                int[] origin = new int[2];
                panel.getLocationOnScreen(origin);
                android.util.Log.i("ClusterLyricProbe",
                        "panel rect=" + origin[0] + "," + origin[1] + " "
                                + panel.getWidth() + "x" + panel.getHeight()
                                + " hasBackground=" + (panel.getBackground() != null));
            }
        });
    }

    /**
     * 根容器：真壁纸铺满（走生产同一条 {@link WallpaperBlur#prepare}）。
     *
     * <p>面板的底是**别人的画面**（导航地图 / 车模 / 纯色），明暗完全不可控——
     * 取证页用出厂壁纸当那块「别人的画面」，是最接近车机上真实叠压关系的一张。
     */
    private FrameLayout backdropRoot() {
        FrameLayout root = new FrameLayout(this);
        Bitmap wallpaper = decodeWallpaper();
        if (wallpaper == null) {
            return root;
        }
        WallpaperBlur.prepare(wallpaper);
        ImageView backdrop = new ImageView(this);
        backdrop.setImageBitmap(wallpaper);
        backdrop.setScaleType(ImageView.ScaleType.CENTER_CROP);
        root.addView(backdrop, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return root;
    }

    /** 解出出厂壁纸并缩到 1/2（与 {@link WallpaperBlur} 的默认降采样档同口径）。 */
    private Bitmap decodeWallpaper() {
        try {
            Bitmap bitmap = BitmapFactory.decodeResource(
                    getResources(), R.drawable.wallpaper_preset_0);
            if (bitmap == null) {
                return null;
            }
            Bitmap scaled = Bitmap.createScaledBitmap(bitmap, 640, 384, true);
            if (scaled != bitmap) {
                bitmap.recycle();
            }
            return scaled;
        } catch (RuntimeException missing) {
            return null;
        }
    }

    /** 切到日间档 / 夜间档（实拍要两套）。 */
    private void applyMode(boolean night) {
        ThemeApplier applier = ThemeApplier.getInstance();
        if (applier == null) {
            return;
        }
        applier.onDayNightChanged(night ? DayNightHelper.MODE_NIGHT : DayNightHelper.MODE_DAY);
    }

    /** 取一个字符串参数（没有就用兜底值）。 */
    private String getStringExtra(String key, String fallback) {
        String value = getIntent() == null ? null : getIntent().getStringExtra(key);
        return value == null || value.isEmpty() ? fallback : value;
    }
}
