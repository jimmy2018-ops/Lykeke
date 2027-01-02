package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.view.KeyEvent;
import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import com.lykeke.launcher.cluster.skin.ClusterSkinGeometry;
import com.lykeke.launcher.cluster.skin.ClusterSkinState;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import javax.xml.parsers.DocumentBuilderFactory;

/**
 * 主屏预览弹层（{@link ClusterSkinPreviewDialog}）的 JVM 单测（不用 Robolectric）。
 *
 * <p>直接执行纯函数：写死样例快照、预览窗口与画布尺寸、三带在真实绘制变换下的落点；
 * 其余弹层契约（日夜切换、BACK、DPAD 焦点链、离窗清理、非持久、不碰副屏）走源码契约断言。
 */
public class ClusterSkinPreviewDialogTest {

    private static final String DIALOG =
            "app/src/main/java/com/lykeke/launcher/ui/ClusterSkinPreviewDialog.java";
    private static final String SKIN_VIEW =
            "app/src/main/java/com/lykeke/launcher/cluster/skin/ClusterSkinView.java";
    private static final String SKIN_RENDERER =
            "app/src/main/java/com/lykeke/launcher/cluster/skin/ClusterSkinRenderer.java";
    private static final String PANEL_STYLE =
            "app/src/main/java/com/lykeke/launcher/ui/PagePanelStyle.java";
    private static final String PAGE =
            "app/src/main/java/com/lykeke/launcher/ui/ClusterPositionPage.java";
    private static final String COLORS =
            "app/src/main/res/values/colors.xml";

    /** 主屏目标分辨率：1024×600、1080×600、1280×720。 */
    private static final int[][] RESOLUTIONS = {
            {1024, 600},
            {1080, 600},
            {1280, 720},
    };

    @Test
    public void sampleHasEveryRequiredFieldInDayAndNight() {
        boolean[] modes = {true, false};
        for (int i = 0; i < modes.length; i++) {
            boolean day = modes[i];
            ClusterSkinState s = ClusterSkinPreviewDialog.sampleSkinState(day);
            assertEquals(88f, s.getSpeedKmh(), 0.0001f);
            assertEquals("D", s.getGear());
            assertTrue("导航必须激活", s.isNavActive());
            assertEquals("直行", s.getNavActionText());
            assertEquals("中环路", s.getRoadName());
            assertEquals(300, s.getDistanceMeters());
            assertEquals(3, s.getLaneCount());
            assertEquals(0b10, s.getRecommendedLaneMask());
            assertFalse("第 0 条车道不推荐", s.isLaneRecommended(0));
            assertTrue("正中间第 1 条车道必须推荐", s.isLaneRecommended(1));
            assertFalse("第 2 条车道不推荐", s.isLaneRecommended(2));
            assertEquals(3, s.getVisibleLaneCount());
            assertEquals("前方并入主路", s.getLaneHint());
            assertEquals("风从东边来", s.getLyricText());
            assertEquals(0.55f, s.getLyricProgress(), 0.00001f);
            assertTrue("进度必须在 [0,1]", s.getLyricProgress() >= 0f && s.getLyricProgress() <= 1f);
            assertEquals(day, s.isDayMode());
            assertTrue(s.isLeftCardVisible());
            assertTrue(s.isLaneGridVisible());
            assertFalse(s.isLaneArrowFallback());
            assertTrue(s.isNavCardVisible());
            assertTrue(s.isLyricCardVisible());
        }
    }

    @Test
    public void sampleStringsAreRealUtf8NotMojibake() {
        ClusterSkinState s = ClusterSkinPreviewDialog.sampleSkinState(true);
        assertEquals(2, s.getNavActionText().length());
        assertEquals(0x76F4, s.getNavActionText().codePointAt(0));
        assertEquals(3, s.getRoadName().length());
        assertEquals(6, s.getLaneHint().length());
        assertEquals(5, s.getLyricText().length());
        assertEquals(0.44f, s.getSpeedFraction(), 0.0001f);
    }

