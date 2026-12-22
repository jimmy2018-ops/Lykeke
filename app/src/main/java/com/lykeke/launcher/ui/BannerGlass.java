package com.lykeke.launcher.ui;

import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.TextView;

import com.lykeke.launcher.R;

/**
 *
 * <p><b>修的是什么（两处假玻璃的第二处）</b>：这两条改前在 XML 里写着
 * {@code android:background="@color/overlay_scrim"}——{@code #CC05080E}，
 * <b>80% 深色的纯色板</b>：没有折射带、没有高光、没有发丝边，
 * 与同一屏上的玻璃卡片（胎压 / 天气 / Dock）完全不是一种材质。
 * 而它们偏偏是<b>桌面首屏会出现</b>的东西（首启「还不是默认桌面」、崩溃安全模式），
 * 割裂感第一眼就看得见。
 *
 * <p><b>怎么改</b>：底不在 XML 里写死，改由本类在代码里挂——
 * 与桌面卡片<b>同一套材质</b>：{@code sg_main_glass_*}（10%）+ {@code sg_card_edge_*}
 * + {@code sg_card_sheen_*}，外加 {@link GlassSpecularDrawable} 的
 * 边缘折射 / 上边一道短高光 / 内描边三层。参数全部来自既有令牌与 {@link CardGlassSpecular}，
 * <b>零新增色值</b>。
 *
 * <p><b>为什么矩形而不是胶囊</b>：安全模式条的父容器 {@code fl_safe_mode_host} 是
 * {@code match_parent}，条本身是<b>整屏宽</b>的一条横带；圆角只有
 * {@code card_radius} 一档（界面规范 §4），上下两角一圆就是「一张卡片横着放」。
 * 提示条在桌面 / 抽屉 / 工具箱里也是贴边的一条，同样按矩形处理。
 *
 * <p><b>壁纸从哪透上来</b>：两条都是 {@code FrameLayout} 的直接子节点，
 * 父链上<b>没有任何一层是不透明底</b>（桌面根不设背景、模式容器只有壁纸底座，
 * 安全模式容器与提示挂载点都是空壳）。因此玻璃底下面就是壁纸，
 * 本类只需要把「那一块壁纸」的模糊底与面亮度取过来。
 *
 * <p><b>分层</b>：只碰 View / TextView 与本包的两个取色工具，
 * 不 import {@code domain} / {@code data}，不读存储，不判系统版本。
 */
public final class BannerGlass {

    private BannerGlass() {
        // 纯静态工具：不允许实例化。
    }

    /**
     * 给一条横幅铺玻璃底 + 按实测面亮度定字色。
     *
     * <p><b>为什么字色也要跟着改</b>：底从 80% 深色板换成 10% 玻璃之后，
     * 原来那句「深底配 {@code fg} 亮字」的前提没了——壁纸若是浅色的，
     * 亮字压上去就读不出来。判据交给 {@link BackdropLuminance#inkOnGlass}：
     * 有实测按实测挑纯黑 / 纯白，采不到按档兜底。
     *
     * @param banner   横幅根视图；null 时什么都不做
     * @param night    true 表示夜间档
     * @param children 本条里要上色的文字（可空）
     */
    public static void apply(View banner, boolean night, TextView... children) {
        if (banner == null) {
            return;
        }
        Drawable base = BackdropLuminance.blurredBaseOf(banner);
        int padLeft = banner.getPaddingLeft();
        int padTop = banner.getPaddingTop();
        int padRight = banner.getPaddingRight();
        int padBottom = banner.getPaddingBottom();
        banner.setBackground(CardGlassBackdrop.plate(
                banner.getResources(), night, glassFill(banner, night), base, GlassArea.TOP));
        if (padLeft != 0 || padTop != 0 || padRight != 0 || padBottom != 0) {
            banner.setPadding(padLeft, padTop, padRight, padBottom);
        }
        int dark = banner.getResources().getColor(R.color.sg_text_primary_day);
        int light = banner.getResources().getColor(R.color.sg_text_primary_night);
        int ink = BackdropLuminance.inkOnGlass(banner, night, dark, light, GlassArea.TOP);
        if (children == null) {
            return;
        }
        for (TextView child : children) {
            if (child != null) {
                child.setTextColor(ink);
            }
        }
    }

    /**
     * 这条横幅的玻璃底色（<b>TOP 区</b>那一支的 RGB + 该区自己的 alpha）。
     *
     * 顶条是<b>打断视线</b>的一带——安全模式横幅的意思是「屏幕被夺了权，
     * 这台车现在不正常」。它必须比卡片与导航带都突出，否则用户扫过去看不见。
     * 因此它走 {@link GlassArea#TOP} 那一档（0x33 / 20%），而不是卡片那一档（0x1A / 10%）。
     *
     * <p>颜色仍与卡片<b>同一支</b>（日间白 / 夜间黑）——区域化只改 alpha，
     * <b>不引入彩色</b>。
     *
     * @param view  取资源表用
     * @param night true 表示夜间档
     * @return 拼好的 ARGB
     */
    private static int glassFill(View view, boolean night) {
        return GlassArea.fillColor(view.getResources(), GlassArea.TOP, night ? 1 : 0,
                GlassArea.fillAlpha(GlassArea.TOP, night ? 1 : 0));
    }
}
