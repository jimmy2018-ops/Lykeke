package com.lykeke.launcher.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.lykeke.launcher.domain.EffectiveGate;
import com.lykeke.launcher.domain.FeatureAccess;
import com.lykeke.launcher.domain.FeatureFlags;
import com.lykeke.launcher.domain.ambient.AmbientCapabilities;
import com.lykeke.launcher.domain.ambient.AmbientPageListener;
import com.lykeke.launcher.domain.ambient.AmbientPageResult;
import com.lykeke.launcher.domain.ambient.AmbientStateSnapshot;
import com.lykeke.launcher.domain.ambient.CommandOutcome;
import com.lykeke.launcher.domain.ambient.IAmbientAccessGate;
import com.lykeke.launcher.domain.ambient.IAmbientPageSession;
import com.lykeke.launcher.domain.ambient.IAmbientSessionProvider;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayDeque;
import java.util.Queue;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 */
public class AmbientLightPageTest {

    @Test
    public void staleGenerationAndClosedCallbacksAreIgnored() {
        QueuedExecutor delivery = new QueuedExecutor();
        FakeProvider provider = new FakeProvider(10L);
        AtomicInteger closeCount = new AtomicInteger();

        AmbientLightPage page = new AmbientLightPage(null, provider, delivery,
                () -> true, v -> closeCount.incrementAndGet());

        page.onResult(AmbientPageResult.ready(
                9L, AmbientCapabilities.EMPTY, AmbientStateSnapshot.empty()));
        assertFalse("旧 generation 结果不得使页面进入可刷新状态",
                page.uiState().canTriggerRefresh());

        page.onResult(AmbientPageResult.ready(
                10L, AmbientCapabilities.EMPTY, AmbientStateSnapshot.empty()));
        assertTrue(page.uiState().canTriggerRefresh());

        page.onOverlayClosed();
        assertTrue(provider.lastSession.closed);
        assertTrue(page.uiState().isClosed());

        page.onResult(AmbientPageResult.refreshed(10L, AmbientCapabilities.EMPTY,
                AmbientStateSnapshot.empty(), CommandOutcome.NOT_IMPLEMENTED));
        assertTrue("关闭后仍保持关闭态", page.uiState().isClosed());
        assertEquals(0, closeCount.get());
    }

    @Test
    public void deniedResultOrRevokedGateClosesSessionAndHost() {
        QueuedExecutor delivery = new QueuedExecutor();
        FakeProvider provider = new FakeProvider(20L);
        AtomicBoolean allowed = new AtomicBoolean(true);
        AtomicInteger closeCount = new AtomicInteger();

        AmbientLightPage page = new AmbientLightPage(null, provider, delivery,
                () -> allowed.get(), v -> closeCount.incrementAndGet());

        assertTrue("onHostResumeCheck 须复核准入", page.onHostResumeCheck());
        allowed.set(false);
        assertFalse("准入撤销后 resume 复核必须返回 false", page.onHostResumeCheck());

        page.onResult(AmbientPageResult.denied(20L));
        assertTrue(provider.lastSession.closed);
        assertEquals(1, closeCount.get());
    }

    @Test
    public void revokedGateOnRefreshAndCallbackClosesSessionWithoutRefreshing() {
        QueuedExecutor delivery = new QueuedExecutor();
        FakeProvider provider = new FakeProvider(25L);
        AtomicBoolean allowed = new AtomicBoolean(true);
        AtomicInteger closeCount = new AtomicInteger();

        AmbientLightPage page = new AmbientLightPage(null, provider, delivery,
                () -> allowed.get(), v -> closeCount.incrementAndGet());

        page.onResult(AmbientPageResult.ready(
                25L, AmbientCapabilities.EMPTY, AmbientStateSnapshot.empty()));
        page.onRefreshClicked();
        assertEquals(1, provider.lastSession.refreshCalls);

        page.onResult(AmbientPageResult.refreshed(25L, AmbientCapabilities.EMPTY,
                AmbientStateSnapshot.empty(), CommandOutcome.NOT_IMPLEMENTED));
        allowed.set(false);
        page.onRefreshClicked();

        assertEquals("准入撤销后不得再触发 session.refresh()", 1, provider.lastSession.refreshCalls);
        assertTrue(provider.lastSession.closed);
        assertTrue(page.uiState().isClosed());
        assertEquals(1, closeCount.get());

        FakeProvider callbackProvider = new FakeProvider(26L);
        AtomicBoolean callbackAllowed = new AtomicBoolean(true);
        AtomicInteger callbackCloseCount = new AtomicInteger();
        AmbientLightPage callbackPage = new AmbientLightPage(null, callbackProvider, delivery,
                () -> callbackAllowed.get(), v -> callbackCloseCount.incrementAndGet());

        callbackAllowed.set(false);
        callbackPage.onResult(AmbientPageResult.ready(
                26L, AmbientCapabilities.EMPTY, AmbientStateSnapshot.empty()));
        assertTrue(callbackProvider.lastSession.closed);
        assertTrue(callbackPage.uiState().isClosed());
        assertFalse(callbackPage.uiState().canTriggerRefresh());
        assertEquals(1, callbackCloseCount.get());
    }

