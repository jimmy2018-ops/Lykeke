package com.lykeke.launcher.music;

import android.content.Context;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import com.lykeke.launcher.R;

/**
 * 桌面音乐卡片上的「来源切换片」（UI 表现层）。
 *
 * <p><b>为什么从卡片里搬出来</b>：卡片本来就有封面 / 歌词 / 三键 / 日夜上色四块职责，
 * 纯代码已到 352 行。这一片自己就是闭环的三件事——把当前来源写成文字、把点按转成
 * 一次 {@link CardSourceCycle#cycle()}、把结果说一句人话——与卡片的渲染没有交集。
 *
 * <p><b>只管这张片，不管播放</b>：真正换源在 {@link MusicSourceHost} 的实现里，
 * 顺序判定在 {@link CardSourceCycle} 里。本类一句播放器的话都不说，
 * 与 {@link SourceChip} / {@link MusicSourceBar} 的「只管摆，不管动作」同一条分工。
 *
 * <p><b>两套输入都通</b>：{@code setOnClickListener} 同时把 {@code clickable} 打开，
 * Android 的 {@code View.onKeyDown} 会把确认键 / ENTER 转成 {@code performClick()}，
 * 于是方向键走到片上按确认，效果与手指点它完全一样（与卡片歌词热区同一套做法）。
 */
public final class CardSourceChip {

    private final TextView view;
    /** 来源循环编排；为 null 时片上什么也不做（未接线的安全降级）。 */
    private CardSourceCycle cycle;

    /**
     * @param view 布局里的来源片（{@code tv_music_card_source}）；为 null 时所有方法都是空操作
     */
    public CardSourceChip(TextView view) {
        this.view = view;
    }

    /**
     * 挂上切源出口并刷一次文字。
     *
     * @param host 真正换源的对象；null 时片上不动作
     */
    public void bind(MusicSourceHost host) {
        cycle = host == null ? null : new CardSourceCycle(host);
        if (view == null) {
            return;
        }
        refresh();
        view.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggle();
            }
        });
    }

    /**
     * 用系统报来的正在播放包名校准当前项。
     *
     * <p>桌面上同时在响的可能是用户在别的入口换过去的来源（Dock、全屏页、直接点了别人的应用），
     * 卡片自己记的那一份会过期。播放态是系统真值，片上文字必须跟它对上。
     *
     * @param playingPackage {@code NowPlaying.pkg}，可空
     */
    public void syncFromPlaying(String playingPackage) {
        if (cycle == null || playingPackage == null || playingPackage.trim().isEmpty()) {
            return;
        }
        cycle.syncFromPlaying(playingPackage);
        refresh();
    }

    /** 日夜档换字色（浅色卡片上要压深，夜间恢复亮字）。 */
    public void applyTextColor(int color) {
        if (view != null) {
            view.setTextColor(color);
        }
    }

    /** 切一次并提示结果。 */
    private void toggle() {
        if (cycle == null || view == null) {
            return;
        }
        CardSourceCycle.Result result = cycle.cycle();
        if (result.switched) {
            refresh();
            toast(string(R.string.music_card_source_switched, labelOf(result.option)));
            return;
        }
        if (result.pending) {
            // （声音也还在原来那一档），只给一句「正在连接」，让用户知道按下去了。
            toast(view.getContext().getString(R.string.music_radio_connecting));
            return;
        }
        String reason = result.reason.isEmpty()
                ? string(R.string.music_card_source_single, "") : result.reason;
        toast(string(R.string.music_card_source_failed, reason));
    }

    /** 把当前来源的文字刷到片上。 */
    private void refresh() {
        if (view != null && cycle != null) {
            view.setText(labelOf(cycle.current()));
        }
    }

    /** 来源条目的人话名字。 */
    private String labelOf(MusicSourceOption option) {
        Context context = view.getContext();
        if (option == null) {
            return context.getString(R.string.music_card_source_switch);
        }
        if (option.kind == MusicSourceOption.Kind.CLOUD) {
            return context.getString(R.string.music_source_cloud);
        }
        if (option.kind == MusicSourceOption.Kind.RADIO) {
            return context.getString(R.string.music_source_radio);
        }
        return context.getString(R.string.music_source_local);
    }

    private String string(int resId, String arg) {
        return view.getContext().getString(resId, arg);
    }

    /** 提示一句；车机上 Toast 也可能因窗口令牌失效抛异常，绝不让它把卡片带崩。 */
    private void toast(String text) {
        try {
            Toast.makeText(view.getContext(), text, Toast.LENGTH_SHORT).show();
        } catch (RuntimeException ignored) {
            // 静默：提示失败不影响切源本身
        }
    }
}
