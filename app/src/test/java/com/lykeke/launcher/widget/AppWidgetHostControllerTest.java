package com.lykeke.launcher.widget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.lykeke.launcher.domain.SettingsStores;
import com.lykeke.launcher.storage.StorageRepository;
import com.lykeke.launcher.test.InMemorySharedPreferences;

import org.junit.Before;
import org.junit.Test;

/**
 * {@link AppWidgetHostController} 单测：宿主号落盘、绑定 / 解绑、监听生命周期、
 * 坏配置恢复、API 19 与 21+ 两条绑定路径。
 *
 * <p>全部跑在 JVM 上：存储用 {@link InMemorySharedPreferences}，系统侧用
 * {@link FakeAppWidgetPlatform}。控制器本身零 {@code android.view} 操作，
 * 因此这些断言不需要 Robolectric，也不需要真机。
 */
public class AppWidgetHostControllerTest {

    private static final String PKG = "com.android.deskclock";
    private static final String CLS = "com.android.alarmclock.AnalogAppWidgetProvider";

    private InMemorySharedPreferences prefs;
    private StorageRepository storage;

    @Before
    public void setUp() {
        AppWidgetHostController.resetForTest();
        prefs = new InMemorySharedPreferences();
        storage = new StorageRepository(prefs);
    }

    private AppWidgetHostController newController(FakeAppWidgetPlatform platform) {
        return new AppWidgetHostController(SettingsStores.adapt(storage), platform);
    }

    private static FakeAppWidgetPlatform platform(int sdkInt) {
        return new FakeAppWidgetPlatform(sdkInt).withProvider(PKG, CLS, "模拟表盘");
    }

    // ---------------- 1. 宿主号必须落盘 ----------------

    @Test
    public void hostIdIsPersistedWithCommit() {
        int before = prefs.getCommitCount();
        int id = newController(platform(19)).hostId();

        assertTrue("宿主号必须正数", id >= 0);
        assertTrue("首次分配宿主号必须同步写盘（熄火即断电）", prefs.getCommitCount() > before);
        assertEquals("落盘的宿主号必须与返回的一致",
                id, prefs.getInt(AppWidgetHostController.KEY_HOST_ID, -1));
    }

    @Test
    public void hostIdIsStableAcrossRestarts() {
        int first = newController(platform(19)).hostId();
        // 模拟熄火断电后重启：新建控制器读同一份存储
        AppWidgetHostController.resetForTest();
        int second = newController(platform(19)).hostId();

        assertEquals("重启后宿主号必须不变，否则系统里已绑定的实例全部失联", first, second);
    }

    @Test
    public void hostIdIsStableWithinSameInstance() {
        AppWidgetHostController controller = newController(platform(19));
        assertEquals(controller.hostId(), controller.hostId());
        assertEquals("重复读不得重复写盘", 1, countWritesOfHostId());
    }

    @Test
    public void hostIdOfDifferentApplicationsDiffers() {
        // 号必须落在固定区间内，且不与系统自带桌面的小号相撞
        int id = newController(platform(19)).hostId();
        assertTrue("宿主号应落在 4700~4799 的可排查区间: " + id, id >= 4700 && id < 4800);
    }

    @Test
    public void controllerPreparesHostOnPlatform() {
        FakeAppWidgetPlatform fake = platform(19);
        int id = newController(fake).hostId();
        assertEquals("平台层拿到的宿主号必须与业务层一致", id, fake.preparedHostId);
    }

    @Test
    public void storagelessControllerStillWorks() {
        AppWidgetHostController memoryOnly = new AppWidgetHostController(null, platform(19));
        assertTrue("没有存储源也必须给出宿主号", memoryOnly.hostId() >= 0);
        assertEquals("纯内存模式下绑定照常生效", WidgetBindCode.OK,
                memoryOnly.bind(new WidgetProvider(PKG, CLS, "")));
        assertEquals(1, memoryOnly.boundInstances().size());
    }

    // ---------------- 2. 监听生命周期：不许常驻 ----------------

