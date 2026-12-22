package com.lykeke.launcher.pip;

import android.view.SurfaceHolder;
import android.view.ViewGroup;

import com.lykeke.launcher.log.AppLog;

/**
 *
 * <p><b>它只做一件事</b>：造视图 → 接帧回调（判黑 → 分级自愈）→ 接 surface 与触摸回调 →
 * 挂进目标容器。「建屏」那一步不在这里（屏已经由 {@code VirtualDisplayController} 建好了），
 * 这里补的是「surface 到位之后接上」。
 *
 * <p><b>为什么两条路共用这一份</b>（小窗卡片 / 整屏壳）：建屏成功之后要做的四件事一模一样——
 * 建视图、给圆角挡弧配色、surface 就绪就 {@code attachSurface}、surface 没了就放屏。
 * 各写一份迟早出现「卡片那条会放屏、壳这条忘了放」。
 *
 * <p><b>surface 的三种结局各管各的</b>：
 * <ul>
 *   <li>就绪 → 把 surface 接到屏上；</li>
 *   <li>瞬时重建 → 摘掉死 surface（<b>不 release</b>），屏必须留着，新 surface 会接回同一块屏；</li>
 *   <li>真没了 → 先判内嵌，嵌着才放屏，否则一次无关的视图回收会把别处的屏一起拆掉。</li>
 * </ul>
 */
final class EmbedScreenAttachment {

    private static final String TAG = "EmbedCardHost";

    /** 宿主提供的出口：全部落到既有平台方法上，本类不自己建屏 / 放屏。 */
    interface Host {

        /** 屏上此刻是不是真嵌着（BACK 层清单与返回钮显隐读这一句）。 */
        boolean isEmbedded();

        /** 放掉这块屏（视图真被摘掉时才走到这里）。 */
        void releaseScreen();

        /** 小窗卡片的那条出口：从卡片上摘掉内嵌画面。 */
        void detachCardEmbedded();

        /** 整屏壳的那条出口：收起内嵌、回到桌面。 */
        void hideShell();
    }

    private final android.content.Context context;
    private final Host host;
    private final AndroidVirtualDisplayHost platformHost;
    private final VirtualDisplayController virtualDisplay;
    private final EmbedCardView cardOwner;

    /**
     * @param context        视图的 Context（与宿主同一份）
     * @param host           宿主出口（判内嵌 / 放屏 / 两条退出）
     * @param platformHost   平台宿主（surface 与自愈都落它上面）；可为 null
     * @param virtualDisplay 已建好的屏控制器
     * @param cardOwner      小窗卡片（退出时从卡片上摘画面）；整屏壳传 null
     */
    EmbedScreenAttachment(android.content.Context context, Host host,
                          AndroidVirtualDisplayHost platformHost,
                          VirtualDisplayController virtualDisplay, EmbedCardView cardOwner) {
        this.context = context;
        this.host = host;
        this.platformHost = platformHost;
        this.virtualDisplay = virtualDisplay;
        this.cardOwner = cardOwner;
    }

    /**
     * 造一块画面视图挂进目标容器。
     *
     * @param target   承载画面的容器
     * @param cornerColor 圆角遮挡弧用的颜色（与卡片底色一致，否则圆角处会露出异色）
     */
    void attachTo(ViewGroup target, int cornerColor) {
        final VirtualDisplayView view = new VirtualDisplayView(context);
        view.setCornerColor(cornerColor);
        // 出口（重拉 / 重建）由 VirtualDisplayHealActions 落到既有平台方法上。
        final BlackFrameDetector detector = new BlackFrameDetector();
        final PipSelfHeal selfHeal = new PipSelfHeal(
                new VirtualDisplayHealActions(platformHost, virtualDisplay, view));
        view.setFrameSink(new VirtualDisplayView.FrameSink() {
            @Override
            public void onFrame(int[] pixels, int width, int height, long timestampMs) {
                if (!detector.isBlindFrame(pixels, width, height, timestampMs)) {
                    selfHeal.onHealthyFrame();  // 画面回来了：本轮盲期结束，回到一级
                    return;
                }
                if (detector.shouldHeal() && selfHeal.heal(timestampMs)) {
                    detector.reset();           // 动作已出手：重新观察，给重拉 / 重建留起效时间
                }
            }
        });
        view.setListener(new ScreenListener(view));
        target.removeAllViews();
        target.addView(view, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    /** surface 与触摸的三种回调（拆成独立类只为把「挂」与「接线」各放一处）。 */
    private final class ScreenListener implements VirtualDisplayView.Listener {

        private final VirtualDisplayView view;

        ScreenListener(VirtualDisplayView view) {
            this.view = view;
        }

        @Override
        public void onSurfaceReady(SurfaceHolder holder) {
            if (platformHost != null) {
                platformHost.attachSurface(holder.getSurface());
            }
        }

        @Override
        public void onSurfaceLost() {
            // 摘掉死 surface（不 release）：合成端立刻停止往旧 surface 提交，
            // 新 surface 一到，onSurfaceReady 会把它接回同一块屏。
            if (platformHost != null) {
                platformHost.attachSurface(null);
            }
            AppLog.w(TAG, "surface 瞬时重建：摘 surface，保住承载面");
        }

        @Override
        public void onSurfaceGone() {
            // 否则一次无关的视图回收会把别处的屏一起拆掉。
            if (!host.isEmbedded()) {
                return;
            }
            // surface 没了，屏必须跟着放：否则它会一直往一块死 surface 上合成
            host.releaseScreen();
            if (cardOwner != null) {
                host.detachCardEmbedded();
            } else {
                host.hideShell();
            }
        }

        @Override
        public void onTouch(int action, float localX, float localY) {
            virtualDisplay.setViewSize(view.getWidth(), view.getHeight());
            virtualDisplay.injectTouch(action, localX, localY);
        }
    }
}
