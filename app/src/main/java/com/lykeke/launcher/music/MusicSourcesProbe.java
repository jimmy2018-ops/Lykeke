package com.lykeke.launcher.music;

import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.View;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.music.source.JsonFetcher;
import com.lykeke.launcher.music.source.SourceConfig;
import com.lykeke.launcher.music.source.SourceProbe;
import com.lykeke.launcher.music.source.SourceUrl;
import com.lykeke.launcher.net.HttpFetcher;
import com.lykeke.launcher.ui.SoftGlassScheme;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;

/**
 *
 * <p><b>它管三件事</b>：
 * <ul>
 *   <li>「测试连接」那枚按钮（48dp、可获焦可点）；</li>
 *   <li>结果状态行的一枚 <b>4dp 状态点</b>（成功 {@code sg_status_ok} /
 *       失败 {@code sg_status_danger}）+ 一句人话；</li>
 *   <li>发一次探测请求（后台线程），结果切回主线程再显示。</li>
 * </ul>
 *
 * <p><b>为什么单独一个类</b>：{@code MusicSourcesPageView} 已经贴着 500 行纯代码门槛，
 * 而「测试连接」的三态、线程模型、状态点配色是一段与页面其余部分无关的话。
 *
 * <p><b>三态（§8.14.8）**：
 * <ul>
 *   <li><b>正在连接</b>：按钮<b>禁用</b>（防连点发两轮请求），状态行写「正在连接…」，
 *       <b>不画状态点</b>——正在连不是好也不是坏，不该用状态色误导；</li>
 *   <li><b>成功</b>：{@code sg_status_ok} 的 4dp 点 + 一句人话；</li>
 *   <li><b>失败</b>：{@code sg_status_danger} 的 4dp 点 + 错误码翻的人话
 *       （如「用户名或密码不对（40）」）。</li>
 * </ul>
 *
 * <p><b>状态行不获焦、不可点、不弹 Toast</b>：Toast 在 600dp 车机上 2 秒就没了、
 * 不获焦、行驶中根本读不到；状态行是常驻说明，方向键不会停在它上面。
 *
 * {@link SourceUrl#ping}（拼地址）+ {@link SourceUrl#pingHeaders}（Emby 的认证头）
 * + {@link SourceProbe#parse}（把响应翻成人话）。
 * <b>探测走的是 {@link SourceUrl#ping} 这条与正式请求同源的地址</b>——
 * 若这里另拼一套，就会出现「测试通过、进曲库却 40」那种最难查的分叉。
 *
 * <p><b>网络出口</b>：{@link JsonFetcher} 的<b>唯一</b>生产实现是
 * {@code net/HttpFetcher}（内部转 {@code net/HttpJsonFetcher}，三道上限都在那）。
 * 本类<b>不自己写第二条网络路径</b>——写一条就等于超时 / 体积 / 重定向三道闸门
 * 要设两遍。依赖方向与 {@code music/source/SourceStores} 同一形状。
 *
 * <p><b>分层</b>：本类 import {@code android.*}、{@code music.source} 的公开类型
 * 与 {@code net} 的那一个出口，不 import {@code domain} / {@code data}。
 */
final class MusicSourcesProbe {

    /** 状态点直径（dp）：4dp 小点，与状态位那一族同一尺度（写在布局里，随密度缩放）。 */
    private static final int DOT_DP = 4;

    /** 状态行文字字号（sp）：正文档（§2）。 */
    private static final float STATUS_SP = 14f;

    /** 「测试连接」那枚按钮。 */
    private final View button;

    /** 状态点（4dp 圆点）。 */
    private final View dot;

    /** 状态行（一句人话）。 */
    private final TextView status;

    /** 切回主线程用。 */
    private final Handler main = new Handler(Looper.getMainLooper());

    /** 一条低优先级 IO 线程（探测跑在上面）。 */
    private final ExecutorService io;

    /** 是否正在探测（防连点）。 */
    private volatile boolean probing;

    /** 当前是否夜间档。 */
    private boolean night;

    /**
     * @param button 「测试连接」那枚按钮
     * @param dot    状态点
     * @param status 状态行
     */
    MusicSourcesProbe(View button, View dot, TextView status) {
        this.button = button;
        this.dot = dot;
        this.status = status;
        this.io = Executors.newSingleThreadExecutor(new ThreadFactory() {
            @Override
            public Thread newThread(Runnable r) {
                Thread thread = new Thread(r, "lykeke-music-probe");
                thread.setPriority(Thread.MIN_PRIORITY + 2);
                return thread;
            }
        });
    }