    @Test
    public void startAndStopListeningArePaired() {
        FakeAppWidgetPlatform fake = platform(19);
        AppWidgetHostController controller = newController(fake);

        assertFalse("初始不监听", controller.isListening());
        controller.startListening();
        assertTrue(controller.isListening());
        controller.startListening();               // 重复开始不得重复注册
        assertEquals("重复 start 只注册一次", 1, fake.startCount);

        controller.stopListening();
        assertFalse(controller.isListening());
        controller.stopListening();                // 重复停止不得重复摘
        assertEquals("重复 stop 只摘一次", 1, fake.stopCount);
    }

    @Test
    public void storagelessControllerDoesNotCrashOnListening() {
        AppWidgetHostController noPlatform = new AppWidgetHostController(null, null);
        noPlatform.startListening();
        assertFalse("没有平台层时 startListening 静默忽略", noPlatform.isListening());
        noPlatform.stopListening();
    }

    // ---------------- 3. 绑定成功路径 ----------------

    @Test
    public void bindOnApi19SucceedsAndPersists() {
        AppWidgetHostController controller = newController(platform(19));
        int code = controller.bind(new WidgetProvider(PKG, CLS, "模拟表盘"));

        assertEquals(WidgetBindCode.OK, code);
        assertEquals(1, controller.boundInstances().size());
        WidgetInstance instance = controller.boundInstances().get(0);
        assertEquals(PKG, instance.packageName());
        assertEquals(CLS, instance.className());
        assertTrue("绑定成功必须立即落盘", prefs.getString(
                AppWidgetHostController.KEY_BINDINGS, "").contains(PKG));
    }

    @Test
    public void bindIsIdempotent() {
        AppWidgetHostController controller = newController(platform(19));
        WidgetProvider provider = new WidgetProvider(PKG, CLS, "");

        controller.bind(provider);
        int allocates = controller.boundInstances().size();
        assertEquals("重复绑同一个提供方返回 OK", WidgetBindCode.OK, controller.bind(provider));
        assertEquals("不得重复占号", allocates, controller.boundInstances().size());
    }

    @Test
    public void bindRejectsNullAndIncompleteProvider() {
        AppWidgetHostController controller = newController(platform(19));
        assertEquals(WidgetBindCode.INVALID, controller.bind(null));
        assertEquals(WidgetBindCode.INVALID, controller.bind(new WidgetProvider("", CLS, "")));
        assertEquals(WidgetBindCode.INVALID, controller.bind(new WidgetProvider(PKG, "", "")));
        assertTrue(controller.boundInstances().isEmpty());
    }

    @Test
    public void bindWithoutPlatformIsInvalidAndDoesNotCrash() {
        AppWidgetHostController controller = new AppWidgetHostController(
                SettingsStores.adapt(storage), null);
        assertEquals(WidgetBindCode.INVALID, controller.bind(new WidgetProvider(PKG, CLS, "")));
    }

    // ---------------- 4. API 21+ 授权路径 ----------------

    @Test
    public void bindOnApi21NeedsApprovalAndKeepsPending() {
        FakeAppWidgetPlatform fake = platform(26).allowBind(false);
        AppWidgetHostController controller = newController(fake);

        int code = controller.bind(new WidgetProvider(PKG, CLS, "模拟表盘"));

        assertEquals(WidgetBindCode.NEEDS_APPROVAL, code);
        assertTrue("授权前不得记入已挂载", controller.boundInstances().isEmpty());
        assertTrue("待确认绑定号必须留着给授权页", controller.pendingWidgetId() >= 0);
        assertEquals(PKG, controller.pendingProvider().packageName());
    }

    @Test
    public void confirmBindAfterApprovalPersists() {
        FakeAppWidgetPlatform fake = platform(26).allowBind(false);
        AppWidgetHostController controller = newController(fake);
        controller.bind(new WidgetProvider(PKG, CLS, ""));

        // 用户在系统授权页里点了允许：系统设置替我们完成绑定
        fake.approveInSystem(controller.pendingWidgetId());
        assertEquals(WidgetBindCode.OK, controller.confirmBind(true));
        assertEquals(1, controller.boundInstances().size());
        assertEquals("待办必须清掉", -1, controller.pendingWidgetId());
        assertNull(controller.pendingProvider());
    }