    @Test
    public void dayNightFlipPreservesSampleFieldsAndUsesViewSetter() {
        ClusterSkinState day = ClusterSkinPreviewDialog.sampleSkinState(true);
        ClusterSkinState night = day.toBuilder().dayMode(false).build();
        assertFalse(night.isDayMode());
        assertTrue(night.getSpeedKmh() == day.getSpeedKmh()
                && night.getGear().equals(day.getGear())
                && night.isNavActive() == day.isNavActive()
                && night.getNavActionText().equals(day.getNavActionText())
                && night.getRoadName().equals(day.getRoadName())
                && night.getDistanceMeters() == day.getDistanceMeters()
                && night.getLaneCount() == day.getLaneCount()
                && night.getRecommendedLaneMask() == day.getRecommendedLaneMask()
                && night.getLaneHint().equals(day.getLaneHint())
                && night.getLyricText().equals(day.getLyricText())
                && night.getLyricProgress() == day.getLyricProgress());

        String viewSrc = stripComments(read(SKIN_VIEW));
        String setDay = methodBody(viewSrc, "public void setDayMode(");
        assertTrue(setDay.contains("state.toBuilder().dayMode(dayMode).build()"));
        assertTrue(setDay.contains("renderer.setDayMode(dayMode)"));

        String dialogSrc = stripComments(read(DIALOG));
        String apply = methodBody(dialogSrc, "private void applyPreviewDayNight(");
        assertTrue(apply.contains("skinView.setDayMode(dayMode)"));
        assertTrue(apply.contains("dayNightButton.setText("));

        String toggle = methodBody(dialogSrc, "private void togglePreviewDayNight(");
        assertTrue(toggle.contains("dayMode = !dayMode"));
        assertTrue(toggle.contains("applyPreviewDayNight()"));
    }

    @Test
    public void initialDayModeFollowsLauncherDayNight() {
        String dialogSrc = stripComments(read(DIALOG));
        String show = methodBody(dialogSrc, "public void show()");
        assertTrue("默认白天/夜间档取当前 launcher 日夜档",
                show.contains("boolean launcherNight = PageNightMode.isNight()")
                        && show.contains("dayMode = !launcherNight"));
        assertTrue("show 中显式刷一次预览外框/标题/按钮/画布档", show.contains("applyPreviewDayNight()"));
        assertFalse("外框已改不透明实底，不再套玻璃模糊（壁纸模糊回调会异步改写预览字色与底）",
                dialogSrc.contains("applyBlurGlass"));
        assertTrue(dialogSrc.contains("SoftGlassScheme.ROLE_PAGE_BG"));
        assertTrue(dialogSrc.contains("R.dimen.card_radius"));
    }

    @Test
    public void previewFrameTitleButtonsFollowPreviewDayNightAndStayHighContrast() {
        String dialogSrc = stripComments(read(DIALOG));
        String apply = methodBody(dialogSrc, "private void applyPreviewDayNight(");
        assertTrue("night=!dayMode，SoftGlassScheme 档参 0=白天/1=夜间",
                apply.contains("boolean night = !dayMode") && apply.contains("int mode = dayMode ? 0 : 1"));
        assertFalse("切预览档后外框与按钮只用 dayMode，不再看 launcher 初始档", apply.contains("launcherNight"));
        assertTrue(apply.contains("cardBackground.setColor(") && apply.contains("SoftGlassScheme.ROLE_PAGE_BG"));
        assertTrue(apply.contains("title.setTextColor(") && apply.contains("SoftGlassScheme.ROLE_TEXT_PRIMARY"));
        assertTrue(apply.contains("styleButton(dayNightButton, night, false)") && apply.contains("styleButton(closeButton, night, true)"));
        assertTrue(apply.contains("skinView.setDayMode(dayMode)"));

        String style = methodBody(dialogSrc, "private void styleButton(");
        assertTrue(style.contains("R.drawable.bg_dialog_btn_primary_night") && style.contains("R.drawable.bg_dialog_btn_primary_day"));
        assertTrue(style.contains("R.drawable.bg_dialog_btn_secondary_night") && style.contains("R.drawable.bg_dialog_btn_secondary_day"));
        assertTrue("关闭主按钮保持实心墨底反白字（字取 ROLE_PAGE_BG）", style.contains("SoftGlassScheme.ROLE_PAGE_BG"));

        assertContrastAtLeast(7.0, "sg_text_primary_day", "sg_page_bg_day");
        assertContrastAtLeast(7.0, "sg_text_primary_night", "sg_page_bg_night");
        assertContrastAtLeast(7.0, "sg_page_bg_day", "sg_accent_day");
        assertContrastAtLeast(7.0, "sg_page_bg_night", "sg_accent_night");
    }

