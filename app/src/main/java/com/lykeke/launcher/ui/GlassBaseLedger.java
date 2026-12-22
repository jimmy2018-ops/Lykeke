package com.lykeke.launcher.ui;

import android.graphics.drawable.Drawable;
import android.view.View;

/**
 * 玻璃底的回退账本（UI 表现层，包私有）：视图 → 它自己的底 + 我们贴上去的那张。
 *
 * <p><b>为什么单独一个类</b>：{@link PagePanelStyle} 管「版面规格 + 什么时候贴玻璃」，
 * 这里管「贴过之后怎么还回去」。两件事各有各的状态——混在一处，样式类就既出数字又攒账。
 *
 * <p><b>为什么不泄漏</b>：Drawable 经 {@code setBackground} 会把 callback 指回 View，所以
 * <b>贴上去的那张玻璃底绝不能用强引用存</b>——强引用 drawable 等于把 View 钉死在静态表里。
 * 这里用 {@code WeakHashMap} 做键（视图可回收，条目随之消失），「上次贴的那张」也包在
 * {@code WeakReference} 里：弱引用失效就答「不是」，退化成「重新记一次底」，结果仍正确。
 * {@code base} 存强引用是安全的：它是被我们覆盖掉的那块底，callback 已被置空、不反向指向 View。
 */
final class GlassBaseLedger {

    /** 账本本体：键是弱引用视图，值是一条回退账。 */
    private static final java.util.Map<View, BaseBackground> BASE_BACKGROUNDS =
            new java.util.WeakHashMap<View, BaseBackground>();

    private GlassBaseLedger() {
    }

    /** 一条回退账：视图自己的底（可为 null）+ 上次贴上去的那张玻璃底（弱引用，贴时必不为 null）。 */
    private static final class BaseBackground {
        final Drawable base;
        final java.lang.ref.WeakReference<Drawable> applied;

        BaseBackground(Drawable base, Drawable applied) {
            this.base = base;
            this.applied = new java.lang.ref.WeakReference<Drawable>(applied);
        }

        /** 上次贴上去的那张；弱引用已失效时为 null。 */
        Drawable applied() {
            return applied.get();
        }
    }

    /**
     * 贴玻璃前该不该把当前背景记成「视图自己的底」：当前这张不是我们上次贴的那张，就记。
     *
     * <p>{@code applied == null} 说明账本里没这条记录，当前这张只能是视图自己的底，照记。
     */
    static boolean shouldCaptureBase(Drawable current, Drawable applied) {
        return current != applied;
    }

    /** 记下视图自己的底，并把本次贴的那张存好（下次靠它认出「当前这张是我贴的」）。 */
    static void remember(View view, Drawable current, Drawable applied) {
        BaseBackground found = BASE_BACKGROUNDS.get(view);
        // 账本里没有、或视图自己又换过底（卡片重走了一遍 setBackgroundResource）→ 记新的底；
        // 否则保留原来的底，只更新「这次贴的是哪张」。base 为 null 也是有效记录。
        Drawable base = found == null || shouldCaptureBase(current, found.applied())
                ? current : found.base;
        BASE_BACKGROUNDS.put(view, new BaseBackground(base, applied));
    }

    /** 把视图的背景还回它自己的底；从未贴过玻璃（或视图已回收）时为空操作。 */
    static void restore(View view) {
        BaseBackground found = BASE_BACKGROUNDS.remove(view);
        if (found == null) {
            return;         // 没记过底：这张视图从来没贴过玻璃，关掉开关时什么都不用改
        }
        if (view.getBackground() != found.applied()) {
            return;         // 视图当前背景已不是我们贴的那张：别再往回盖
        }
        view.setBackground(found.base);
    }
}
