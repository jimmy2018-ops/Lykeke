package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.view.KeyEvent;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.AboutInfo;
import com.lykeke.launcher.domain.IAboutInfo;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 关于页的渲染数据单测（P2-3）。
 *
 * <p>派单要求「不测 Android View 本身」，所以这里只测页面在 JVM 上能跑通的那部分：
 * 以 null context 构造（不 inflate 布局）后，读 assets 全文、异常回落、
 * 空清单兜底。布局本身由 lint 与真机/模拟器验收。
 *
 * <p>重点守一条：<b>清单指向的全文必须真的读得到</b>。界面把这条路径当唯一入口，
 * 读不到时不能崩、也不能假装读到了。
 */
public class AboutPageTest {

    /** 只给清单与版本的桩，避免单测依赖 PackageManager。 */
    private static IAboutInfo stub(String versionName, int versionCode, List<IAboutInfo.LicenseEntry> list) {
        final String name = versionName;
        final int code = versionCode;
        final List<IAboutInfo.LicenseEntry> entries = list;
        return new IAboutInfo() {
            @Override
            public String versionName() {
                return name;
            }

            @Override
            public int versionCode() {
                return code;
            }

            @Override
            public List<LicenseEntry> licenses() {
                return entries;
            }
        };
    }

    private static AboutPage page(IAboutInfo info) {
        return new AboutPage(null, info, null);
    }

    // ---------------- 构造 ----------------

    @Test
    public void pageBuildsWithoutContextOrData() {
        AboutPage page = page(null);
        assertFalse("JVM 上没有布局，全文态不该是可见的", page.isShowingFullText());
        page.showList();
        page.openFullText(null);
    }

    @Test
    public void pageAcceptsAnEmptyLicenseList() {
        AboutPage page = page(stub("0.1.0", 1, new ArrayList<IAboutInfo.LicenseEntry>()));
        assertFalse(page.isShowingFullText());
    }

    @Test
    public void pageToleratesNullListFromTheContract() {
        // 契约说永不返回 null，但实现一旦破了约定，页面也不能崩
        AboutPage page = page(stub("0.1.0", 1, null));
        assertFalse(page.isShowingFullText());
    }

    // ---------------- 全文读取 ----------------

    @Test
    public void apacheFullTextIsReadable() {
        String text = page(null).readAsset(AboutInfo.LICENSE_DIR + "LICENSE-Apache-2.0.txt");
        assertNotNull("界面读不到 Apache 全文，用户点开就是空白", text);
        assertTrue(text.contains("Apache License"));
    }

    @Test
    public void eplFullTextIsReadable() {
        String text = page(null).readAsset(AboutInfo.LICENSE_DIR + "LICENSE-EPL-1.0.txt");
        assertNotNull(text);
        assertTrue(text.contains("Eclipse Public License - v 1.0"));
    }

    @Test
    public void mitFullTextIsReadable() {
        String text = page(null).readAsset(AboutInfo.LICENSE_DIR + "LICENSE-carhelper.txt");
        assertNotNull(text);
        assertTrue(text.contains("MIT License"));
    }

    @Test
    public void missingAssetReturnsNullInsteadOfThrowing() {
        assertNull(page(null).readAsset(AboutInfo.LICENSE_DIR + "nope.txt"));
        assertNull(page(null).readAsset(""));
        assertNull(page(null).readAsset(null));
    }

    @Test
    public void everyBuiltInAssetIsReadableByThePage() {
        for (IAboutInfo.LicenseEntry entry : AboutInfo.BUILT_IN) {
            if (!entry.hasFullText()) {
                continue;
            }
            assertNotNull("清单里的 " + entry.licenseAsset + " 页面读不到",
                    page(null).readAsset(entry.licenseAsset));
        }
    }

    // ---------------- 无全文的条目 ----------------

    @Test
    public void entryWithoutFullTextDoesNotSwitchPages() {
        AboutPage page = page(null);
        page.openFullText(new IAboutInfo.LicenseEntry("某组件", "MIT", "https://example.com", ""));
        assertFalse("没有全文时不许切到一个空白页", page.isShowingFullText());
    }

    @Test
    public void openingRealTextSwitchesAndShowingListSwitchesBack() {
        AboutPage page = page(null);
        page.openFullText(new IAboutInfo.LicenseEntry("CarHelper", "MIT", "",
                AboutInfo.LICENSE_DIR + "LICENSE-carhelper.txt"));
        assertTrue(page.isShowingFullText());
        page.showList();
        assertFalse(page.isShowingFullText());
    }

    @Test
    public void entryWithMissingFileDoesNotSwitchPages() {
        AboutPage page = page(null);
        page.openFullText(new IAboutInfo.LicenseEntry("某组件", "MIT", "",
                AboutInfo.LICENSE_DIR + "ghost.txt"));
        assertFalse(page.isShowingFullText());
    }

    // ---------------- 无触摸屏：返回键分层 ----------------

    @Test
    public void backKeyIsNotConsumedOnTheList() {
        AboutPage page = page(null);
        assertFalse("清单态必须把返回键交还弹层，否则关于页关不掉",
                page.onKeyFromOverlay(KeyEvent.KEYCODE_BACK, down(KeyEvent.KEYCODE_BACK)));
    }

    @Test
    public void backKeyClosesTheFullTextFirst() {
        AboutPage page = page(null);
        page.openFullText(new IAboutInfo.LicenseEntry("OkHttp 3.12.13", "Apache-2.0", "",
                AboutInfo.LICENSE_DIR + "LICENSE-Apache-2.0.txt"));
        assertTrue("全文读到了就该切到全文态", page.isShowingFullText());
        assertTrue("全文态按返回键要被消费（先回清单）",
                page.onKeyFromOverlay(KeyEvent.KEYCODE_BACK, down(KeyEvent.KEYCODE_BACK)));
        assertFalse("回清单后状态要跟着退回来", page.isShowingFullText());
        assertFalse("再按一次返回键交还弹层关页面",
                page.onKeyFromOverlay(KeyEvent.KEYCODE_BACK, down(KeyEvent.KEYCODE_BACK)));
    }

