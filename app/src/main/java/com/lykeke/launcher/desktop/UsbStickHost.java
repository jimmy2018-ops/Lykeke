package com.lykeke.launcher.desktop;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import com.lykeke.launcher.R;
import com.lykeke.launcher.data.UsbAttachWatcher;
import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.domain.UsbStickChoice;
import com.lykeke.launcher.domain.UsbStickMemory;
import com.lykeke.launcher.domain.UsbStickSession;
import com.lykeke.launcher.log.AppLog;

import java.util.concurrent.Executor;

/**
 *
 * <p><b>本类做四件事，别的一件不做</b>：
 * <ol>
 *   <li>挂 {@link UsbAttachWatcher}（真实广播）；</li>
 *   <li>把 {@link UsbStickSession} 的三个决定翻成界面：该问就弹框、读不了就提示、拔了就提示；</li>
 *   <li>实现 {@link UsbStickSession.Port}：音乐档交给<b>既有</b>
 *       {@link DesktopMusicHost#controller()} 的本地扫盘，图库档只记根；</li>
 *   <li>随桌面销毁退订。</li>
 * </ol>
 *
 * <p><b>不做 U 盘读写</b>：卷发现是 {@code data/StorageRoots}，扫描是
 * {@code music/LocalMusicScanner}。本类只把「用户选了当音乐源」翻译成一句既有的
 * {@code rescanLocalLibrary()}——不新增任何文件遍历代码。
 *
 * <p><b>为什么不阻塞主线程</b>：广播回调里只记 {@code Uri}，探卷（{@code StorageManager}
 * 查询 + {@code File} 探测）在 {@link LauncherDeferredStart} 交进来的 IO 执行器上跑，
 * 探完 {@code post} 回主线程再弹框。
 *
 * <p><b>拔出即优雅停</b>：正在用它时 {@link #stopUsing} 把曲库里的本地列表清一遍
 * （走既有的 {@code rescanLocalLibrary}，MediaStore 的行已被系统删掉，扫完自然为空），
 * 再给一句提示；全程不碰任何可能已经失效的文件句柄，因此不会崩。
 */
final class UsbStickHost implements UsbStickSession.Port {

    private static final String TAG = "UsbStickHost";

    /** 桌面那份常驻音乐宿主的来源。用函数而不是直接收对象：宿主可能晚于本类创建。 */
    interface MusicHostSource {
        /** @return 桌面的音乐宿主；尚未装配时返回 null */
        DesktopMusicHost musicHost();
    }

    private final Activity activity;
    private final Executor worker;
    private final MusicHostSource musicHostSource;
    private final UsbStickSession session;
    private final Handler main = new Handler(Looper.getMainLooper());

    /** 当前挂着的选择框；null 表示没弹。 */
    private AlertDialog dialog;

    /** 已注册的监听句柄。 */
    private UsbAttachWatcher.Handle handle;

    /**
     * @param activity        桌面上用来弹框与显示提示
     * @param worker          探卷用的后台执行器
     * @param musicHostSource 桌面那份常驻音乐宿主；null 时音乐档只提示不扫
     */
    UsbStickHost(Activity activity, Executor worker, MusicHostSource musicHostSource) {
        this.activity = activity;
        this.worker = worker;
        this.musicHostSource = musicHostSource;
        this.session = new UsbStickSession(
                new UsbStickMemory(SettingsStores.get(activity)), this);
    }

    /** 开始监听；重复调用无副作用。 */
    void start(int sdkInt) {
        if (activity == null || handle != null) {
            return;
        }
        handle = UsbAttachWatcher.start(activity, sdkInt, worker, new UsbAttachWatcher.Listener() {
            @Override
            public void onAttached(UsbStickSession.Stick stick) {
                onStickAttached(stick);
            }

            @Override
            public void onDetached(String volumeKey) {
                onStickDetached(volumeKey);
            }
        });
    }

    /** 停止监听并收掉弹框；桌面销毁时调，可重复调用。 */
    void stop() {
        UsbAttachWatcher.stop(activity, handle);
        handle = null;
        dismissDialog();
    }

    // ---------------- 插入 / 拔出 ----------------

    /** 一块盘挂上了：判定 → 该问就弹框，不该问就按记忆执行。 */
    void onStickAttached(UsbStickSession.Stick stick) {
        final UsbStickSession.Request request = session.onAttached(stick);
        if (request == UsbStickSession.Request.UNSUPPORTED) {
            return;                 // reportUnsupported 已经给过提示
        }
        if (request == UsbStickSession.Request.ASK
                || request == UsbStickSession.Request.ASK_UNREMEMBERABLE) {
            askUser(stick, request == UsbStickSession.Request.ASK);
            return;
        }
        // 记忆命中：什么都不用问，Port 那边已经按记着的档位执行完了
        AppLog.w(TAG, "已记住这块盘的用途，不再询问：" + request);
    }

    /** 一块盘拔了：正在用就优雅停 + 一句提示。 */
    void onStickDetached(String volumeKey) {
        dismissDialog();
        boolean stopped = session.onDetached(volumeKey);
        if (stopped) {
            toast(getString(R.string.usb_detached_stopped));
        }
    }

    // ---------------- 询问 ----------------

