package com.lykeke.launcher.ui;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/**
 * 液态玻璃真折射的<b>状态探针</b>。
 *
 * <p><b>它回答什么问题</b>：
 * 这句话在像素上<b>对应三种完全不同的成因</b>：
 * <ol>
 *   <li>折射层<b>压根没建出来</b>（底不是共享模糊位图 / 能力门不放行）；</li>
 *   <li>建出来了但被<b>降级闸关掉</b>（连续超帧预算 → 画未弯折的底）；</li>
 *   <li>建了也画了，但<b>位移太弱</b>，看着跟没弯折一样。</li>
 * </ol>
 * 这三种在实拍图上长得一模一样，<b>只有读得出运行期状态才分得开</b>。
 * 本探针把 {@link GlassRefractionStats} 的现状打成一行固定格式的日志：
 * <pre>
 * adb shell am broadcast -a com.lykeke.launcher.GLASS_STATE \
 *     -n com.lykeke.launcher/.ui.GlassStateProbeReceiver
 * adb logcat -d -s GlassProbe
 * </pre>
 *
 * <p><b>为什么不做成「点一下屏幕弹一行」</b>：那会把探针 UI 混进实拍图里
 * （早期迭代都栽在「取证页留了调试条」上）。日志通道不占任何像素。
 *
 * <p><b>为什么放在 debug 源集</b>：release 包里不需要它，
 * 而它会把一行内部计数打进 logcat——那是取证通道，不是产品行为。
 */
public class GlassStateProbeReceiver extends BroadcastReceiver {

    /** 探针日志标签：与生产日志分开，便于单独取证。 */
    public static final String TAG = "GlassProbe";

    /** 探针动作名。 */
    public static final String ACTION = "com.lykeke.launcher.GLASS_STATE";

    /** 「临时摘掉折射层」的额外参数。 */
    public static final String EXTRA_SUSPEND = "suspend";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !ACTION.equals(intent.getAction())) {
            return;
        }
        //。
        //
        // **为什么要有这一步**：验收要求「同一屏『有折射 / 临时摘掉折射层』两张 raw 截图，
        // 在发丝边内侧取一列像素量差，给出折了几 px」。
        // 只有真的摘掉过一次，才拿得到那个差值——观感说「看着像弯了」不算数。
        if (intent.hasExtra(EXTRA_SUSPEND)) {
            boolean suspend = intent.getBooleanExtra(EXTRA_SUSPEND, false);
            GlassRefractionStats.setSuspended(suspend);
            int invalidated = GlassRefractionDrawable.invalidateAll();
            Log.i(TAG, "GLASSSUSPEND suspend=" + (suspend ? 1 : 0)
                    + " invalidated=" + invalidated);
        }
        // 现状那一行（固定格式，脚本按字段抓）。
        Log.i(TAG, GlassRefractionStats.describe());
        // 逐帧成本的分布：p50 / p90 / p99 / max 一并打全。
        GlassFrameMeter.reportDistribution();
    }
}
