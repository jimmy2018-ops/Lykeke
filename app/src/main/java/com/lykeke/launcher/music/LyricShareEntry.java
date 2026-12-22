package com.lykeke.launcher.music;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.ContextWrapper;
import android.view.View;
import android.widget.Toast;

import com.lykeke.launcher.R;
import com.lykeke.launcher.ui.GlassDialog;

import java.util.List;

/**
 *
 * <p><b>补的是什么</b>：歌词区此前只能看，没有任何「把这句发出去」的出口。
 * 文本拼装规则在 {@link LyricShareText}（纯函数、零 Android import、有单测），
 * 本类只做三件事：接一枚入口、弹一个<b>纯文本</b>预览、把文本塞进剪贴板。
 *
 * 系统对话框是<b>系统窗口</b>，底是系统主题画的实色板，跟本工程的玻璃材质没有关系。
 * 现在走 {@link GlassDialog}——与桌面卡片、与 Dock 同一块玻璃。
 * 焦点链（两枚按钮各自可获焦、BACK 等同取消）由 {@link GlassDialog} 自己钉。
 *
 * <p><b>为什么不做系统分享 {@code Intent}</b>：车机上没有可分享的目标，
 * 弹出来是一张空面板。剪贴板才是车机上真正能用的出口——复制之后可以粘到别处。
 *
 * <p><b>为什么不做长图（图片渲染）</b>：派单明写本轮不做。渲染要按壁纸 / 档位算色，
 * 是另一整套版面，跟「把歌词发出去」是两件事。
 *
 * <p><b>入口为什么是一枚按钮而不是「长按歌词区」</b>：车机主要靠方向键，
 * 触摸长按在旋钮路径上<b>按不出来</b>（本工程 §11 的硬要求：
 * 「触摸与方向键两条路都能走完全部功能」）。一枚可获焦的按钮两条路都通。
 *
 * <p><b>分层</b>：本类只 import {@code android.*}、{@code com.lykeke.launcher.R}
 * 与本包的业务类，不碰 {@code domain} / {@code data} / {@code net}。
 */
final class LyricShareEntry {

    /** 剪贴板条目的标签（部分 ROM 的剪贴板面板会按它分组）。 */
    private static final String CLIP_LABEL = "lyrics";

    private LyricShareEntry() {
    }

    /**
     * 装上「分享歌词」入口：接点击、按档换底。
     *
     * 它原来在 {@code page_music_full.xml} 底部那一行的最右，
     * 而那一行压在桌面 Dock 那条水平带上（实拍可见「未播放」与「曲库」叠字，
     * 且那一带的触摸会被 Dock 抢走）。四个入口一起搬到了竖轨。
     *
     * @param page 音乐页（文字色由页面自己的调色口径负责，本类只接动作）
     */
    static void bind(final MusicPageView page) {
        if (page == null) {
            return;
        }
        View button = page.actionRailItem(MusicPageActionRail.ITEM_SHARE);
        if (button == null) {
            return;
        }
        button.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                show(page);
            }
        });
    }

    /**
     * 弹出纯文本预览（内容是 {@link LyricShareText} 的输出）。
     *
     * 系统对话框是<b>系统窗口</b>，底是系统主题画的实色板——
     * 跟本工程的玻璃材质没有关系，屏幕上会同时出现三种东西
     * （玻璃卡片 / 玻璃页面 / 实色系统板）。
     * 用户点名的第 2 条「二级窗口要跟 Dock 同一种玻璃」就是这一条。
     *
     * @param page 音乐页（取当前曲与歌词、以及宿主 Activity）
     */
    static void show(final MusicPageView page) {
        Activity activity = asActivity(page.getContext());
        if (activity == null) {
            // 没有 Activity 就没有浮层的宿主：宁可不弹，也不要弹一个没有父窗口的窗
            return;
        }
        final String text = textOf(page);
        new GlassDialog(activity).show(
                activity.getString(R.string.music_lyric_share_title),
                text,
                activity.getString(R.string.cancel),
                activity.getString(R.string.music_lyric_share_copy),
                new Runnable() {
                    @Override
                    public void run() {
                        copy(page.getContext(), text);
                    }
                });
    }

    /**
     * 拼这一首的分享文本（没有曲目时也拼一条有意义的话，不弹空窗）。
     *
     * @param page 音乐页
     * @return 分享文本；永不为 {@code null}
     */
    static String textOf(MusicPageView page) {
        if (page == null) {
            return LyricShareText.of((String) null, null);
        }
        LocalSong song = page.currentSong();
        List<String> lyrics = page.lyricTexts();
        return song == null ? LyricShareText.of((String) null, null)
                : LyricShareText.of(song, lyrics);
    }

    /** 塞进剪贴板；失败给一句人话（不静默）。 */
    private static void copy(Context context, String text) {
        if (context == null || text == null) {
            return;
        }
        try {
            ClipboardManager manager = (ClipboardManager) context.getSystemService(
                    Context.CLIPBOARD_SERVICE);
            if (manager == null) {
                toast(context, R.string.music_lyric_share_copy_failed);
                return;
            }
            manager.setPrimaryClip(ClipData.newPlainText(CLIP_LABEL, text));
            toast(context, R.string.music_lyric_share_copied);
        } catch (RuntimeException e) {
            // 部分 ROM 上剪贴板被系统策略挡住：说一句，不让用户以为复制成功了
            toast(context, R.string.music_lyric_share_copy_failed);
        }
    }

    /** 一句短提示。 */
    private static void toast(Context context, int stringRes) {
        Toast.makeText(context, stringRes, Toast.LENGTH_SHORT).show();
    }

    /**
     * 顺着 {@link ContextWrapper} 往上找 Activity（{@code AlertDialog} 的宿主）。
     *
     * 返回的是 {@code ContextImpl}（不是另一个 wrapper），所以按「只看 parent」的写法在
     * 页面直接拿着 Activity 的 Context 时会一次都判不出来。修法是**先判当前这一层**，
     * 再往里走。
     *
     * <p>与 {@code ui/HvacOverlayHint} 同一做法：不另立一套。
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