    @Test
    public void opaqueDayNightBackdropUsesSgTokensBehindTransparentCanvas() {
        String dialogSrc = stripComments(read(DIALOG));
        String compact = dialogSrc.replaceAll("\\s+", " ");
        assertTrue("画布底必须是不透明 pageBackgroundColor，传 night=!dayMode",
                compact.contains("stage.setBackgroundColor(PagePanelStyle.pageBackgroundColor( ")
                        && compact.contains("host.getResources(), !dayMode))"));
        assertFalse("透明画布本身不许刷底盖掉透明层", dialogSrc.contains("skinView.setBackgroundColor("));
        assertFalse(dialogSrc.contains("skinView.setBackgroundDrawable("));
        assertFalse("不许写死十六进制颜色", dialogSrc.contains("0xFF") || dialogSrc.contains("0xff"));
        assertFalse(dialogSrc.contains("Color.parseColor"));
        assertFalse(dialogSrc.contains("Color.rgb("));
        assertFalse(dialogSrc.contains("Color.argb("));
        assertTrue("只允许 Color.TRANSPARENT 这类系统常量", dialogSrc.contains("Color.TRANSPARENT"));

        String panelSrc = stripComments(read(PANEL_STYLE));
        String bgBody = methodBody(panelSrc, "public static int pageBackgroundColor(");
        assertTrue(bgBody.contains("R.color.sg_page_bg_night") && bgBody.contains("R.color.sg_page_bg_day"));
        assertOpaqueColorToken("sg_page_bg_day");
        assertOpaqueColorToken("sg_page_bg_night");
    }

    @Test
    public void previewWindowSizeFitsTargetsNear92Percent16x9() {
        for (int i = 0; i < RESOLUTIONS.length; i++) {
            int w = RESOLUTIONS[i][0];
            int h = RESOLUTIONS[i][1];
            checkSizeForResolution(w, h, 1f, true);
        }
        checkSizeForResolution(1024, 600, 2f, true);
        checkSizeForResolution(1280, 720, 2f, true);
        // 退化输入也不许算出非正尺寸
        int[] tiny = ClusterSkinPreviewDialog.previewWindowSize(4, 4, 0f);
        assertTrue(tiny[0] > 0 && tiny[1] > 0 && tiny[2] > 0 && tiny[3] > 0);
    }

    @Test
    public void ultraWideScreenFallsBackToFitHeightStill16x9AndUnclipped() {
        int w = 1920;
        int h = 720;
        int[] s = ClusterSkinPreviewDialog.previewWindowSize(w, h, 1f);
        assertTrue("超高屏上高度优先：卡片不许超出屏幕高度", s[1] < h && s[0] < w);
        assertEquals(16.0 / 9.0, s[0] / (double) s[1], 0.003);
        assertBandsInsideStage(s[2], s[3]);
    }

    @Test
    public void allThreeBandsLandInsideStageWithoutClipping() {
        String rendererSrc = stripComments(read(SKIN_RENDERER));
        String drawFrame = methodBody(rendererSrc, "void drawFrame(");
        assertTrue("真实绘制变换必须就是 scaleFor / offsetXFor / offsetYFor",
                drawFrame.contains("ClusterSkinGeometry.scaleFor(w, h)")
                        && drawFrame.contains("ClusterSkinGeometry.offsetXFor(w, h)")
                        && drawFrame.contains("ClusterSkinGeometry.offsetYFor(w, h)"));

        for (int i = 0; i < RESOLUTIONS.length; i++) {
            int[] size = ClusterSkinPreviewDialog.previewWindowSize(
                    RESOLUTIONS[i][0], RESOLUTIONS[i][1], 1f);
            assertBandsInsideStage(size[2], size[3]);
        }
    }

