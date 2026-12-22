package com.lykeke.launcher.dockoverlay;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.lykeke.launcher.domain.MediaKeys;
import com.lykeke.launcher.music.NowPlaying;

/**
 * 悬浮 Dock 播放控制三键的取证页（<b>仅 debug 源集</b>，不进 release）。
 *
 * <p><b>它解决什么问题</b>：API 19 模拟器里没有任何媒体会话，{@code PlayingListener.current()}
 * 永远为 null，所以「有媒体时三键长什么样」在设备上走不到；只靠单测就没有一张真实渲染证据。
 *
 * <p><b>它不伪造数据链路</b>：本页把一份<b>测试用</b> {@link NowPlaying} 值对象直接交给
 * {@link DockOverlayMediaState#of(NowPlaying)}，之后仍然是生产同一个 {@link DockOverlayRow}
 * 自己去问 {@code controlsAvailable()}、自己 {@code bind} 控制组、自己画图标。
 * 图上写死「测试数据」角标，任何人一眼能看出这不是真播放；本页只在 debug 包存在，
 * 不写任何落盘、不发任何广播。
 *
 * <p><b>四段对照</b>：①有媒体 + 在播（暂停图标）②有媒体 + 暂停（播放图标）
 * ③有媒体 + 播放态未知（合一图标）④无媒体（三键整组不出现，只剩占位）。
 * 每段日夜两档各画一次，与 {@code DockOverlayWindow#applyCurrentStyle} 同一条调用顺序。
 *
 * <p>启动：{@code adb shell am start -n com.lykeke.launcher/.dockoverlay.DockOverlayMediaProbeActivity}
 */
public class DockOverlayMediaProbeActivity extends Activity {

    /** 调试日志标签：用于在 logcat 里抓 DOWN/UP 两条实据。 */
    private static final String TAG = "DockMediaProbe";

    /** 测试用播放信息：歌名与歌手都造得出来，但只是值对象，不来自任何真实会话。 */
    private static final String TEST_TITLE = "测试歌名";
    private static final String TEST_ARTIST = "测试歌手";

    /**
     * 抓本应用自己发出去的 {@code ACTION_MEDIA_BUTTON}：<b>只做取证，不做任何播放控制</b>。
     *
     * <p>录音机的做法与真实链路完全一致——{@code domain/MediaKeys} 发的是
     * {@code sendOrderedBroadcast(ACTION_MEDIA_BUTTON, EXTRA_KEY_EVENT)}，本页注册同一个
     * action 的接收器就能逐条看到 DOWN / UP。这条日志是「三键真的发出了媒体键」的实据。
     */
    private final BroadcastReceiver mediaProbe = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            KeyEvent event = intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
            if (event == null) {
                return;
            }
            String action = event.getAction() == KeyEvent.ACTION_DOWN ? "DOWN" : "UP";
            Log.i(TAG, "media key " + action + " code=" + event.getKeyCode());
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(24, 8, 24, 8);
        root.setBackgroundColor(Color.parseColor("#2B3038"));

        addCase(root, "① 有媒体 · 在播（三键中间画暂停）", Boolean.TRUE, false);
        addCase(root, "② 有媒体 · 已暂停（三键中间画播放）", Boolean.FALSE, false);
        addCase(root, "③ 有媒体 · 播放态未知（三键中间画合一）", null, false);
        addCase(root, "④ 无媒体（三键整组不出现，只剩占位）", Boolean.TRUE, true);

        // ⑤ 三键真的发媒体键：宿主接的是既有 MediaKeys.next()，点中间以外的键同理。
        // 这一段是 B3「点下一首 → 日志里看到 KEYCODE_MEDIA_NEXT 的 DOWN/UP」那条实据的来源。
        root.addView(caption("⑤ 点「下一首」→ 真的发 MediaKeys.next()（本页不伪造广播）"));
        root.addView(wiredRow());

        android.widget.ScrollView scroller = new android.widget.ScrollView(this);
        scroller.addView(root);
        setContentView(scroller);

