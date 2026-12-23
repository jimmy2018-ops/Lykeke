package com.lykeke.launcher.music;

import android.database.Cursor;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.desktop.ImmersiveActivity;
import com.lykeke.launcher.desktop.DockAppPickerView;
import com.lykeke.launcher.desktop.WidgetPickerView;
import com.lykeke.launcher.drive.DriveModePageView;
import com.lykeke.launcher.task.TaskEditorView;
import com.lykeke.launcher.ui.HudScanPage;
import com.lykeke.launcher.wallpaper.WallpaperPickerView;

/**
 *
 * （<b>仅 debug 源集</b>，不进 release）。
 *
 * <p><b>干什么</b>：把真的七块页面（驾驶模式页 / 定时任务页 / 应用更新页 /
 * HUD 扫描弹层 / 应用选择弹层 / 小部件选择弹层 / 壁纸选择页）与真的音乐页
 * 摆出来，让项目经理在模拟器上实拍日/夜两档，逐像素量左右内边距 ≥24px。
 *
 * <p><b>为什么需要这个页</b>：
 * <ul>
 *   <li>这七屏在生产路径上分别藏在工具箱里 / 设置里 / Dock 浮层里，
 *       而且大部分要过能力门；模拟器上逐个点开既慢又可能点不到；</li>
 *   <li>音乐页的「有歌 + 有歌词」那一态在模拟器上验不了——
 *       模拟器扫不出曲库，
 *       所以「左栏封面 + 曲名 + 进度 + 控制」与「右栏歌词」在生产页上永远拍不到。</li>
 * </ul>
 *
 * <p><b>怎么做到「不伪造」</b>：
 * <ul>
 *   <li>七块页面全是<b>真的页面类</b>（自己 inflate、自己铺玻璃、自己按档上色）；</li>
 *   <li>音乐页是<b>真的 {@link MusicPageView}</b>；曲名 / 歌手 / 封面由页面自己的
 *       {@code onTrack} 回调灌进去（走的是生产那条回调口，不是手工改控件）；</li>
 *   <li>歌词也是<b>真的 {@code onLyric} 回调</b>灌进去的真歌词行
 *       （时间轴格式与 {@link LyricLine} 一致）。</li>
 * </ul>
 *
 * <p><b>
 * <ol>
 *   <li><b>窗口尺寸断言</b>：页面顶部打印实际的窗口尺寸与密度；
 *       不是 1280×768 / 160dpi 时，在最上面用醒目一行写明
 *       「取证窗口尺寸不符，本张图不作验收依据」——
 *。</li>
 *   <li><b>空曲库态可拍</b>：走 {@link MusicPageView#forceEmptyLibrary(boolean)}
 *       那条公开注入口，注入「本机曲库是空的」这一条<b>输入</b>，
 *       其余全走生产路径——空态块与「重新扫描曲库」按钮都是真的。</li>
 * </ol>
 *
 * <p><b>启动</b>：
 * <pre>
 * adb shell am start -n com.lykeke.launcher/.music.GlassProbeActivity \
 *     --es page music --es state song --es mode day
 * adb shell am start -n com.lykeke.launcher/.music.GlassProbeActivity \
 *     --es page music --es state nolyric --es mode day
 * adb shell am start -n com.lykeke.launcher/.music.GlassProbeActivity \
 *     --es page music --es state empty --es mode day
 * adb shell am start -n com.lykeke.launcher/.music.GlassProbeActivity \
 *     --es page drive --es mode night
 * adb shell am start -n com.lykeke.launcher/.music.GlassProbeActivity \
 *     --es page task --es mode day
 * adb shell am start -n com.lykeke.launcher/.music.GlassProbeActivity \
 *     --es page update --es mode day
 * adb shell am start -n com.lykeke.launcher/.music.GlassProbeActivity \
 *     --es page hudscan --es mode day
 * adb shell am start -n com.lykeke.launcher/.music.GlassProbeActivity \
 *     --es page apppicker --es mode day
 * adb shell am start -n com.lykeke.launcher/.music.GlassProbeActivity \
 *     --es page widgetpicker --es mode day
 * adb shell am start -n com.lykeke.launcher/.music.GlassProbeActivity \
 *     --es page wallpaper --es mode day
 * </pre>
 */
public class GlassProbeActivity extends ImmersiveActivity {