    @Test
    public void previewDialogRendersNewClusterSkinViewWithSampleOnly() {
        String dialogSrc = stripComments(read(DIALOG));
        assertTrue(dialogSrc.contains("new ClusterSkinView(host)"));
        assertTrue(dialogSrc.contains("skinView.render(sampleSkinState(dayMode))"));
        assertTrue(dialogSrc.contains("stage.setFocusable(false)"));
        assertTrue(dialogSrc.contains("skinView.setFocusable(false)"));
        assertTrue(dialogSrc.contains("setOnClickListener("));
        assertTrue("不能为画布申请 Android 焦点，免得 DPAD 两钮收不到键",
                !dialogSrc.contains("skinView.setFocusable(true)"));
    }

    @Test
    public void backDismissesDialogAndConsumesDownAndUpSoHostStaysOpen() {
        String dialogSrc = stripComments(read(DIALOG));
        String callbacks = methodBody(dialogSrc, "private void bindDialogCallbacks(");
        assertTrue(callbacks.contains("target.setOnKeyListener("));
        assertTrue(callbacks.contains("if (keyCode != KeyEvent.KEYCODE_BACK)"));
        assertTrue(callbacks.contains("KeyEvent.ACTION_DOWN"));
        assertTrue(callbacks.contains("dismiss()"));
        assertTrue("非 BACK 才 return false", countOccurrences(callbacks, "return false;") == 1);
        String onKey = methodBody(callbacks, "public boolean onKey(");
        assertTrue("onKey 末尾统一 return true", onKey.replaceAll("\\s+", " ").trim().endsWith("return true; }"));
        assertTrue("dismiss 必须受 BACK_KEY_DISMISS 守卫，ACTION_DOWN 不得直接 dismiss",
                onKey.contains("previewBackDecision(") && onKey.contains("BACK_KEY_DISMISS")
                        && onKey.indexOf("previewBackDecision(") < onKey.indexOf("dismiss();")
                        && onKey.indexOf("dismiss();") < onKey.lastIndexOf("return true;"));
        assertFalse("绝不动宿主 Activity 的返回栈", dialogSrc.contains("host.finish()")
                || dialogSrc.contains("onBackPressed("));
        assertTrue(dialogSrc.contains("created.setCancelable(true)"));
        assertTrue("shell 是全屏的，外部点击由自建遮罩捕获并 dismiss",
                dialogSrc.contains("created.setCanceledOnTouchOutside(false)")
                        && dialogSrc.contains("outside.setOnClickListener("));
    }

    @Test
    public void twoDialogButtonsAreDpadFocusableAndLinkedWithoutTrappingOutside() {
        String dialogSrc = stripComments(read(DIALOG));
        assertFalse("不许开 touchMode 焦点，否则车机触屏首下只抢焦点不点击",
                dialogSrc.contains("setFocusableInTouchMode(true)"));
        assertTrue(dialogSrc.contains("button.setFocusable(true)"));

        String links = methodBody(dialogSrc, "private void linkPreviewFocus(");
        assertTrue(links.contains("dayNightButton.setNextFocusLeftId(closeId)"));
        assertTrue(links.contains("dayNightButton.setNextFocusRightId(closeId)"));
        assertTrue(links.contains("closeButton.setNextFocusLeftId(dayId)"));
        assertTrue(links.contains("closeButton.setNextFocusRightId(dayId)"));
        assertTrue(links.contains("dayNightButton.setNextFocusUpId(dayId)"));
        assertTrue(links.contains("dayNightButton.setNextFocusDownId(dayId)"));
        assertTrue(links.contains("closeButton.setNextFocusUpId(closeId)"));
        assertTrue(links.contains("closeButton.setNextFocusDownId(closeId)"));

        String focus = methodBody(dialogSrc, "private void focusInitially(");
        assertTrue(focus.contains("requestFocusFromTouch()") && focus.contains("requestFocus()"));
        assertTrue(focus.contains("dialog.isShowing()") && focus.contains("released"));
    }