    @Test
    public void deniedGateAtOpenSkipsProviderOpenAndFailsResumeCheck() {
        QueuedExecutor delivery = new QueuedExecutor();
        FakeProvider provider = new FakeProvider(28L);

        AmbientLightPage page = new AmbientLightPage(null, provider, delivery,
                () -> false, null);

        assertEquals(null, provider.lastSession);
        assertTrue(page.uiState().isClosed());
        assertFalse(page.onHostResumeCheck());
    }

    @Test
    public void productionConstructorWiresNonNullDomainGate() {
        FakeProvider prodProvider = new FakeProvider(29L);
        AmbientLightPage prodPage = new AmbientLightPage(null, prodProvider, null);
        boolean expectedOpen = FeatureAccess.canOpen(
                FeatureFlags.FEATURE_AMBIENT_LIGHT, EffectiveGate.get());
        assertEquals("生产 3 参构造必须按 FeatureAccess + EffectiveGate 判定，不得传 null 绕过",
                expectedOpen, prodPage.onHostResumeCheck());
        assertEquals(expectedOpen, prodProvider.lastSession != null);

        FakeProvider fallbackProvider = new FakeProvider(30L);
        AmbientLightPage fallbackPage = new AmbientLightPage(
                null, fallbackProvider, new QueuedExecutor(), null, null);
        assertEquals("5 参构造传 null 时亦须回落默认领域门",
                expectedOpen, fallbackPage.onHostResumeCheck());
        assertEquals(expectedOpen, fallbackProvider.lastSession != null);
    }

    @Test
    public void detachClosesSessionIdempotently() {
        QueuedExecutor delivery = new QueuedExecutor();
        FakeProvider provider = new FakeProvider(30L);
        AmbientLightPage page = new AmbientLightPage(null, provider, delivery,
                () -> true, null);

        page.onDetachedFromWindow();
        page.onOverlayClosed();
        page.closeSession();

        assertEquals(1, provider.lastSession.closeCalls);
        assertTrue(page.uiState().isClosed());
    }

    @Test
    public void architectureAndSpecBoundariesHoldInSource() throws IOException {
        String pageSrc = read("app/src/main/java/com/lykeke/launcher/ui/AmbientLightPage.java");
        String stateSrc = read("app/src/main/java/com/lykeke/launcher/ui/AmbientLightUiState.java");
        String pageXml = read("app/src/main/res/layout/page_ambient_light.xml");
        String mainXml = read("app/src/main/res/layout/activity_main.xml");

        assertFalse("UI 禁止直接依赖 data 层", pageSrc.contains("com.lykeke.launcher.data."));
        assertFalse("UI 禁止直接依赖 composition 层",
                pageSrc.contains("com.lykeke.launcher.composition."));
        assertFalse("UI 禁止直接依赖 AmbientLightController",
                pageSrc.contains("AmbientLightController"));
        assertFalse("UI 禁止调用 request* 写入接口", pageSrc.contains(".request"));
        assertFalse("UI 禁止调用 request* 写入接口", stateSrc.contains(".request"));
        assertFalse("禁止使用 API 24 java.util.function",
                pageSrc.contains("java.util.function"));
        assertFalse("禁止内联 Runnable::run", pageSrc.contains("Runnable::run"));
        assertTrue("必须使用 Handler.post 异步投递", pageSrc.contains("mainHandler.post("));
        assertTrue("生产构造须默认接入 FeatureAccess + EffectiveGate 准入门",
                pageSrc.contains("FeatureAccess.canOpen(")
                        && pageSrc.contains("FeatureFlags.FEATURE_AMBIENT_LIGHT")
                        && pageSrc.contains("EffectiveGate.get()"));
        assertFalse("生产 3 参构造不得传入 null accessGate",
                pageSrc.contains("createMainHandlerDelivery(), null, onClose"));
        assertTrue("必须接入 PageGlassBinder", pageSrc.contains("PageGlassBinder"));
        assertTrue("必须接入 FocusChain.link", pageSrc.contains("FocusChain.link("));
        assertFalse("page_ambient_light.xml 根节点不得写死 android:background",
                pageXml.substring(0, pageXml.indexOf("ambient_content_wrapper"))
                        .contains("android:background"));
        assertTrue("须按 34:66 分栏",
                pageXml.contains("android:layout_weight=\"34\"")
                        && pageXml.contains("android:layout_weight=\"66\""));
        assertTrue("activity_main.xml 须含 btnAmbientLight 真实控件",
                mainXml.contains("@+id/btnAmbientLight"));
    }