    /** 页面选择。 */
    private static final String EXTRA_PAGE = "page";
    /** 状态选择（音乐页专用）：song（有歌有词）/ nolyric（有歌没词）/ empty（空曲库）。 */
    private static final String EXTRA_STATE = "state";
    /** 档位选择：day / night。 */
    private static final String EXTRA_MODE = "mode";

    /** 取证窗口应有的尺寸（px）：1280×768 @ 160dpi（目标车机）。
     */
    private static final int EXPECTED_WIDTH = 1280;
    /** 取证窗口应有的高度（px）。 */
    private static final int EXPECTED_HEIGHT = 768;
    /** 取证窗口应有的密度（dpi）：目标车机是 160dpi（1dp = 1px）。 */
    private static final int EXPECTED_DENSITY = 160;

    /**
     * 「有歌词」那一档起播后跳到哪（毫秒）。
     *
     * <p>这首测试曲前奏 29 秒才出第一句词；停在 0:01 截图时当前行是空的，
     * 右栏看着像「歌词区坏了」。跳到 40 秒（第三句附近）才拍得到正在唱的那一句。
     */
    private static final int LYRIC_SAMPLE_MS = 40_000;

    /** 当前是不是夜间档。 */
    private boolean nightMode;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String page = getStringExtra(EXTRA_PAGE, "music");
        String state = getStringExtra(EXTRA_STATE, "song");
        applyMode(getStringExtra(EXTRA_MODE, "day"));

        // 根用 FrameLayout：页面**占满整屏**，尺寸自检条只叠在最上面一层。
        //
        // **为什么不能再用竖直 LinearLayout**：那样自检条会吃掉 25px 高度，
        // 页面本身只剩 1280×743——实拍量出来的两栏高度、页底留白全部比真实值小，
        // 而且「页面是不是铺满整屏」这件事当场失真。
        // 叠一层就没有这个问题：页面拿到的仍是整屏。
        FrameLayout root = new FrameLayout(this);
        // 底按档换：页面本体走玻璃，玻璃底下是什么就透出什么——
        // 取证页没有壁纸，就用页根底色（白 / 黑）当那层底。
        root.setBackgroundColor(getResources().getColor(isNightMode()
                ? R.color.sg_page_bg_night : R.color.sg_page_bg_day));

        View content = buildPage(page, state);
        if (content != null) {
            root.addView(content, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        //
        // 实拍图上不留任何多余像素）。
        root.addView(buildSizeBanner());
        setContentView(root);
    }

    /**
     * 尺寸自检条。
     *
     * <p><b>为什么必须有</b>：
     * （顶部残留调试浮层文字「PageOverlay #3: 1920x720, 160 dpi」、内容错位）——
     * 根因是取证页当时把真页面塞进了副屏容器。
     * 那一批图当时没人看出问题，还被当成了「布局本身坏」的证据。
     *
     * <p><b>现在这一条把判断钉死</b>：
     * <ul>
     *   <li>窗口是 1280×768 / 160dpi → 只印一行灰字说明当前窗口尺寸与密度；</li>
     *   <li>不是 → 顶部一行<b>醒目</b>的红底白字：
     *       「取证窗口尺寸不符，本张图不作验收依据」。</li>
     * </ul>
     * 任何一张图，只要顶部没有那行红字，就说明窗口是对的、可以作验收依据；
     * 反之直接作废，不必再回头猜。
     *
     * <p><b>量的是「窗口」不是「屏幕」</b>：{@code DisplayMetrics} 给出的是整个显示屏，
     * 而取证页的内容被系统栏（状态栏 / 导航栏）压掉了一截——
     *
     * 所以这里量的是 <b>DecorView 的实际尺寸</b>，它才是「这张图到底拍了多大一块」。
     *
     * @return 自检条那一行
     */
    private View buildSizeBanner() {
        final TextView banner = new TextView(this);
        banner.setTextSize(12f);
        banner.setPadding(8, 4, 8, 4);
        banner.setGravity(Gravity.CENTER);
        banner.setVisibility(View.GONE);
        final FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP);
        banner.setLayoutParams(params);
        // 量窗口要等一次布局：onCreate 里 decorView 的宽高还是 0，
        // 那时判出来的「0×0 不符」是假警报。
        banner.post(new Runnable() {
            @Override
            public void run() {
                View decor = getWindow() == null ? null : getWindow().getDecorView();
                int width = decor == null ? 0 : decor.getWidth();
                int height = decor == null ? 0 : decor.getHeight();
                int density = getResources().getDisplayMetrics().densityDpi;
                boolean ok = width == EXPECTED_WIDTH && height == EXPECTED_HEIGHT
                        && density == EXPECTED_DENSITY;
                if (ok) {
                    // 窗口对了就一条像素都不画：实拍图上不许留调试条
                    banner.setVisibility(View.GONE);
                    return;
                }
                banner.setText("取证窗口尺寸不符（" + width + "×" + height + " @ " + density
                        + "dpi，应为 " + EXPECTED_WIDTH + "×" + EXPECTED_HEIGHT + " @ "
                        + EXPECTED_DENSITY + "dpi），本张图不作验收依据");
                banner.setTextColor(Color.WHITE);
                banner.setBackgroundColor(Color.argb(0xFF, 0xC0, 0x00, 0x00));
                banner.setVisibility(View.VISIBLE);
            }
        });
        return banner;
    }