    @Test
    public void releaseRemovesCanvasClearsAllRefsAndRunsCallbackOnce() {
        String dialogSrc = stripComments(read(DIALOG));
        String release = methodBody(dialogSrc, "private void release() {");
        assertTrue("幂等闸：必须只在第一次执行清理", release.contains("if (released)"));
        assertTrue(release.contains("released = true"));
        assertTrue(release.contains("Runnable callback = onClosed"));
        assertTrue(release.contains("onClosed = null"));
        assertTrue(release.contains("releaseViews()"));
        assertTrue(release.contains("dialog.setOnKeyListener(null)"));
        assertTrue(release.contains("dialog.setOnCancelListener(null)"));
        assertTrue(release.contains("dialog.setOnDismissListener(null)"));
        assertTrue(release.contains("dialog = null"));
        assertTrue(release.contains("host = null"));
        int hostNullIdx = release.indexOf("host = null");
        int callbackRunIdx = release.indexOf("callback.run()");
        assertTrue("先清掉 host 再回调页面，防回调里重入时重新抓到半释放态",
                hostNullIdx > 0 && callbackRunIdx > hostNullIdx);

        String views = methodBody(dialogSrc, "private void releaseViews(");
        assertTrue(views.contains("dayNightButton.setOnClickListener(null)"));
        assertTrue(views.contains("closeButton.setOnClickListener(null)"));
        assertTrue("画布必须从父容器移除，触发 onDetachedFromWindow 回收动效与位图",
                views.contains("removeView(skinView)"));
        assertTrue(views.contains("skinView = null"));
        assertTrue(views.contains("stage = null"));
        assertTrue(views.contains("dayNightButton = null"));
        assertTrue(views.contains("closeButton = null"));

        String viewDetach = methodBody(stripComments(read(SKIN_VIEW)),
                "protected void onDetachedFromWindow(");
        assertTrue(viewDetach.contains("cancelRunningAnimation()") && viewDetach.contains("renderer.release()"));

        String dismissBody = methodBody(dialogSrc, "public void dismiss()");
        assertTrue(dismissBody.contains("current.dismiss()") && dismissBody.contains("release()"));

        String callbacks = methodBody(dialogSrc, "private void bindDialogCallbacks(");
        assertTrue(callbacks.contains("onCancel(DialogInterface d)"));
        assertTrue(callbacks.contains("onDismiss(DialogInterface d)"));
    }

    @Test
    public void previewIsNonPersistentMainScreenOnlyAndTouchesNoOverlayOrAccessibility() {
        String dialogSrc = stripComments(read(DIALOG));
        String[] forbidden = {
                "startService(", "bindService(", "registerReceiver(", "ContentObserver",
                "WindowManager.LayoutParams.TYPE_", "TYPE_SYSTEM_ALERT", "TYPE_APPLICATION_OVERLAY",
                "FLAG_NOT_FOCUSABLE", "FLAG_NO_FOCUSABLE", "FLAG_ALT_FOCUSABLE_IM",
                "setAccessibilityDelegate(", "AccessibilityManager", "GlassFocusGlow.watch",
                "ClusterSkinOverlay", "ClusterSkinSettings", "SharedPreferences",
                "static Activity", "static Context", "static View",
        };
        for (int i = 0; i < forbidden.length; i++) {
            assertFalse("预览弹层不许出现 " + forbidden[i], dialogSrc.contains(forbidden[i]));
        }
        assertTrue("预览弹层窗口用 MATCH_PARENT + Gravity.CENTER 精确卡片，不用固定窗口像素 setLayout",
                dialogSrc.contains("window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, "
                        + "ViewGroup.LayoutParams.MATCH_PARENT)")
                        && dialogSrc.contains("new FrameLayout.LayoutParams(cardW, cardH, Gravity.CENTER)"));
    }

