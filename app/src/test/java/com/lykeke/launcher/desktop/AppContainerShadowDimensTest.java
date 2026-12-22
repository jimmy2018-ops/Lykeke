package com.lykeke.launcher.desktop;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 *
 * <p>背景：`glass_text_shadow_radius / dx / dy` 原先只在 values-w900dp/dimens.xml 定义，
 * 而 AppContainerBarView / AppContainerChrome / AppContainerFloatStage /
 * AppContainerSlotCell 的多个构造函数无条件 getDimension。widthDp &lt; 900 的屏幕上
 * 资源解析失败直接崩溃。本轮修复在 values/dimens.xml 补默认值（4dp / 0dp / 1dp），
 * w700dp 档继承默认值即可。
 *
 * <p>守卫范围：只锁这三个资源名在默认 values 档存在（既定视觉参数的资源完整性），
 * 不要求所有限定资源都有默认。
 */
public class AppContainerShadowDimensTest {

    private static final String[] NAMES = {
        "glass_text_shadow_radius",
        "glass_text_shadow_dx",
        "glass_text_shadow_dy",
    };

    @Test
    public void shadowDimensExistInDefaultValuesBucket() throws IOException {
        String dimens = read("app/src/main/res/values/dimens.xml");
        for (String name : NAMES) {
            assertTrue("默认档 values/dimens.xml 必须定义 " + name
                            + "（widthDp<900 屏幕缺资源即崩）",
                    dimens.contains("<dimen name=\"" + name + "\">"));
        }
    }

    @Test
    public void w900BucketStillDefinesShadowDimens() throws IOException {
        String dimens = read("app/src/main/res/values-w900dp/dimens.xml");
        for (String name : NAMES) {
            assertTrue("w900dp 档不得删掉 " + name + "（本档是视觉真源）",
                    dimens.contains("<dimen name=\"" + name + "\">"));
        }
    }

    private static String read(String relPath) throws IOException {
        File direct = new File(relPath);
        File file = direct.isFile() ? direct : new File("../" + relPath);
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }
}