    @Test
    public void hostAndEntryWiringBoundariesHoldInSource() throws IOException {
        String appSrc = read("app/src/main/java/com/lykeke/launcher/LauncherApp.java");
        String entriesSrc = read("app/src/main/java/com/lykeke/launcher/PageEntries.java");
        String mainSrc = read("app/src/main/java/com/lykeke/launcher/MainActivity.java");
        String wiringSrc = read("app/src/main/java/com/lykeke/launcher/ui/ToolboxWiring.java");

        String onCreateBlock = appSrc.substring(
                appSrc.indexOf("public void onCreate()"),
                appSrc.indexOf("private void warmupLocalMusicLater()"));
        assertFalse("LauncherApp.onCreate 不得初始化氛围灯 provider",
                onCreateBlock.contains("ambientSessionProvider")
                        || onCreateBlock.contains("AmbientSessionProviderFactory"));
        assertTrue("LauncherApp 须提供懒 getter",
                appSrc.contains("AmbientSessionProviderFactory.createForApplication("));
        assertTrue("PageEntries 须登记 btnAmbientLight 与 FEATURE_AMBIENT_LIGHT",
                entriesSrc.contains("R.id.btnAmbientLight")
                        && entriesSrc.contains("FeatureFlags.FEATURE_AMBIENT_LIGHT"));
        assertTrue("ToolboxWiring 须绑定 ID_AMBIENT_LIGHT 与 btnAmbientLight",
                wiringSrc.contains("ToolboxTiles.ID_AMBIENT_LIGHT")
                        && wiringSrc.contains("R.id.btnAmbientLight"));
        assertTrue("MainActivity.onResume 须复核准入",
                mainSrc.contains("PageOverlay.resume(pageOverlay)"));
        assertTrue("MainActivity.onDestroy 须关闭弹层",
                mainSrc.contains("PageOverlay.close(pageOverlay)"));
    }

    @Test
    public void productionToolboxResourcesExistAndZeroRefAliasesRemoved() throws IOException {
        assertTrue("R.string.toolbox_tile_ambient_light 须非 0",
                com.lykeke.launcher.R.string.toolbox_tile_ambient_light != 0);
        assertTrue("R.string.toolbox_tile_ambient_light_state 须非 0",
                com.lykeke.launcher.R.string.toolbox_tile_ambient_light_state != 0);
        assertTrue("R.drawable.ic_toolbox_ambient_light 须非 0",
                com.lykeke.launcher.R.drawable.ic_toolbox_ambient_light != 0);

        String stringsXml = read("app/src/main/res/values/strings.xml");
        assertTrue(stringsXml.contains("name=\"toolbox_tile_ambient_light\""));
        assertTrue(stringsXml.contains("name=\"toolbox_tile_ambient_light_state\""));
        assertFalse("零引用别名 toolbox_ambient_title 须已删除",
                stringsXml.contains("name=\"toolbox_ambient_title\""));
        assertFalse("零引用别名 toolbox_ambient_status 须已删除",
                stringsXml.contains("name=\"toolbox_ambient_status\""));

        String iconXml = read("app/src/main/res/drawable/ic_toolbox_ambient_light.xml");
        assertTrue(iconXml.contains("<vector"));
        assertFalse("零引用别名 ic_toolbox_ambient.xml 须已删除",
                exists("app/src/main/res/drawable/ic_toolbox_ambient.xml"));

        String tilesSrc = read("app/src/main/java/com/lykeke/launcher/domain/ToolboxTiles.java");
        assertTrue(tilesSrc.contains("R.string.toolbox_tile_ambient_light"));
        assertTrue(tilesSrc.contains("R.string.toolbox_tile_ambient_light_state"));
        assertTrue(tilesSrc.contains("R.drawable.ic_toolbox_ambient_light"));
    }

    private static final class QueuedExecutor implements Executor {
        private final Queue<Runnable> queue = new ArrayDeque<Runnable>();

        @Override
        public void execute(Runnable command) {
            queue.add(command);
        }
    }

    private static final class FakeProvider implements IAmbientSessionProvider {
        private final long generation;
        FakeSession lastSession;

        FakeProvider(long generation) {
            this.generation = generation;
        }

        @Override
        public IAmbientPageSession open(Executor delivery, AmbientPageListener listener) {
            assertNotNull(delivery);
            assertNotNull(listener);
            lastSession = new FakeSession(generation);
            return lastSession;
        }
    }

    private static final class FakeSession implements IAmbientPageSession {
        private final long gen;
        boolean closed;
        int closeCalls;
        int refreshCalls;

        FakeSession(long gen) {
            this.gen = gen;
        }

        @Override
        public long generation() {
            return gen;
        }

        @Override
        public boolean isClosed() {
            return closed;
        }

        @Override
        public void refresh() {
            refreshCalls++;
        }

        @Override
        public void close() {
            closed = true;
            closeCalls++;
        }
    }

    private static boolean exists(String relativePath) {
        return new File(relativePath).isFile() || new File("..", relativePath).isFile();
    }

    private static String read(String relativePath) throws IOException {
        File direct = new File(relativePath);
        if (direct.isFile()) {
            return new String(Files.readAllBytes(direct.toPath()), Charset.forName("UTF-8"));
        }
        File fromModule = new File("..", relativePath);
        if (fromModule.isFile()) {
            return new String(Files.readAllBytes(fromModule.toPath()), Charset.forName("UTF-8"));
        }
        fail("找不到 " + relativePath + "，当前目录 " + Paths.get("").toAbsolutePath());
        return "";
    }
}