    @Test
    public void backKeyDecisionConsumesDownAndUpAndDismissesOnlyOnCleanUp() {
        assertBack(KeyEvent.KEYCODE_BACK, KeyEvent.ACTION_DOWN, false, ClusterSkinPreviewDialog.BACK_KEY_CONSUME);
        assertBack(KeyEvent.KEYCODE_BACK, KeyEvent.ACTION_UP, false, ClusterSkinPreviewDialog.BACK_KEY_DISMISS);
        assertBack(KeyEvent.KEYCODE_BACK, KeyEvent.ACTION_UP, true, ClusterSkinPreviewDialog.BACK_KEY_CONSUME);
        assertBack(KeyEvent.KEYCODE_BACK, KeyEvent.ACTION_MULTIPLE, false, ClusterSkinPreviewDialog.BACK_KEY_CONSUME);
        int[] keys = {KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER};
        for (int code : keys) {
            assertBack(code, KeyEvent.ACTION_DOWN, false, ClusterSkinPreviewDialog.BACK_KEY_PASS);
            assertBack(code, KeyEvent.ACTION_UP, false, ClusterSkinPreviewDialog.BACK_KEY_PASS);
        }
    }

    private static void assertBack(int code, int action, boolean canceled, int expected) {
        assertEquals(expected, ClusterSkinPreviewDialog.previewBackDecision(code, action, canceled));
    }

    @Test
    public void windowDetachAlsoReleasesListenersViewsAndReferences() {
        String dialogSrc = stripComments(read(DIALOG));
        assertTrue(dialogSrc.contains("shellView.addOnAttachStateChangeListener(shellDetachListener)"));
        String detachBody = methodBody(dialogSrc, "public void onViewDetachedFromWindow(");
        assertTrue("宿主强拆窗口走 onViewDetachedFromWindow 也必须 release()", detachBody.contains("release();"));

        String views = methodBody(dialogSrc, "private void releaseViews(");
        assertTrue(views.contains("shell.removeOnAttachStateChangeListener(shellDetachListener)")
                && views.contains("outside.setOnClickListener(null)") && views.contains("dayNightButton.removeCallbacks(focusRunnable)"));
        String[] cleared = {"shell = null", "outside = null", "focusRunnable = null", "title = null",
                "card = null", "cardBackground = null", "skinView = null", "stage = null",
                "dayNightButton = null", "closeButton = null"};
        for (int i = 0; i < cleared.length; i++) {
            assertTrue("releaseViews 须清空引用：" + cleared[i], views.contains(cleared[i]));
        }

        String release = methodBody(dialogSrc, "private void release() {");
        assertTrue(release.indexOf("releaseViews()") < release.indexOf("host = null")
                && release.indexOf("host = null") < release.indexOf("callback.run()"));
        assertTrue("页面 onClosed 把引用置空并把焦点还给「预览样式」按钮",
                read(PAGE).contains("skinPreviewDialog = null;") && read(PAGE).contains("focusPreviewButtonAgain();"));
    }

    @Test
    public void directionAMappingIsLeftLaneMiddleRingRightNavAndLyric() {
        ClusterSkinState s = ClusterSkinPreviewDialog.sampleSkinState(true);
        float[] speed = new float[4], center = new float[4], tpms = new float[4];
        float[] navBand = new float[4], car = new float[4];
        assertTrue(ClusterSkinGeometry.zoneContentRect(ClusterSkinGeometry.ZONE_SPEED, speed));
        assertTrue(ClusterSkinGeometry.zoneContentRect(ClusterSkinGeometry.ZONE_CENTER, center));
        assertTrue(ClusterSkinGeometry.zoneContentRect(ClusterSkinGeometry.ZONE_TPMS, tpms));
        assertTrue(ClusterSkinGeometry.navBandRect(navBand) && ClusterSkinGeometry.centerCarRect(car));

        float speedCenterX = (speed[0] + speed[2]) * 0.5f;
        float tpmsCenterX = (tpms[0] + tpms[2]) * 0.5f;
        assertTrue("左带=时间/车速/功率，位于中央底台车左侧", speedCenterX < 960f && speed[2] < car[0]);
        assertTrue("中带=底台车与能量波（不被导航条压住）", center[0] < car[0] && center[2] > car[2]
                && navBand[3] <= car[1]);
        assertTrue("右胎压独立成区，位于中央车右侧；顶部导航条横向跨在中带上方",
                tpms[0] > car[2] && tpmsCenterX > 960f && navBand[0] < car[0] && navBand[2] > car[2]);

        ClusterSkinState visible = s.toBuilder().navActive(true)
                .naviCasting(false).musicCasting(false).build();
        assertEquals(ClusterSkinGeometry.MASK_NAV | ClusterSkinGeometry.MASK_CENTER
                | ClusterSkinGeometry.MASK_TPMS, ClusterSkinGeometry.cardVisibilityMask(visible));
        ClusterSkinState casted = visible.toBuilder().naviCasting(true).musicCasting(true).build();
        assertEquals(ClusterSkinGeometry.MASK_NAV, ClusterSkinGeometry.cardVisibilityMask(casted));
    }

