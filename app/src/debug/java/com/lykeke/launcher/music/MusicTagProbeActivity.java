package com.lykeke.launcher.music;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import com.lykeke.launcher.R;
import com.lykeke.launcher.desktop.ImmersiveActivity;
import com.lykeke.launcher.dlna.DeviceDescription;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

/**
 * 「编辑标签」页 + 「投屏设备」浮层的**取证页**（<b>仅 debug 源集</b>，不进 release）。
 *
 * <p><b>干什么</b>：把真 {@link MusicTagEditPageView} 与真 {@link MusicCastPanel}
 * 摆出来，让项目经理在模拟器上真机截「编辑标签页（空 / 有值 / 保存成功 / 失败）」
 * 与「投屏浮层三态」那些屏。
 *
 * <p><b>怎么做到「不伪造」</b>：
 * <ul>
 *   <li>页面是**真的** {@link MusicTagEditPageView}——自己判四态、自己铺行、
 *       自己按档上色；</li>
 *   <li>标签是**真的** {@code Id3Writer} 写的（先在应用私有目录造一个带 ID3 的
 *       真 MP3，页面读的是它）；</li>
 *   <li>保存也是**真的** {@code Id3Writer.write}，成功 / 失败由真结果决定，
 *       不手工改状态行；</li>
 *   <li>投屏浮层是**真的** {@link MusicCastPanel}，三态由**真的**
 *       {@link MusicCastHost} 回调驱动（设备列表用假设备注入，
 *       因为模拟器上同网段没有真的 DLNA 渲染器）。</li>
 * </ul>
 *
 * <p><b>为什么必须在 debug 源集</b>：它只为验收存在，用户侧不该有入口。
 *
 * <p>启动：
 * <pre>
 * adb shell am start -n com.lykeke.launcher/.music.MusicTagProbeActivity \
 *     --es page tag --es state empty --es mode day
 * adb shell am start -n com.lykeke.launcher/.music.MusicTagProbeActivity \
 *     --es page tag --es state filled --es mode night
 * adb shell am start -n com.lykeke.launcher/.music.MusicTagProbeActivity \
 *     --es page cast --es state scanning --es mode day
 * </pre>
 */
public class MusicTagProbeActivity extends ImmersiveActivity {

    /** 页面选择：tag（编辑标签页）/ cast（投屏浮层）。 */
    private static final String EXTRA_PAGE = "page";

    /** 状态选择：empty / filled / saved / failed / scanning / found / none。 */
    private static final String EXTRA_STATE = "state";

    /** 档位选择：day / night。 */
    private static final String EXTRA_MODE = "mode";

    /** 当前是不是夜间档。 */
    private boolean nightMode;

    /** 取证用的那首歌（真的文件路径）。 */
    private LocalSong song;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String page = getStringExtra(EXTRA_PAGE, "tag");
        String state = getStringExtra(EXTRA_STATE, "empty");
        applyMode(getStringExtra(EXTRA_MODE, "day"));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        // 底按档换：页面本体走玻璃，玻璃底下是什么就透出什么——
        // 取证页没有壁纸，就用页根底色（白 / 黑）当那层底。
        root.setBackgroundColor(getResources().getColor(isNightMode()
                ? R.color.sg_page_bg_night : R.color.sg_page_bg_day));

