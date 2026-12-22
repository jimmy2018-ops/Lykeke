package com.lykeke.launcher.ui;

import android.view.View;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 *
 * <p><b>为什么从 {@link PagePanelStyle} 里拆出来</b>：那边同时管面板规格、配色、玻璃判定，
 * 再把这份登记表塞在一起就过 500 行红线。这里只做一件事——记住哪些视图要重刷、各自的档。
 *
 * <p><b>为什么档位必须记在这里、而不是让调用方闭包捕获</b>：卡片在构造时宽高还是 0，
 * 玻璃贴不上，于是 {@code view.post} 排一个「测量后再贴」的任务；那个任务捕获的是<b>排队
 * 那一刻</b>的档位。随后 {@code setDayNightMode} 同步贴了新档玻璃，队列里的旧任务再到就把
 * 新档盖回去——文字已换档、底却被刷回另一档，实测夜间档浅字压在日间档浅底上只有 1.30:1。
 * 所以重贴时一律来这里查<b>当前</b>档，账本里永远只有最新一条。
 */
final class GlassRefreshLedger {

    /** 一个待重刷的目标。 */
    private static final class Target {
        final WeakReference<View> view;
        final boolean night;
        /** true = 浮层遮罩 / 桌面卡片（只换背景）；false = 全屏页面板（连 alpha 一起压）。 */
        final boolean glass;

        Target(View view, boolean night, boolean glass) {
            this.view = new WeakReference<View>(view);
            this.night = night;
            this.glass = glass;
        }
    }

    /** 弱引用：页面被 removeView 之后不该被这份表拖住不放。 */
    private static final List<Target> TARGETS = new ArrayList<Target>();

    private GlassRefreshLedger() {
    }

    /** 登记一个「开关变了要重刷」的目标；同一个视图只留一条（换了日夜档就更新成新的）。 */
    static void track(View view, boolean night, boolean glass) {
        if (view == null) {
            return;
        }
        for (Iterator<Target> it = TARGETS.iterator(); it.hasNext(); ) {
            View tracked = it.next().view.get();
            if (tracked == null || tracked == view) {
                it.remove();
            }
        }
        TARGETS.add(new Target(view, night, glass));
    }

    /**
     * 该视图当前的日夜档；没登记过（非玻璃目标）就用调用方给的档。
     *
     * <p>顺手摘掉已被回收的弱引用，省得表越用越长。
     */
    static boolean currentNight(View view, boolean fallback) {
        for (Iterator<Target> it = TARGETS.iterator(); it.hasNext(); ) {
            Target target = it.next();
            View tracked = target.view.get();
            if (tracked == null) {
                it.remove();
            } else if (tracked == view) {
                return target.night;
            }
        }
        return fallback;
    }

    /** 遍历还活着的目标；调用方可据此重刷，已被回收的条目就地摘掉。 */
    static void forEach(Visitor visitor) {
        if (visitor == null) {
            return;
        }
        for (Iterator<Target> it = TARGETS.iterator(); it.hasNext(); ) {
            Target target = it.next();
            View tracked = target.view.get();
            if (tracked == null) {
                it.remove();
            } else {
                visitor.visit(tracked, target.night, target.glass);
            }
        }
    }

    /** 遍历回调：一个待重刷的目标。 */
    interface Visitor {
        /**
         * @param view  还活着的视图
         * @param night 它当前的日夜档
         * @param glass true = 只换背景；false = 连 alpha 一起压
         */
        void visit(View view, boolean night, boolean glass);
    }
}
