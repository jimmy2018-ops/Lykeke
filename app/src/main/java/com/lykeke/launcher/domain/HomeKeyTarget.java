package com.lykeke.launcher.domain;

/**
 * 「按 HOME 键回到哪里」的目标档位（业务领域层，纯值，零 android import）。
 *
 * <hr>
 * <p><b>先说清能做到什么、做不到什么</b>（本轮最重要的一句诚实说明）
 *
 * <p>「默认桌面可配」这项能力落到 Android 上有两条完全不同的实现路径：
 * <ol>
 *   <li><b>代设系统默认桌面</b>：{@code PackageManager.addPreferredActivity}。需要
 *       {@code android.permission.SET_PREFERRED_APPLICATIONS}，那是<b>签名级权限</b>，
 *       普通应用拿不到；API 29+ 的 {@code RoleManager} 在 API 19 上根本不存在。
 *       <b>本工程两样都没有，也不去申请</b>——这条做不到，不假装做到。</li>
 *   <li><b>自己拦 HOME 键再跳转</b>：只有一种情况能拦——<b>本应用在前台</b>时，
 *       Activity 的 {@code onKeyDown(KEYCODE_HOME)} 会先拿到这次按键。别的应用在前台时，
 *       普通应用<b>没有任何公开 API</b> 能拦到 HOME（无障碍键过滤对 HOME 不可靠，
 *       而且本工程既有策略已把 HOME 列为「受保护键，全局通道一律不消费」，
 *       见 {@code keys/GlobalKeyPolicy#isProtectedKey}）。</li>
 * </ol>
 *
 * <p>所以本工程做的是第 2 条里<b>能做的部分</b>：在本桌面前台时按 HOME，回到用户选定的那一页；
 * 用户没在本桌面时，本类不承诺任何事，界面走「去系统设置设为默认桌面」的引导分支。
 *
 * <p><b>为什么默认档是「交给系统」而不是「本桌面壁纸页」</b>：既有行为是
 * {@code LauncherActivity.onKeyDown} 里 HOME → 壁纸模式。若默认档写成「壁纸页」，
 * 用户改过再复位之后行为一致；但「交给系统」这一档必须存在，否则用旋钮遍历时
 * 用户没有「别管我」这个出口。两档并存、默认取「本桌面壁纸页」——见 {@link #DEFAULT_TARGET}。
 */
public final class HomeKeyTarget {

    /** 目标：不干预，按 HOME 交给系统处理（等于本功能关闭）。 */
    public static final int TARGET_SYSTEM_HOME = 0;

    /** 目标：回到本桌面·壁纸首页。 */
    public static final int TARGET_WALLPAPER = 1;

    /** 目标：回到本桌面·车辆页。 */
    public static final int TARGET_VEHICLE = 2;

    /** 目标：回到本桌面·地图页。 */
    public static final int TARGET_MAP = 3;

    /**
     * 出厂档：本桌面·壁纸首页。
     *
     * <p>与 {@code LauncherActivity} 既有那条 HOME 分支<b>逐字等价</b>——
     * 出厂档不改任何既有行为，老用户升级后按 HOME 的结果一个字都不变。
     */
    public static final int DEFAULT_TARGET = TARGET_WALLPAPER;

    /** 全部可选项，顺序即界面上的列举顺序。 */
    private static final int[] ALL = {
            TARGET_SYSTEM_HOME, TARGET_WALLPAPER, TARGET_VEHICLE, TARGET_MAP,
    };

    private HomeKeyTarget() {
    }

    /**
     * 档位是否已登记。
     *
     * @param target 档位号
     * @return true 表示是合法档位
     */
    public static boolean isValid(int target) {
        for (int value : ALL) {
            if (value == target) {
                return true;
            }
        }
        return false;
    }

    /**
     * 脏值收敛：落盘残留、手改配置都可能塞进 7 或 -1。
     *
     * @param target 原始值
     * @return 合法档位；不认识的一律回 {@link #DEFAULT_TARGET}
     */
    public static int normalize(int target) {
        return isValid(target) ? target : DEFAULT_TARGET;
    }

    /** 全部可选项（界面遍历与单测逐项校验用）。 */
    public static int[] options() {
        return ALL.clone();
    }

    /**
     * 下一档（方向键 / 旋钮走完所有档位，到头回到第一档）。
     *
     * <p>做成循环而不是赛跑式的「到头停住」：本功能只有四档，循环一圈回来代价很小，
     * 而停在最后一档会让用户以为自己选错了却没法退。
     *
     * @param current 当前档位；非法值按 {@link #DEFAULT_TARGET} 处理
     * @return 下一档
     */
    public static int next(int current) {
        int safe = normalize(current);
        for (int i = 0; i < ALL.length; i++) {
            if (ALL[i] == safe) {
                return ALL[(i + 1) % ALL.length];
            }
        }
        return DEFAULT_TARGET;
    }

    /**
     * 档位 → 对应的桌面模式号（取值见 {@code desktop/LauncherMode}）。
     *
     * <p>本类不 import {@code desktop.LauncherMode}（那是 UI 层的页面常量，
     * domain 层引它会把依赖方向翻过来），因此这里只做数字映射，
     * 由 {@code HomeKeyDecision} 的调用方拿 {@code LauncherMode} 的值去对。
     * 两个数字必须一致——由 {@code HomeKeyTargetTest} 拿真实常量比对钉死。
     *
     * @param target 档位
     * @return 模式号；{@link #TARGET_SYSTEM_HOME} 返回 -1（没有对应页面）
     */
    public static int modeOf(int target) {
        switch (normalize(target)) {
            case TARGET_WALLPAPER:
                return 0;
            case TARGET_VEHICLE:
                return 1;
            case TARGET_MAP:
                return 2;
            default:
                return -1;
        }
    }

    /**
     * 档位 → 一句人话（界面直接显示）。
     *
     * @param target 档位
     * @return 永不为 null
     */
    public static String describe(int target) {
        switch (normalize(target)) {
            case TARGET_WALLPAPER:
                return "本桌面·壁纸页";
            case TARGET_VEHICLE:
                return "本桌面·车辆页";
            case TARGET_MAP:
                return "本桌面·地图页";
            default:
                return "交给系统（不干预）";
        }
    }
}
