package com.lykeke.launcher.music;

import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import com.lykeke.launcher.R;
import com.lykeke.launcher.desktop.ImmersiveActivity;

/**
 * 「添加来源」页的**取证页**（<b>仅 debug 源集</b>，不进 release）。
 *
 * <p><b>干什么</b>：把真 {@link MusicSourcesPageView} 摆出来，
 * 让项目经理在模拟器上真机截「空态 / 列表态」两屏（日 + 夜）。
 *
 * <p><b>为什么需要这个页</b>：这一页在生产路径上是「曲库页 → 音乐服务器入口」两步
 * 才到的，而曲库页在模拟器上**扫不出本机曲库**，
 * 于是走生产路径截图要绕好几步、且中间那一屏的状态与真车不一样。
 * 取证页直接把真页面摆出来，拍到的就是**真的那一页**。
 *
 * <p><b>为什么继承 {@link ImmersiveActivity}</b>：
 * 生产路径是 {@code LauncherActivity extends ImmersiveActivity}，由基类把系统栏收起。
 * 取证页若自己 {@code extends Activity}，拍到的图就带状态栏与上下黑边——
 * 那不是界面本身的样子，却会被当成验收依据。所以取证页跟生产页走同一条基类，
 * <b>不改生产代码的全屏逻辑</b>，只让取证页也继承它。
 *
 * <p><b>怎么做到「不伪造」</b>：
 * <ul>
 *   <li>页面是**真的** {@link MusicSourcesPageView}
 *       （自己判四态、自己铺列表、自己接配色）；</li>
 *   <li>配置走**真的** {@code SourceStore}（介质是进程单例那份，
 *       与生产路径同一份落盘）；</li>
 *   <li>空态那一屏由参数 {@code --es state empty} 控制
 *       （把配置表清空，其余流程一个字节不改）。</li>
 * </ul>
 *
 * <p><b>启动</b>：
 * <pre>
 * adb shell am start -n com.lykeke.launcher/.music.MusicSourcesProbeActivity \
 *     --es state empty
 * adb shell am start -n com.lykeke.launcher/.music.MusicSourcesProbeActivity \
 *     --es state list
 * </pre>
 */
public class MusicSourcesProbeActivity extends ImmersiveActivity {

    /** 状态选择：empty（空态）/ list（列表态）/ probe（测试连接那一屏）。 */
    private static final String EXTRA_STATE = "state";

    /** 档位选择：day / night。 */
    private static final String EXTRA_MODE = "mode";

    /** 测试连接那一屏要填的地址（默认 10.0.2.2 = 宿主机的假 Subsonic 服务）。 */
    private static final String EXTRA_ADDR = "addr";

    /** 测试连接那一屏要填的用户名（假服务端对用户名叫 wrong 的返回错误码 40）。 */
    private static final String EXTRA_USER = "user";

    /** 测试连接那一屏要不要自动按一次「测试连接」。 */
    private static final String EXTRA_AUTO = "auto";

    /** 测试连接那一屏用哪一档认证（token / hex）。 */
    private static final String EXTRA_AUTH = "auth";

    /** 当前是不是夜间档（取证页自己那一层底要用）。 */
    private boolean nightMode;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String state = getStringExtra(EXTRA_STATE, "empty");
        applyMode(getStringExtra(EXTRA_MODE, "day"));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        // **底按档换**：页面本体走的是玻璃（近透明 10%），
        // 玻璃底下是什么就透出什么——真车上底下是壁纸，
        // 取证页没有壁纸，就用页根底色（白 / 黑）当那层底。
        // 不换的话夜间档就是「白底 + 白字」，一个字看不见。
        root.setBackgroundColor(getResources().getColor(isNightMode()
                ? R.color.sg_page_bg_night : R.color.sg_page_bg_day));

        // **先写配置再造页**：页面构造里就会读配置、重铺列表——
        // 顺序反了的话，拍到的永远是「空态」。
        if ("list".equals(state) || "probe".equals(state)) {
            seedSources();
        } else {
            clearSources();
        }

        MusicSourcesPageView view = new MusicSourcesPageView(this,
                MusicStores.sources(this), new MusicSourcesPageView.Host() {
                    @Override
                    public void onClosed() {
                        finish();
                    }
                });
        // **必须给 weight**：竖排 LinearLayout 里 MATCH_PARENT 的子视图量出来是 0 高
        // （父视图的高度还没定，子视图也拿不到）——页面会整块看不见。
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        view.setLayoutParams(lp);
        root.addView(view);

