package com.lykeke.launcher.music;

import android.content.res.Resources;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.lykeke.launcher.R;
import com.lykeke.launcher.ui.SoftGlassScheme;

/**
 *
 * <p><b>为什么需要它</b>：音乐页有 9 个类、十几处直接读
 * {@code R.color.fg} / {@code R.color.muted_fg} 的地方（来源芯片、收音机三块、
 * 空状态块……）。页面接入日夜档之后，日间档整页变白底，这些字如果仍是深色主题的
 * 那两支（{@code fg} 是近白 {@code #F8FAFC}），就会变成「白字压白底」。
 *
 * <p>给每个类都加一个 {@code setDayNightMode} 是十几份会走样的真相；
 * 这里改成<b>按「当前字色是不是已知的某一档角色色」识别角色</b>，认得出才换、
 * 认不出原样保留——与 {@code ui/PageTextPalette} 同一思路，只是目标换成
 * {@link SoftGlassScheme} 的黑白双档角色。
 *
 * 于是「日间刷一次（白→黑）」之后，字色已经变成 {@code sg_text_primary_day}（黑）；
 * 再切到夜间时它既不是 {@code fg} 也不是夜间目标色，<b>认不出、留在黑色</b>——
 * 实测夜间档的「曲库」按钮只剩一个空框、字整个消失。
 * 现在把「两档的目标色」也算进识别集合：无论当前停在哪一档，都能认出角色并换到目标档。
 *
 * <p><b>只认主题角色</b>：状态色、品牌色、选中底上的反相字一律不动
 * （那些不是主题档能决定的）。
 */
final class MusicTextTint {

    private MusicTextTint() {
    }

    /**
     * 把一棵视图树里「属于主题角色的字色」按档重刷。
     *
     * @param root 子树根；为 null 时零动作
     * @param mode 日夜档（0 日 / 1 夜）
     */
    static void apply(View root, int mode) {
        if (root == null) {
            return;
        }
        Resources res = root.getResources();
        // 主文字角色：旧令牌 fg + 两档目标色
        int[] primaryFamily = {
                res.getColor(R.color.fg),
                SoftGlassScheme.color(res, SoftGlassScheme.ROLE_TEXT_PRIMARY, 0),
                SoftGlassScheme.color(res, SoftGlassScheme.ROLE_TEXT_PRIMARY, 1),
        };
        // 弱文字角色：旧令牌 muted_fg + 两档目标色
        int[] mutedFamily = {
                res.getColor(R.color.muted_fg),
                SoftGlassScheme.color(res, SoftGlassScheme.ROLE_TEXT_MUTED, 0),
                SoftGlassScheme.color(res, SoftGlassScheme.ROLE_TEXT_MUTED, 1),
        };
        int primary = SoftGlassScheme.color(res, SoftGlassScheme.ROLE_TEXT_PRIMARY, mode);
        int muted = SoftGlassScheme.color(res, SoftGlassScheme.ROLE_TEXT_MUTED, mode);
        tint(root, primaryFamily, mutedFamily, primary, muted);
    }

    /** 递归上色；ViewGroup 只做遍历。 */
    private static void tint(View view, int[] primaryFamily, int[] mutedFamily,
                             int primary, int muted) {
        if (view instanceof TextView) {
            TextView text = (TextView) view;
            int current = text.getCurrentTextColor();
            if (contains(primaryFamily, current)) {
                text.setTextColor(primary);
            } else if (contains(mutedFamily, current)) {
                text.setTextColor(muted);
            }
            // 认不出的一律保留：选中底上的反相字、状态色都不是「主题档」能决定的
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                tint(group.getChildAt(i), primaryFamily, mutedFamily, primary, muted);
            }
        }
    }

    /** 颜色是否属于这一族。 */
    private static boolean contains(int[] family, int color) {
        for (int candidate : family) {
            if (candidate == color) {
                return true;
            }
        }
        return false;
    }
}