    // ---------------- 夹具与纯函数校验 ----------------

    private static void checkSizeForResolution(int w, int h, float density, boolean checkRatio) {
        int[] s = ClusterSkinPreviewDialog.previewWindowSize(w, h, density);
        int cardW = s[0];
        int cardH = s[1];
        int stageW = s[2];
        int stageH = s[3];
        assertTrue(cardW > 0 && cardH > 0 && stageW > 0 && stageH > 0);
        assertTrue("卡片必须小于屏幕（留安全边）", cardW < w && cardH < h);
        double widthRatio = cardW / (double) w;
        assertTrue("宽占屏约 92%，实测 " + widthRatio, widthRatio > 0.85 && widthRatio <= 0.922);
        if (checkRatio) {
            double aspect = cardW / (double) cardH;
            assertEquals("卡片宽高比接近 16:9（" + w + "x" + h + "）", 16.0 / 9.0, aspect, 0.003);
        }
        assertTrue(stageW < cardW && stageH < cardH);
        assertBandsInsideStage(stageW, stageH);
    }

    private static void assertBandsInsideStage(int stageW, int stageH) {
        float scale = ClusterSkinGeometry.scaleFor(stageW, stageH);
        assertTrue("缩放必须为正", scale > 0f);
        float dx = ClusterSkinGeometry.offsetXFor(stageW, stageH);
        float dy = ClusterSkinGeometry.offsetYFor(stageW, stageH);
        assertTrue("居中留白偏移恒非负", dx >= 0f && dy >= 0f);

        float[] speed = new float[4], center = new float[4], tpms = new float[4], car = new float[4];
        assertTrue(ClusterSkinGeometry.zoneContentRect(ClusterSkinGeometry.ZONE_SPEED, speed));
        assertTrue(ClusterSkinGeometry.zoneContentRect(ClusterSkinGeometry.ZONE_CENTER, center));
        assertTrue(ClusterSkinGeometry.zoneContentRect(ClusterSkinGeometry.ZONE_TPMS, tpms));
        assertTrue(ClusterSkinGeometry.centerCarRect(car));

        assertBoxStrictlyInside(speed[0], speed[1], speed[2], speed[3], scale, dx, dy, stageW, stageH);
        assertBoxStrictlyInside(center[0], center[1], center[2], center[3], scale, dx, dy, stageW, stageH);
        assertBoxStrictlyInside(tpms[0], tpms[1], tpms[2], tpms[3], scale, dx, dy, stageW, stageH);
        assertBoxStrictlyInside(car[0], car[1], car[2], car[3], scale, dx, dy, stageW, stageH);
        // 整张 1920×720 逻辑画布也完整落在 stage 像素内（不裁切）
        assertTrue(dx >= -0.01f && dy >= -0.01f);
        assertTrue(dx + ClusterSkinGeometry.BASE_WIDTH * scale <= stageW + 0.01f);
        assertTrue(dy + ClusterSkinGeometry.BASE_HEIGHT * scale <= stageH + 0.01f);

        float leftCenter = dx + (speed[0] + speed[2]) * 0.5f * scale;
        float midCenter = dx + ClusterSkinGeometry.CAR_CENTER_X * scale;
        float rightCenter = dx + (tpms[0] + tpms[2]) * 0.5f * scale;
        assertTrue(leftCenter < midCenter && midCenter < rightCenter);
    }

