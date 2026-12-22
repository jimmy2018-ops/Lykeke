package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.pm.PackageManager;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;

import org.junit.Test;

/**
 * 应用图标解析单测（P1-1）。
 *
 * <p>派单要求覆盖「图标为 null / 抛异常 → 占位」两条回落路径。本项目纯 JVM 单测
 * （{@code returnDefaultValues}，不引 Robolectric），因此只测
 * {@link AppIcons#resolve(AppIcons.Source, String)} 这条纯逻辑：喂桩即可，
 * 不必上真机，也不必实例化真实 {@code PackageManager}。
 *
 * <p>「取不到图标」的回落物不是某个图标资源，而是 {@link AppIconPlate} 的通用应用轮廓
 * （深色界面上一律衬浅色圆角板），因此这里断言的是「返回 null 交给界面兜底」，
 * 不再断言某个 drawable id。
 */
public class AppIconsTest {

    // ---------------- 1. 已安装且有图标 ----------------

    @Test
    public void installedAppWithIconReturnsItsOwnIcon() {
        Drawable own = new ColorDrawable(0xFF123456);
        AppIcons.Slot slot = AppIcons.resolve(sourceReturning(own), "com.example.app");

        assertTrue(slot.installed());
        assertEquals("用应用自己的图标（运行时取，不入库）", own, slot.icon());
    }

    // ---------------- 2. 回落路径 ----------------

    @Test
    public void installedAppWithoutIconYieldsNullIconSoCallerFallsBack() {
        AppIcons.Slot slot = AppIcons.resolve(sourceReturning(null), "com.example.app");

        assertTrue("没有图标不等于没装", slot.installed());
        assertNull("图标为 null，界面据此回落占位", slot.icon());
    }

    @Test
    public void throwingSourceYieldsNullIconAndStaysInstalled() {
        AppIcons.Slot slot = AppIcons.resolve(throwingSource(new RuntimeException("ROM 裁剪")),
                "com.example.app");

        assertTrue("其它异常不误判为已卸载", slot.installed());
        assertNull("取图标抛异常不崩，图标回落占位", slot.icon());
    }

    @Test
    public void uninstalledAppIsReportedAsMissing() {
        AppIcons.Slot slot = AppIcons.resolve(
                throwingSource(new PackageManager.NameNotFoundException("没装")), "com.gone.app");

        assertFalse("明确未安装：槽位置灰", slot.installed());
        assertNull(slot.icon());
    }

    // ---------------- 3. 依赖缺失与空包名 ----------------

    @Test
    public void nullSourceIsTreatedAsMissing() {
        AppIcons.Slot slot = AppIcons.resolve((AppIcons.Source) null, "com.example.app");

        assertFalse(slot.installed());
        assertNull(slot.icon());
    }

    @Test
    public void blankPackageNameIsTreatedAsMissing() {
        final boolean[] called = new boolean[1];
        AppIcons.Source source = new AppIcons.Source() {
            @Override
            public Drawable load(String packageName) {
                called[0] = true;
                return new ColorDrawable(0xFF000000);
            }
        };

        assertFalse(AppIcons.resolve(source, null).installed());
        assertFalse(AppIcons.resolve(source, "").installed());
        assertFalse(AppIcons.resolve(source, "   ").installed());
        assertFalse("空白包名不该去问包管理器", called[0]);
    }

    @Test
    public void nullContextIsTreatedAsMissing() {
        AppIcons.Slot slot = AppIcons.resolve((android.content.Context) null, "com.example.app");

        assertFalse(slot.installed());
        assertNull(slot.icon());
    }

    @Test
    public void sourceFactoryReturnsNullWithoutContext() {
        assertNull(AppIcons.sourceOf(null));
    }

    @Test
    public void resolveNeverReturnsNull() {
        assertNotNull(AppIcons.resolve((AppIcons.Source) null, null));
        assertNotNull(AppIcons.resolve((android.content.Context) null, "x"));
    }

    // ---------------- 桩 ----------------

    private static AppIcons.Source sourceReturning(final Drawable icon) {
        return new AppIcons.Source() {
            @Override
            public Drawable load(String packageName) {
                return icon;
            }
        };
    }

    private static AppIcons.Source throwingSource(final Exception error) {
        return new AppIcons.Source() {
            @Override
            public Drawable load(String packageName) throws Exception {
                throw error;
            }
        };
    }
}
