package com.lykeke.launcher.music;

import android.content.Context;
import android.graphics.Bitmap;
import android.view.View;
import android.widget.ImageView;

import com.lykeke.launcher.R;

/**
 *
 * <p><b>为什么封面位单独一个类</b>：封面要从音频内嵌图里取（异步），
 * 取不到要回落占位图，而「取到 / 没取到 / 晚到的旧结果」这套归属判定
 * 已经由 {@link CoverPresenter} 与 {@link CoverLoader} 里写过一次了。
 * 这里只用 {@link CoverLoader} 的<b>本地文件</b>那条路（专辑封面就是内嵌图），
 * 晚到的旧结果由 {@link CoverLoader} 自己的请求序号拦掉，本类不必再记一份归属。
 *
 * <p><b>为什么只做专辑</b>：艺人 / 文件夹没有内嵌封面可取，
 * 画一块取不到图的空框不如不画（那一块干脆不显示）。
 *
 * <p><b>零新增色值</b>：占位图按日夜档换 {@code ic_vinyl_cover_day / _night}
 * （灰阶矢量自绘），底与边走 {@code sg_*} 令牌。
 *
 * <p><b>分层</b>：本类只 import {@code android.*} 与本包的 UI 类。
 */
final class MusicDetailCover implements CoverLoader.Observer {

    private final Context context;
    /** 封面位（可能为 null：艺人页 / 文件夹页不显示封面）。 */
    private ImageView view;
    /** 当前这一张封面属于哪首歌（防晚到的旧封面贴到新歌上）。 */
    private String owner;

    MusicDetailCover(Context context) {
        this.context = context;
    }

    /** 装上封面位。 */
    void bind(View target) {
        view = target instanceof ImageView ? (ImageView) target : null;
        if (view != null) {
            CoverLoader.get(context).addObserver(this);
        }
    }

    /**
     * 换封面。
     *
     * @param visible 要不要显示封面位（没有封面就整块不显示）
     * @param path    封面所在的那首歌的路径；null 时只显示占位图
     */
    void show(boolean visible, String path) {
        if (view == null) {
            return;
        }
        view.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (!visible) {
            owner = null;
            return;
        }
        applyPlaceholder();
        owner = path;
        if (path != null && !path.trim().isEmpty()) {
            CoverLoader.get(context).loadEmbedded(path);
        }
    }

    /**
     * 贴占位图。
     *
     * {@code scaleType=centerCrop} 下会放大溢出，已回退到原来那张能正常渲染的
     * {@code ic_vinyl_cover}；「占位图跟日夜档」单独一轮重做。
     */
    private void applyPlaceholder() {
        if (view == null) {
            return;
        }
        view.setImageResource(R.drawable.ic_vinyl_cover);
    }

    /** 封面加载完了：只有归属还是当前这一首才贴上去。 */
    @Override
    public void onCoverChanged(Bitmap bitmap) {
        if (view == null || bitmap == null) {
            return;
        }
        if (owner == null) {
            return;
        }
        view.setImageBitmap(bitmap);
    }

    /** 页面销毁：摘掉观察者（静态单例会一直引用着它）。 */
    void release() {
        if (view != null) {
            CoverLoader.get(context).removeObserver(this);
            view = null;
        }
    }
}
