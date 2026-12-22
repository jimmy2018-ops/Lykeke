package com.lykeke.launcher.music;

import android.view.View;
import android.view.ViewGroup;

import com.lykeke.launcher.R;

/**
 *
 * <p><b>它解决什么问题</b>：本页是当作普通 View 塞进桌面那个 {@code fl_page_overlay} 的，
 * 不是 Dialog。不做这一步，方向键仍然由底下的桌面卡片消费——进度条的左右键永远按不到，
 * 无触摸屏车机上这一页等于只能看。
 *
 * <p><b>为什么不在 {@code onAttachedToWindow} 抢</b>：那一刻进度条还不可拖
 * （{@code seekable=false}），也就不可聚焦，{@code requestFocus} 必然返回 false，
 * 焦点会掉回桌面卡片。真正的可聚焦时刻是<b>第一次进度回调把 seekable 置真之后</b>，
 * 所以由宿主在 {@code onProgress} 里调 {@link #takeOnce(boolean)}。
 *
 * <p><b>只抢一次</b>：用户之后自己把焦点移到按钮上，不该被每 500ms 一次的 tick 抢回去。
 *
 * <p><b>落点</b>：首选进度条（左右键 ±5 秒的直接入口）；进度条不可拖时退到播放键，
 * 仍在页内。
 */
final class MusicPageFocusGate {

    private final ViewGroup root;
    /** 已经抢过一次（之后的 tick 不再抢）。 */
    private boolean taken;
    private View fallback;

    /**
     * @param root 页面根容器（可聚焦性设在它身上，控件在它里面找）
     */
    MusicPageFocusGate(ViewGroup root) {
        this.root = root;
    }

    /**
     *
     * <p><b>为什么需要退路</b>：本页没在放歌时进度条整条是 GONE
     * （拿不到真实时长就不画一条永远停在 0 的假进度），
     * 于是「第一次可拖才抢焦点」的那一步永远不会来——
     * 焦点就一直留在桌面的磁贴上，<b>方向键到不了这一页的任何一枚控件</b>。
     *
     * @param view 退路那一枚；null 表示不设退路
     */
    void setFallback(View view) {
        this.fallback = view;
    }

    /**
     * 第一次可拖时抢一次焦点。
     *
     * @param seekable 本次进度回调后进度条是否可拖；false 时什么都不做
     */
    void takeOnce(boolean seekable) {
        if (taken || !seekable) {
            return;
        }
        taken = true;
        prepare();
        tryTakeFocus();
    }

    /**
     *
     * <p><b>为什么这一条不能省</b>：没在放歌时进度条整条 GONE，
     * {@link #takeOnce(boolean)} 那条路（第一次可拖才抢）**永远不会来**——
     * 焦点就一直留在桌面的磁贴上，方向键到不了这一页。
     * 页面一挂上来就抢一次，焦点就一定在页里。
     *
     * <p><b>只抢一次</b>：用户之后自己把焦点移到别处，不该被每次挂页抢回去。
     */
    void takeOnAttach() {
        if (taken) {
            return;
        }
        taken = true;
        prepare();
        root.post(new Runnable() {
            @Override
            public void run() {
                tryTakeFocus();
            }
        });
    }

    /**
     *
     * <p>{@code FOCUS_AFTER_DESCENDANTS}：焦点先在后代里走，
     * 后代都走完才轮到根自己——根只是**退路**，不是一个可停的站。
     */
    private void prepare() {
        root.setFocusable(true);
        root.setFocusableInTouchMode(true);
        root.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
    }

    /**
     * 把焦点放到进度条上；进度条拿不到（被隐藏 / 没布局）时退到播放键，再退到竖轨。
     *
     * {@link View#requestFocusFromTouch()}。</b>
     * 原注释说「触摸模式下 requestFocus 只认 focusableInTouchMode」—— 这句成立，
     * 但用它给 {@code btn_music_page_play} 补 touchFocus 是错的：播放键是
     * {@code clickable="true"} 且挂了 {@code setOnClickListener} 的可点条目，
     * 一旦带上 touchFocus，手指第一下只抢焦点、performClick 被跳过
     * （framework：{@code View.onTouchEvent} 的 focusTaken 分支），播放键点不动。
     *
     * <p>{@code requestFocusFromTouch()} 先 {@code ensureTouchMode(false)} 再请求，
     * 既拿得到焦点，又不必污染任何一个控件的属性。
     *
     * @return 是否真的拿到了焦点
     */
    boolean tryTakeFocus() {
        View progress = root.findViewById(R.id.pb_music_page_prog);
        if (progress != null && progress.getVisibility() == View.VISIBLE
                && progress.requestFocusFromTouch()) {
            return true;
        }
        View play = root.findViewById(R.id.btn_music_page_play);
        if (play != null && play.getVisibility() == View.VISIBLE) {
            play.setFocusable(true);
            if (play.requestFocusFromTouch()) {
                return true;
            }
        }
        if (fallback != null && fallback.getVisibility() == View.VISIBLE) {
            return fallback.requestFocusFromTouch();
        }
        return false;
    }
}
