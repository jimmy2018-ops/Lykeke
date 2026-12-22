package com.lykeke.launcher.motion;

/**
 * 「松手那一下算不算甩、该落到哪一页」的纯算术（motion 层，零 Android 依赖，可 JVM 直验）。
 *
 * <hr>
 * <p><b>为什么需要它</b>：本工程的横向分页容器（{@code desktop/ModeSwipeContainer}）
 * 是自绘的——用 {@code scrollTo} 摆三个模式页，没有 {@code RecyclerView} /
 * {@code ViewPager} 那套自带的 fling。松手之后原来只看位移够不够 48px，
 * 触屏上「短距离快甩」于是永远判成没滑：手指只走了二十几像素、末速度上千 px/s，
 * 页面照样原地弹回，体感就是「手指一松就死」。
 *
 * <p><b>为什么抽成纯类</b>：速度到落点的换算全是整数算术，抽出来就能在 JVM 单测里
 * 把「0 速度不甩 / 正负方向 / 到边钳制 / 极快速度封顶」逐条钉住；
 * 留在 View 里只能靠真机掐表，而车机上根本掐不出来。
 *
 * <p><b>一次甩 = 一页</b>：分页器不是列表。列表甩一下可以滑过十屏，分页器甩一下只该翻一页
 * ——否则用户甩一次就从壁纸页跳到地图页，中间那页连一帧都没画过，屏幕上只会闪一下。
 * 因此「惯性目标位移」在这个容器里的单位就是<b>一页</b>，落点由
 * {@link #landingPage(long, int, int)} 给。
 *
 * <p><b>到边就停，不回弹</b>：已经在首页还往后退方向甩、已经在末页还往前进方向甩，
 * 落点就是当前页——什么都不发生。这不只是省事：本容器的三页是并排的真实视图，
 * 越界一帧就会露出旁边那一页。
 *
 * <p><b>阈值 480 px/s 的来历</b>：与 {@code desktop/TouchGestureRules#PAGE_SWIPE_MIN_PX}
 * 同一支口径——48 像素在 100 毫秒内走完。平台的
 * {@code ViewConfiguration#getScaledMinimumFlingVelocity()} 默认只有 50dp/s
 * （160dpi 车机屏上是 50px/s），松手前的抖动就能越过，会让每一次轻点都带一次甩。
 */
public final class FlingKinematics {

    /**
     * 判定为「甩」的最小速度（像素 / 秒）。
     *
     * <p>理由见类注释（48px / 100ms）。改这个值等于改「多快才算甩」的产品口径，
     * 因此只在这里写一次，容器与单测引用同一个常量。
     */
    public static final int MIN_FLING_VELOCITY_PX_PER_S = 480;

    /**
     * 传给 {@code OverScroller} 的速度上限（像素 / 秒）。
     *
     * <p>手指甩得再快也不该让页面「飞出去」：车机屏宽 1280px，20000px/s 意味着一帧
     * 走 333px、二十几毫秒就跨完整屏，用户看到的只有闪一下。封顶之后快甩与极快甩手感一致
     * ——这正是「克制档」动效要的。
     */
    public static final int MAX_FLING_VELOCITY_PX_PER_S = 20000;

    /** 不改变页下标：没甩，或到了内容边界。 */
    public static final int STEP_NONE = 0;

    /** 进度前进一页（手指左移）。 */
    public static final int STEP_NEXT = 1;

    /** 进度后退一页（手指右移）。 */
    public static final int STEP_PREV = -1;

    private FlingKinematics() {
    }

    /**
     * 这段末速度够不够算一次甩。
     *
     * <p>取绝对值：左右两个方向的门槛必须是同一个数，否则「往左一甩就走、往右要更用力」
     * 这种不对称会一直没人发现。
     *
     * @param velocityPxPerS 进度方向速度（像素 / 秒，可负）
     * @return 达到 {@link #MIN_FLING_VELOCITY_PX_PER_S} 返回 true
     */
    public static boolean isFling(long velocityPxPerS) {
        return Math.abs(velocityPxPerS) >= MIN_FLING_VELOCITY_PX_PER_S;
    }

    /**
     * 速度 → 翻页步进。
     *
     * @param velocityPxPerS 进度方向速度（像素 / 秒，可负）
     * @return {@link #STEP_NEXT} / {@link #STEP_PREV}；不到门槛返回 {@link #STEP_NONE}
     */
    public static int stepOf(long velocityPxPerS) {
        if (!isFling(velocityPxPerS)) {
            return STEP_NONE;
        }
        return velocityPxPerS > 0L ? STEP_NEXT : STEP_PREV;
    }

    /**
     * 把速度收进 {@code OverScroller} 能吃的区间：保方向、封顶、清掉门槛以下的噪声。
     *
     * @param velocityPxPerS 进度方向速度
     * @return 用于 {@code OverScroller#fling} 的速度（像素 / 秒）；不构成甩时为 0
     */
    public static int boundVelocity(long velocityPxPerS) {
        if (!isFling(velocityPxPerS)) {
            return 0;
        }
        long capped = Math.min(Math.abs(velocityPxPerS), MAX_FLING_VELOCITY_PX_PER_S);
        return (int) (velocityPxPerS > 0L ? capped : -capped);
    }

    /**
     * 这次甩该落在哪一页。
     *
     * <p>四条规矩，全部可单测：
     * <ol>
     *   <li><b>不构成甩 → 当前页</b>（松手停在原地，与补惯性之前逐像素一致）；</li>
     *   <li><b>方向随速度符号</b>，一次甩只走<b>一页</b>（理由见类注释）；</li>
     *   <li><b>到内容边界 → 当前页</b>：首页往后退、末页往前进，都不动；</li>
     *   <li><b>非法页数 → 0</b>，越界当前页先钳进合法区间再判。</li>
     * </ol>
     *
     * @param velocityPxPerS 进度方向速度（像素 / 秒，可负）
     * @param fromPage       当前页下标
     * @param pageCount      页数
     * @return 落点页下标；不动时等于钳制后的当前页
     */
    public static int landingPage(long velocityPxPerS, int fromPage, int pageCount) {
        if (pageCount <= 0) {
            return 0;
        }
        int from = Math.max(0, Math.min(pageCount - 1, fromPage));
        int step = stepOf(velocityPxPerS);
        int target = from + step;
        if (target < 0 || target >= pageCount) {
            return from;                     // 撞到内容边界：停在原页
        }
        return target;
    }
}