    @Test
    public void otherKeysAreNeverConsumed() {
        AboutPage page = page(null);
        assertFalse(page.onKeyFromOverlay(KeyEvent.KEYCODE_DPAD_DOWN,
                down(KeyEvent.KEYCODE_DPAD_DOWN)));
        assertFalse(page.onKeyFromOverlay(KeyEvent.KEYCODE_DPAD_CENTER,
                down(KeyEvent.KEYCODE_DPAD_CENTER)));
    }

    @Test
    public void keyUpEventsAreIgnored() {
        AboutPage page = page(null);
        KeyEvent up = new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK);
        assertFalse("抬起不重复处理", page.onKeyFromOverlay(KeyEvent.KEYCODE_BACK, up));
        assertFalse(page.onKeyFromOverlay(KeyEvent.KEYCODE_BACK, null));
    }


    @Test
    public void openingValidQrEntersZoomAndBackExitsZoomFirst() {
        AboutPage page = page(null);
        assertFalse(page.isShowingQrZoom());

        page.openQrZoom(AboutDonateSection.KIND_WECHAT);
        assertTrue("点微信赞赏码应进入放大态", page.isShowingQrZoom());
        assertFalse("进入放大态时全文态应关闭", page.isShowingFullText());

        assertTrue("放大态按返回键应被消费（先退回清单）",
                page.onKeyFromOverlay(KeyEvent.KEYCODE_BACK, down(KeyEvent.KEYCODE_BACK)));
        assertFalse("退回清单后放大态应复位", page.isShowingQrZoom());
        assertFalse("再按返回键交还弹层关闭页面",
                page.onKeyFromOverlay(KeyEvent.KEYCODE_BACK, down(KeyEvent.KEYCODE_BACK)));
    }

    @Test
    public void invalidQrKindDoesNotEnterZoom() {
        AboutPage page = page(null);
        page.openQrZoom(-1);
        assertFalse(page.isShowingQrZoom());
        page.openQrZoom(99);
        assertFalse(page.isShowingQrZoom());
    }

    @Test
    public void donateResourceMappingsAndFrostedContractHold() throws IOException {
        assertTrue(AboutDonateSection.isValidKind(AboutDonateSection.KIND_WECHAT));
        assertTrue(AboutDonateSection.isValidKind(AboutDonateSection.KIND_ALIPAY));
        assertTrue(AboutDonateSection.isValidKind(AboutDonateSection.KIND_QQ));
        assertFalse(AboutDonateSection.isValidKind(-1));
        assertEquals(R.drawable.donate_wechat,
                AboutDonateSection.drawableResOf(AboutDonateSection.KIND_WECHAT));
        assertEquals(R.drawable.donate_alipay,
                AboutDonateSection.drawableResOf(AboutDonateSection.KIND_ALIPAY));
        assertEquals(R.drawable.donate_qq,
                AboutDonateSection.drawableResOf(AboutDonateSection.KIND_QQ));
        assertEquals(R.string.about_donate_qq_label,
                AboutDonateSection.labelResOf(AboutDonateSection.KIND_QQ));

        String sectionCode = readText("app/src/main/java/com/lykeke/launcher/ui/AboutDonateSection.java");
        assertTrue("联系与赞赏段必须走 LocalTextBackdrop.applyFrostedGlass",
                sectionCode.contains("LocalTextBackdrop.applyFrostedGlass("));
        assertFalse("不得给文字垫黑底胶囊 applyTextPill",
                sectionCode.contains("LocalTextBackdrop.applyTextPill("));
        assertFalse("不得给文字垫黑底胶囊 applyFocusableRow",
                sectionCode.contains("LocalTextBackdrop.applyFocusableRow("));

        String layout = readText("app/src/main/res/layout/page_about.xml");
        int donateIdx = layout.indexOf("id=\"@+id/about_section_donate\"");
        int versionIdx = layout.indexOf("id=\"@+id/about_section_version\"");
        assertTrue("联系与赞赏段必须前置到版本段之前", donateIdx > 0 && versionIdx > donateIdx);
        assertTrue(layout.contains("btn_about_donate_wechat"));
        assertTrue(layout.contains("btn_about_donate_alipay"));
        assertTrue(layout.contains("btn_about_donate_qq"));
        assertTrue(layout.contains("tv_about_donate_message"));
        assertTrue(layout.contains("about_donate_message"));
        assertTrue(layout.contains("about_qr_zoom_container"));
        assertFalse("不得保留签名提示控件", layout.contains("about_donate_security_notice"));

        String strings = readText("app/src/main/res/values/strings.xml");
        assertTrue(strings.contains(
                "☕ 如果本项目帮到了你，不妨请我喝一杯奶茶。所有赞赏都将投入项目维护，持续带来更好的功能。"));
        assertTrue(strings.contains("赞赏自愿，不影响使用"));
        assertFalse("不得保留 about_donate_security_notice",
                strings.contains("about_donate_security_notice"));
        assertFalse("不得写明 AOSP 平台签名分发", strings.contains("平台签名分发"));
        assertTrue(strings.contains("群号 1092322375"));
    }

    private static String readText(String relPath) throws IOException {
        File file = new File(relPath);
        if (!file.exists()) {
            file = new File("..", relPath);
        }
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private static KeyEvent down(int keyCode) {
        return new KeyEvent(KeyEvent.ACTION_DOWN, keyCode);
    }
}