        // 只在调试页注册：真机上这一段不存在（debug 源集不进 release）
        registerReceiver(mediaProbe, new IntentFilter(Intent.ACTION_MEDIA_BUTTON));
    }

    /**
     * ⑤ 的活线一行：宿主真的转 {@link MediaKeys#next(Context)}。
     *
     * <p>与生产唯一差别是宿主实现：生产里由 {@code DockOverlayService} 调 {@code MediaKeys} 并复位
     * 倒计时，本页直接调 {@code MediaKeys}——中间那一层「点了哪个动作」的映射（
     * {@link DockOverlayMediaControls#ACTION_NEXT}）仍然走真实代码。
     */
    private android.view.View wiredRow() {
        DockOverlayPlate plate = new DockOverlayPlate(this);
        plate.setPadding(20, 6, 20, 6);
        plate.applyStyle(DockOverlayStyle.STYLE_SEMI, true);
        DockOverlayRow row = new DockOverlayRow(this);
        row.bindSlots(null, null);
        row.bindClock(new java.util.Date());
        row.bindMedia(mediaState(false, Boolean.TRUE), new DockOverlayRow.Host() {
            @Override
            public void onAppSlotActivate(int index) {
                // 本页没有应用槽位
            }

            @Override
            public void onMediaAction(int action) {
                // 与 DockOverlayService#performMediaAction 同一份映射，只是不接控制器
                switch (action) {
                    case DockOverlayMediaControls.ACTION_NEXT:
                        MediaKeys.next(DockOverlayMediaProbeActivity.this);
                        break;
                    case DockOverlayMediaControls.ACTION_PREVIOUS:
                        MediaKeys.previous(DockOverlayMediaProbeActivity.this);
                        break;
                    default:
                        MediaKeys.playPause(DockOverlayMediaProbeActivity.this);
                        break;
                }
                Log.i(TAG, "dispatch action=" + action);
            }

            @Override
            public void onInteraction() {
                // 本页没有自动收回倒计时
            }

            @Override
            public void onHomeRequested() {
                // 探针页不跳回桌面
            }
        });
        row.applyNight(true);
        plate.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout holder = new LinearLayout(this);
        holder.setPadding(0, 2, 0, 6);
        holder.addView(plate);
        return holder;
    }

    @Override
    protected void onDestroy() {
        unregisterReceiver(mediaProbe);
        super.onDestroy();
    }

    /**
     * 一段对照：先日间档、后夜间档，两行同一份数据。
     *
     * <p>上下排而不是左右排：1280×768 的车机横屏里，两列各分到 600px 左右，
     * 一行「时间 + 歌名 - 歌手 + 三键」就要 700px 以上，左右排会把夜间那列压成一条缝
     * （本轮第一版实测就是这么废掉的）。
     *
     * @param noTrack true 时用真正的「无曲目」状态（④）
     * @param playing 播放态；{@code null} 表示未知
     */
    private void addCase(LinearLayout root, String label, Boolean playing, boolean noTrack) {
        DockOverlayMediaState state = mediaState(noTrack, playing);
        root.addView(caption(label));
        root.addView(row(state, false));
        root.addView(row(state, true));
    }

    /** 造一个播放状态：④ 用真正的「无曲目」，其余用测试数据。 */
    private static DockOverlayMediaState mediaState(boolean noTrack, Boolean playing) {
        if (noTrack) {
            return DockOverlayMediaState.none();
        }
        return DockOverlayMediaState.of(new NowPlaying(
                "com.example.music", TEST_TITLE, TEST_ARTIST, null, playing, 0L));
    }

    /**
     * 一段「底 + 一整行」，底与字传同一个 night：与生产
     * {@code DockOverlayWindow#applyCurrentStyle} 同一调用顺序。
     */
    private android.view.View row(DockOverlayMediaState state, boolean night) {
        DockOverlayPlate plate = new DockOverlayPlate(this);
        plate.setPadding(20, 6, 20, 6);
        plate.applyStyle(DockOverlayStyle.STYLE_SEMI, night);
        DockOverlayRow row = new DockOverlayRow(this);
        row.bindSlots(null, null);
        row.bindClock(new java.util.Date());
        // 宿主传 null：本页点三键不真的发媒体键（与设置页预览同一口径）
        row.bindMedia(state, null);
        row.applyNight(night);
        plate.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout holder = new LinearLayout(this);
        holder.setPadding(0, 2, 0, 6);
        holder.addView(plate);
        return holder;
    }

    private TextView caption(String text) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextColor(Color.parseColor("#9AA0B4"));
        view.setTextSize(12f);
        view.setGravity(Gravity.START);
        view.setPadding(0, 8, 0, 0);
        return view;
    }
}