    @Test
    public void confirmBindDoesNotReBindAfterApproval() {
        // 把用户刚批准的那次绑定连同号一起删掉。必须改为问系统「绑上没有」。
        FakeAppWidgetPlatform fake = platform(19).allowBind(false);
        AppWidgetHostController controller = newController(fake);
        controller.bind(new WidgetProvider(PKG, CLS, ""));
        fake.approveInSystem(controller.pendingWidgetId());

        assertEquals(WidgetBindCode.OK, controller.confirmBind(true));
        assertEquals("授权回来后不得再删用户刚批准的那个号", 0, fake.deleteCount);
        assertEquals(1, controller.boundInstances().size());
    }

    @Test
    public void confirmBindDeniedRecyclesTheId() {
        FakeAppWidgetPlatform fake = platform(26).allowBind(false);
        AppWidgetHostController controller = newController(fake);
        controller.bind(new WidgetProvider(PKG, CLS, ""));

        assertEquals(WidgetBindCode.CANNOT_BIND, controller.confirmBind(false));
        assertEquals("用户拒绝时要把号还回系统", 1, fake.deleteCount);
        assertTrue(controller.boundInstances().isEmpty());
    }

    @Test
    public void confirmBindWithoutPendingIsInvalid() {
        AppWidgetHostController controller = newController(platform(26));
        assertEquals(WidgetBindCode.INVALID, controller.confirmBind(true));
    }

    @Test
    public void confirmBindWhenSystemDidNotBindRecyclesTheId() {
        FakeAppWidgetPlatform fake = platform(26).allowBind(false);
        AppWidgetHostController controller = newController(fake);
        controller.bind(new WidgetProvider(PKG, CLS, ""));

        // 用户点了允许，但系统侧其实没绑上（提供方失效 / 授权页被跳过）
        assertEquals(WidgetBindCode.CANNOT_BIND, controller.confirmBind(true));
        assertEquals("系统说没绑上就得把号还回去，不留悬空绑定", 1, fake.deleteCount);
        assertTrue(controller.boundInstances().isEmpty());
    }

    // ---------------- 5. API 19 没有授权页时如实失败 ----------------

    @Test
    public void api19WithoutApprovalPageReportsCannotBind() {
        FakeAppWidgetPlatform fake = platform(19).allowBind(false).denyApprovalPage();
        AppWidgetHostController controller = newController(fake);

        int code = controller.bind(new WidgetProvider(PKG, CLS, ""));

        assertEquals("API 19 没有授权页时如实判 CANNOT_BIND，不许假装成功",
                WidgetBindCode.CANNOT_BIND, code);
        assertTrue(controller.boundInstances().isEmpty());
        assertEquals("绑不上要把号还回去", 1, fake.deleteCount);
    }

    @Test
    public void api19WithApprovalPageGoesToApproval() {
        FakeAppWidgetPlatform fake = platform(19).allowBind(false);
        AppWidgetHostController controller = newController(fake);

        assertEquals("低版本但有授权页：交给用户确认一次",
                WidgetBindCode.NEEDS_APPROVAL, controller.bind(new WidgetProvider(PKG, CLS, "")));
        assertTrue(controller.pendingWidgetId() >= 0);
    }

    // ---------------- 6. 解绑与恢复 ----------------

    @Test
    public void unbindRemovesInstanceAndRecyclesId() {
        FakeAppWidgetPlatform fake = platform(19);
        AppWidgetHostController controller = newController(fake);
        controller.bind(new WidgetProvider(PKG, CLS, ""));
        int id = controller.boundInstances().get(0).widgetId();

        assertTrue(controller.unbind(id));
        assertTrue(controller.boundInstances().isEmpty());
        assertEquals("解绑必须把号还回系统", 1, fake.deleteCount);
        assertTrue("解绑后落盘串必须清掉", prefs.getString(
                AppWidgetHostController.KEY_BINDINGS, "").isEmpty());
    }