        if ("probe".equals(state)) {
            prepareProbe(view);
        }

        setContentView(root);
    }

    /**
     * 灌好表单并（可选）自动按一次「测试连接」。
     *
     * <p><b>走真的表单与真的探测</b>：表单里那几栏用页面自己的
     * {@link MusicSourcesForm#fillForEdit} 灌（与「改」那一台同一条路），
     * 「测试连接」也是真的按真的那枚按钮——拍到的是真界面，不是拼出来的假行。
     *
     * <p><b>为什么要延后一点再按</b>：表单灌完时页面还没 layout，
     * 焦点链与按钮位置都还没就绪；延后一帧再按，拍到的才是「按完之后」的那一屏。
     */
    private void prepareProbe(final MusicSourcesPageView view) {
        final String address = getStringExtra(EXTRA_ADDR, "10.0.2.2");
        final String user = getStringExtra(EXTRA_USER, "me");
        final boolean auto = "true".equals(getStringExtra(EXTRA_AUTO, "false"));
        com.lykeke.launcher.music.source.SourceConfig config =
                new com.lykeke.launcher.music.source.SourceConfig(
                        com.lykeke.launcher.music.source.SourceKind.SUBSONIC,
                        "客厅", address, 4040, user, "secret");
        if ("hex".equals(getStringExtra(EXTRA_AUTH, "token"))) {
            config = config.withAuthMode(
                    com.lykeke.launcher.music.source.SourceConfig.AuthMode.PASSWORD);
        }
        view.form().fillForEdit(config);
        if (!auto) {
            return;
        }
        view.postDelayed(new Runnable() {
            @Override
            public void run() {
                view.testConnection();
            }
        }, 1200);
    }

    /** 清空来源配置（空态那一屏；上一次跑留下的配置会让「空态」拍不出来）。 */
    private void clearSources() {
        com.lykeke.launcher.music.source.SourceLibrary library = MusicStores.sources(this);
        if (library == null) {
            return;
        }
        // **逐条删**：{@code SourceStore} 没有 clear()（它是
        // 数据层，本轮不许改）——按它公开的 remove() 一条条删即可。
        for (com.lykeke.launcher.music.source.SourceConfig config
                : new java.util.ArrayList<com.lykeke.launcher.music.source.SourceConfig>(
                        library.store().all())) {
            library.store().remove(config);
        }
    }

    /**
     * 塞两条已添加的来源（列表态那一屏）。
     *
     * <p>走**真的** {@code SourceStore}——与生产路径同一份落盘，
     * 不是画上去的假行。
     */
    private void seedSources() {
        com.lykeke.launcher.music.source.SourceLibrary library = MusicStores.sources(this);
        if (library == null) {
            return;
        }
        library.store().clear();
        library.store().add(new com.lykeke.launcher.music.source.SourceConfig(
                com.lykeke.launcher.music.source.SourceKind.SUBSONIC,
                "客厅", "192.168.1.10", 4040, "me", "secret"));
        library.store().add(new com.lykeke.launcher.music.source.SourceConfig(
                com.lykeke.launcher.music.source.SourceKind.NAVIDROME,
                "书房", "192.168.1.20", 4533, "", ""));
    }

    /**
     * 切到日间档 / 夜间档（实拍要两套）。
     *
     * <p>走 {@code ThemeApplier#onDayNightChanged}——那是全站切档的**唯一**入口，
     * 页面都是它的监听者（{@code IThemeApplier.Listener}），
     * 于是这一句就把整页刷成另一档（页底玻璃、字色、行底、输入框底全跟着换）。
     *
     * @param mode {@code day} / {@code night}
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

    /** 当前是不是夜间档（取证页自己那一层底要用）。 */
    private boolean isNightMode() {
        return nightMode;
    }

    /** 取一个字符串参数（没有就用兜底值）。 */
    private String getStringExtra(String key, String fallback) {
        String value = getIntent() == null ? null : getIntent().getStringExtra(key);
        return value == null || value.trim().isEmpty() ? fallback : value.trim();
    }
}
