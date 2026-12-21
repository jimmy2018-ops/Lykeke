package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.view.KeyEvent;
import android.view.View;
import android.widget.Button;

import com.lykeke.launcher.R;
import com.lykeke.launcher.domain.AboutInfo;
import com.lykeke.launcher.domain.CommunityLinks;
import com.lykeke.launcher.domain.IAboutInfo;
import com.lykeke.launcher.update.UpdateChecker;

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

    // ---------------- 项目主页展示与浏览器跳转 ----------------

    @Test
    public void repositoryUrlValidationAcceptsOnlyExplicitHttpsUrls() {
        assertTrue(AboutPage.isValidRepositoryUrl("https://github.com/example/repo"));
        assertTrue(AboutPage.isValidRepositoryUrl("  https://github.com/example/repo  "));
        assertTrue(AboutPage.isValidRepositoryUrl("https://github.com/username/repo"));
        assertFalse(AboutPage.isValidRepositoryUrl(null));
        assertFalse(AboutPage.isValidRepositoryUrl(""));
        assertFalse(AboutPage.isValidRepositoryUrl("   "));
        assertFalse(AboutPage.isValidRepositoryUrl("（本项目尚未配置公开仓库地址）"));
        assertFalse(AboutPage.isValidRepositoryUrl("https://github.com/user/lynkco-android"));
        assertFalse(AboutPage.isValidRepositoryUrl("https://github.com/user/lynkco-android/"));
        assertFalse(AboutPage.isValidRepositoryUrl("  https://www.github.com/user/lynkco-android  "));
        assertFalse(AboutPage.isValidRepositoryUrl("HTTPS://GITHUB.COM/User/lynkco-android"));
        assertFalse(AboutPage.isValidRepositoryUrl("https://github.com/user"));
        assertFalse(AboutPage.isValidRepositoryUrl("https://github.com/user/other-repo"));
        assertFalse(AboutPage.isValidRepositoryUrl("http://github.com/example/repo"));
        assertFalse(AboutPage.isValidRepositoryUrl("https://"));
        assertFalse(AboutPage.isValidRepositoryUrl("javascript:alert(1)"));
        assertFalse(AboutPage.isValidRepositoryUrl("file:///etc/hosts"));
        assertFalse(AboutPage.isValidRepositoryUrl("https://github.com/with space"));
    }

    @Test
    public void defaultBuildRepositoryPlaceholderDisablesButton() {
        String notConfigured = "（本项目尚未配置公开仓库地址）";
        RecordingContext clickCtx = new RecordingContext();
        TestableAboutPage clickablePage = new TestableAboutPage(true);
        clickablePage.clickContext = clickCtx;
        RecordingButton btn = new RecordingButton();
        String placeholderUrl = "https://github.com/user/lynkco-android";

        assertFalse("已知默认占位地址不得被判定为可跳转主页",
                AboutPage.isValidRepositoryUrl(placeholderUrl));
        assertEquals(notConfigured,
                clickablePage.bindRepositoryButton(btn, placeholderUrl, notConfigured));
        assertButtonDisabled(btn);

        assertEquals(notConfigured, clickablePage.bindRepositoryButton(btn, "", notConfigured));
        assertButtonDisabled(btn);

        assertEquals(notConfigured,
                clickablePage.bindRepositoryButton(btn, notConfigured, notConfigured));
        assertButtonDisabled(btn);

        String validUrl = "https://github.com/example/repo";
        assertEquals(validUrl,
                clickablePage.bindRepositoryButton(btn, "  " + validUrl + "  ", notConfigured));
        assertButtonEnabled(btn);
        btn.clickListener.onClick(btn);
        assertEquals(validUrl, clickablePage.lastClickedRepoUrl);
        assertEquals(1, clickCtx.startedIntents.size());
        assertEquals(R.string.about_repo_opened, clickablePage.lastStatusResId);

        assertEquals(notConfigured,
                clickablePage.bindRepositoryButton(btn, placeholderUrl, notConfigured));
        assertButtonDisabled(btn);
    }

    @Test
    public void communityLinksRepositoryBindingFollowsBuildConfigValidity() {
        String notConfigured = "（本项目尚未配置公开仓库地址）";
        RecordingContext clickCtx = new RecordingContext();
        TestableAboutPage page = new TestableAboutPage(true);
        page.clickContext = clickCtx;
        RecordingButton btn = new RecordingButton();
        String url = CommunityLinks.repositoryUrl();
        boolean validConfigured = UpdateChecker.endpointConfigured()
                && AboutPage.isValidRepositoryUrl(url);

        String displayed = page.bindRepositoryButton(btn, url, notConfigured);
        if (validConfigured) {
            assertEquals("已配置有效仓库地址时应展示完整 https 地址", url.trim(), displayed);
            assertButtonEnabled(btn);
            btn.clickListener.onClick(btn);
            assertEquals(url.trim(), page.lastClickedRepoUrl);
            assertEquals(1, clickCtx.startedIntents.size());
            assertEquals(R.string.about_repo_opened, page.lastStatusResId);
            return;
        }
        assertEquals("未配置或默认占位构建时应展示未配置提示", notConfigured, displayed);
        assertButtonDisabled(btn);
        assertTrue(clickCtx.startedIntents.isEmpty());
    }

    private static void assertButtonEnabled(RecordingButton btn) {
        assertTrue(btn.isEnabled());
        assertTrue(btn.isClickable());
        assertTrue(btn.focusableRecorded);
        assertFalse(btn.allCapsRecorded);
        assertEquals(1f, btn.getAlpha(), 0.001f);
        assertNotNull(btn.clickListener);
    }

    private static void assertButtonDisabled(RecordingButton btn) {
        assertFalse("默认构建或未配置端点下按钮必须禁用", btn.isEnabled());
        assertFalse(btn.isClickable());
        assertFalse(btn.focusableRecorded);
        assertFalse(btn.allCapsRecorded);
        assertEquals(0.45f, btn.getAlpha(), 0.001f);
        assertNull(btn.clickListener);
    }

    @Test
    public void repositoryLinkUsesSingleSourceAndFollowsLayoutContract() throws IOException {
        String pageCode = readText("app/src/main/java/com/lykeke/launcher/ui/AboutPage.java");
        assertTrue("项目主页必须复用 CommunityLinks.repositoryUrl()",
                pageCode.contains("CommunityLinks.repositoryUrl()"));
        assertFalse("UI 不许硬编码 github.com 地址", pageCode.contains("https://github.com"));
        assertTrue("打开浏览器必须走 Intent.ACTION_VIEW",
                pageCode.contains("Intent.ACTION_VIEW"));
        assertTrue("跨组件启动必须附带 FLAG_ACTIVITY_NEW_TASK",
                pageCode.contains("Intent.FLAG_ACTIVITY_NEW_TASK"));
        assertTrue("启动前必须校验 resolveActivity",
                pageCode.contains("intent.resolveActivity(pm)"));
        assertTrue("必须接入键盘焦点链缝补", pageCode.contains("linkRepositoryFocus()"));
        assertTrue("按钮必须纳入玻璃样式",
                pageCode.contains("R.id.btn_about_repository"));
        int bindIdx = pageCode.indexOf("bindRepositoryLink();");
        int focusIdx = pageCode.indexOf("FocusChain.link(");
        assertTrue("必须先刷新 btn_about_repository 可聚焦性再运行 FocusChain.link",
                bindIdx > 0 && focusIdx > bindIdx);

        String layout = readText("app/src/main/res/layout/page_about.xml");
        assertTrue("布局里必须有项目主页按钮", layout.contains("@+id/btn_about_repository"));
        int versionIdx = layout.indexOf("tv_about_version");
        int repoIdx = layout.indexOf("btn_about_repository");
        int licensesIdx = layout.indexOf("ll_about_licenses");
        assertTrue("btn_about_repository 必须位于版本行与许可清单之间",
                versionIdx > 0 && repoIdx > versionIdx && licensesIdx > repoIdx);
        assertTrue("按钮必须关闭全大写转换以保留原始地址",
                layout.contains("android:textAllCaps=\"false\""));
        assertTrue("按钮高度必须守住最小行高下限",
                layout.contains("android:minHeight=\"@dimen/page_row_height\""));

        String strings = readText("app/src/main/res/values/strings.xml");
        for (String key : new String[]{
                "about_repo_title", "about_repo_not_configured", "about_repo_no_browser",
                "about_repo_open_denied", "about_repo_unavailable", "about_repo_opened"}) {
            assertTrue("strings.xml 缺少 " + key, strings.contains("name=\"" + key + "\""));
        }
    }

    @Test
    public void openRepositoryUrlRejectsPlaceholderAndNonHttpsWithoutJumping() {
        RecordingContext ctx = new RecordingContext();
        TestableAboutPage page = new TestableAboutPage(true);

        assertFalse(page.openRepositoryUrl("（本项目尚未配置公开仓库地址）", ctx));
        assertEquals(R.string.about_repo_unavailable, page.lastStatusResId);
        assertFalse(page.openRepositoryUrl("https://github.com/user/lynkco-android", ctx));
        assertEquals(R.string.about_repo_unavailable, page.lastStatusResId);
        assertFalse(page.openRepositoryUrl("http://github.com/example/repo", ctx));
        assertEquals(R.string.about_repo_unavailable, page.lastStatusResId);
        assertTrue("未配置或非 https 地址绝不发起 startActivity", ctx.startedIntents.isEmpty());
    }

    @Test
    public void openRepositoryUrlPromptsWhenNoBrowserCanHandleIntent() {
        RecordingContext ctx = new RecordingContext();
        TestableAboutPage page = new TestableAboutPage(false);

        assertFalse(page.openRepositoryUrl("https://github.com/example/repo", ctx));
        assertEquals(R.string.about_repo_no_browser, page.lastStatusResId);
        assertTrue("无可用浏览器时不发起 startActivity", ctx.startedIntents.isEmpty());

        // 真实 hasViewHandler 路径下 PackageManager 为 null 时同样安全降级
        AboutPage plain = page(null);
        assertFalse(plain.openRepositoryUrl("https://github.com/example/repo", ctx));
    }

    @Test
    public void openRepositoryUrlLaunchesWhenBrowserAvailable() {
        RecordingContext ctx = new RecordingContext();
        TestableAboutPage page = new TestableAboutPage(true);

        assertTrue(page.openRepositoryUrl("https://github.com/example/repo", ctx));
        assertEquals(1, ctx.startedIntents.size());
        assertEquals(R.string.about_repo_opened, page.lastStatusResId);
    }

    @Test
    public void openRepositoryUrlPromptsOnActivityNotFoundOrSecurityException() {
        RecordingContext notFoundCtx = new RecordingContext();
        notFoundCtx.throwNotFound = true;
        TestableAboutPage page = new TestableAboutPage(true);

        assertFalse(page.openRepositoryUrl("https://github.com/example/repo", notFoundCtx));
        assertEquals(R.string.about_repo_no_browser, page.lastStatusResId);

        RecordingContext deniedCtx = new RecordingContext();
        deniedCtx.throwSecurity = true;
        assertFalse(page.openRepositoryUrl("https://github.com/example/repo", deniedCtx));
        assertEquals(R.string.about_repo_open_denied, page.lastStatusResId);
    }

    @Test
    public void openRepositoryUrlCatchesExceptionsDuringResolve() {
        RecordingContext ctx = new RecordingContext();
        TestableAboutPage securityOnResolve = new TestableAboutPage(false);
        securityOnResolve.resolveException = new SecurityException("resolve blocked");
        assertFalse(securityOnResolve.openRepositoryUrl("https://github.com/example/repo", ctx));
        assertEquals(R.string.about_repo_open_denied, securityOnResolve.lastStatusResId);

        TestableAboutPage runtimeOnResolve = new TestableAboutPage(false);
        runtimeOnResolve.resolveException = new IllegalStateException("pm died");
        assertFalse(runtimeOnResolve.openRepositoryUrl("https://github.com/example/repo", ctx));
        assertEquals(R.string.about_repo_no_browser, runtimeOnResolve.lastStatusResId);

        RecordingContext pmDeniedCtx = new RecordingContext();
        pmDeniedCtx.throwOnGetPm = true;
        TestableAboutPage realResolvePage = new TestableAboutPage(true);
        realResolvePage.useRealResolve = true;
        assertFalse(realResolvePage.openRepositoryUrl("https://github.com/example/repo", pmDeniedCtx));
        assertEquals(R.string.about_repo_open_denied, realResolvePage.lastStatusResId);
        assertTrue(ctx.startedIntents.isEmpty());
        assertTrue(pmDeniedCtx.startedIntents.isEmpty());
    }

    private static final class RecordingButton extends Button {
        private boolean enabled;
        private boolean clickable;
        private float alpha = 1f;
        boolean allCapsRecorded = true;
        boolean focusableRecorded;
        View.OnClickListener clickListener;

        RecordingButton() {
            super(null);
        }

        @Override public void setAllCaps(boolean allCaps) { this.allCapsRecorded = allCaps; }
        @Override public void setEnabled(boolean enabled) { this.enabled = enabled; }
        @Override public boolean isEnabled() { return enabled; }
        @Override public void setClickable(boolean clickable) { this.clickable = clickable; }
        @Override public boolean isClickable() { return clickable; }
        @Override public void setFocusable(boolean focusable) { this.focusableRecorded = focusable; }
        @Override public void setAlpha(float alpha) { this.alpha = alpha; }
        @Override public float getAlpha() { return alpha; }
        @Override public void setOnClickListener(View.OnClickListener l) { this.clickListener = l; }
    }

    private static final class TestableAboutPage extends AboutPage {
        private final boolean browserAvailable;
        boolean useRealResolve;
        RuntimeException resolveException;
        int lastStatusResId;
        RecordingContext clickContext;
        String lastClickedRepoUrl;

        TestableAboutPage(boolean browserAvailable) {
            super(null, (IAboutInfo) null, null);
            this.browserAvailable = browserAvailable;
        }

        @Override
        boolean openRepositoryUrl(String url) {
            this.lastClickedRepoUrl = url;
            if (clickContext != null) {
                return openRepositoryUrl(url, clickContext);
            }
            return super.openRepositoryUrl(url);
        }

        @Override
        boolean hasViewHandler(Context context, Intent intent) {
            if (resolveException != null) {
                throw resolveException;
            }
            if (useRealResolve) {
                return super.hasViewHandler(context, intent);
            }
            return browserAvailable;
        }

        @Override
        void reportStatus(Context context, int resId) {
            this.lastStatusResId = resId;
        }
    }

    private static final class RecordingContext extends ContextWrapper {
        final List<Intent> startedIntents = new ArrayList<Intent>();
        boolean throwNotFound;
        boolean throwSecurity;
        boolean throwOnGetPm;

        RecordingContext() {
            super(null);
        }

        @Override
        public PackageManager getPackageManager() {
            if (throwOnGetPm) {
                throw new SecurityException("pm denied");
            }
            return super.getPackageManager();
        }

        @Override
        public void startActivity(Intent intent) {
            if (throwNotFound) {
                throw new ActivityNotFoundException("no browser");
            }
            if (throwSecurity) {
                throw new SecurityException("blocked");
            }
            startedIntents.add(intent);
        }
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
