package com.lykeke.launcher;

import android.app.Activity;
import android.view.View;

import com.lykeke.launcher.data.GetpropSource;
import com.lykeke.launcher.domain.FeatureFlags;
import com.lykeke.launcher.ui.PageOverlay;
import com.lykeke.launcher.ui.ProbePage;

import java.util.concurrent.Executor;

/**
 *
 * <p><b>它解决什么问题</b>：这一页从工具箱磁贴挪到了「关于页版本行连击 5 次」的隐藏入口。
 * 入口变了，但「侦察页怎么造」这件事只能有一份——宿主 {@link MainActivity} 与关于页
 * 都不该各自带一套构造参数（数据源 / 执行器 / 关闭回调）。
 *
 * <p><b>为什么独立成类而不是塞回 {@code MainActivity}</b>：宿主已贴着 500 行门槛，
 * 再挂两个方法与一段注释就越界；工程里 {@code DefaultModeHelper} / {@code MusicSearchHelper} /
 * {@code PlayingStatusBinder} 都是同一个做法——把装配细节从这个已经很长的 Activity 里挪出来。
 *
 * <p><b>分层</b>：本类是组合根的一部分（与 {@code MainActivity} 同包），
 * 天然可以同时认识 {@code ui} 与 {@code data}。反过来，{@code ui/AboutPage} 只拿到一个
 * {@link Runnable}——它不认识 {@link ProbePage}，也不认识 {@link GetpropSource}。
 *
 * <p><b>线程</b>：执行器由宿主席传入（{@code MainActivity} 的单线程 IO 池），本类不自建线程池。
 * {@link ProbePage} 每开一次重建一个实例，自建池没人关就是每开一次漏一个空闲线程。
 */
final class VendorProbeEntry {

    /** 宿主页：既是 {@link PageOverlay} 的宿主，也是 {@code getFilesDir()} 的来源。 */
    private final Activity activity;

    /** 采集执行器（宿主 IO 池）；为 null 时 {@link ProbePage} 退化为在当前线程采。 */
    private final Executor worker;

    /** 侦察页自己的「返回」按钮回调；为 null 时页内返回隐藏，由弹层右上角兜底。 */
    private final View.OnClickListener onClose;

    /**
     * @param activity 宿主页；为 null 时本类所有动作都是空操作
     * @param worker   宿主后台执行器
     * @param onClose  关闭回调
     */
    VendorProbeEntry(Activity activity, Executor worker, View.OnClickListener onClose) {
        this.activity = activity;
        this.worker = worker;
        this.onClose = onClose;
    }

    /**
     * 侦察页的唯一构造点。
     *
     * <p><b>写能力出口也在这里装配</b>：{@code ui/} 不许 import {@code data/}，
     * 所以 {@link ProbePage} 要的那个 {@code IHvacWritePort} 由本类（组合根）用
     * {@link ProbeWriteBridge} 造好再传进去。传 null 时入口按钮恒置灰，页面其余部分照常可用。
     *
     * @return 页面视图；宿主缺席或数据源建不出来时返回 null（{@link PageOverlay#open} 会安全跳过）
     */
    View create() {
        if (activity == null) {
            return null;
        }
        return new ProbePage(activity, new GetpropSource(activity.getFilesDir()), worker, onClose,
                new ProbeWriteBridge(activity));
    }

    /**
     * 隐藏入口的动作：收起关于页 → 打开侦察页。
     *
     * <p><b>为什么先收起关于页</b>：{@code PageOverlay} 只有一个 {@code dialog} 字段，
     * 直接再 {@code open()} 会把字段指向新弹层，<b>旧弹层既没 dismiss 也已失去引用</b>——
     * 两层窗口叠着，用户按返回只关掉上面那层，下面那层再也关不掉。
     * 先 {@code close()} 再 {@code open()} 才是单窗口语义。
     *
     * <p><b>为什么动作是 {@link Runnable} 而不是「打开某页」</b>：关于页只要一个「该做点什么」的
     * 回调；能力门判定与构造都在本类，页面侧不认识这两件事。
     *
     * @param overlay 宿主的全屏页弹层
     * @return 连击够数后执行的动作；{@code overlay} 为 null 时是空操作
     */
    Runnable unlockAction(final PageOverlay overlay) {
        return new Runnable() {
            @Override
            public void run() {
                if (overlay == null) {
                    return;
                }
                overlay.close();
                overlay.open(FeatureFlags.FEATURE_VENDOR_PROBE,
                        new PageOverlay.PageFactory() {
                            @Override
                            public View create() {
                                return VendorProbeEntry.this.create();
                            }
                        }, false);
            }
        };
    }
}
