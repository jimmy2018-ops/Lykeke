package com.lykeke.launcher.music;

import android.content.Context;
import android.graphics.Bitmap;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.music.CoverLoader;

/**
 * 封面与曲目文字的展示（UI 表现层，{@link MusicPageView} 的渲染副手）。
 *
 * <p><b>为什么从页面里搬出来</b>：封面这一块有一条容易漏的规则——
 * <i>「晚到的旧封面不许贴到新歌旁边」</i>。它靠一个 {@code coverOwner} 归属标记实现，
 * 与歌词、进度、来源显隐完全无关。混在页面里时，任何一次页面重构都可能把这个标记
 * 丢掉，症状是"切歌后封面停着不动"，且只在慢网下复现。搬成独立类后，
 * 归属标记与它的判断只在这一处，改不动也别处改不着。
 *
 * <p><b>封面来源</b>：只剩本机文件——读音频内嵌图（{@link CoverLoader#loadEmbedded}）。
 * 云盘条目<b>不取封面</b>：要取就得把整首拉下来，代价远大于收益，一律回落矢量占位。
 *
 * （{@link CoverSearch#resolve}），只服务蓝牙来源态下系统通知报来的曲子。删掉
 * {@code CloudPlaySource.BLUETOOTH} 之后这条路再也走不到，本类随之只剩
 * 「自己的曲库 → 自己的封面」一条线。{@link CoverSearch} 本身保留，桌面音乐卡片
 * 仍用它给外部播放器的曲目找封面。
 */
final class CoverPresenter {

    private final Context context;
    private final ImageView art;
    private final TextView titleView;
    private final TextView artistView;
    /** 当前封面请求的归属曲目，用来丢弃晚到的旧结果。 */
    private String owner;
    /**
     * 占位图资源（矢量自绘，零外部资源）。
     *
     * {@code scaleType=centerCrop} 下会放大溢出（整张唱片撑到 2 倍、只露左上角）。
     * 试过三种写法都没稳定住，本轮先回到原来这张能正常渲染的占位图；
     *
     * <p>{@link #setPlaceholderRes(int)} 接口保留：等新的双档图做稳了直接换，不用再改这里。
     */
    private int placeholderRes;

    CoverPresenter(Context context, ImageView art, TextView title, TextView artist) {
        this.context = context;
        this.art = art;
        this.titleView = title;
        this.artistView = artist;
        this.placeholderRes = R.drawable.ic_vinyl_cover;
    }

    /**
     *
     * <p>只在「当前没有真封面」时才重画——有封面时换占位图会把专辑图冲掉。
     *
     * @param resId 占位图资源 id
     */
    void setPlaceholderRes(int resId) {
        if (placeholderRes == resId) {
            return;
        }
        placeholderRes = resId;
        if (art != null && !hasRealCover) {
            art.setImageResource(placeholderRes);
        }
    }

    /** 当前显示的是不是真封面（真封面时不许被占位图覆盖）。 */
    private boolean hasRealCover;

    /** 封面 View（页面的 {@code dispatchDraw} 要拿它算辉光与环的位置）。 */
    ImageView artView() {
        return art;
    }

    /** 标题视图（供自适应墨色按局部壁纸亮度重挑）。 */
    TextView titleView() {
        return titleView;
    }

    /** 歌手/状态副行视图（供自适应墨色按局部壁纸亮度重挑）。 */
    TextView artistView() {
        return artistView;
    }

    /** 设标题；空串 / null 换成占位文案，不留白。 */
    void showTitle(String text, int fallbackRes) {
        titleView.setText(emptyFallback(text, fallbackRes));
        com.lykeke.launcher.motion.MarqueeMotion.apply(titleView);
    }

    /** 设歌手行（调用方负责把「N 首 · 时长」拼进去）。 */
    void showArtist(String text) {
        artistView.setText(text);
    }

    /** 直接给一个字符串资源当标题（没有曲目时的默认文案）。 */
    void showTitleRes(int resId) {
        titleView.setText(resId);
    }

    /** 直接给一个字符串资源当歌手行。 */
    void showArtistRes(int resId) {
        artistView.setText(resId);
    }

    /**
     *
     * <p>两行的颜色原来写在布局里（{@code @color/fg} / {@code @color/muted_fg}），
     * 音乐页接入日夜档之后由页面在切档时把当档的两支墨色送进来。
     *
     * @param titleColor  曲名色（当档主文字）
     * @param artistColor 歌手色（当档次文字）
     */
    void setTextColors(int titleColor, int artistColor) {
        if (titleView != null) {
            titleView.setTextColor(titleColor);
        }
        if (artistView != null) {
            artistView.setTextColor(artistColor);
        }
    }

    /**
     * 空串 / null 一律换成占位文案，不留白。
     *
     * @param text        文本
     * @param fallbackRes 兜底字符串资源
     * @return 非空文本
     */
    String emptyFallback(String text, int fallbackRes) {
        return text == null || text.isEmpty() ? context.getString(fallbackRes) : text;
    }

    /**
     * 本机文件：内嵌封面；取不到就回落占位。
     *
     * @param path 文件绝对路径
     */
    void loadEmbeddedCover(String path) {
        owner = "file|" + path;
        showCover(null);                     // 换歌先回占位，别让上一首的封面停在新歌名旁边
        CoverLoader.get(context).loadEmbedded(path);
    }

    /**
     * 云盘条目：不取封面（整首拉下来才拿得到），直接占位。
     */
    void showCloudPlaceholder() {
        owner = null;
        showCover(null);
    }

    /**
     * 观察者回调：加载成功贴图，失败 / 清空回落矢量占位。
     *
     * @param cover 封面；null 表示没有
     */
    void showCover(Bitmap cover) {
        if (art == null) {
            return;
        }
        if (cover == null) {
            hasRealCover = false;
            art.setImageResource(placeholderRes);
        } else {
            hasRealCover = true;
            art.setImageBitmap(cover);
        }
    }

    /** 当前是否停在占位图上（辉光不该按占位图取色）。 */
    boolean isPlaceholder() {
        return art == null || art.getDrawable() == null;
    }

    /** 占位图资源 id（外部需要用同一张）。 */
    int placeholder() {
        return placeholderRes;
    }

    /** 让页面重绘（封面变了，辉光跟着换色）。 */
    static void invalidate(View view) {
        if (view != null) {
            view.invalidate();
        }
    }
}