    /** 按参数造那一块页面。 */
    private View buildPage(String page, String state) {
        if ("music".equals(page)) {
            return musicPage(state);
        }
        if ("drive".equals(page)) {
            return new DriveModePageView(this, null);
        }
        if ("task".equals(page)) {
            return new TaskEditorView(this, null);
        }
        if ("update".equals(page)) {
            return new com.lykeke.launcher.desktop.UpdatePageView(this, null);
        }
        if ("hudscan".equals(page)) {
            // 扫描器传 null：那一档直接进「蓝牙不可用」失败态，不真的扫
            return new HudScanPage(this, null, null, null);
        }
        if ("apppicker".equals(page)) {
            return new DockAppPickerView(this, null, null);
        }
        if ("widgetpicker".equals(page)) {
            return new WidgetPickerView(this, null);
        }
        if ("wallpaper".equals(page)) {
            return new WallpaperPickerView(this);
        }
        return null;
    }

    // ---------------- 音乐页 ----------------

    /**
     * 音乐页那一屏（真 {@link MusicPageView} + 真 {@link MusicPageController}）。
     *
     * <p><b>三态</b>：
     * <ul>
     *   <li>{@code song}：有歌 + 有歌词（左右分栏两栏都有内容）；</li>
     *   <li>{@code nolyric}：有歌 + 没歌词（右栏显示那句人话）；</li>
     *   <li>{@code empty}：空曲库（左栏整块空态，右栏收起）。</li>
     * </ul>
     *
     * <p><b>怎么灌数据</b>：走**真的控制器**那条路——
     * {@code controller.playAt(下标)} 让它真的起播、真的去读歌词边车
     * （{@code .lrc}）、真的回调 {@code onTrack} / {@code onLyric}。
     * 页面那侧的回调口与生产完全一致——不是手工改控件的状态。
     *
     * <p><b>为什么用真控制器而不是手工灌回调</b>：手工灌 {@code onTrack} 会被
     * 页面自己的控制器扫盘结论覆盖（模拟器上扫不出曲库 → 它把「空曲库」发回来），
     * 拍出来的是空态而不是有歌那一态。走真控制器则由它自己扫、自己播、自己取词。
     *
     * <p><b>
     *，所以那一档不能靠「等它扫不到」。
     * 现在改成走 {@link MusicPageView#forceEmptyLibrary(boolean)}：
     * 只替换「本机曲库是空的」这一条<b>输入</b>，
     * 显隐判定、空态文案、那枚「重新扫描曲库」按钮、配色全是生产路径。
     */
    private View musicPage(String state) {
        final MusicPageController controller = new MusicPageController(this);
        final MusicPageView page = new MusicPageView(this, controller);
        page.post(new Runnable() {
            @Override
            public void run() {
                playFirst(controller, state, page);
            }
        });
        return page;
    }

