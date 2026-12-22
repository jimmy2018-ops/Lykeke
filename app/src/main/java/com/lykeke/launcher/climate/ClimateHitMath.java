package com.lykeke.launcher.climate;

/**
 *
 * <p><b>为什么单独一个类</b>：温度环、风量条、座椅段三块控件都在做同一件事——
 * 把触点坐标换算成「用户点的是哪一档」。三处各写一遍必然有一天算出三个答案
 * （用户点温度环 26° 却跳到 24°）。换算规则只有这一份，三块控件都调它。
 *
 * 点右半 = 加一档」。用户在温度环上点 26° 的位置，期望是直接到 26°，
 * 实际只是从当前 22° 加了半度——这就是用户说的「没办法触摸点击正确参数」。
 *
 * <p><b>热区下限 {@value #MIN_TOUCH_DP}dp</b>：车机触摸精度远低于手机，
 * 48dp 是 Android 的无障碍最小可点尺寸，低于它按不准。
 *
 * <p>无状态、不碰 View，可在 JVM 单测里直验。
 */
final class ClimateHitMath {

    /**
     * 最小可点边长（dp）。
     *
     * <p>48dp 来自 Android 无障碍指南（触摸目标下限），也是本工程其它页面按钮的高度档。
     */
    static final int MIN_TOUCH_DP = 48;

    private ClimateHitMath() {
    }

    /**
     * 按「触点在一条轴上落在第几段」求档位（含两端钳制）。
     *
     * <p>用于风量条与座椅段这类<b>等分格子</b>的控件：落在第 i 格就是第 i+1 档。
     *
     * @param position 触点在分段轴上的坐标（左→右 / 下→上），可越界
     * @param extent   分段轴的总长度（px）；非正数返回 {@code minLevel}
     * @param segments 分成几格（如风量 8 档要 8 格）；非正数返回 {@code minLevel}
     * @param minLevel 最小档位
     * @param maxLevel 最大档位
     * @return {@code minLevel ~ maxLevel}
     */
    static int levelAt(float position, int extent, int segments, int minLevel, int maxLevel) {
        if (extent <= 0 || segments <= 0 || maxLevel <= minLevel) {
            return minLevel;
        }
        float ratio = position / extent;
        if (ratio < 0f) {
            ratio = 0f;
        } else if (ratio >= 1f) {
            ratio = 1f - 1e-4f;         // 落在最右端仍算最后一格，不算出界
        }
        int index = (int) (ratio * segments);
        int level = minLevel + index;
        return Math.max(minLevel, Math.min(maxLevel, level));
    }

    /**
     * 温度环：把触点换算成<b>离它最近的刻度温度</b>。
     *
     * <p><b>换算是「角度 → 温度」而不是「左右半圆」</b>：环从
     * {@code startDeg} 顺时针画 {@code sweepDeg}，起点是最低温、终点是最高温。
     * 用户点在 26° 那根刻度上，算出来就该是 26°。
     *
     * <p><b>点在环外的处理</b>：触点离圆心太远 / 太近时仍按角度算——用户明显是想调那个方向，
     * 拒绝响应比「按最近的刻度来」更糟。角度落在弧外的空隙里（起点前 / 终点后那段缺口）
     * 时夹到两端：那是「再多也没有了」的语义，不是「什么都不做」。
     *
     * @param touchX   触点 x（控件内坐标）
     * @param touchY   触点 y（控件内坐标）
     * @param centerX  圆心 x
     * @param centerY  圆心 y
     * @param startDeg 弧的起始角度（Android {@code drawArc} 口径：0° 在 3 点方向，顺时针为正）
     * @param sweepDeg 弧扫过的角度（正数顺时针）
     * @param minTemp  最低温
     * @param maxTemp  最高温
     * @param step     温度步进
     * @return {@code minTemp ~ maxTemp} 之间、已吸附到 {@code step} 的温度
     */
    static float tempAt(float touchX, float touchY, float centerX, float centerY,
                        float startDeg, float sweepDeg, float minTemp, float maxTemp, float step) {
        if (sweepDeg <= 0f || maxTemp <= minTemp) {
            return minTemp;
        }
        float ratio = ratioAlongArc(touchX, touchY, centerX, centerY, startDeg, sweepDeg);
        float raw = minTemp + ratio * (maxTemp - minTemp);
        return snap(raw, minTemp, maxTemp, step);
    }

    /**
     * 触点在弧上的归一化位置（0 = 起点、1 = 终点）。
     *
     * <p>角度的「离起点多远」一律折到 {@code [0, sweep]} 区间：弧外的缺口部分按两端处理。
     *
     * <p><b>为什么是 {@code atan2(+dy, dx)} 而不是 {@code -dy}</b>：屏幕坐标 y 轴向下，
     * 而 {@code Canvas.drawArc} 的角度也以「屏幕 y 向下、顺时针为正」计量——
     * {@code TempDialView} 画刻度时正是 {@code cy + sin(angle) * r}。
     * 两者同一套口径，取负就会把整圈镜像成上下颠倒，点在 16° 上算出 20.5°。
     */
    static float ratioAlongArc(float touchX, float touchY, float centerX, float centerY,
                               float startDeg, float sweepDeg) {
        float dx = touchX - centerX;
        float dy = touchY - centerY;
        if (dx == 0f && dy == 0f) {
            return 0f;                   // 正中心：没有方向，按最低档（比乱跳一个值更可预期）
        }
        double deg = Math.toDegrees(Math.atan2(dy, dx));
        float offset = (float) ((deg - startDeg) % 360.0);
        if (offset < 0f) {
            offset += 360f;
        }
        float ratio = offset / sweepDeg;
        if (ratio < 0f) {
            return 0f;
        }
        return ratio > 1f ? 1f : ratio;
    }

    /**
     * 把温度吸附到最近的一档并钳在上下限内。
     *
     * <p>与 {@link ClimateState#snapToStep} 同一口径（先按步进取整、再压回一位小数），
     * 但这里额外钳住上下限，避免浮点乘除把 16.0 变成 15.999。
     *
     * @param raw    原始温度
     * @param minTemp 下限
     * @param maxTemp 上限
     * @param step    步进；非正数按 0.5 处理
     */
    static float snap(float raw, float minTemp, float maxTemp, float step) {
        float safeStep = step > 0f ? step : 0.5f;
        float clamped = Math.max(minTemp, Math.min(maxTemp, raw));
        float snapped = Math.round(clamped / safeStep) * safeStep;
        float rounded = Math.round(snapped * 10f) / 10f;
        return Math.max(minTemp, Math.min(maxTemp, rounded));
    }

    /**
     * 控件实际可点的边长（px）：不小于 {@value #MIN_TOUCH_DP}dp（以像素计）。
     *
     * <p>给「宽度小于 48dp 的细长控件」补热区用：返回的是「至少该有多大」，
     * 调用方据此决定要不要把触摸判定范围撑出去。
     *
     * @param extentPx 控件当前边长（px）
     * @param density  屏幕密度
     */
    static int atLeastMinTouch(int extentPx, float density) {
        int minPx = Math.round(MIN_TOUCH_DP * density);
        return Math.max(extentPx, minPx);
    }
}