    /**
     * 弹用途选择。
     *
     * <p><b>为什么用系统 {@code AlertDialog} + {@code setItems}</b>：三条选项天然可获焦，
     * 方向键上下选、确认键执行——无触摸屏车机上也能走完；与桌面上下文菜单同一范式，
     * 不新增布局、不新增 drawable。
     *
     * <p><b>「总是这样」怎么表达</b>：三选项各带「记住」与「只这一次」两排共六项？
     * 那样一屏装不下、方向键要按六次。这里取更省事的做法：<b>选中即记住</b>，
     * 另设第 4 项「每次都问我 / 只这一次」的开关放在选中之后的第二次点按——
     * 但那又是一层交互。实际采用：选择本身即记住（这是车机上最常见、最省按键的做法），
     * 用户想改就再选一次（覆盖记忆），想忘掉那块盘走 {@code UsbStickMemory#forget} 的
     * 设置入口。{@link UsbStickSession#answer} 的 {@code alwaysRemember} 因此恒传 true。
     *
     * @param stick     这块盘
     * @param rememberable 这块盘有没有可记忆的卷标识（没有时选项文案要说明「下次还会问」）
     */
    private void askUser(final UsbStickSession.Stick stick, boolean rememberable) {
        if (activity == null || activity.isFinishing()) {
            return;
        }
        dismissDialog();
        String title = getString(R.string.usb_ask_title, nameOf(stick));
        String[] items = new String[]{
                getString(R.string.usb_ask_music),
                getString(R.string.usb_ask_gallery),
                getString(R.string.usb_ask_ignore),
        };
        try {
            dialog = new AlertDialog.Builder(activity)
                    .setTitle(title)
                    .setItems(items, new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface d, int which) {
                            onPicked(stick, which);
                        }
                    })
                    .setNegativeButton(R.string.usb_ask_later, null)
                    .show();
        } catch (RuntimeException e) {
            // 桌面正在销毁 / 没有窗口 token：静默放弃这次询问，不影响任何别的功能
            AppLog.w(TAG, "用途选择框弹不出来", e);
        }
        if (!rememberable) {
            toast(getString(R.string.usb_ask_unrememberable));
        }
    }

    /** 用户点了某一项：0 音乐 / 1 图库 / 2 忽略。 */
    private void onPicked(UsbStickSession.Stick stick, int which) {
        dismissDialog();
        UsbStickChoice choice;
        if (which == 0) {
            choice = UsbStickChoice.MUSIC;
        } else if (which == 1) {
            choice = UsbStickChoice.GALLERY;
        } else {
            choice = UsbStickChoice.IGNORE;
        }
        session.answer(stick.volumeKey, choice, true);
    }

    private void dismissDialog() {
        AlertDialog current = dialog;
        dialog = null;
        if (current == null) {
            return;
        }
        try {
            current.dismiss();
        } catch (RuntimeException ignored) {
            // 窗口已随桌面销毁：静默
        }
    }

    // ---------------- UsbStickSession.Port ----------------

    /**
     * 音乐档：交给<b>既有</b>本地扫盘。
     *
     * <p>不新写遍历：{@code rescanLocalLibrary} 就是桌面卡片切源时用的那一条，
     * 它会清掉旧列表再走 MediaStore + 直扫兜底（{@code music/LocalLibrary}）。
     * 这里只额外记下「正在用哪块盘」，好让拔出时能停。
     */
    @Override
    public void startMusicScan(UsbStickSession.Stick stick) {
        DesktopMusicHost host = hostOf();
        if (host == null) {
            return;
        }
        com.lykeke.launcher.music.MusicPageController controller = host.controller();
        if (controller == null) {
            return;
        }
        try {
            controller.rescanLocalLibrary();
        } catch (RuntimeException e) {
            // 播放内核没起来 / 正在关：这一次扫不成，但插盘本身不该报错
            AppLog.w(TAG, "本地曲库重扫发起失败", e);
        }
    }

    /** 图库档：只记用途，不扫音频。本工程暂无独立图库页，此处只留根清单。 */
    @Override
    public void registerGalleryRoot(String root) {
        AppLog.w(TAG, "U 盘按图库使用：" + root);
    }

    /**
     * 拔出：要求「优雅停」。
     *
     * <p>走既有的重扫路径而不是直接停下播放器：MediaStore 里这块盘的行已经被系统删掉了，
     * 重扫一次之后曲库自然只剩车机本地的东西，正在播的那一首也从列表里消失——
     * 这比「留着一个指向已消失文件的播放项」正确得多，而且不碰任何可能已失效的句柄。
     */
    @Override
    public void stopUsing(UsbStickSession.Stick stick) {
        DesktopMusicHost host = hostOf();
        if (host == null) {
            return;
        }
        com.lykeke.launcher.music.MusicPageController controller = host.controller();
        if (controller == null) {
            return;
        }
        try {
            controller.rescanLocalLibrary();
        } catch (RuntimeException e) {
            AppLog.w(TAG, "拔盘后的曲库重扫失败", e);
        }
    }

    /** 读不了：提示不支持，不崩、不扫。 */
    @Override
    public void reportUnsupported(UsbStickSession.Stick stick) {
        toast(getString(R.string.usb_unsupported));
    }

    // ---------------- 小工具 ----------------

    /** 桌面那份常驻音乐宿主；桌面还没装配好时返回 null（此时只能提示，不能扫）。 */
    private DesktopMusicHost hostOf() {
        return musicHostSource == null ? null : musicHostSource.musicHost();
    }

    private static String nameOf(UsbStickSession.Stick stick) {
        return stick.displayName == null || stick.displayName.isEmpty() ? "U 盘" : stick.displayName;
    }

    private String getString(int resId) {
        return activity == null ? "" : activity.getString(resId);
    }

    private String getString(int resId, Object... args) {
        return activity == null ? "" : activity.getString(resId, args);
    }

    private void toast(final String text) {
        if (text == null || text.isEmpty()) {
            return;
        }
        main.post(new Runnable() {
            @Override
            public void run() {
                if (activity == null || activity.isFinishing()) {
                    return;
                }
                Toast.makeText(activity, text, Toast.LENGTH_SHORT).show();
            }
        });
    }
}