    /**
     * 让真控制器起播一首（等它扫完曲库）。
     *
     * <p><b>「没歌词」那一档怎么办</b>：曲库里有几首没放边车 {@code .lrc} 的歌，
     * 真控制器读不到词就会回调空歌词表——那是**真的**「这首歌没有歌词」，
     * 不是手工改出来的状态。因此那一档挑一首**真的没有 {@code .lrc}** 的歌来播。
     *
     * @param controller 真控制器
     * @param state      取证态
     * @param page       真音乐页（空态那一档要往它注入空曲库快照）
     */
    private void playFirst(final MusicPageController controller, final String state,
                           final MusicPageView page) {
        if ("empty".equals(state)) {
            //，
            // 但曲库被判成「空的」——空态块亮、正在播放块收、右栏收起。
            page.forceEmptyLibrary(true);
        }
        controller.rescanLocalLibrary();
        // 等它扫完曲库（扫描在后台线程，扫完才拿得到曲目）
        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override
            public void run() {
                if ("empty".equals(state)) {
                    // 空态不播任何歌：注入已经让左栏换成空态块，
                    // 这里再起播只会把「正在播放」那一块又点亮。
                    return;
                }
                if ("nolyric".equals(state)) {
                    //
                    // 而那个路径**不一定在曲库里**（扫描器会滤掉太短 / 不合规的文件）——
                    // 交给 playQueuePath 时 select 返回 -1，于是整档变成「一首都没在放」，
                    // 实拍上左栏写「点一首歌开始播放」、右栏写「还没开始播放」，
                    // 与「有歌没词」根本不是一回事。
                    // 现在逐个试：起播成功（current() 非空）才算选中。
                    if (playFirstWithoutLyric(controller)) {
                        return;
                    }
                }
                if (controller.songCount() > 0) {
                    controller.playAt(0);
                    //
                    //
                    // **为什么必须跳**：这首歌前奏 29 秒才出第一句词，而起播后 1 秒截图
                    // 时当前行是空的——实拍上右栏只有「上一行 / 下一行」两句，
                    // 当前行整格是空白，看着像「歌词区坏了」。
                    // 跳到第 40 秒（第三句附近）才拍得到「正在唱的那一句」。
                    if ("song".equals(state)) {
                        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                            @Override
                            public void run() {
                                controller.seekTo(LYRIC_SAMPLE_MS);
                            }
                        }, 1500L);
                    }
                }
            }
        }, 2500L);
    }

    /**
     * 起播第一首「曲库里有、且真的没有边车歌词」的歌。
     *
     * <p><b>为什么不能只看 MediaStore</b>：曲库扫描会滤掉太短 / 不合规的文件，
     * 于是「MediaStore 里有」不等于「曲库里能播」。旧写法直接把 MediaStore 的路径
     * 交给 {@code playQueuePath}，曲库里没有这一首时它会静默返回，
     * 整档就变成「一首都没在放」——与「有歌没词」是两回事。
     *
     * <p>所以这里<b>逐个试</b>：起播后 {@code current()} 非空才算选中。
     * 挑的仍是<b>真的没有 {@code .lrc}</b> 的歌，控制器会真的回调空歌词表。
     *
     * @param controller 真控制器
     * @return true 表示真的起播了一首没词的歌
     */
    private boolean playFirstWithoutLyric(MusicPageController controller) {
        int count = controller.songCount();
        for (int i = 0; i < count; i++) {
            controller.playAt(i);
            LocalSong song = controller.current();
            if (song == null || song.path == null) {
                continue;
            }
            if (!LocalLyric.hasLyric(song.path)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 从 {@code MediaStore} 里找第一首没有边车歌词的歌。
     *
     * <p>挑出来的歌**真的**没有 {@code .lrc}，于是控制器会真的回调空歌词表——
     * 那是「真的没歌词」，不是手工改出来的状态。
     *
     * @return 曲目绝对路径；找不到时返回 null
     */
    private String firstSongPathWithoutLyric() {
        Cursor cursor = null;
        try {
            cursor = getContentResolver().query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    new String[]{MediaStore.Audio.Media.DATA},
                    null, null, null);
            if (cursor == null) {
                return null;
            }
            int idx = cursor.getColumnIndex(MediaStore.Audio.Media.DATA);
            while (idx >= 0 && cursor.moveToNext()) {
                String path = cursor.getString(idx);
                if (path != null && !path.isEmpty() && !LocalLyric.hasLyric(path)) {
                    return path;
                }
            }
        } catch (RuntimeException ignored) {
            // 模拟器侧媒体库可能不可用：按「没有这一档」处理
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        return null;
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