    /**
     * 测一次连接（**不阻塞界面**）。
     *
     * <p><b>三态的收口都在主线程</b>：按钮的启用 / 禁用与状态行的文字都要在主线程改，
     * 而网络在后台线程——所以探测结果切回主线程再显示（与 {@code MusicSources}
     * 的线程模型同一口径）。
     *
     * @param config 要测的那一份配置（表单读出来的那份）
     */
    void test(final SourceConfig config) {
        if (probing) {
            return;                                   // 正在连：不再发第二轮
        }
        if (config == null || !config.configured()) {
            showFailed("地址还没填：先写主机名或 IP，比如 192.168.1.10");
            return;
        }
        probing = true;
        setBusy(true);
        showConnecting();
        io.execute(new Runnable() {
            @Override
            public void run() {
                final SourceProbe.Result result = probeNow(config);
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        probing = false;
                        setBusy(false);
                        if (result != null && result.ok()) {
                            showOk(result);
                        } else {
                            showFailed(result == null ? "没有收到任何回应" : failText(result));
                        }
                    }
                });
            }
        });
    }

    /**
     * 真的发一次探测请求（跑在后台线程）。
     *
     * @param config 要测的那一份配置
     * @return 探测结果；{@code null} 表示连地址都拼不出来
     */
    private static SourceProbe.Result probeNow(SourceConfig config) {
        String url = SourceUrl.ping(config);
        if (url.isEmpty()) {
            return null;
        }
        JsonFetcher.Reply reply = new HttpFetcher().get(url, SourceUrl.pingHeaders(config));
        return SourceProbe.parse(config, reply);
    }

    /**
     * 失败时那句人话。
     *
     * <p><b>带错误码时把码写进括号</b>（如「用户名或密码不对（40）」）：
     * 官方码表里的 40 / 41 / 50 / 60 各自指向完全不同的下一步动作，
     * 只给一句人话用户没法自查（尤其 41 —— 它唯一的解法是改认证方式）。
     *
     * @param result 探测结果
     * @return 一句话
     */
    private static String failText(SourceProbe.Result result) {
        int code = result.code();
        if (code > 0) {
            String plain = SourceProbe.subsonicCodeText(code);
            if (!plain.isEmpty()) {
                return plain + "（" + code + "）";
            }
        }
        return result.message();
    }

    // ---------------- 三态 ----------------

    /** 正在连接（不画状态点）。 */
    private void showConnecting() {
        if (status != null) {
            status.setText(R.string.music_sources_probe_connecting);
            status.setVisibility(View.VISIBLE);
        }
        hideDot();
    }

    /** 成功：绿点 + 一句人话。 */
    private void showOk(SourceProbe.Result result) {
        if (status != null) {
            String said = result == null ? "" : result.message();
            status.setText(said.isEmpty()
                    ? getContext().getString(R.string.music_sources_probe_ok_plain)
                    : getContext().getString(R.string.music_sources_probe_ok, said));
            status.setVisibility(View.VISIBLE);
        }
        showDot(R.drawable.bg_music_sources_dot_ok);
    }

    /** 失败：红点 + 一句人话。 */
    private void showFailed(String reason) {
        if (status != null) {
            status.setText(getContext().getString(R.string.music_sources_probe_failed, reason));
            status.setVisibility(View.VISIBLE);
        }
        showDot(R.drawable.bg_music_sources_dot_danger);
    }

    /** 状态点换色（成功 / 失败两支）。 */
    private void showDot(int drawableRes) {
        if (dot == null) {
            return;
        }
        dot.setBackgroundResource(drawableRes);
        dot.setVisibility(View.VISIBLE);
    }

    /** 不画状态点（正在连）。 */
    private void hideDot() {
        if (dot != null) {
            dot.setVisibility(View.GONE);
        }
    }

    /**
     * 探测期间禁用那枚按钮（防连点发两轮请求）。
     *
     * @param busy 是否正在探测
     */
    private void setBusy(boolean busy) {
        if (button != null) {
            button.setEnabled(!busy);
            button.setAlpha(busy ? 0.4f : 1f);
        }
    }

    /** 页面关掉时禁用那枚按钮（这一页没人接了，按了也白按）。 */
    void detach() {
        setBusy(true);
    }

    // ---------------- 配色 ----------------

    /**
     * 按当前日夜档刷一遍（按钮底 / 字色、状态行字色）。
     *
     * @param isNight 当前是否夜间档
     */
    void applyLook(boolean isNight) {
        night = isNight;
        int mode = isNight ? 1 : 0;
        if (button != null) {
            button.setBackgroundResource(isNight
                    ? R.drawable.bg_music_library_row_night : R.drawable.bg_music_library_row_day);
            if (button instanceof TextView) {
                ((TextView) button).setTextColor(SoftGlassScheme.color(
                        resources(), SoftGlassScheme.ROLE_TEXT_PRIMARY, mode));
            }
        }
        if (status != null) {
            status.setTextSize(TypedValue.COMPLEX_UNIT_SP, STATUS_SP);
            status.setTextColor(SoftGlassScheme.color(resources(),
                    SoftGlassScheme.ROLE_TEXT_SECONDARY, mode));
        }
    }

    /** 宿主上下文。 */
    private android.content.Context getContext() {
        View any = status != null ? status : button;
        return any == null ? null : any.getContext();
    }

    /** 宿主资源表（取色用）。 */
    private android.content.res.Resources resources() {
        android.content.Context context = getContext();
        return context == null ? null : context.getResources();
    }

    /** 状态行控件（焦点链接线用；不获焦不可点）。 */
    View statusView() {
        return status;
    }
}