    private static void assertBoxStrictlyInside(float left, float top, float right, float bottom,
                                                float scale, float dx, float dy,
                                                int stageW, int stageH) {
        float x1 = dx + left * scale;
        float x2 = dx + right * scale;
        float y1 = dy + top * scale;
        float y2 = dy + bottom * scale;
        assertTrue("逻辑盒左右必须在 stage 内：x1=" + x1 + " x2=" + x2 + " w=" + stageW,
                x1 > 0f && x2 < stageW);
        assertTrue("逻辑盒上下必须在 stage 内：y1=" + y1 + " y2=" + y2 + " h=" + stageH,
                y1 > 0f && y2 < stageH);
    }

    private static void assertOpaqueColorToken(String name) {
        String hex = colorHex(name);
        assertTrue("颜色令牌必须不透明（#FF 前缀）：" + name + "=" + hex, hex.startsWith("#FF"));
    }

    private static String colorHex(String name) {
        try {
            File f = locate(COLORS);
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            org.w3c.dom.Document doc = factory.newDocumentBuilder().parse(f);
            NodeList nodes = doc.getElementsByTagName("color");
            for (int i = 0; i < nodes.getLength(); i++) {
                Element el = (Element) nodes.item(i);
                if (name.equals(el.getAttribute("name"))) {
                    return el.getTextContent().trim();
                }
            }
            fail("colors.xml 找不到 " + name);
        } catch (Exception e) {
            fail("解析 colors.xml 失败：" + e);
        }
        return "#00000000";
    }

    private static void assertContrastAtLeast(double minRatio, String fg, String bg) {
        assertOpaqueColorToken(fg);
        assertOpaqueColorToken(bg);
        double l1 = relLuminance(colorHex(fg));
        double l2 = relLuminance(colorHex(bg));
        double ratio = (Math.max(l1, l2) + 0.05) / (Math.min(l1, l2) + 0.05);
        assertTrue(fg + " 对 " + bg + " 对比度须 ≥ " + minRatio + ":1，实测 " + ratio, ratio >= minRatio);
    }

    private static double relLuminance(String hex) {
        int rgb = Integer.parseInt(hex.substring(3), 16); // #AARRGGBB → RRGGBB
        double[] c = {((rgb >> 16) & 0xFF) / 255.0, ((rgb >> 8) & 0xFF) / 255.0, (rgb & 0xFF) / 255.0};
        for (int i = 0; i < 3; i++) {
            c[i] = c[i] <= 0.03928 ? c[i] / 12.92 : Math.pow((c[i] + 0.055) / 1.055, 2.4);
        }
        return 0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2];
    }

    private static int countOccurrences(String text, String needle) {
        int count = 0;
        int from = 0;
        while (true) {
            int at = text.indexOf(needle, from);
            if (at < 0) {
                return count;
            }
            count++;
            from = at + needle.length();
        }
    }

    private static String methodBody(String code, String declaration) {
        int start = code.indexOf(declaration);
        if (start < 0) {
            fail("找不到声明 " + declaration);
        }
        int open = code.indexOf('{', start);
        int depth = 0;
        for (int i = open; i < code.length(); i++) {
            char c = code.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}' && --depth == 0) {
                return code.substring(open, i + 1);
            }
        }
        fail("大括号不配对 " + declaration);
        return "";
    }

    private static String stripComments(String code) {
        return code.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("//[^\\n]*", "");
    }

    private static String read(String relativePath) {
        File file = locate(relativePath);
        try {
            return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
        } catch (Exception e) {
            fail("读取失败 " + relativePath + "：" + e);
            return "";
        }
    }

    private static File locate(String relativePath) {
        File file = new File(relativePath);
        if (!file.isFile()) {
            file = new File("..", relativePath);
        }
        assertTrue("找不到文件 " + relativePath, file.isFile());
        return file;
    }
}
