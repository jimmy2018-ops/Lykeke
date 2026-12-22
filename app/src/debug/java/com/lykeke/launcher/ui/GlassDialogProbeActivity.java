package com.lykeke.launcher.ui;

import android.os.Bundle;
import android.view.View;
import android.widget.FrameLayout;

import com.lykeke.launcher.R;
import com.lykeke.launcher.desktop.ImmersiveActivity;
import com.lykeke.launcher.theme.ThemeApplier;
import com.lykeke.launcher.daynight.DayNightHelper;

/**
 * 玻璃浮层（{@link GlassDialog}）两枚按钮的主 / 次层级**取证页**
 * （<b>仅 debug 源集</b>，不进 release）。
 *
 * <p><b>为什么需要这个页</b>：
 * 「主按钮实心墨色 + 次按钮描边」，但生产路径上这个浮层要
 * 「音乐页 → 分享歌词」或「最近任务页 → 清空列表」两步才点得到，
 * 而模拟器上曲库扫不出歌，那两条路都走不通——
 * 没有这张取证页就拍不到改后的两枚按钮。
 *
 * <p><b>怎么做到「不伪造」</b>：
 * <ul>
 *   <li>弹的是<b>真的 {@link GlassDialog}</b>（生产同一个类，同一份
 *       {@link GlassDialog#show} 入口）；</li>
 *   <li>底图是<b>真的壁纸</b>（铺 {@code R.drawable.splash_background}），
 *       所以玻璃面底下真的压着图，不是纯色底；</li>
 *   <li>日夜档走 {@link ThemeApplier#onDayNightChanged}——全站切档的唯一入口，
 *       与生产同一条链。</li>
 * </ul>
 *
 * <p><b>启动</b>：
 * <pre>
 * adb shell am start -n com.lykeke.launcher/.ui.GlassDialogProbeActivity --es mode night
 * adb shell am start -n com.lykeke.launcher/.ui.GlassDialogProbeActivity --es mode day
 * </pre>
 */
public class GlassDialogProbeActivity extends ImmersiveActivity {

    /** 档位选择：day / night。 */
    private static final String EXTRA_MODE = "mode";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        boolean night = "night".equals(getStringExtra(EXTRA_MODE, "night"));

        FrameLayout root = new FrameLayout(this);
        // 底图：真的内置壁纸（生产桌面用的同一批图），玻璃面底下压着它。
        root.setBackgroundResource(R.drawable.wallpaper_preset_2);
        setContentView(root);

        applyMode(night);

        // 真浮层：生产同一个 GlassDialog，同一个 show() 入口。
        root.post(new Runnable() {
            @Override
            public void run() {
                new GlassDialog(GlassDialogProbeActivity.this).show(
                        getString(R.string.music_recent_clear_confirm_title),
                        getString(R.string.music_recent_clear_confirm_message, 3),
                        getString(R.string.cancel),
                        getString(R.string.music_recent_clear_confirm_ok),
                        new Runnable() {
                            @Override
                            public void run() {
                                finish();
                            }
                        });
            }
        });
    }

    /**
     * 切到日间档 / 夜间档（实拍要两套）。
     *
     * <p>走 {@link ThemeApplier#onDayNightChanged}——那是全站切档的<b>唯一</b>入口
     * （与 {@code GlassProbeActivity} 同一口径）。
     */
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
        return value == null || value.trim().isEmpty() ? fallback : value.trim();
    }
}
