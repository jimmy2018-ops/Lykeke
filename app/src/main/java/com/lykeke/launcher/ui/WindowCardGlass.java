package com.lykeke.launcher.ui;

import android.graphics.drawable.Drawable;
import android.view.View;

import com.lykeke.launcher.R;

/**
 *
 * <p><b>修的是什么</b>：应用更新页（{@code page_update.xml}）里两张卡原先在 XML 上写着
 * {@code android:background="@drawable/card"}——那支 drawable 是
 * {@code <solid android:color="@color/card" />}，<b>实色</b>：没有玻璃着色、没有边缘折射、
 * 没有 1dp 发丝边，与同屏其它卡片（走 {@link CardGlassBackdrop#plate}）不是一种材质。
 * 用户看到的就是「这一页的框是实心板，旁边那几块是玻璃」。
 *
 * <p><b>为什么不直接用 {@link CardGlassBackdrop#plate}</b>：那一支要调用方自己拼好
 * 「底色含 alpha」再递进来，而二级窗口里的卡片<b>统一用页面那一档</b>
 * （{@link CardBackdropOpacity#ALPHA_PLAIN}，10.2%）——与 {@link PageGlassSurface}
 * 铺整页时同一支底厚。拼色与取 alpha 是同一件事，收在本类里，五处调用点不必各拼一遍。
 *
 * <p><b>为什么不直接用 {@link PageGlassSurface}</b>：那是<b>整页</b>的底
 *  （{@code match_parent} 一大块、圆角取 {@code card_radius}）。卡片是页里的一格，
 * 两者层结构相同但用途不同；共用 {@link CardGlassBackdrop#plate} 这一支即可，
 * 不复制实现。
 *
 * <p><b>padding 会被抹掉</b>：{@code View.setBackground(drawable)} 会把该视图自己的
 * padding 重置成 drawable 的 padding（本项目的玻璃底 padding 为 0）。XML 里那些
 * {@code padding="14dp"} 在这一刻会归零、内容顶到卡边——早期迭代踩过两次。
 * 所以本类在挂底前<b>记下四边 padding，挂完原样写回</b>，调用方不必自己处理这件事。
 *
 * <p><b>零新增色值 / 零新增 drawable</b>：颜色全走 {@link SoftGlassScheme} 的
 * {@code sg_main_glass_*} / {@code sg_card_edge_*} / {@code sg_card_sheen_*} 角色，
 * 形状走 {@code card_radius} 与 {@code glass_edge_width} 既有令牌。
 *
 * <p><b>分层</b>：只 import {@code android.*} 与本包 UI 类，
 * 不 import {@code domain} / {@code data} / {@code net}，不读存储、不判系统版本。
 */
public final class WindowCardGlass {

    private WindowCardGlass() {
        // 纯静态工具：不允许实例化。
    }

    /**
     * 给页里一张卡挂玻璃底（按当档），并保住它原本的 padding。
     *
     * <p>缺件时静默跳过（布局里没有这张卡不算错）。
     *
     * @param card  卡片视图；null 时什么都不做
     * @param night true 表示夜间档
     */
    public static void apply(View card, boolean night) {
        if (card == null) {
            return;
        }
        int left = card.getPaddingLeft();
        int top = card.getPaddingTop();
        int right = card.getPaddingRight();
        int bottom = card.getPaddingBottom();
        card.setBackground(build(card, night));
        // setBackground 已把 padding 清成 drawable 的 padding（本工程玻璃底为 0），这里写回。
        card.setPadding(left, top, right, bottom);
    }

    /**
     * 建一张卡的玻璃底。
     *
     * <p>底厚与整页玻璃同一档（{@link CardBackdropOpacity#ALPHA_PLAIN}），
     * 色相走当档的 {@code sg_main_glass_*}，上面再叠
     * {@link CardGlassBackdrop#plate} 的折射 / 高光 / 厚度 / 发丝边。
     *
     * @param card  取资源表用；null 时返回 null
     * @param night true 表示夜间档
     * @return 可直接 {@code setBackground} 的 drawable；取不到时返回 null
     */
    public static Drawable build(View card, boolean night) {
        if (card == null) {
            return null;
        }
        int mode = night ? 1 : 0;
        int glass = GlassArea.fillOf(card.getResources(), GlassArea.MAIN, mode);
        int fill = CardGlassBackdrop.withAlpha(glass, CardBackdropOpacity.ALPHA_PLAIN);
        return CardGlassBackdrop.plate(card.getResources(), night, fill,
                BackdropLuminance.blurredBaseOf(card));
    }

    /**
     * 一张卡该用的圆角（px）：全站只有 {@code card_radius} 一档。
     *
     * <p>留给布局核对与单测断言用——圆角不许按卡片另立第二种。
     *
     * @param card 取资源表用；null 时返回 0
     * @return 圆角像素
     */
    public static float cornerRadiusPx(View card) {
        if (card == null) {
            return 0f;
        }
        return card.getResources().getDimension(R.dimen.card_radius);
    }
}
