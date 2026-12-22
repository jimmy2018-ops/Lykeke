package com.lykeke.launcher.desktop;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewTreeObserver;

import com.lykeke.launcher.log.AppLog;

/**
 * 首帧之后的统一入口：所有「可晚一点」的装配都从这里发。
 *
 * 首屏看得见的东西上。抽屉里的应用清单、天气、HUD 蓝牙、媒体会话跟踪、日夜闹钟、
 * 浮球服务，这些在用户还没看到桌面之前一件都不需要，压进 {@code onCreate}
 * 只会把首帧往后推。
 *
 * <p><b>为什么不用 {@code postDelayed(…, 300)} 猜时间</b>：猜出来的延迟在慢车上不可靠——
 * 快车等 300ms 是白等，慢车 300ms 时首帧还没出来，活还是压在首帧前。这里只用
 * 「第一帧真的已经呈现」这一个确定信号。
 *
 * <p><b>怎么保证「第一帧真的已经呈现」</b>：
 * {@link View#post} 的 Runnable 只是排进消息队列，它与 Choreographer 的 vsync 回调
 * <b>先于</b>第一帧执行，于是「延后」形同虚设。所以这里走三段式：
 * <ol>
 *   <li>等一次 {@code onPreDraw}：此时视图树已经测量、布局完，绘制即将开始；</li>
 *   <li>再 {@code post} 一次：等到这一帧真正提交给渲染线程之后；</li>
 *   <li>最后 {@code post} 到消息队列队尾：让出主线程，让首帧的栅格化先做完。</li>
 * </ol>
 * 三步都不读时间、不假设机器快慢，只等系统自己发出的「一帧做完了」。
 *
 * <p><b>只此一处实现</b>：禁止各处自己写 {@code handler.postDelayed} 猜延迟。
 *
 * <p><b>宿主已销毁则丢弃</b>：三步之间宿主可能被回收（用户切走、系统回收），
 * 每一步都重新判一次 {@link #isAlive}，不留悬空任务。
 */
final class AfterFirstFrame {

    private static final String TAG = "AfterFirstFrame";

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private AfterFirstFrame() {
    }

    /**
     * 在第一帧画完之后跑一次；宿主已销毁则丢弃。
     *
     * <p>可以重复调用（每次注册一份自己的任务），任务的执行顺序就是注册顺序——
     * 需要排队时，调用方把多件事放进<b>同一个</b> Runnable 里按序执行，
     * 而不是注册多个 Runnable 让它们并发抢主线程（见派单 §8.2）。
     *
     * @param activity 宿主；为 null 或已销毁时直接丢弃
     * @param work     要做的活；为 null 时忽略
     */
    static void runOnce(final Activity activity, final Runnable work) {
        if (activity == null || work == null) {
            return;
        }
        final View decor = activity.getWindow() != null
                ? activity.getWindow().getDecorView() : null;
        if (decor == null) {
            runWhenScheduled(activity, work);
            return;
        }
        // 注意：onCreate 里 decor 还没 attachToWindow，这里**不能**用
        // isAttachedToWindow() 当门槛——那会让所有 onCreate 期间的调用都掉进
        // 「下一轮消息」的兜底路径，实测首帧前就跑了（等于没推迟）。
        // 未 attach 时 getViewTreeObserver() 会建一个「游离」的观察者，挂上窗口时
        // 框架会把它合并进真正的观察者，监听器不会丢。
        final ViewTreeObserver observer = decor.getViewTreeObserver();
        if (observer == null || !observer.isAlive()) {
            runWhenScheduled(activity, work);
            return;
        }
        observer.addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                detach(decor, this);
                // 第一段：视图树已测量布局完，这一帧即将绘制。再 post 一次等它提交出去。
                decor.post(new Runnable() {
                    @Override
                    public void run() {
                        // 第二段：再排到队尾，让首帧的绘制与栅格化先做完。
                        MAIN.post(new Runnable() {
                            @Override
                            public void run() {
                                if (isAlive(activity)) {
                                    work.run();
                                } else {
                                    AppLog.w(TAG, "宿主已销毁，丢弃首帧后任务");
                                }
                            }
                        });
                    }
                });
                return true;
            }
        });
    }

    /**
     * 在「布局已算完、这一帧还没被绘制」时跑一次，锚点是任意视图。
     *
     * <p><b>与 {@link #runOnce} 的区别只有一帧</b>：{@code runOnce} 等首帧<b>画完</b>再跑，
     * 这里在首帧<b>画之前</b>跑。两者都保证「宽高已经量出来」——区别在屏幕上看不看得到：
     * 要在首帧里就把某个视图改成透明（例如卡片入场先置 alpha=0 再淡入）的场合，
     * 用 {@code runOnce} 会先让用户看见它、再让它灭掉重淡进来，那是一次可见的闪；
     * 用本方法则 alpha 与首帧的录制在同一帧里落地，用户只看见淡入。
     *
     * <p>只用来做「一次性、必须在首帧里生效」的事。可晚一点的事仍旧走 {@link #runOnce}
     * ——那才是冷启动瘦身的那条路。
     *
     * @param anchor 锚点视图；为 null 时忽略
     * @param work   要做的活；为 null 时忽略
     */
    static void runOnFirstLayout(final View anchor, final Runnable work) {
        if (anchor == null || work == null) {
            return;
        }
        ViewTreeObserver observer = anchor.getViewTreeObserver();
        if (observer == null || !observer.isAlive()) {
            // 连观察者都取不到：此刻就是「下一次绘制前」，直接跑；调用方自己判尺寸
            work.run();
            return;
        }
        observer.addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                detach(anchor, this);
                work.run();
                return true;                   // 这一帧照常绘制，带上刚改的属性
            }
        });
    }

    /**
     * 连 View 都还没挂上（异常早调用）：退到「下一轮消息」执行，语义最接近「此刻之后」。
     *
     * <p>这条路只在窗口还没建好时走到，正常冷启动不会命中；留着是为了让调用方
     * 不必自己判窗口状态。
     */
    private static void runWhenScheduled(final Activity activity, final Runnable work) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                if (isAlive(activity)) {
                    work.run();
                } else {
                    AppLog.w(TAG, "宿主已销毁，丢弃首帧后任务");
                }
            }
        });
    }

    /** 摘监听器：只在还活着时摘，避免 {@code ViewTreeObserver} 已被合并不上。 */
    private static void detach(View decor, ViewTreeObserver.OnPreDrawListener listener) {
        ViewTreeObserver observer = decor.getViewTreeObserver();
        if (observer.isAlive()) {
            observer.removeOnPreDrawListener(listener);
        }
    }

    /** 宿主是否还能安全地跑任务。 */
    private static boolean isAlive(Activity activity) {
        return activity != null && !activity.isFinishing() && !activity.isDestroyed();
    }
}
