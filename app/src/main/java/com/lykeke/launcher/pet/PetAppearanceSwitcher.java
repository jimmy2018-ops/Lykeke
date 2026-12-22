package com.lykeke.launcher.pet;

import android.content.Context;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import com.lykeke.launcher.R;

/**
 *
 * <p><b>为什么单独一个类</b>：切换外观牵动三处——落盘、气泡换皮、菜单里那行文案，
 * 外加一声 Toast。它是完整的一件事，而 {@code floatball/FloatBallService} 的行数红线
 * 已经贴着，所以整块搬出来，服务那边只剩「点了一下 → 调一次 {@link #toggle()}」。
 *
 * <p><b>三条入口共用 {@link #toggle()}</b>：长按（有触摸时）、菜单项、以及将来设置页的开关。
 * <b>落盘在前、换皮在后</b>——熄火断电时「用户选了哪种外观」不能丢。
 *
 * <p><b>为什么不把窗口也交给本类管</b>：窗口参数对象属于服务（它持有 {@code windowParams}
 * 与 {@code WindowManager}）。本类只通过 {@link Host} 让服务「重新应用一次外观」，
 * 不自己 {@code addView} / {@code removeView}。
 */
public final class PetAppearanceSwitcher {

    /** 服务要提供的两件事。 */
    public interface Host {

        /** 按当前落盘档位重新应用一次外观；实现里包含「重建可落点区间」。 */
        void applyAppearance();

        /** 窗口根视图；本类从它上面取菜单行改文案。 */
        View windowRoot();
    }

    private final Context context;
    private final Host host;

    /**
     * @param context 服务 Context；null 时所有动作静默
     * @param host    宿主；null 时所有动作静默
     */
    public PetAppearanceSwitcher(Context context, Host host) {
        this.context = context;
        this.host = host;
    }

    /** 切换一次外观并落盘，然后刷界面与文案。可重复调用。 */
    public void toggle() {
        if (context == null || host == null) {
            return;
        }
        boolean toPet = PetAppearance.toggleAppearance(context) == PetAppearance.APPEARANCE_PET;
        host.applyAppearance();
        refreshLabel();
        Toast.makeText(context, toPet ? R.string.pet_switched_to_pet
                : R.string.pet_switched_to_ball, Toast.LENGTH_SHORT).show();
    }

    /**
     * 刷新菜单里那行文案：写的是<b>切过去会变成什么</b>，不是当前是什么。
     *
     * <p>每次展开菜单都调一次——用户可能刚长按切过，菜单那行必须立刻跟上，
     * 否则显示的文字与实际相反。
     */
    public void refreshLabel() {
        if (context == null || host == null) {
            return;
        }
        View root = host.windowRoot();
        if (root == null) {
            return;
        }
        View item = root.findViewById(R.id.item_appearance);
        if (!(item instanceof TextView)) {
            return;
        }
        boolean pet = PetAppearance.appearance(context) == PetAppearance.APPEARANCE_PET;
        ((TextView) item).setText(pet
                ? R.string.pet_menu_appearance_ball : R.string.pet_menu_appearance_pet);
    }
}
