package com.lykeke.launcher.music;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.widget.Toast;

import com.lykeke.launcher.R;
import com.lykeke.launcher.ui.GlassDialog;

/**
 *
 * <p><b>补的是什么</b>：最近播放只有「删一条」（{@link RecentStore#remove}），
 * 没有「一次清干净」的出口。用户听了一路杂乱的歌之后，只能一条一条删。
 *
 * <p><b>为什么必须二次确认</b>：{@link RecentStore#clear()} <b>不可撤销</b>——
 * 记录只存路径，清完再想找回「上次听的是哪首」只能靠记忆。
 * 车机上确认键与返回键挨得近，一次误按就没了，所以一定要问一句。
 *
 * 它是<b>系统窗口</b>，底是系统主题画的实色板，跟本工程的玻璃材质没有关系。
 * 现在走 {@link GlassDialog}：与桌面卡片、与 Dock 同一块玻璃。
 * 两枚按钮各自可获焦、方向键上下走、BACK 等同取消——
 * 「取消」在左（也是按 BACK 时取消的那一个）：清空不可逆，安全的那个必须是默认落点。
 *
 * <p><b>为什么问句里要写条数</b>：只写「清除全部播放记录？」时用户不知道自己会丢多少，
 * 写着「这 12 条」就一眼看清代价。
 *
 * <p><b>清完之后</b>：{@link Sink#onCleared()} 让页面立刻重读 + 重画空态
 * （不留在旧列表上——那是「按了没反应」的另一种形态）。
 *
 * <p><b>分层</b>：本类只 import {@code android.*}、{@code com.lykeke.launcher.R}
 * 与本包的业务类，不碰 {@code domain} / {@code data} / {@code net}。
 */
final class RecentClearAction {

    /** 清完之后页面要做的事。 */
    interface Sink {
        /** 真的清掉了（页面据此重读并显示空态）。 */
        void onCleared();

        /** 没清掉（写盘失败 / 没有宿主）。 */
        void onFailed();
    }

    private RecentClearAction() {
    }

    /**
     * 弹二次确认；用户确认后真的清空。
     *
     * @param context 任意 Context（内部往上找 Activity）
     * @param store   最近播放的真相；{@code null} 时不弹（没有可清的东西）
     * @param count   当前条数（写进问句里）
     * @param sink    结果出口
     */
    static void confirmAndClear(Context context, final RecentStore store, int count,
                                final Sink sink) {
        Activity activity = asActivity(context);
        if (activity == null || store == null) {
            if (sink != null) {
                sink.onFailed();
            }
            return;
        }
        // 系统对话框是系统窗口，底是系统主题画的实色板，跟本工程的玻璃材质没关系；
        // 换掉之后屏幕上不再同时出现「玻璃卡片 / 玻璃页面 / 实色系统板」三种东西。
        // 焦点链（两枚按钮各自可获焦、BACK 等同取消）由 GlassDialog 自己钉。
        new GlassDialog(activity).show(
                activity.getString(R.string.music_recent_clear_confirm_title),
                activity.getString(R.string.music_recent_clear_confirm_message, count),
                activity.getString(R.string.cancel),
                activity.getString(R.string.music_recent_clear_confirm_ok),
                new Runnable() {
                    @Override
                    public void run() {
                        store.clear();
                        boolean cleared = store.size() == 0;
                        if (sink != null) {
                            if (cleared) {
                                sink.onCleared();
                            } else {
                                sink.onFailed();
                            }
                        }
                        Toast.makeText(activity, cleared
                                        ? R.string.music_recent_cleared
                                        : R.string.music_recent_clear_failed, Toast.LENGTH_SHORT)
                                .show();
                    }
                });
    }

    /**
     * 顺着 {@link ContextWrapper} 往上找 Activity（{@code AlertDialog} 的宿主）。
     *
     * 返回的是 {@code ContextImpl}（不是另一个 wrapper），所以按「只看 parent」
     * 的写法在**页面直接拿着 Activity 的 Context**时会一次都判不出来——循环走一步就退出了。
     * 修法是**先判当前这一层是不是 Activity**，再往里走；同时把「找不到」如实返回 null
     * （调用方据此不弹，而不是瞎弹一个没有父窗口的窗）。
     *
     * <p>与 {@code ui/HvacOverlayHint} / {@link LyricShareEntry} 同一做法：不另立一套。
     *
     * @param context 任意 Context
     * @return Activity；找不到返回 null
     */
    private static Activity asActivity(Context context) {
        if (context instanceof Activity) {
            return (Activity) context;          // 最常见的情形：调用方直接拿着 Activity
        }
        Context current = context;
        while (current instanceof ContextWrapper) {
            Context base = ((ContextWrapper) current).getBaseContext();
            if (base == current) {
                break;
            }
            if (base instanceof Activity) {
                return (Activity) base;
            }
            current = base;
        }
        return null;
    }
}