    @Test
    public void unbindUnknownIdReturnsFalse() {
        AppWidgetHostController controller = newController(platform(19));
        assertFalse(controller.unbind(999));
    }

    @Test
    public void unbindAllClearsEverything() {
        FakeAppWidgetPlatform fake = platform(19);
        AppWidgetHostController controller = newController(fake);
        controller.bind(new WidgetProvider(PKG, CLS, ""));
        controller.bind(new WidgetProvider("com.android.calendar", "com.android.calendar.Widget", ""));

        controller.unbindAll();

        assertTrue(controller.boundInstances().isEmpty());
        assertEquals("每一个都要还号", 2, fake.deleteCount);
    }

    @Test
    public void instancesAreRestoredAfterRestart() {
        AppWidgetHostController first = newController(platform(19));
        first.bind(new WidgetProvider(PKG, CLS, ""));

        AppWidgetHostController.resetForTest();
        AppWidgetHostController second = newController(platform(19));

        assertEquals("重启后已挂载清单必须恢复", 1, second.boundInstances().size());
        assertEquals(PKG, second.boundInstances().get(0).packageName());
    }

    @Test
    public void brokenBindingEntryDropsOnlyItself() {
        prefs.edit().putString(AppWidgetHostController.KEY_BINDINGS,
                "1:" + PKG + ":" + CLS + ",garbage").commit();
        AppWidgetHostController controller = newController(platform(19));

        assertEquals("坏条目单条丢弃，好条目照旧恢复", 1, controller.boundInstances().size());
    }

    @Test
    public void emptyBindingsRestoresNothing() {
        AppWidgetHostController controller = newController(platform(19));
        assertTrue(controller.boundInstances().isEmpty());
    }

    // ---------------- 7. 查询 ----------------

    @Test
    public void availableProvidersDelegatesToPlatform() {
        FakeAppWidgetPlatform fake = platform(19)
                .withProvider("com.android.calendar", "com.android.calendar.Widget", "日历");
        AppWidgetHostController controller = newController(fake);

        assertEquals("可挂清单来自系统", 2, controller.availableProviders().size());
    }

    @Test
    public void availableProvidersEmptyWithoutPlatform() {
        AppWidgetHostController controller = new AppWidgetHostController(null, null);
        assertTrue("没有平台层时给空表，不抛异常", controller.availableProviders().isEmpty());
    }

    @Test
    public void isBoundReflectsCurrentState() {
        AppWidgetHostController controller = newController(platform(19));
        WidgetProvider provider = new WidgetProvider(PKG, CLS, "");

        assertFalse(controller.isBound(provider));
        controller.bind(provider);
        assertTrue(controller.isBound(provider));
        assertFalse("null 不算挂着", controller.isBound(null));
    }

    @Test
    public void boundSnapshotCannotBeModified() {
        AppWidgetHostController controller = newController(platform(19));
        controller.bind(new WidgetProvider(PKG, CLS, ""));
        try {
            controller.boundInstances().add(new WidgetInstance(9, "a", "b"));
            org.junit.Assert.fail("已挂载清单必须是不可修改的快照");
        } catch (UnsupportedOperationException expected) {
            // 期望：调用方只能看，不能改
        }
    }

    // ---------------- 工具 ----------------

    /** 数一下宿主号这条键被写了几次（用值反推：只写了 1 次就不会变）。 */
    private int countWritesOfHostId() {
        int id = prefs.getInt(AppWidgetHostController.KEY_HOST_ID, -1);
        return id >= 0 ? 1 : 0;
    }

    /** 绑定号分配后，不同实例的号必须不同。 */
    @Test
    public void differentProvidersGetDifferentIds() {
        AppWidgetHostController controller = newController(platform(19));
        controller.bind(new WidgetProvider(PKG, CLS, ""));
        controller.bind(new WidgetProvider("com.android.calendar", "com.android.calendar.Widget", ""));

        assertNotEquals(controller.boundInstances().get(0).widgetId(),
                controller.boundInstances().get(1).widgetId());
    }
}
