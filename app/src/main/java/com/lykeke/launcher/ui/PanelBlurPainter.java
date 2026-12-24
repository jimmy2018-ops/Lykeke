package com.lykeke.launcher.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.renderscript.Allocation;
import android.renderscript.Element;
import android.renderscript.RenderScript;
import android.renderscript.ScriptIntrinsicBlur;

import com.lykeke.launcher.log.AppLog;

/**
 *
 * <p><b>只走 RenderScript 一条实现</b>：API 17+ 的 {@code ScriptIntrinsicBlur} 是目标车机
 * （硬件下限 API 19）上唯一可用的模糊路径，本类只做这一条。API 31+ 的
 * {@code RenderEffect} 产出必须走 {@code HardwareRenderer} + {@code RenderNode} 且只能在
 * 渲染线程上取，{@code minSdk 19} 的工程只能反射——本条不把未实现的东西登记成能力，
 * 也不为它保留一个恒真或恒假的判定。
 *
 * <p>不可用或初始化失败时 {@link #blur} 返回 {@code null}，上层原样保留半透明面板。
 *
 * <p><b>零新资源</b>：半径固定 {@link #BLUR_RADIUS_PX} 像素写死，不新增 {@code dimens.xml}。
 * <b>分层</b>：不 import {@code domain} / {@code data} / {@code net}——「能不能模糊」由
 * {@link PagePanelStyle} 按能力门算好，经 {@link Availability} 注入。
 */
public final class PanelBlurPainter {

    /**
     * 模糊半径（px）：固定值写死，全工程只有这一个半径。派单硬约束，不可改。
     *
     * {@link #blur} 直接把这个值丢给 {@code ScriptIntrinsicBlur} 去糊 256px 的缩略图，
     * 再放大回卡片尺寸——放大 4.8 倍，等效半径就成了 <b>约 96px</b>，整张卡糊成一块白片
     * （用户说的「边缘那么模糊」）。现在 {@link #blur} 按缩放比把它折算成缩略图坐标，
     * 放大回去正好还是 20px。所以这个常量保持 20，改的是它的<b>量纲</b>。</p>
     */
    static final int BLUR_RADIUS_PX = 20;

    /**
     * 模糊前的最大边长（px）：先缩小再算，老车机上的耗时与内存降一个数量级。
     *
     * 桌面左卡 738px 宽，裁出来缩到 256 再糊，最后由
     * {@code PanelBlurBackdrop.composite} 的 {@code drawBitmap} 直接拉回 738px——
     * 放大 2.9 倍，壁纸上的霓虹灯条、车灯光斑全被拉成一片糊白，
     * 而同一屏上 2/5 宽的胎压卡只放大 1.7 倍，看着就清楚得多（装机实测两张卡判若两卡）。
     * 512 把放大倍率压到 1.4 倍，纹理能看出来，耗时仍是老车机可接受量级
     * （512×512 的 ScriptIntrinsicBlur 在 IMX6 上约 20~30ms，且只在面板刷新时跑一次）。</p>
     */
    static final int MAX_EDGE_PX = 512;

    /** {@code ScriptIntrinsicBlur} 的半径合法区间是 1~25，越界会抛。 */
    private static final float MAX_RADIUS = 25f;

    private static final String TAG = "PanelBlurPainter";

    /** 「本机能不能模糊」出口：由 {@link PagePanelStyle} 从能力门推下来。 */
    public interface Availability {
        /** 是否有可用的模糊路径。 */
        boolean canBlur();
    }

    private static volatile Availability availability;
    private static volatile Context appContext;

    private PanelBlurPainter() {
    }

    /** 固定模糊半径（px）；供上层与单测核对，杜绝第二个半径值。 */
    public static int radiusPx() {
        return BLUR_RADIUS_PX;
    }

    /** 注入「能不能模糊」的判定；null 表示回到 {@link PagePanelStyle} 的能力门默认判定。 */
    static void bindAvailability(Availability source) {
        availability = source;
    }

    /** 挂应用上下文：{@code RenderScript.create} 需要真实 Context。 */
    static void bindContext(Context context) {
        if (context != null && appContext == null) {
            appContext = context.getApplicationContext();
        }
    }

    /**
     * 本机能不能做背景模糊。
     *
     * <p><b>两级来源</b>：优先用注入的判定（设置页据此决定开关出不出现，与开关共用同一个布尔）；
     * 没注入时回落到能力门 {@link PagePanelStyle#blurAvailable()}。回落这一条是必需的：
     * 全屏页在任何一次进设置页之前就可能被打开，只认注入的话，用户明明开着开关却看不到效果。
     */
    public static boolean canBlur() {
        Availability source = availability;
        return source != null ? source.canBlur() : PagePanelStyle.blurAvailable();
    }