        View content = null;
        if ("cast".equals(page)) {
            content = castPanel(state);
        } else if ("vehicle".equals(page)) {
            content = vehicleCard(state);
        } else if ("music".equals(page)) {
            content = musicPage(state);
        } else {
            content = tagPage(state);
        }
        if (content != null) {
            content.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
            root.addView(content);
        }
        setContentView(root);
    }

    // ---------------- 音乐页（投屏那一枚按钮） ----------------

    /**
     * 音乐页那一屏（**投屏按钮在左侧竖轨里**）。
     *
     * <p><b>走真的 {@link MusicPageView}</b>：它自己 inflate 布局、自己按档上色，
     * 竖轨里那四项（曲库 / 队列 / <b>投屏</b> / 分享歌词）就在布局里。
     */
    private View musicPage(String state) {
        MusicPageView page = new MusicPageView(this);
        if ("casting".equals(state)) {
            // 投屏中那一档：把「投屏」按钮改成「停止投屏」+ 强调底
            // （与生产路径 {@code MusicCastEntry#applyButtonLook(true)} 同一口径）。
            //
            // 要从竖轨里取（{@code MusicPageView#actionRailItem}）。
            android.widget.TextView cast = page.actionRailLabel(MusicPageActionRail.ITEM_CAST);
            if (cast != null) {
                cast.setText(R.string.music_cast_stop);
                cast.setBackgroundResource(com.lykeke.launcher.ui.SoftGlassScheme.accentSoftRes(
                        isNightMode() ? 1 : 0));
            }
        }
        return page;
    }

    // ---------------- 车辆状态卡（海拔那一行） ----------------

    /**
     * 车辆状态卡那一屏（海拔是它的第八行）。
     *
     * <p><b>走真的 {@link VehicleCardView}</b>：八行读数由它自己排，
     * 海拔那一行由 {@link VehicleCardView#setAltitude} 灌进去。
     * 「有数据」那一档灌的是**真的** {@code AltitudeReading}；
     * 「无数据」那一档灌 {@code AltitudeReading#UNAVAILABLE}——
     * 那一行于是显示「—」（**不是 0 米**）。
     */
    private View vehicleCard(String state) {
        com.lykeke.launcher.desktop.VehicleCardView card =
                new com.lykeke.launcher.desktop.VehicleCardView(this);
        card.setDayNightMode(isNightMode()
                ? com.lykeke.launcher.daynight.DayNightHelper.MODE_NIGHT
                : com.lykeke.launcher.daynight.DayNightHelper.MODE_DAY);
        if ("value".equals(state)) {
            card.setAltitude(com.lykeke.launcher.altitude.AltitudeReading.fromGps(1234.6, 0L));
        } else {
            card.setAltitude(com.lykeke.launcher.altitude.AltitudeReading.UNAVAILABLE);
        }
        return card;
    }

    // ---------------- 编辑标签页 ----------------

    /** 编辑标签页那一屏。 */
    private View tagPage(String state) {
        song = sampleSong();
        MusicTagEditPageView view = new MusicTagEditPageView(this, song,
                new MusicTagEditPageView.Host() {
                    @Override
                    public void onClosed() {
                        finish();
                    }

                    @Override
                    public void onTagScanned() {
                        // 探针页没有真曲库，不用刷。
                    }
                });
        if ("filled".equals(state) || "saved".equals(state) || "failed".equals(state)) {
            view.postDelayed(new Runnable() {
                @Override
                public void run() {
                    fillFields();
                }
            }, 300);
        }
        if ("saved".equals(state)) {
            view.postDelayed(new Runnable() {
                @Override
                public void run() {
                    view.save();
                }
            }, 900);
        }
        if ("failed".equals(state)) {
            view.postDelayed(new Runnable() {
                @Override
                public void run() {
                    view.save();
                }
            }, 900);
            // 失败那一屏：把文件删掉后再保存 → 真失败
            view.postDelayed(new Runnable() {
                @Override
                public void run() {
                    deleteFile();
                    view.save();
                }
            }, 1600);
        }
        return view;
    }

    /** 灌三个输入框（真的 {@link android.widget.EditText#setText}）。 */
    private void fillFields() {
        View title = findViewById(R.id.et_music_tag_title);
        View artist = findViewById(R.id.et_music_tag_artist);
        View album = findViewById(R.id.et_music_tag_album);
        if (title instanceof android.widget.EditText) {
            ((android.widget.EditText) title).setText("晴天");
        }
        if (artist instanceof android.widget.EditText) {
            ((android.widget.EditText) artist).setText("周杰伦");
        }
        if (album instanceof android.widget.EditText) {
            ((android.widget.EditText) album).setText("叶惠美");
        }
    }

    /** 把那个文件删掉（制造「写盘失败」那一态）。 */
    private void deleteFile() {
        if (song != null && song.path != null) {
            new File(song.path).delete();
        }
    }

    // ---------------- 投屏浮层 ----------------

    /**
     * 投屏浮层那一屏（三态）。
     *
     * <p><b>走真的 Dialog 承载</b>：生产路径是 {@code MusicCastEntry} 弹一个自绘玻璃
     * Dialog（宽 = 屏宽 × 0.62，居中）。取证页若把面板直接塞进页面根，
     * 拍到的就不是那一个浮层（它会贴到屏幕左边），因此这里照生产那样弹 Dialog。
     *
     * <p><b>为什么不用 {@code MusicCastEntry}</b>：那一类需要一个真的 {@link MusicPageView}
     * （它要取当前曲、要那枚「投屏」按钮）。取证页不铺整个音乐页——
     * 模拟器上扫不出曲库，音乐页的当前曲恒为空，拍不到设备行以外的东西。
     * 这里直接用 {@link MusicCastPanel} + 与生产**同一套**的 Dialog 承载代码。
     */
    private View castPanel(String state) {
        final MusicCastHost host = new MusicCastHost(this, null);
        final MusicCastPanel panel = new MusicCastPanel(this, host, new MusicCastPanel.Host() {
            @Override
            public void onClosed() {
                finish();
            }

            @Override
            public void onDevicePicked(DeviceDescription.Device device) {
                // 取证页不真的投（模拟器上同网段没有 DLNA 渲染器）。
            }

            @Override
            public void onStopCast() {
                // 同上。
            }
        });
        panel.attach(host);
        panel.setNight(isNightMode());
        applyCastState(panel, state);
        showPanelDialog(panel);
        // 面板本体不进页面树：它住在 Dialog 里（生产路径就是这样）。
        return null;
    }

    /**
     * 把面板放进一个自绘玻璃 Dialog（与生产路径的承载同一套结构）。
     *
     * @param content 面板本体
     */
    private void showPanelDialog(View content) {
        boolean night = isNightMode();
        // 浮层**背后**那一层：桌面（壁纸模式）那一屏就是玻璃 + 白/黑底。
        // 取证页没有壁纸，用页根底色当那层底（与音乐页取证同一口径）。
        android.widget.FrameLayout shell = new android.widget.FrameLayout(this);
        shell.setBackgroundColor(getResources().getColor(night
                ? R.color.sg_page_bg_night : R.color.sg_page_bg_day));
        android.graphics.drawable.Drawable glass = com.lykeke.launcher.ui.PageGlassSurface.build(
                content, night, com.lykeke.launcher.ui.PageGlassSurface.blurredBaseFor(content));
        if (glass != null) {
            content.setBackground(glass);
        }
        android.widget.FrameLayout.LayoutParams lp = new android.widget.FrameLayout.LayoutParams(
                Math.round(getResources().getDisplayMetrics().widthPixels * 0.62f),
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                android.view.Gravity.CENTER);
        shell.addView(content, lp);
        android.app.Dialog dialog = new android.app.Dialog(this);
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        dialog.setContentView(shell);
        dialog.setCancelable(true);
        android.view.Window window = dialog.getWindow();
        if (window != null) {
            window.setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT);
            // **窗口底必须透明**（与生产路径同一句）：Dialog 窗口默认带一层不透明的
            // windowBackground（主题里的 @color/bg），它会把整个浮层窗口填成一块灰板。
            window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(
                    android.graphics.Color.TRANSPARENT));
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setDimAmount(0.30f);
        }
        dialog.show();
    }

    /**
     * 把浮层推到某一态。
     *
     * <p><b>走真的回调口</b>（{@link MusicCastPanel} 实现的 {@code MusicCastHost.Listener}），
     * 不去改它内部的控件——那样拍到的就不是真界面。
     *
     * <p><b>设备列表为什么是空的</b>：模拟器上同网段没有真的 DLNA 渲染器，
     * 而 {@code DeviceDescription.Device} 的构造器在 {@code dlna} 包里（页面看不到）。
     * 因此「找到 N 台」那一档拍的是**真面板 + 空列表 + 真文案**，
     * 设备行本身需要一台真的渲染器才能验（见结论里的「未做项」）。
     */
    private void applyCastState(MusicCastPanel panel, String state) {
        final Handler main = new Handler(Looper.getMainLooper());
        if ("scanning".equals(state)) {
            panel.onDiscoveringChanged(true);
            return;
        }
        main.postDelayed(new Runnable() {
            @Override
            public void run() {
                panel.onDevicesChanged(java.util.Collections.<
                        DeviceDescription.Device>emptyList());
            }
        }, 300);
    }

    // ---------------- 造数据 ----------------

    /**
     * 造一首歌：真的写一个带 ID3 标签的 MP3（标签由**真的** {@code Id3Writer} 写）。
     *
     * @return 那首歌
     */
    private LocalSong sampleSong() {
        File dir = getFilesDir();
        File file = new File(dir, "probe-song.mp3");
        writeProbeMp3(file);
        return new LocalSong(1L, "晴天", "周杰伦", "叶惠美", 269000L,
                file.getAbsolutePath(), file.length());
    }

    /**
     * 写一个最小 MP3：先写一段音频字节，再用**真的** {@code Id3Writer} 贴上标签。
     *
     * @param file 目标文件
     */
    private void writeProbeMp3(File file) {
        try {
            OutputStream out = new FileOutputStream(file);
            out.write(new byte[]{(byte) 0xFF, (byte) 0xFB, (byte) 0x90, (byte) 0x64,
                    0x00, 0x00, 0x00, 0x00});
            out.close();
        } catch (Exception e) {
            // 取证页：写不出就算了，页面会显示「文件不在了」那一态
        }
        com.lykeke.launcher.music.tag.Id3Tag tag =
                new com.lykeke.launcher.music.tag.Id3Tag("晴天", "周杰伦", "叶惠美", null);
        com.lykeke.launcher.music.tag.Id3Writer.write(file, tag,
                com.lykeke.launcher.music.tag.Id3Frames.V24);
    }

    // ---------------- 档位 ----------------

    /**
     * 切到日间档 / 夜间档（实拍要两套）。
     *
     * <p>走 {@code ThemeApplier#onDayNightChanged}——那是全站切档的**唯一**入口。
     */
    private void applyMode(String mode) {
        nightMode = "night".equals(mode);
        com.lykeke.launcher.theme.ThemeApplier applier =
                com.lykeke.launcher.theme.ThemeApplier.getInstance();
        if (applier == null) {
            return;
        }
        applier.onDayNightChanged(nightMode
                ? com.lykeke.launcher.daynight.DayNightHelper.MODE_NIGHT
                : com.lykeke.launcher.daynight.DayNightHelper.MODE_DAY);
    }

    /** 当前是不是夜间档。 */
    private boolean isNightMode() {
        return nightMode;
    }

    /** 取一个字符串参数（没有就用兜底值）。 */
    private String getStringExtra(String key, String fallback) {
        String value = getIntent() == null ? null : getIntent().getStringExtra(key);
        return value == null || value.trim().isEmpty() ? fallback : value.trim();
    }
}
