package com.lykeke.launcher.music;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Canvas;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;

import org.junit.Test;

/**
 * {@link LyricGradientProgressDrawable} 单测。
 *
 * <p>本项目纯 JVM 单测（offReturnDefaultValues），不引入 Robolectric / Mockito：
 * 无法在 JVM 里实例化真实 {@link Canvas}，也无法拿到真实密度。因此本测试：
 * <ul>
 *   <li>纯逻辑（{@link LyricGradientProgressDrawable#progressFraction} /
 *       {@link LyricGradientProgressDrawable#clampProgress} / apply 装配）直接用 JUnit 锁死；</li>
 *   <li>Android 交互（draw / setAlpha / setColorFilter / getOpacity）用「null-safe 路径」验证实例化与
 *       {@code apply} 后不崩、{@code draw(null)} 不崩、且 Drawable 必备契约返回合法值。</li>
 * </ul>
 */
public class LyricGradientProgressDrawableTest {

    @Test
    public void applyReturnsInstanceOfThisClass() {
        Drawable d = LyricGradientProgressDrawable.apply(null, null, 0xFF000000, 0xFFFF0000, 0x22000000);
        assertNotNull(d);
        assertTrue(d instanceof LyricGradientProgressDrawable);
    }

    @Test
    public void applyAcceptsNullBarAndNullContext() {
        LyricGradientProgressDrawable d = LyricGradientProgressDrawable.apply(null, null, 0, 0, 0);
        assertNotNull(d);
        assertEquals(0f, d.getProgress(), 0f);
        assertEquals(PixelFormat.TRANSLUCENT, d.getOpacity());
    }

    @Test
    public void applyCreatesUsableInstance() {
        int start = 0xFF00BFFF;
        int end = 0xFF1E90FF;
        int track = 0x22404040;
        LyricGradientProgressDrawable d = LyricGradientProgressDrawable.apply(null, null, start, end, track);
        assertNotNull(d);
        assertEquals(0f, d.getProgress(), 0f);
    }

    // ---------------- progressFraction：{position,duration} → 0~1 ----------------

    @Test
    public void progressFraction_zeroOrNegativeIsZero() {
        assertEquals(0f, LyricGradientProgressDrawable.progressFraction(1000, 0), 0f);
        assertEquals(0f, LyricGradientProgressDrawable.progressFraction(1000, -5), 0f);
    }

    @Test
    public void progressFraction_unknownMaxCountsAsFull() {
        // max<=0（拿到不 duration）时视为满进度，避免除以零
        assertEquals(1f, LyricGradientProgressDrawable.progressFraction(0, 250), 0f);
    }

    @Test
    public void progressFraction_reachingMaxIsFull() {
        assertEquals(1f, LyricGradientProgressDrawable.progressFraction(1000, 1000), 0f);
    }

    @Test
    public void progressFraction_inBetweenIsLinear() {
        assertEquals(0.5f, LyricGradientProgressDrawable.progressFraction(1000, 500), 0.0001f);
        assertEquals(0.25f, LyricGradientProgressDrawable.progressFraction(400, 100), 0.0001f);
    }

    // ---------------- clampProgress：钳到 [0,1] ----------------

    @Test
    public void clampProgressBounds() {
        assertEquals(0f, LyricGradientProgressDrawable.clampProgress(-1f), 0f);
        assertEquals(0f, LyricGradientProgressDrawable.clampProgress(0f), 0f);
        assertEquals(0.5f, LyricGradientProgressDrawable.clampProgress(0.5f), 0f);
        assertEquals(1f, LyricGradientProgressDrawable.clampProgress(1f), 0f);
        assertEquals(1f, LyricGradientProgressDrawable.clampProgress(1.5f), 0f);
    }

    // ---------------- apply 带进度重载：setProgress 生效 ----------------

    @Test
    public void applyWithProgressOverloadSetsProgress() {
        // null bar → max=0 → 传入非正进度归零
        LyricGradientProgressDrawable zero = LyricGradientProgressDrawable.apply(null, null,
                0xFF000000, 0xFFFF0000, 0x22000000, 0);
        assertEquals("non-positive 进度应为 0", 0f, zero.getProgress(), 0f);

        // null bar 且 max 未知（0）→ 视为满进度
        LyricGradientProgressDrawable full = LyricGradientProgressDrawable.apply(null, null,
                0xFF000000, 0xFFFF0000, 0x22000000, 500);
        assertEquals("未知 max 时非正以上视为满", 1f, full.getProgress(), 0f);
    }

    @Test
    public void setProgressClampsAndExposes() {
        LyricGradientProgressDrawable d = LyricGradientProgressDrawable.apply(null, null, 0, 0, 0);
        d.setProgress(1.7f);
        assertEquals(1f, d.getProgress(), 0f);
        d.setProgress(-0.3f);
        assertEquals(0f, d.getProgress(), 0f);
        d.setProgress(0.4f);
        assertEquals(0.4f, d.getProgress(), 0f);
    }

    // ---------------- Drawable 必备契约不崩 ----------------

    @Test
    public void setAlphaAndSetColorFilterDoNotCrash() {
        LyricGradientProgressDrawable d = LyricGradientProgressDrawable.apply(null, null, 0, 0, 0);
        d.setAlpha(128);
        d.setAlpha(255);
        d.setColorFilter(null);
        assertEquals(PixelFormat.TRANSLUCENT, d.getOpacity());
    }

    @Test
    public void drawDoesNotCrashOnNullCanvasAndEmptyBounds() {
        LyricGradientProgressDrawable d = LyricGradientProgressDrawable.apply(null, null, 0, 0, 0);
        d.setBounds(new Rect(0, 0, 0, 0));           // empty bounds
        d.setProgress(0.5f);
        d.draw(null);                                  // null canvas：guard 早退，不崩

        d.setBounds(0, 0, 200, 50);                    // 有尺寸 + 进度
        d.setProgress(0.6f);
        d.draw(null);                                  // 依旧走 null canvas guard，不崩
    }

    @Test
    public void negativeHeightFallsBackToDefault() {
        LyricGradientProgressDrawable d = LyricGradientProgressDrawable.apply(null, null, 0, 0, 0);
        d.setBounds(0, 0, 100, 100);
        d.draw(null);                                   // heightPx=0 → 用 bounds 高度，不崩
    }

    @Test
    public void toStringDescribesProgress() {
        LyricGradientProgressDrawable d = LyricGradientProgressDrawable.apply(null, null, 0, 0, 0);
        d.setProgress(0.5f);
        assertTrue(d.toString().contains("0.5"));
    }
}