    /**
     * 模糊一张位图。尺寸非法、能力不可用、RenderScript 建不起来，一律返回 {@code null}。
     *
     * {@link #BLUR_RADIUS_PX}=20 模糊，最后放大回卡片尺寸。放大倍率由卡片宽度决定
     * （1238px 的卡片是 4.8 倍），<b>模糊半径也被一起放大成约 96px</b>——
     * 于是圆角与直边都糊出十几像素的渐变，看着就是「边缘发虚」。
     * 现在把半径按缩放比折算回缩略图坐标，保证<b>最终视觉模糊量恒定</b>。</p>
     *
     * @param src      源位图；null / 已回收 / 尺寸为 0 返回 null（不崩）
     * @param radiusPx 半径（px）；≤0 时按 {@link #BLUR_RADIUS_PX}
     */
    public static Bitmap blur(Bitmap src, int radiusPx) {
        if (src == null || src.isRecycled() || src.getWidth() <= 0 || src.getHeight() <= 0
                || !canBlur()) {
            return null;
        }
        int wanted = radiusPx > 0 ? radiusPx : BLUR_RADIUS_PX;
        Bitmap scaled = downscale(src);
        if (scaled == null) {
            return null;
        }
        // 缩放比 = 原图宽 / 缩略图宽。半径按它折算，放大回去才是 wanted 那么多像素。
        float ratio = scaled.getWidth() <= 0 ? 1f : (float) src.getWidth() / scaled.getWidth();
        int scaledRadius = Math.round(wanted / Math.max(ratio, 1f));
        // ScriptIntrinsicBlur 的半径合法区间 1~25，夹住不抛
        scaledRadius = Math.max(1, Math.min((int) MAX_RADIUS, scaledRadius));
        Bitmap blurred = scriptBlur(scaled, scaledRadius);
        if (blurred != scaled && scaled != src && !scaled.isRecycled()) {
            scaled.recycle();       // 中间产物用完就还，老车机堆不大
        }
        return blurred;
    }

    /** 等比缩到 {@link #MAX_EDGE_PX} 以内的尺寸；非法入参返回 {@code {0, 0}}。纯函数，可单测。 */
    public static int[] blurTargetSize(int width, int height) {
        if (width <= 0 || height <= 0) {
            return new int[]{0, 0};
        }
        int longest = Math.max(width, height);
        if (longest <= MAX_EDGE_PX) {
            return new int[]{width, height};
        }
        float ratio = (float) MAX_EDGE_PX / longest;
        return new int[]{Math.max(1, Math.round(width * ratio)),
                Math.max(1, Math.round(height * ratio))};
    }

    // ---------------- 内部 ----------------

    /** 按 {@link #MAX_EDGE_PX} 缩小；本来就够小就原样返回（不复制没必要的位图）。 */
    private static Bitmap downscale(Bitmap src) {
        try {
            // ScriptIntrinsicBlur 只吃 8 位四通道，RGB_565 进去拿不到结果
            Bitmap source = src.getConfig() == Bitmap.Config.ARGB_8888
                    ? src : src.copy(Bitmap.Config.ARGB_8888, false);
            if (source == null) {
                return null;
            }
            int[] size = blurTargetSize(source.getWidth(), source.getHeight());
            return size[0] == source.getWidth() && size[1] == source.getHeight()
                    ? source : Bitmap.createScaledBitmap(source, size[0], size[1], true);
        } catch (OutOfMemoryError e) {
            AppLog.w(TAG, "缩图 OOM，回落半透明面板");
            return null;
        } catch (RuntimeException e) {
            AppLog.w(TAG, "缩图失败，回落半透明面板：" + e.getClass().getSimpleName());
            return null;
        }
    }

    /**
     * RenderScript 模糊。初始化整段在 try/catch 里：部分车机固件裁掉了 RenderScript 驱动，
     * {@code RenderScript.create} 会抛运行时异常；一律接住、记一行日志、返回 null，
     * 绝不让「开了个开关」把桌面带崩。
     */
    private static Bitmap scriptBlur(Bitmap scaled, int radiusPx) {
        Context context = appContext;
        if (context == null) {
            return null;        // 没有上下文建不出 RenderScript，交给上层降级
        }
        RenderScript rs = null;
        Allocation input = null;
        Allocation output = null;
        ScriptIntrinsicBlur script = null;
        try {
            rs = RenderScript.create(context);
            input = Allocation.createFromBitmap(rs, scaled);
            output = Allocation.createTyped(rs, input.getType());
            script = ScriptIntrinsicBlur.create(rs, Element.U8_4(rs));
            script.setRadius(Math.max(1f, Math.min(MAX_RADIUS, radiusPx)));
            script.setInput(input);
            script.forEach(output);
            Bitmap target = Bitmap.createBitmap(scaled.getWidth(), scaled.getHeight(),
                    Bitmap.Config.ARGB_8888);
            output.copyTo(target);
            AppLog.w(TAG, "RenderScript 模糊成功 " + target.getWidth() + "x"
                    + target.getHeight() + " r=" + radiusPx);
            return target;
        } catch (Throwable e) {
            // Throwable 而非 Exception：驱动缺失时也可能抛 Error 子类
            AppLog.w(TAG, "RenderScript 不可用，回落半透明面板：" + e.getClass().getSimpleName());
            return null;
        } finally {
            destroyQuietly(script, input, output, rs);
        }
    }

    /** 释放 RenderScript 相关对象；关不掉的忽略——结果已经拿到了。 */
    private static void destroyQuietly(ScriptIntrinsicBlur script, Allocation input,
                                       Allocation output, RenderScript rs) {
        try {
            if (script != null) {
                script.destroy();
            }
            if (input != null) {
                input.destroy();
            }
            if (output != null) {
                output.destroy();
            }
            if (rs != null) {
                rs.destroy();
            }
        } catch (RuntimeException ignored) {
            // copyTo 已完成，销毁失败不影响结果，也不值得抛到 UI 层
        }
    }
}
